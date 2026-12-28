const origin = 'https://open.spotify.com';
const hidden = '[hidden],[inert],[aria-hidden="true"]';
const visible = (node: Element) => node.getClientRects().length > 0 && !node.closest(hidden);

export function guest(doc: Document) {
  return doc.location.origin === origin && !doc.querySelector('[data-testid="user-widget"],[data-testid="user-widget-link"]') &&
    Array.from(doc.querySelectorAll('[data-testid="login-button"]')).some(visible);
}

// A creator, a byline and the name on a menu button do not prove identity.
export function currentOwner(doc: Document) {
  if (doc.location.origin !== origin) return null;
  if (guest(doc)) return false;
  const widget = doc.querySelectorAll<HTMLAnchorElement>(
    'a[data-testid="user-widget-link"], [data-testid="user-widget"] a[href*="/user/"]');
  if (doc.querySelector('[data-testid="login-button"]') || widget.length > 1) return null;
  let profile = widget[0];
  if (!profile) {
    // Accept only an explicitly associated, open account menu. A profile
    // suggestion or a creator elsewhere on the page cannot identify the owner.
    const controls = doc.querySelectorAll('button[data-testid="user-widget-link"][aria-expanded="true"][aria-controls]');
    if (controls.length !== 1 || !visible(controls[0])) return null;
    const id = controls[0].getAttribute('aria-controls');
    const menu = id && doc.getElementById(id);
    if (!menu || !menu.matches('[role="menu"]') || !visible(menu)) return null;
    const links = menu.querySelectorAll<HTMLAnchorElement>('a[href*="/user/"]');
    if (links.length !== 1 || links[0].innerText?.trim() !== 'Profile') return null;
    profile = links[0];
  }
  if (profile.origin !== origin || profile.username || profile.password || !visible(profile)) return null;
  const id = /^\/(?:intl-[a-z-]+\/)?user\/([a-zA-Z0-9_.-]{1,128})\/?$/.exec(profile.pathname)?.[1] ?? null;
  return id === "." || id === ".." ? null : id;
}

const route = /^\/(?:intl-[a-z-]+\/)?(?:(album|artist|track|episode|show|playlist)\/([a-zA-Z0-9]{22})|collection\/(tracks|episodes)|genre\/([a-zA-Z0-9_-]{1,80}))\/?$/;
function clean(value?: string | null) {
  return value?.trim().replace(/\s+/g, ' ').slice(0, 160) ?? '';
}

export function visibleCollection(doc: Document, publicHome = false) {
  if (doc.location.origin !== origin) return [];
  const path = doc.location.pathname.replace(/^\/intl-[a-z-]+\//, '/');
  if (publicHome && (path !== '/' || !guest(doc))) return [];
  const library = /^\/collection(?:\/[a-z-]+)?\/?$/.test(path);
  const detail = /^\/(?:playlist|show|artist)\/[A-Za-z0-9]{22}\/?$/.test(path);
  if (!library && !detail && !['/', '/content-feed', '/recently-played', '/search'].includes(path)) return [];
  const main = doc.querySelector('main,[role="main"]');
  if (!main || !visible(main)) return [];
  const entries = [];
  const groups = new Set<Element>();
  const occurrences = new Map<string, number>();
  let budget = 36000;
  const playlist = main.querySelector('[data-testid="playlist-tracklist"]');
  const source = playlist && path.startsWith('/playlist/') ? playlist : main;
  const anchors = source.querySelectorAll<HTMLAnchorElement>('a[href]');
  for (let i = 0; i < Math.min(anchors.length, 400) && entries.length < 100; i++) {
    const anchor = anchors[i];
    if (anchor.origin !== origin || anchor.username || anchor.password || !visible(anchor) ||
        anchor.closest('nav,aside,footer,[role="dialog"],[data-testid="npv-container"],[data-testid="playlist-inline-curation-loaded-results"]')) continue;
    const match = route.exec(anchor.pathname);
    if (!match || (publicHome && match[3])) continue;
    const parent = anchor.closest('[data-testid="track-row"],[role=row],[role=group],[data-testid="card-container"]');
    if (parent && groups.has(parent)) continue;
    const title = clean(anchor.querySelector('h3,h4,[id^=listrow-title-]')?.textContent ||
      anchor.getAttribute('aria-label') || anchor.innerText);
    if (!title) continue;
    const destination = match[3] ? '/collection/' + match[3] : match[4] ? '/genre/' + match[4] : '/' + match[1] + '/' + match[2];
    if (path === destination) continue;
    if (parent) groups.add(parent);
    const section = clean(anchor.closest('section')?.querySelector('h2,[role=heading]')?.textContent);
    const card = parent ?? anchor;
    const image = card.querySelector<HTMLImageElement>('img');
    const art = /^https:\/\/i\.scdn\.co\/image\/([a-f0-9]{40})$/.exec(image?.currentSrc || image?.src || '')?.[1] ?? '';
    const creator = card.querySelector<HTMLAnchorElement>('a[href*="/artist/"],a[href*="/user/"]');
    const artist = creator && creator !== anchor && creator.origin === origin ? clean(creator.innerText) : '';
    const duration = clean(card.querySelector('[role="gridcell"]:last-child')?.textContent);
    const date = card.querySelector('time')?.getAttribute('datetime') ?? '';
    const value = { title, destination, kind: match[1] || (match[4] ? 'genre' : 'collection'), artist, art,
      section: section || (library ? 'Your Library' : path === '/' ? 'Home' : 'From this page'),
      source: library ? 'library' : path === '/' ? 'home' : 'page',
      duration: /^(?:\d+:)?\d+:[0-5]\d$/.test(duration) ? duration : '',
      date: /^\d{4}-\d{2}-\d{2}/.test(date) ? date.slice(0, 10) : '',
      explicit: !!card.querySelector('[data-testid="explicit-label"],[aria-label="Explicit"]'),
      unavailable: card.matches('[aria-disabled="true"]') };
    budget -= JSON.stringify(value).length * 3;
    if (budget < 0) break;
    const count = occurrences.get(destination) ?? 0;
    occurrences.set(destination, count + 1);
    entries.push({ key: destination + ':' + count, value });
  }
  return entries;
}
