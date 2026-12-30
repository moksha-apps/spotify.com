// Inspect the search document only. Never infer a result type from its art
// or copy an entire card, which may also contain private playback state.
// Which search a result was first read under, where it led to then, and after which move of the applet that was.
const origins = new WeakMap<Element, { key: string; link: string; turn: number }>();
const normalize = (text: string) => text.trim().replace(/\s+/g, ' ').toLowerCase();
/** Where Spotify says that it found nothing. */
const sayings = 'h1,h2,[data-testid="no-results-message"],[role="status"]';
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
  const route = searchRoute(path, input);
  return (route?.kind ?? path) + '\n' + normalize(route?.term || input || '');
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
  if (!answers(body, term)) return;
  const hits = linkedResults(body, term, input === undefined && !!route.term && filters.size > 0)
    .filter(hit => kind === 'all' || (hit.byline === 'Audiobook' ? kind === 'book' : hit.kind === kind));
  const empty = !hits.length && root && Array.from(root.querySelectorAll(sayings)).some(el => {
    // One that stood here before may still speak of another kind of result.
    if (said.get(el) === normalize(el.textContent ?? '') || !el.getClientRects().length || el.closest('aside,nav,footer,[hidden],[inert],[aria-hidden=true],[role=dialog]')) return false;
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
    if (!origins.has(links[i])) origins.set(links[i], { key, link: leads(links[i]), turn });
  }
}

const inner = 'nav,aside,footer,[role=dialog]';
const pages = '[data-testid="search-page"],main,[role="main"]';
const groups = '[role="grid"],section';
const drawn = (node: Element) => node.getClientRects().length > 0;
/** What a result leads to. Spotify may put another result into the same element, and only this tells them apart. */
const leads = (node: Element) => node.matches('a[href]') ? (node as HTMLAnchorElement).pathname : node.id;
/** The list that a result belongs to, or the page when Spotify marks none. */
const listOf = (node: Element) => node.closest(groups) ?? node.closest(pages);

