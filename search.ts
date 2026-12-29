// Inspect the search document only. Never infer a result type from its art
// or copy an entire card, which may also contain private playback state.
const origins = new WeakMap<Element, string>();
const normalize = (text: string) => text.trim().replace(/\s+/g, ' ').toLowerCase();
const types = new Map([
  ['all', 'all'], ['song', 'track'], ['songs', 'track'], ['track', 'track'], ['tracks', 'track'],
  ['album', 'album'], ['albums', 'album'], ['playlist', 'playlist'], ['playlists', 'playlist'],
  ['show', 'show'], ['shows', 'show'], ['podcasts', 'show'], ['podcast', 'show'], ['podcasts & shows', 'show'],
  ['artist', 'artist'], ['artists', 'artist'], ['episode', 'episode'], ['episodes', 'episode'],
  ['profile', 'user'], ['user', 'user'], ['profiles', 'user'], ['users', 'user'], ['genres & moods', 'genre'], ['genres', 'genre'],
  ['genre', 'genre'], ['audiobook', 'book'], ['audiobooks', 'book'], ['authors', 'author'],
]);

export function searchRoute(path: string, input?: string) {
  const match = /^\/(?:intl-[a-z-]+\/)?search(?:\/([^/]+)(?:\/([^/]+))?)?\/?$/.exec(path);
  if (!match) return;
  // A category word can also be the query. The visible field
  // distinguishes /search/artist/episodes from a mobile artist search.
  const suffix = match[2] && types.get(match[2]);
  const prefix = match[2] && types.get(match[1]);
  const desktop = suffix && input && normalize(input) === normalize(match[1]);
  const kind = match[2] ? (desktop ? suffix : prefix || suffix) : 'all';
  if (!kind) return;
  try {
    const term = decodeURIComponent(prefix && !desktop ? match[2] : match[1] ?? '').trim();
    if (term.length > 90 || term === '.' || term === '..' || /[\u0000-\u001f]/.test(term)) return;
    return { kind, term };
  } catch { return; }
}

export function searchInput(body: Element) {
  const fields = body.querySelectorAll<HTMLInputElement>(
    'input[data-testid="search-input"],input[role="searchbox"],input[type="search"],input[role="combobox"][aria-label*="search" i],input[placeholder*="want to" i]');
  const visible = Array.from(fields).filter(field => field.getClientRects().length &&
    !field.closest('[hidden],[inert],[aria-hidden=true],[role=dialog]'));
  return visible.length === 1 ? visible[0].value.trim() : visible.length > 1 ? '' : undefined;
}

function identity(body: Element) {
  const path = body.ownerDocument.location.pathname;
  const input = searchInput(body);
  const term = searchRoute(path, input)?.term || input || '';
  return path + '\n' + normalize(term);
}

// A search can stay at /search on a phone. Require a matching field and a
// result filter there so the initial Browse all tiles never become results.
export function searchSnapshot(body: Element) {
  const doc = body.ownerDocument;
  if (doc.location.origin !== 'https://open.spotify.com') return;
  const input = searchInput(body);
  const route = searchRoute(doc.location.pathname, input);
  if (!route) return;
  const term = route.term || input;
  if (!term || term.length > 90 || (input !== undefined && normalize(input) !== normalize(term))) return;
  const filters = new Set<string>();
  const root = body.querySelector('[data-testid="search-page"]') ?? body.querySelector('main,[role="main"]');
  const controls = root?.querySelectorAll('button,[role="tab"],[role="radio"],a[href*="/search/"]');
  let selected = '';
  for (let i = 0; controls && i < Math.min(controls.length, 100); i++) {
    const el = controls[i];
    if (!el.getClientRects().length || el.closest('aside,nav,footer,[hidden],[aria-hidden=true],[role=dialog]')) continue;
    const label = normalize(el.getAttribute('aria-label') || el.textContent || '');
    const kind = types.get(label);
    if (!kind || !['songs','albums','artists','playlists','podcasts & shows','episodes','profiles','audiobooks','authors','genres & moods'].includes(label)) continue;
    filters.add(kind);
    if (el.matches('[aria-checked="true"],[aria-selected="true"],[aria-pressed="true"]')) {
      if (selected && selected !== kind) return;
      selected = kind;
    }
  }
  if (!route.term && !filters.size) return;
  if (input === undefined && !filters.size) return;
  const kind = route.kind === 'all' && selected ? selected : route.kind;
  if (selected && selected !== kind) return;
  if (!answers(body, term, filters)) return;
  const hits = linkedResults(body, term, input === undefined && !!route.term && filters.size > 0)
    .filter(hit => kind === 'all' || (hit.byline === 'Audiobook' ? kind === 'book' : hit.kind === kind));
  const empty = !hits.length && root && Array.from(root.querySelectorAll(
    'h1,h2,[data-testid="no-results-message"],[role="status"]')).some(el => {
    if (!el.getClientRects().length || el.closest('aside,nav,footer,[hidden],[inert],[aria-hidden=true],[role=dialog]')) return false;
    const match = /^No results (?:found )?for ["“](.+)["”][.]?$/i.exec(el.textContent?.trim() ?? '');
    return match && normalize(match[1]) === normalize(term);
  });
  return { term, kind, filters: [...filters], hits, ...(empty ? { empty: true } : {}) };
}

