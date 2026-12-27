import { pauseLocal, playback } from './playback';
import { currentOwner, visibleCollection } from './collection';
import { definePageModule, feed, value, list, startAgent } from '@moksha/page';

function text(node: Element | null): string {
  return node?.textContent?.replace(/\s+/g, ' ').trim().slice(0, 240) ?? '';
}

// Pass only the public image key. Never forward a URL, query, or browser credentials.
function cover(image: HTMLImageElement | null | undefined): string {
  const key = /^https:\/\/i\.scdn\.co\/image\/([a-f0-9]{40})$/;
  return key.exec(image?.currentSrc ?? '')?.[1] ?? key.exec(image?.src ?? '')?.[1] ?? '';
}

// The route can change before Spotify replaces its track list.
let lastAlbum: { id: string; rows: WeakMap<Element, string> } | undefined;

function album(body: Element) {
  const location = body.ownerDocument.location;
  const albumRoute = location.origin === 'https://open.spotify.com'
    && /^\/(?:intl-[a-z-]+\/)?album\/([A-Za-z0-9]{22})\/?$/.exec(location.pathname);
  if (!albumRoute) return { album: '' };
  const id = albumRoute[1];
  const mobileHeader = body.querySelector('[data-testid="entity-bottom-section"]')?.parentElement;
  const mobileList = mobileHeader?.nextElementSibling?.querySelector('[data-testid="infinite-scroll-list"]');
  const page = body.querySelector('main [data-testid="album-page"]');
  const header = mobileList ? mobileHeader : page?.querySelector('[data-testid="entity-header"]');
  const title = text(header?.querySelector('h1') ?? null);
  const grid = mobileList ?? page?.querySelector('[data-testid="track-list"]');
  if (!title || !grid) return { album: '' };
  const tracks = [];
  const rows = new WeakMap<Element, string>();
  // The public row carries a JSON string. Count its escaped bytes and reserve room for metadata.
  const encoder = new TextEncoder();
  let remaining = 38000;
  let clipped = false;
  const selector = mobileList ? ':scope > [data-testid="track-row"][role="group"]' : '[role="row"][aria-rowindex]';
  for (const row of grid.querySelectorAll(selector)) {
    const link = row.querySelector<HTMLAnchorElement>(mobileList
      ? 'a[href*="/track/"]' : 'a[data-testid="internal-track-link"]');
    if (!link || link.origin !== location.origin || !/^\/(?:intl-[a-z-]+\/)?track\/[A-Za-z0-9]{22}\/?$/.test(link.pathname)) continue;
    const name = text(link);
    const number = text(row.querySelector('[aria-colindex="1"]'));
    if (!name) continue;
    const artistLinks = Array.from(row.querySelectorAll<HTMLAnchorElement>('a[href]'))
      .filter(a => a.origin === location.origin && /^\/(?:intl-[a-z-]+\/)?artist\/[A-Za-z0-9]{22}\/?$/.test(a.pathname))
      .slice(0, 8);
    const credits = artistLinks.map(link => ({
      id: link.pathname.split('/').filter(Boolean).pop()!, name: text(link),
    })).filter((credit, index, all) => credit.name && all.findIndex(other => other.id === credit.id) === index);
    const time = text(row.querySelector('[role="gridcell"]:last-child'));
    const track = { credits, id: link.pathname.split('/').filter(Boolean).pop(), number: /^\d{1,4}$/.test(number) ? number : '', name,
      duration: /^(?:\d+:)?\d+:\d{2}$/.test(time) ? time : '' };
    remaining -= encoder.encode(JSON.stringify(JSON.stringify(track))).length + 1;
    if (remaining < 0) { clipped = true; break; }
    if (lastAlbum && lastAlbum.id !== id && lastAlbum.rows.get(row) === track.id) return { album: '' };
    if (!track.id) continue;
    rows.set(row, track.id);
    tracks.push(track);
  }
  if (!tracks.length) return { album: '' };
  const byline = text(header?.querySelector(mobileList ? 'a[href*="/artist/"]' : '[data-testid="creator-link"]') ?? null);
  lastAlbum = { id, rows };
  const art = cover(header?.querySelector<HTMLImageElement>(
    mobileList ? '[data-testid="entity-image"] img' : 'img[src^="https://i.scdn.co/image/"]'));
  return { album: JSON.stringify({ id, title, byline, tracks, art, clipped }) };
}

// Surface only known Spotify notices, never the text of an arbitrary dialog.
function searchNotice(body: Element): string | undefined {
  const headings = body.querySelectorAll('h1,h2,[role="heading"],[role="alert"],[role="dialog"]');
  for (let index = 0; index < Math.min(headings.length, 8); index++) {
    const node = headings[index];
    if (node.closest('[hidden],[aria-hidden="true"],[inert]')) continue;
    const heading = text(node);
    if (/^Playback disabled\b/i.test(heading)) return 'disabled';
    if (/^Something went wrong\b/i.test(heading)) return 'unavailable';
  }
}

const normalizedTerm = (term: string) => term.trim().replace(/\s+/g, ' ').toLowerCase();

let lastList: { path: string; container: Element; rows: Set<Element> } | undefined;

// The router may update the URL and field before replacing the old results.
// Compare DOM occurrences instead of IDs. Two different terms can match the same albums.
function freshList(doc: Document, container: Element): boolean {
  const path = doc.location.pathname;
  const rows = Array.from(container.querySelectorAll(':scope > [role="group"]'))
    .filter(row => row.querySelector('p[id^="listrow-title-"]')).slice(0, 30);
  if (!rows.length) return false;
  const previous = lastList;
  if (previous && previous.path !== path && previous.container === container &&
      rows.some(row => previous.rows.has(row))) return false;
  lastList = { path, container, rows: new Set(rows) };
  return true;
}

