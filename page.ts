import { accountNews, checkAccount, denials, lost, onDenial, touched, wasDenied, watchAccount } from './account.ts';
import { bookPage, bookLibrary, artistInfo, episodeInfo, showInfo } from './details';
import { desktopArtist, desktopEpisode, desktopShow, moreEpisodes } from './desktop';
import { actionReader, supported } from './actions';
import { answers, leaveFor, searchRoute, searchSnapshot, searchInput, rememberLinks } from './search';
import { playerReader } from './playback';
import * as output from './output';
import { currentOwner, currentTrack, emptyPlaylist, homeFailed, landing, listPreview, standing, visibleCollection } from './collection';
import { sideLibrary } from './library';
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
  let remaining = 26000;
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
    const track = {
      explicit: !!row.querySelector('[data-testid="explicit-label"],[aria-label="Explicit"]'),
      unavailable: row.matches('[aria-disabled=true]'),
      credits, id: link.pathname.split('/').filter(Boolean).pop(), number: /^\d{1,4}$/.test(number) ? number : '', name,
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

// Keep the original route of each occurrence, including rows in a replaced container.
// A route change alone cannot make retained rows fresh.
const seenOn = new WeakMap<Element, string>();

function searchList(body: Element) {
  const page = body.querySelector('[data-testid="search-page"]');
  const region = page ?? body.querySelector('main,[role="main"]');
  if (!region) return null;
  const lists = region.querySelectorAll('[data-testid="infinite-scroll-list"]');
  if (lists.length === 1) return lists[0];
  if (!page) return null;
  const grids = page.querySelectorAll('[data-testid="track-list"],[data-testid="search-tracks-result"]');
  if (grids.length === 1) return grids[0];
  // Only use a shared parent for a flat list composed entirely of track rows.
  const rows = page.querySelectorAll('[data-testid="track-row"]');
  const parent = rows[0]?.parentElement;
  return parent && rows.length === parent.childElementCount &&
    Array.from(rows).every(row => row.parentElement === parent) ? parent : null;
}

function searchRows(container: Element) {
  const direct = container.querySelectorAll(':scope > [role="group"]');
  return direct.length ? direct : container.querySelectorAll('[data-testid="track-row"]');
}

function freshList(doc: Document, container: Element): boolean {
  const path = doc.location.pathname;
  let count = 0, stale = false;
  for (const row of searchRows(container)) {
    if (!row.querySelector('p[id^="listrow-title-"],a[href*="/track/"]')) continue;
    const original = seenOn.get(row);
    if (original && original !== path) stale = true;
    else seenOn.set(row, path);
    if (++count === 30) break;
  }
  return count > 0 && !stale;
}

function playerSearch(body: Element) {
  const doc = body.ownerDocument;
  if (doc.location.origin !== 'https://open.spotify.com') return { payload: '' };
  if (!searchRoute(doc.location.pathname)) return { payload: '' };
  return results(body, true);
}

// Only include named public sections. An artist page may also show private recommendations.
function artistPage(body: Element, id: string) {
  const doc = body.ownerDocument;
  const pending = (stage: string) => ({payload: JSON.stringify({artistId: id, pending: stage})});
  if (searchNotice(body)) return pending('notice');
  const desktop = desktopArtist(doc, id);
  if (desktop !== undefined) return desktop ? {payload: JSON.stringify(desktop)} : pending('address');
  const canonical = doc.querySelector<HTMLLinkElement>('link[rel="canonical"]')?.href;
  const initial = performance.getEntriesByType('navigation')[0]?.name;
  // Mobile documents may omit the canonical link. Only a direct load can substitute.
  const address = canonical || initial;
  if (!address) return pending('address');
  let url: URL;
  try { url = new URL(address, doc.baseURI); } catch { return pending('address'); }
  if (url.origin !== doc.location.origin || url.username || url.password ||
      url.pathname.replace(/^\/intl-[a-z-]+\//, '/').replace(/\/$/, '') !== '/artist/' + id)
    return pending('address');
  const main = body.querySelector('[data-testid="artist-page"],main,[role="main"]') ?? body;
  const titles = Array.from(main.querySelectorAll<HTMLElement>('h1,[role="heading"][aria-level="1"]'))
    .filter(node => node.getClientRects().length && !node.closest('nav,aside,footer,[role="dialog"],[hidden],[aria-hidden=true]'));
  if (titles.length !== 1 || !text(titles[0])) return pending('heading');
  const name = text(titles[0]);
  const albums = new Map<string, {id: string; title: string; art: string}>();
  const songs = new Map<string, {id: string; title: string}>();
  for (const heading of main.querySelectorAll('h2,h3,[role="heading"]')) {
    const popular = /^Popular$/i.test(text(heading));
    if (!popular && !/^(Discography|Popular releases|Albums|Singles and EPs|Singles & EPs|Latest release)$/i.test(text(heading))) continue;
    const section = heading.closest('section') ?? heading.parentElement?.parentElement;
    if (!section || section === main || section.querySelectorAll('h2').length > 1) continue;
    if (popular && (section.querySelectorAll('h2,h3,[role="heading"]').length !== 1 ||
        !heading.getClientRects().length || heading.closest('[hidden],[aria-hidden=true],[inert]'))) continue;
    for (const link of section.querySelectorAll<HTMLAnchorElement>('a[href]')) {
      if (!link.getClientRects().length || link.closest('nav,[hidden],[aria-hidden=true],[inert]') ||
          link.origin !== doc.location.origin || link.username || link.password) continue;
      if (popular) {
        const track = /^\/(?:intl-[a-z-]+\/)?track\/([A-Za-z0-9]{22})\/?$/.exec(link.pathname)?.[1];
        const title = text(link);
        if (track && title && songs.size < 10 && !songs.has(track)) songs.set(track, {id: track, title});
        continue;
      }
      const key = /^\/(?:intl-[a-z-]+\/)?album\/([A-Za-z0-9]{22})\/?$/.exec(link.pathname)?.[1];
      const title = text(link) || link.getAttribute('aria-label')?.trim().slice(0, 160);
      if (!key || !title || albums.size >= 24 || albums.has(key)) continue;
      albums.set(key, { id: key, title, art: cover(link.querySelector('img')) });
    }
  }
  return { payload: JSON.stringify({ artistId: id, name, ...artistInfo(main, id), releases: [...albums.values()], popular: [...songs.values()] }) };
}

// Match the public show or episode. Exclude recommendations, saved state and progress.
function podcastPage(body: Element, id: string, type: 'episode' | 'show') {
  const doc = body.ownerDocument;
  const key = type === 'episode' ? 'episodeId' : 'showId';
  const pending = (stage: string) => ({payload: JSON.stringify({[key]: id, pending: stage})});
  const address = doc.querySelector<HTMLLinkElement>('link[rel="canonical"]')?.href ||
    performance.getEntriesByType('navigation')[0]?.name;
  if (searchNotice(body)) return pending('notice');
  const main = body.querySelector('main,[role="main"]') ?? body;
  if (type === 'show') {
    const desktop = desktopShow(doc, id);
    if (desktop !== undefined) return desktop ? {payload: JSON.stringify(desktop)} : pending('address');
  } else {
    const desktop = desktopEpisode(doc, id);
    if (desktop === null) return pending('address');
    if (desktop) return {payload: JSON.stringify({episodeId: id, ...episodeInfo(main, id), ...desktop})};
  }
  if (!address) return pending('address');
  let url: URL;
  try { url = new URL(address); } catch { return pending('address'); }
  if (url.origin !== doc.location.origin || url.username || url.password ||
      url.pathname.replace(/^\/intl-[a-z-]+\//, '/').replace(/\/$/, '') !== '/' + type + '/' + id) return pending('address');
  const visible = (node: Element) => node.getClientRects().length &&
    !node.closest('aside,nav,footer,[role="dialog"],[hidden],[inert],[aria-hidden=true]');
  const headings = Array.from(main.querySelectorAll('h1,[role="heading"][aria-level="1"]')).filter(visible);
  if (headings.length !== 1 || !text(headings[0])) return pending('heading');
  if (type === 'episode') return {payload: JSON.stringify({
    episodeId: id, title: text(headings[0]), ...episodeInfo(main, id)
  })};
  const lists = Array.from(main.querySelectorAll('[data-testid="show-all-episode-list"]')).filter(visible);
  const heading = Array.from(main.querySelectorAll('h2,[role="heading"]'))
    .filter(node => visible(node) && /^(All episodes|Episodes)$/i.test(text(node)));
  if (lists.length > 1) return pending('section');
  let section: Element | null = lists[0] ?? null;
  // Mobile labels can sit beside a list rather than inside a section.
  if (!section && heading.length === 1) {
    for (let parent = heading[0].parentElement; parent && parent !== main; parent = parent.parentElement) {
      if (parent.querySelectorAll('h2,[role="heading"][aria-level="2"]').length > 1) break;
      if (parent.querySelectorAll('section').length > 1 || parent.contains(headings[0])) break;
      if (!parent.querySelector('a[href*="/episode/"]')) continue;
      section = parent;
      break;
    }
  }
  if (!section) {
    const header = main.querySelector('[data-testid="entity-bottom-section"]')?.parentElement;
    const adjacent = header?.contains(headings[0]) ? header.nextElementSibling : null;
    const list = adjacent?.matches('[data-testid="infinite-scroll-list"]') ? adjacent :
      adjacent?.querySelector('[data-testid="infinite-scroll-list"]');
    if (list && (adjacent === list || adjacent?.querySelectorAll('[data-testid="infinite-scroll-list"]').length === 1) && visible(list) && !adjacent?.querySelector('h2,[role="heading"][aria-level="2"]') &&
        list.querySelector(':scope > [role="group"] a[href*="/episode/"]')) section = list;
  }
  if (!section || section.querySelectorAll('h2').length > 1) {
    if (main.querySelector('a[href*="/episode/"]')) {
      if (heading.length) return pending('section');
      if (main.querySelector('[data-testid="infinite-scroll-list"] a[href*="/episode/"]')) return pending('otherList');
      return pending('unscoped');
    }
    return pending('layout');
  }
  const entries = new Map<string, string>();
  let missing = 'links';
  for (const link of section.querySelectorAll<HTMLAnchorElement>('a[href]')) {
    if (!visible(link) || link.origin !== doc.location.origin || link.username || link.password) continue;
    const key = /^\/(?:intl-[a-z-]+\/)?episode\/([A-Za-z0-9]{22})\/?$/.exec(link.pathname)?.[1];
    // The desktop title link is inside h3. A whole-card link can also
    // contain the listener's progress, so never use its combined text.
    if (!key) continue;
    const selector = 'h3,h4,[role="heading"],[data-testid="episode-title"],[id="listrow-title-' + key + '"]';
    const titles = link.querySelectorAll(selector);
    const node = link.parentElement?.matches(selector) || link.matches(selector) ? link :
      titles.length === 1 ? titles[0] : null;
    if (!node) {
      missing = link.childElementCount ? 'card' : 'plain';
      continue;
    }
    if (node.childElementCount || !visible(node)) {
      missing = 'mixed';
      continue;
    }
    const title = text(node).slice(0, 160);
    if (title && !entries.has(key)) entries.set(key, title);
    if (entries.size === 30) break;
  }
  if (!entries.size) return pending(missing);
  return {payload: JSON.stringify({showId: id, title: text(headings[0]), ...showInfo(main),
    episodes: Array.from(entries, ([id, title]) => ({ id, title }))})};
}

function results(body: Element, returning = false) {
  const location = body.ownerDocument.location;
  if (location.origin !== 'https://open.spotify.com') return { payload: '' };
  const route = searchRoute(location.pathname);
  const result = route && searchSnapshot(body);
  if (route) {
    if (result?.hits.length || result?.empty) return { payload: JSON.stringify(result) };
    if (!route.term && !result) return { payload: JSON.stringify({ ready: true }) };
    if (route.kind !== 'album' && route.kind !== 'track') {
      const notice = searchNotice(body);
      const state = result ?? { term: route.term, kind: route.kind, filters: [] };
      return { payload: JSON.stringify({ ...state, matched: !!result, hits: undefined, ...(notice ? { notice } : { pending: 'rows' }) }) };
    }
  }
  if (!route) {
    // Guest search sometimes redirects to Home. It is safe to replace
    // this initial browse document, but never use it as a result page.
    if (!returning && /^\/(?:intl-[a-z-]+\/)?$/.test(location.pathname) &&
        body.ownerDocument.readyState !== 'loading' && body.querySelector('main,[role="main"]'))
      return { payload: JSON.stringify({ready: true}) };
    const show = /^\/(?:intl-[a-z-]+\/)?show\/([A-Za-z0-9]{22})\/?$/.exec(location.pathname);
    if (!returning && (show || /^\/(?:intl-[a-z-]+\/)?author\/[A-Za-z0-9]{22}\/?$/.test(location.pathname))) {
      const book = bookPage(body.ownerDocument);
      if (book) return {payload: JSON.stringify({book})};
    }
    if (!returning && show) return podcastPage(body, show[1], 'show');
    const episode = /^\/(?:intl-[a-z-]+\/)?episode\/([A-Za-z0-9]{22})\/?$/.exec(location.pathname);
    if (!returning && episode) return podcastPage(body, episode[1], 'episode');
    const artist = /^\/(?:intl-[a-z-]+\/)?artist\/([A-Za-z0-9]{22})\/?$/.exec(location.pathname);
    if (!returning && artist) return artistPage(body, artist[1]);
    const response = album(body);
    if (!response.album) {
      const release = /^\/(?:intl-[a-z-]+\/)?album\/([A-Za-z0-9]{22})\/?$/.exec(location.pathname);
      const notice = release && searchNotice(body);
      if (release && notice) return { payload: JSON.stringify({ id: release[1], notice }) };
    }
    return { payload: response.album };
  }
  const { kind, term } = route;
  const page = body.querySelector('[data-testid="search-page"]');
  const input = searchInput(body);
  if (!input) {
    const notice = searchNotice(body);
    if (notice) return { payload: JSON.stringify({ term, kind, notice }) };
    const pending = page ? 'field' : body.querySelector('main,nav,[role="main"]') ? 'layout' : 'page';
    return { payload: JSON.stringify({ term, kind, pending }) };
  }
  if (normalizedTerm(input) !== normalizedTerm(term)) return { payload: JSON.stringify({ term, kind, pending: 'input' }) };
  if (!result && !answers(body, term, new Set())) return { payload: JSON.stringify({ term, kind, pending: 'answer' }) };
  const container = searchList(body);
  const waiting = (pending: string) => ({ payload: JSON.stringify({
    term, kind, pending, matched: !!result, filters: result?.filters,
  }) });
  if (!container) {
    if (page?.querySelector('a[href*="/search/song/"]')) return waiting('route');
    if (page?.querySelector('[data-testid="track-row"],a[href*="/track/"]')) return waiting('mixed');
    if (page?.querySelector('[id^="listrow-title-"]')) return waiting('layoutRows');
    return waiting('list');
  }
  if (!freshList(body.ownerDocument, container)) return waiting(searchRows(container).length ? 'titles' : 'rows');
  const hits = new Map<string, { id: string; title: string; byline: string; art: string }>();
  for (const row of searchRows(container)) {
    if (seenOn.get(row) !== location.pathname) continue;
    const titleNode = row.querySelector('p[id^="listrow-title-"]');
    const id = /^listrow-title-([A-Za-z0-9]{22})$/.exec(titleNode?.id ?? '')?.[1];
    const byline = text(titleNode?.parentElement?.nextElementSibling ?? null);
    const art = cover(row.querySelector('img'));
    if (kind === 'track') {
      const link = row.querySelector<HTMLAnchorElement>('a[href*="/track/"]');
      const target = link && link.origin === location.origin && !link.username && !link.password &&
        link.getClientRects().length ? /^\/(?:intl-[a-z-]+\/)?track\/([a-zA-Z0-9]{22})\/?$/.exec(link.pathname)?.[1] : null;
      if (target && id && target !== id) continue;
      const key = target || id;
      const name = text(titleNode ?? link);
      if (!key || !name || /^(Album|EP|Single|Playlist|Artist|Podcast|Episode)\b/i.test(byline)) continue;
      // A full browse load is a dedicated category document. The shared player
      // can retain a different category's rows and needs a track-specific marker.
      if (!target && !/^Song\b/i.test(byline) && !row.matches('[data-testid="track-row"]')) {
        const loaded = performance.getEntriesByType('navigation')[0]?.name;
        if (returning || !loaded || new URL(loaded).pathname !== location.pathname) continue;
      }
      const artists = Array.from(row.querySelectorAll<HTMLAnchorElement>('a[href*="/artist/"]'))
        .filter(a => a.origin === location.origin).slice(0, 6).map(text).filter(Boolean);
      hits.set(key, {id: key, title: name, byline: artists.join(', ').slice(0, 200) || byline || 'Song', art});
    } else {
      if (!container.matches('[data-testid="infinite-scroll-list"]') ||
          row.matches('[data-testid="track-row"]') || row.querySelector('a[href*="/track/"]')) continue;
      const title = text(titleNode);
      if (!id || !title || (returning && !/^(Album|Single|EP)\b/i.test(byline))) continue;
      hits.set(id, {id, title, byline, art});
    }
    if (hits.size >= 30) break;
  }
  return hits.size ? { payload: JSON.stringify({ term, kind, hits: [...hits.values()] }) } : waiting('category');
}

const actions = actionReader(currentOwner, supported);
const { playback, pauseLocal, startPlan, startEvidence } = playerReader(currentOwner, output, false);

// Rows carry the address they were read from, so a list never appears under
// another page's name. The route changes first and the list follows, so rows that
// still match the previous address wait until Spotify replaces them.
let settled = { path: '', rows: '' };

const names: Record<string, string> = { '/recents': '/recently-played', '/preferences': '/settings' };

function place(doc: Document, items: ReturnType<typeof visibleCollection>, member: boolean) {
  const address = doc.location.pathname.replace(/^\/intl-[a-z-]+\//, '/').replace(/(.)\/$/, '$1');
  const path = names[address] ?? address;
  const rows = items.map(item => item.key).join(' ');
  if (settled.path !== path && settled.rows && settled.rows === rows)
    return [{ key: 'waiting', value: { waiting: true, page: path } }];
  settled = { path, rows };
  if (items.length) return items.map(({ key, value }) => ({ key, value: { ...value, page: path } }));
  if (member && homeFailed(doc) === 'yes') return [{ key: 'failed', value: { failed: true, used: touched(doc), page: path } }];
  const empty = emptyPlaylist(doc);
  return empty ? [{ key: 'empty', value: { ...empty, page: path } }] :
    [{ key: 'waiting', value: { waiting: true, page: path } }];
}

function collectionFeed(mode: 'guest' | 'library' | 'actions' | 'track' | 'side') {
  const publicHome = mode === 'guest';
  const editing = mode === 'actions';
  return feed({
      keyed: true, max: mode === 'track' ? 1 : 100,
      load(_, signal, output) {
        const doc = document;
        const owner = publicHome ? false : currentOwner(doc);
        const address = doc.location.href;
        const watchChapters = !!owner && mode === 'library' &&
          /^\/(?:intl-[a-z-]+\/)?show\/[A-Za-z0-9]{22}\/?$/.test(doc.location.pathname);
        let previous = '';
        let preview: ReturnType<typeof listPreview> = [];
        let timer: number | undefined;
        // The first rows are wanted as soon as they are there. After that a busy page is read less often.
        let drawn = false;
        function emit(snapshot: {key: string; value: Record<string, unknown>}[]) {
          const next = JSON.stringify(snapshot);
          drawn ||= snapshot.some(row => !row.value.waiting && !row.value.landing && !row.value.failed);
          if (next === previous) return;
          previous = next;
          output.publish(snapshot, { complete: false });
        }
        function publish() {
          timer = undefined;
          if (signal.aborted) return;
          const valid = (publicHome || (owner && owner === currentOwner(doc))) && address === doc.location.href;
          const offline = !publicHome && !window.navigator.onLine;
          if (mode === 'track') {
            emit(valid && owner && !offline ? currentTrack(doc, owner) : []);
            return;
          }
          if (!valid) preview = [];
          if (mode === 'side') {
            emit(valid && owner && !offline ? sideLibrary(doc, owner) : []);
            return;
          }
          const chapters = watchChapters && valid && !offline && owner ?
            bookLibrary(doc, owner, currentOwner) : undefined;
          const items = valid && !offline && !editing ? chapters ?? visibleCollection(doc, publicHome) : [];
          const rows = valid && !offline && editing
            ? actions.options(doc).map(value => ({ key: value.token, value })) : items;
          if (valid && !offline && mode === 'library') preview = listPreview(items);
          const notice = publicHome && address === doc.location.href ? landing(doc) : '';
          const snapshot = offline && valid && !editing
            ? preview.length ? preview : [{ key: 'offline', value: { offline: true } }]
            : notice && (!rows.length || notice === 'expired')
            ? [{ key: 'landing', value: { landing: notice } }]
            : editing || !valid ? rows : place(doc, items, !publicHome);
          emit(snapshot);
          // Time alone settles whether a Home that gave up stays that way.
          if (mode === 'library' && valid && !items.length && homeFailed(doc) === 'soon' && timer === undefined) timer = window.setTimeout(publish, 300);
          if (editing && valid && actions.settling() && timer === undefined) timer = window.setTimeout(publish, 750);
        }
        const observer = new MutationObserver(() => {
          if (timer === undefined) timer = window.setTimeout(publish, drawn || editing ? 450 : 120);
        });
        observer.observe(doc, { subtree: true, childList: true, attributes: true,
          attributeFilter: ['href', 'hidden', 'aria-hidden', 'aria-disabled', 'aria-label', 'aria-rowcount',
            'aria-rowindex', 'aria-checked', 'aria-expanded', 'data-context-menu-open', 'aria-current', 'data-playing', 'disabled', 'src', 'data-testid',
            ...(watchChapters ? ['aria-valuenow', 'aria-valuemax', 'aria-valuemin', 'data-uri'] : [])] });
        window.addEventListener('online', publish);
        window.addEventListener('offline', publish);
        signal.addEventListener('abort', () => {
          window.removeEventListener('online', publish);
          window.removeEventListener('offline', publish);
          observer.disconnect();
          window.clearTimeout(timer);
        }, {once: true});
        publish();
      },
  });
}

// Tells one document from the next, so a count that starts over is not taken for an old one.
const ticket = crypto.randomUUID();
/** What the page says about its account now, and every time it has said that nobody is signed in. */
const word = (doc: Document) => { const state = standing(doc); return { state, page: ticket, ...denials(doc) }; };

let claimed = { id: '', lost: 0, count: 0 };
/** A number for the account this page names right now, or 0 for none. A loss or another name gives the next number. */
function claim(doc: Document) {
  const id = currentOwner(doc) || '';
  if (id !== claimed.id || lost(doc) !== claimed.lost) claimed = { id, lost: lost(doc), count: claimed.count + 1 };
  return id ? claimed.count : 0;
}

type Departure = { path?: unknown; page?: unknown; claim?: unknown; before?: unknown };
/**
 * Takes this document to a search. The words come together with the document, the account and the time they were
 * meant for, and all of that is checked in the same step that moves the page, so nothing can change in between.
 */
function depart(doc: Document, to: Departure) {
  const { location, defaultView: view } = doc;
  if (!view || location.origin !== 'https://open.spotify.com' || typeof to.path !== 'string' || !/^\/search\/[^/]/.test(to.path)) return false;
  if (to.page !== ticket || typeof to.before !== 'number' || Date.now() >= to.before) return false;
  // Nobody's words need the page to say that nobody is here. Not knowing isn't enough.
  if (to.claim === 0 ? claim(doc) !== 0 || standing(doc) !== 'guest' : claim(doc) !== to.claim) return false;
  const goal = new URL(to.path, location.origin);
  if (goal.origin !== location.origin) return false;
  // The results already stand here, so the words need not go out again.
  if (location.pathname + location.search === goal.pathname + goal.search) return true;
  // Whatever stands here was not found for these words.
  leaveFor(doc.body, goal.pathname);
  for (const row of doc.querySelectorAll('[data-testid="track-row"],[data-testid="infinite-scroll-list"] > [role="group"]')) seenOn.set(row, location.pathname);
  view.history.pushState({}, '', goal.href);
  view.dispatchEvent(new PopStateEvent('popstate', { state: view.history.state }));
  return true;
}

// Says only whether nobody is signed in here. It comes apart from the rows, so rows that change can't hide or delay it.
function standingFeed() {
  return feed({
    keyed: true, max: 1,
    load(_, signal, output) {
      const doc = document;
      let previous = '';
      let timer: number | undefined;
      const soon = (ms: number) => { timer ??= window.setTimeout(publish, ms); };
      function publish() {
        timer = undefined;
        if (signal.aborted) return;
        const value = word(doc);
        const said = JSON.stringify(value);
        if (said !== previous) { previous = said; output.publish([{ key: 'standing', value }], { complete: false }); }
        // Time alone can settle this, and nothing on the page announces that.
        if (value.state === 'unknown') soon(250);
      }
      // Its number stays when the page takes it back, so it can't be missed, only heard late. It is sent at once.
      const ended = onDenial(() => queueMicrotask(() => { window.clearTimeout(timer); publish(); }));
      const observer = new MutationObserver(() => soon(150));
      observer.observe(doc, { subtree: true, childList: true, attributes: true,
        attributeFilter: ['hidden', 'inert', 'aria-hidden', 'role', 'data-testid', 'class', 'style'] });
      // A header can also come or go through a style sheet or its words alone, which nothing above notices.
      const check = window.setInterval(() => { if (!doc.hidden) soon(0); }, 1000);
      signal.addEventListener('abort', () => {
        ended();
        observer.disconnect();
        window.clearInterval(check);
        window.clearTimeout(timer);
      }, { once: true });
      publish();
    },
  });
}

startAgent(definePageModule({
  start(page) {
    const doc = page.document;
    if (doc.location.origin !== 'https://open.spotify.com') return;
    watchAccount(doc);
    // A manual search can happen while there is no native feed subscription.
    // Capture existing occurrences before the site handles a category tap or edit.
    const rememberSearch = () => {
      if (!doc.body || !/^\/(?:intl-[a-z-]+\/)?search(?:\/|$)/.test(doc.location.pathname)) return;
      rememberLinks(doc.body);
      const previous = searchList(doc.body);
      if (previous) freshList(doc, previous);
    };
    doc.addEventListener('pointerdown', rememberSearch, true);
    doc.addEventListener('beforeinput', rememberSearch, true);
    doc.addEventListener('keydown', event => {
      if (event.key === 'Enter') rememberSearch();
    }, true);
    const silenceHidden = () => { if (doc.hidden) pauseLocal(doc); };
    doc.addEventListener('visibilitychange', silenceHidden);
    doc.addEventListener('play', silenceHidden, true);
  },
  controls: { playback, account: async (input: { visit?: unknown; news?: unknown; standing?: unknown; depart?: Departure }, doc: Document) =>
    input?.depart ? { moved: depart(doc, input.depart) } : input?.standing === true ? { ...word(doc), claim: claim(doc) } : ({ state: input?.news === true ? await accountNews(doc) : await checkAccount(doc, Number(input?.visit) || 0) }), itemMenu: actions.itemMenu, moreEpisodes },
  commands: { changeItem: actions.plan, startPlaying: startPlan },
  readers: {
    changeResult: value(actions.evidence),
    startResult: value(startEvidence),
    itemActions: collectionFeed('actions'),
    currentTrack: collectionFeed('track'),
    // Moksha holds everything back while a page names nobody for a moment. After a denial that is no longer in doubt,
    // so it is told that nobody is here until the account has been read again.
    currentOwner: value((doc: Document) => currentOwner(doc) ?? (wasDenied(doc) ? false : null)),
    guestHome: collectionFeed('guest'),
    signedOut: standingFeed(),
    signedOutLists: standingFeed(),
    collection: collectionFeed('library'),
    library: collectionFeed('side'),
    returnedDetails: list({
      root: 'html', items: 'body', fields: true, key: () => 'returned-details',
      read(body) {
        const doc = body.ownerDocument;
        if (doc.location.origin !== 'https://open.spotify.com') return { payload: '' };
        const episode = /^\/(?:intl-[a-z-]+\/)?episode\/([A-Za-z0-9]{22})\/?$/.exec(doc.location.pathname);
        if (episode) return podcastPage(body, episode[1], 'episode');
        const book = bookPage(doc);
        return { payload: book ? JSON.stringify({book}) : '' };
      },
    }),
    returnedAlbums: list({
      root: 'html', items: 'body', fields: true, key: () => 'returned-albums',
      read: playerSearch,
    }),
    results: list({ root: 'html', items: 'body', fields: true, key: () => 'browse', read: body => results(body) }),
    catalogue: list({
      root: 'html', items: 'body', key: () => 'visible-album', read: album,
    }),
  },
}));