const mobileTypes = new Map([
  ['song', 'track'], ['album', 'album'], ['single', 'album'], ['ep', 'album'],
  ['artist', 'artist'], ['playlist', 'playlist'], ['podcast', 'show'],
  ['show', 'show'], ['profile', 'user'], ['genre', 'genre'], ['author', 'author'], ['audiobook', 'show'], ['episode', 'episode'],
]);

export function rememberLinks(body: Element) {
  const root = body.querySelector('[data-testid="search-page"]') ?? body.querySelector('main,[role="main"]');
  const links = root?.querySelectorAll('a[href],p[id^="listrow-title-"]');
  if (!links) return;
  const key = identity(body);
  for (let i = 0; i < Math.min(links.length, 320); i++) {
    if (!origins.has(links[i])) origins.set(links[i], key);
  }
}

/** The search the applet last took this document to, and whether the one before it was still waiting for its answer. */
let left: { path: string; owed: boolean } | undefined;

/**
 * Called right before the applet takes this document to the search at [path]. Everything that stands on the page belongs to where it
 * is now, Home included, so none of it can become a result of the new search. Rows Spotify draws again count as new.
 */
export function leaveFor(body: Element, path: string) {
  const key = identity(body);
  for (const main of body.querySelectorAll('[data-testid="search-page"],main,[role="main"]'))
    for (const node of main.querySelectorAll('a[href],p[id^="listrow-title-"]')) origins.set(node, key);
  const before = searchRoute(body.ownerDocument.location.pathname, searchInput(body));
  const answer = before?.term ? searchSnapshot(body) : undefined;
  left = { path, owed: !!before?.term && !answer?.hits.length && !answer?.empty };
}

/**
 * Whether what stands here can belong to [term]. After a move it takes Spotify's own place for results. Its links to one
 * kind of result carry the words, so they have to name these. When the search before was still waiting, its late
 * answer could look like this one, and then such a link has to be there.
 */
export function answers(body: Element, term: string, filters: Set<string>) {
  const wanted = normalize(term);
  if (!left || normalize(searchRoute(left.path, term)?.term ?? '') !== wanted) return true;
  const region = body.querySelector('[data-testid="search-page"]') ??
    (filters.has('track') && filters.size > 1 ? body.querySelector('main,[role="main"]') : null);
  if (!region) return false;
  let named = false;
  for (const link of region.querySelectorAll<HTMLAnchorElement>('a[href*="/search/"]')) {
    if (link.origin !== body.ownerDocument.location.origin || !link.getClientRects().length) continue;
    const route = searchRoute(link.pathname, term);
    if (!route || route.kind === 'all') continue;
    if (normalize(route.term) !== wanted) return false;
    named = true;
  }
  return named || !left.owed;
}