function results(body: Element, returning = false) {
  const location = body.ownerDocument.location;
  if (location.origin !== 'https://open.spotify.com') return { payload: '' };
  const route = /^\/(?:intl-[a-z-]+\/)?search\/album\/([^/]+)\/?$/.exec(location.pathname);
  if (/^\/(?:intl-[a-z-]+\/)?search\/?$/.test(location.pathname)) {
    return { payload: JSON.stringify({ ready: true }) };
  }
  if (!route) {
    const response = album(body);
    if (!response.album) {
      const release = /^\/(?:intl-[a-z-]+\/)?album\/([A-Za-z0-9]{22})\/?$/.exec(location.pathname);
      const notice = release && searchNotice(body);
      if (release && notice) return { payload: JSON.stringify({ id: release[1], notice }) };
    }
    return { payload: response.album };
  }
  let term: string;
  try { term = decodeURIComponent(route[1]); } catch { return { payload: '' }; }
  const page = body.querySelector('[data-testid="search-page"]');
  const inputs = (page ?? body).querySelectorAll<HTMLInputElement>('input[data-testid="search-input"]');
  const input = inputs.length === 1 ? inputs[0] : null;
  if (!input) {
    const notice = searchNotice(body);
    if (notice) return { payload: JSON.stringify({ term, notice }) };
    const pending = page ? 'field' : body.querySelector('main,nav,[role="main"]') ? 'layout' : 'page';
    return { payload: JSON.stringify({ term, pending }) };
  }
  if (normalizedTerm(input.value) !== normalizedTerm(term)) return { payload: JSON.stringify({ term, pending: 'input' }) };
  // Some layouts keep the input above the list. Only accept a single list in its main region.
  const region = page ?? input.closest('main,[role="main"]');
  const lists = region?.querySelectorAll('[data-testid="infinite-scroll-list"]');
  const container = lists?.length === 1 ? lists[0] : null;
  const waiting = { payload: JSON.stringify({ term, pending: 'rows' }) };
  if (!container || !freshList(body.ownerDocument, container)) return waiting;
  const hits = new Map<string, { id: string; title: string; byline: string; art: string }>();
  for (const row of container.querySelectorAll(':scope > [role="group"]')) {
    const titleNode = row.querySelector('p[id^="listrow-title-"]');
    const id = /^listrow-title-([A-Za-z0-9]{22})$/.exec(titleNode?.id ?? '')?.[1];
    const title = text(titleNode);
    if (!id || !title) continue;
    const byline = text(titleNode?.parentElement?.nextElementSibling ?? null);
    // A song row can use the same title ID format. Require a release label on handoff.
    if (returning && !/^(Album|Single|EP)\b/i.test(byline)) continue;
    hits.set(id, { id, title, byline, art: cover(row.querySelector('img')) });
    if (hits.size >= 30) break;
  }
  return hits.size ? { payload: JSON.stringify({ term, hits: [...hits.values()] }) } : waiting;
}

startAgent(definePageModule({
  start(page) {
    const doc = page.document;
    if (doc.location.origin !== 'https://open.spotify.com') return;
    const silenceHidden = () => { if (doc.hidden) pauseLocal(doc); };
    doc.addEventListener('visibilitychange', silenceHidden);
    doc.addEventListener('play', silenceHidden, true);
    page.onDocument(doc => {
      if (doc.location.origin !== 'https://open.spotify.com' ||
          !/^\/(?:intl-[a-z-]+\/)?search\//.test(doc.location.pathname)) return;
      const list = doc.querySelector('[data-testid="search-page"] [data-testid="infinite-scroll-list"]');
      if (list) freshList(doc, list);
    });
  },
  controls: { playback },
  readers: {
    currentOwner: value(currentOwner),
    collection: feed({
      keyed: true, max: 100,
      load(_, signal, output) {
        const doc = document;
        const owner = currentOwner(doc);
        const address = doc.location.href;
        let previous = '';
        let timer: number | undefined;
        function publish() {
          timer = undefined;
          if (signal.aborted) return;
          const rows = owner && owner === currentOwner(doc) && address === doc.location.href
            ? visibleCollection(doc) : [];
          const next = JSON.stringify(rows);
          if (next === previous) return;
          previous = next;
          output.publish(rows, { complete: false });
        }
        const observer = new MutationObserver(() => {
          if (timer === undefined) timer = window.setTimeout(publish, 450);
        });
        observer.observe(doc, { subtree: true, childList: true, attributes: true,
          attributeFilter: ['href', 'hidden', 'aria-hidden'] });
        signal.addEventListener('abort', () => {
          observer.disconnect();
          window.clearTimeout(timer);
        }, {once: true});
        publish();
      },
    }),
    returnedAlbums: list({
      root: 'html', items: 'body', key: () => 'returned-albums',
      read: body => /^\/(?:intl-[a-z-]+\/)?search\/album\//.test(body.ownerDocument.location.pathname)
        ? results(body, true) : { payload: body.ownerDocument.location.origin === 'https://open.spotify.com'
          ? JSON.stringify({ player: true, searchRoot: /^\/(?:intl-[a-z-]+\/)?search\/?$/.test(body.ownerDocument.location.pathname)
              && !body.querySelector('[data-testid="search-page"] [data-testid="infinite-scroll-list"]') }) : '' },
    }),
    results: list({ root: 'html', items: 'body', key: () => 'browse', read: body => results(body) }),
    catalogue: list({
      root: 'html', items: 'body', key: () => 'visible-album', read: album,
    }),
  },
}));