/** Everything on a page that is a result, or a link to one kind of result. */
function* links(body: Element) {
  const known = new Set<Element>();
  for (const main of body.querySelectorAll(pages)) {
    for (const node of main.querySelectorAll('p[id^="listrow-title-"],a[href]')) {
      if (known.has(node) || node.closest(inner)) continue;
      known.add(node);
      if (node.matches('p') || /^\/(?:intl-[a-z-]+\/)?(?:search|track|artist|author|album|playlist|show|episode|genre|user)\//.test((node as HTMLAnchorElement).pathname)) yield node;
    }
  }
}

/** How often the applet has left for a search in this document. */
let turn = 0;
/** What stood on the page when it last did: each result, and the results of each list with whether they could be seen. */
let marked = new WeakMap<Element, string>();
let lists = new WeakMap<Element, { node: Element; link: string; shown: boolean }[]>();
/** What each result led to when it was last found, and for which words. */
const proven = new WeakMap<Element, { link: string; words: string }>();
/** What the results led to that were found for the same words before the applet left for another kind of them. */
let theirs = new Set<string>();
/** The sentences that said nothing was found, with their words. */
let said = new WeakMap<Element, string>();
/** The links to each kind of result that stood there, if the applet left for the same words. */
let kept = new WeakSet<Element>();

/** The words that a link to one kind of result carries. Undefined for any other link, null when they can't be read. */
function wordsOf(node: Element) {
  const link = node as HTMLAnchorElement;
  const words = node.matches('a[href]') && link.origin === node.ownerDocument.location.origin &&
    /^\/(?:intl-[a-z-]+\/)?search\/([^/]+)(?:\/|$)/.exec(link.pathname)?.[1];
  if (!words) return;
  try { return normalize(decodeURIComponent(words)); } catch { return null; }
}

/**
 * Called right before the applet takes this document to the search [path]. Nothing that stands here now, Home included,
 * was found for it.
 */
export function leaveFor(body: Element, path: string) {
  const field = searchInput(body);
  const wanted = normalize(field ?? '');
  const [here, there] = [body.ownerDocument.location.pathname, path].map(at => searchRoute(at, field));
  const same = !!wanted && [here, there].every(at => normalize(at?.term ?? '') === wanted);
  // The same words with other spaces or capitals have the same results, and what was marked before still counts.
  if (same && here?.kind === there?.kind) return;
  turn++;
  marked = new WeakMap();
  lists = new WeakMap();
  said = new WeakMap();
  kept = new WeakSet();
  theirs = new Set();
  for (const node of links(body)) {
    const words = wordsOf(node);
    if (words !== undefined) {
      if (same && words === wanted) kept.add(node);
      continue;
    }
    const list = listOf(node);
    const link = leads(node);
    marked.set(node, link);
    const found = proven.get(node);
    if (same && found?.link === link && found.words === wanted) theirs.add(link);
    if (!list) continue;
    if (!lists.has(list)) lists.set(list, []);
    lists.get(list)!.push({ node, link, shown: drawn(node) });
  }
  for (const node of body.querySelectorAll(sayings)) said.set(node, normalize(node.textContent ?? ''));
}

/**
 * What a list holds since the applet left. Undefined while nothing in it has changed: rows that only came in addition
 * may still be old ones. Otherwise it gives the old results that count for nothing there. One that goes says nothing
 * about the others, so they all stay out until none of the old elements is left.
 */
function outdated(list: Element) {
  const old = lists.get(list);
  if (!old || old.every(({ node }) => !list.contains(node))) return new Set<string>();
  const now = new Set<string>();
  for (const node of list.querySelectorAll('p[id^="listrow-title-"],a[href]')) if (drawn(node) && listOf(node) === list) now.add(leads(node));
  // One that was out of sight already is not missed, but it can be put to another use.
  const changed = old.some(({ node, link, shown }) => shown ? !now.has(link) : list.contains(node) && leads(node) !== link);
  return changed ? new Set(old.map(({ link }) => link)) : undefined;
}

/**
 * Tells for each result whether it belongs to the search at [key]. A result that stood in its list before does not,
 * unless the whole list is new or the result was found for these very words already. Spotify's page gives no other sign
 * that an old one was found again, so it is left out.
 */
function belonging(key: string) {
  const words = key.slice(key.indexOf('\n') + 1);
  const seen = new Map<Element, Set<string> | undefined>();
  return (node: Element) => {
    const list = listOf(node);
    const link = leads(node);
    const again = theirs.has(link);
    if (turn && list) {
      if (!seen.has(list)) seen.set(list, outdated(list));
      const old = seen.get(list);
      if (!old || old.has(link) && !again) return false;
    }
    if (marked.has(node) && marked.get(node) === link && !again) return false;
    const first = origins.get(node);
    // Read under another search. Only a move by the applet since then can have made it a result of this one.
    if (first && first.link === link && first.key !== key && (!again || first.turn === turn)) return false;
    origins.set(node, { key, link, turn });
    proven.set(node, { link, words });
    return true;
  };
}

/** Whether exactly one of [links] is marked as chosen, and it leads to the address that stands here or to the same kind of result. */
function chosen(links: Element[], path: string, term: string) {
  const plain = (text: string) => { try { return decodeURIComponent(text).replace(/^\/intl-[a-z-]+(?=\/)/, '').replace(/\/$/, ''); } catch { return; } };
  const on = links.filter(link => link.matches('[aria-checked="true"],[aria-selected="true"]') || link.querySelector('[aria-checked="true"],[aria-selected="true"]'));
  if (on.length !== 1) return false;
  const there = (on[0] as HTMLAnchorElement).pathname;
  const kind = searchRoute(there, term)?.kind;
  return plain(there) !== undefined && plain(there) === plain(path) || !!kind && kind === searchRoute(path, term)?.kind;
}

/**
 * Whether this page has come to the search for [term]. The address and the field name the new words long before the results
 * do. The links to each kind of result carry the words too and change with the results, so every one that shows has to
 * name them. For the same words Spotify keeps those links and marks another one as chosen, which then has to be the one for
 * this address. Which results are new is for [belonging] to say.
 */
export function answers(body: Element, term: string) {
  if (!turn) return true;
  const wanted = normalize(term);
  const field = searchInput(body) ?? '';
  const { pathname } = body.ownerDocument.location;
  if (normalize(field) !== wanted || normalize(searchRoute(pathname, field)?.term ?? '') !== wanted) return false;
  const kinds = Array.from(links(body)).filter(node => wordsOf(node) !== undefined && drawn(node));
  return kinds.length > 0 && kinds.every(link => wordsOf(link) === wanted) &&
    (!kinds.some(link => kept.has(link)) || chosen(kinds, pathname, term));
}

export function linkedResults(body: Element, term: string, confirmedRoute = false) {
  const doc = body.ownerDocument;
  const belongs = belonging(identity(body));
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
    if (!belongs(anchor)) continue;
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
    if (!belongs(node)) continue;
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