export function linkedResults(body: Element, term: string, confirmedRoute = false) {
  const doc = body.ownerDocument;
  const path = identity(body);
  const root = body.querySelector('[data-testid="search-page"]') ?? body.querySelector('main,[role="main"]');
  if (!root || doc.location.origin !== 'https://open.spotify.com') return [];
  const links = root.querySelectorAll<HTMLAnchorElement>('a[href]');
  const found = new Map<string, { id: string; kind: string; title: string; art: string; byline: string }>();
  let bytes = 26000;
  for (let i = 0; i < Math.min(links.length, 320) && found.size < 72; i++) {
    const anchor = links[i];
    if (anchor.origin !== doc.location.origin || anchor.username || anchor.password ||
        anchor.closest('nav,aside,footer,[role=dialog],[aria-hidden=true],[hidden],[inert],[data-testid="npv-container"]') ||
        !anchor.getClientRects().length) continue;
    const match = /^\/(?:intl-[a-z-]+\/)?(?:(track|artist|author|album|playlist|show|episode)\/([A-Za-z0-9]{22})|(genre|user)\/([A-Za-z0-9_.-]{1,80}))\/?$/.exec(anchor.pathname);
    if (!match) continue;
    const kind = match[1] || match[3];
    const id = match[2] || match[4];
    if (id === '.' || id === '..' || (kind === 'genre' && id.includes('.'))) continue;
    const original = origins.get(anchor);
    if (original && original !== path) continue;
    origins.set(anchor, path);
    const container = anchor.closest('[data-testid="card-container"],[data-testid="track-row"],[role="group"]') ?? anchor;
    const node = anchor.querySelector('h3,h4,[id^="listrow-title-"],[data-testid="episode-title"],[data-testid="card-title"],[data-encore-id="cardTitle"]') ??
      (container !== anchor && container.querySelectorAll('a[href]').length === 1 ?
        container.querySelector('h3,h4,[id^="listrow-title-"],[data-testid="card-title"],[data-encore-id="cardTitle"]') : null);
    const title = (node?.textContent || anchor.getAttribute('aria-label') ||
      (anchor.childElementCount <= 1 ? anchor.innerText || anchor.textContent : '') || '').trim().replace(/\s+/g, ' ').slice(0, 140);
    if (!title) continue;
    const image = container.querySelector<HTMLImageElement>('img');
    const art = /^https:\/\/i\.scdn\.co\/image\/([a-f0-9]{40})$/.exec(image?.currentSrc || image?.src || '')?.[1] ?? '';
    const heading = container.closest('section')?.querySelector('h2')?.textContent?.trim() ?? '';
    const byline = kind === 'show' && /^(?:All )?Audiobooks?$/i.test(heading) ? 'Audiobook' :
      kind === 'user' ? 'Profile' : kind[0].toUpperCase() + kind.slice(1);
    const key = kind + ':' + id;
    if (found.has(key)) continue;
    const hit = { id, kind, title, art, byline };
    bytes -= JSON.stringify(hit).length * 3;
    if (bytes < 0) break;
    found.set(key, hit);
  }
  // Mobile result groups can omit the anchor. Accept a single title
  // only when its visible sibling explicitly names the result type.
  const titles = root.querySelectorAll<HTMLParagraphElement>('p[id^="listrow-title-"]');
  for (let i = 0; i < Math.min(120, titles.length) && found.size < 72; i++) {
    const node = titles[i];
    if (!node.id || !node.getClientRects().length ||
        node.closest('nav,aside,footer,[role=dialog],[aria-hidden=true],[hidden],[inert],[data-testid="npv-container"]')) continue;
    const original = origins.get(node);
    if (original && original !== path) continue;
    origins.set(node, path);
    const card = node.closest('[role="group"],[data-testid="track-row"]');
    const subtitle = card?.querySelector('[data-testid="listrow-subtitle"],[id^="listrow-subtitle-"]') ??
      node.parentElement?.nextElementSibling;
    if (!card || !subtitle || !card.contains(subtitle) || !subtitle.getClientRects().length ||
        card.querySelector('a[href]') || card.querySelectorAll('p[id^="listrow-title-"]').length !== 1) continue;
    const label = (subtitle.textContent ?? '').trim().split(/\s*[·•]\s*/)[0].toLowerCase();
    const kind = mobileTypes.get(label);
    const id = /^listrow-title-([A-Za-z0-9]{22})$/.exec(node.id)?.[1];
    const title = node.textContent?.trim().replace(/\s+/g, ' ').slice(0, 140);
    if (!title || !kind || !id || found.has(kind + ':' + id)) continue;
    const image = card.querySelector<HTMLImageElement>('img');
    const art = /^https:\/\/i\.scdn\.co\/image\/([a-f0-9]{40})$/.exec(image?.currentSrc || image?.src || '')?.[1] ?? '';
    const hit = { id, kind, title, art, byline: label[0].toUpperCase() + label.slice(1) };
    bytes -= JSON.stringify(hit).length * 3;
    if (bytes < 0) break;
    found.set(kind + ':' + id, hit);
  }
  if (!confirmedRoute && normalize(searchInput(body) ?? '') !== normalize(term)) return [];
  return [...found.values()];
}
