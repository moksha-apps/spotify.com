// Public metadata only. Never fall back to all text on a card or page.
const visible = (node: Element) => node.getClientRects().length > 0 &&
  !node.closest('nav,aside,footer,[role="dialog"],[hidden],[inert],[aria-hidden=true]');
const label = (node: Element) => (node as HTMLElement).innerText?.replace(/\s+/g, ' ').trim() ?? '';

function field(root: Element, selector: string, limit = 1200) {
  const nodes = Array.from(root.querySelectorAll(selector)).filter(visible);
  if (nodes.length !== 1 || nodes[0].querySelector('button,input,textarea,[role="progressbar"]')) return '';
  const value = label(nodes[0]);
  return value.length > limit ? value.slice(0, limit - 1) + '…' : value;
}

function section(main: Element, name: RegExp) {
  const selector = 'h2,[role="heading"][aria-level="2"]';
  const headings = Array.from(main.querySelectorAll(selector)).filter(h => visible(h) && name.test(label(h)));
  if (headings.length !== 1) return;
  const region = headings[0].closest('section') ?? headings[0].parentElement?.parentElement;
  if (region && region !== main && main.contains(region) && region.querySelectorAll(selector).length === 1 &&
      !region.querySelector('h1')) return region;
}

function links(root?: Element, limit = 100) {
  return (Array.prototype.slice.call(root?.querySelectorAll<HTMLAnchorElement>('a[href]') ?? [], 0, limit) as HTMLAnchorElement[])
    .filter(a => visible(a) && a.origin === 'https://open.spotify.com' && !a.username && !a.password);
}

export function artistInfo(main: Element, current: string) {
  const about = section(main, /^About(?: the artist)?$/i);
  const bio = field(main, '[data-testid="artist-bio"],[data-testid="artist-biography"]') ||
    (about ? field(about, 'p') : '');
  function entries(region: Element | undefined, type: string) {
    const result = new Map<string, string>();
    for (const link of links(region)) {
      const path = link.pathname.replace(/^\/intl-[a-z-]+\//, '/');
      const [, kind, id] = /^\/(artist|album)\/([A-Za-z0-9]{22})\/?$/.exec(path) ?? [];
      if (kind !== type || (type === 'artist' && id === current) || result.has(id)) continue;
      const title = field(link, 'h3,[data-testid="card-title"]', 120) ||
        (link.childElementCount === 0 ? label(link).slice(0, 120) : '');
      if (title) result.set(id, title);
      if (result.size === 8) break;
    }
    return Array.from(result, ([id, title]) => ({id, title}));
  }
  return {bio, related: entries(section(main, /^(Fans also like|Related artists|Similar artists)$/i), 'artist'),
    appearances: entries(section(main, /^Appears on$/i), 'album')};
}

export function showInfo(main: Element) {
  const about = section(main, /^About(?: the show)?$/i);
  const description = field(main, '[data-testid="show-description"],[data-testid="podcast-description"]') ||
    (about ? field(about, 'p') : '');
  const rating = field(main, '[data-testid="show-rating"],[data-testid="podcast-rating"]', 60);
  return {description, rating: /^[0-5](?:[.,]\d)?(?:\s*\([\d.,KMk ]+\))?$/.test(rating) ? rating : ''};
}

// An inactive tab can leave its panel mounted. Only use a unique,
// selected tab and the visible panel it controls on the current page.
function cueSection(main: Element, name: RegExp) {
  const tabs = Array.from(main.querySelectorAll('[role="tab"]')).filter(tab =>
    visible(tab) && name.test(tab.getAttribute('aria-label')?.trim() || label(tab)));
  if (!tabs.length) return section(main, name);
  const tab = tabs[0];
  if (tabs.length !== 1 || tab.getAttribute('aria-selected') !== 'true') return;
  const id = tab.getAttribute('aria-controls');
  if (!id || /\s/.test(id)) return;
  const panels = Array.from(main.querySelectorAll('[role="tabpanel"]')).filter(panel => panel.id === id);
  if (panels.length !== 1 || !visible(panels[0])) return;
  const owner = panels[0].getAttribute('aria-labelledby');
  if (!owner || owner === tab.id) return panels[0];
}

// Reserve the remainder of the 32 KiB feed window for the title,
// description, route and protocol metadata. Include string escaping.
const encoder = new TextEncoder();
const escapedSize = (value: unknown) => encoder.encode(JSON.stringify(JSON.stringify(value))).length;

export function episodeInfo(main: Element, id: string) {
  const about = section(main, /^(About this episode|Episode description|Description)$/i);
  const description = field(main, '[data-testid="episode-description"],[data-testid="expandable-description"]') ||
    (about ? field(about, 'p') : '');
  const duration = field(main, '[data-testid="episode-duration"]', 50);
  const date = field(main, '[data-testid="episode-date"],[data-testid="episode-release-date"]', 60);
  const budget = {remaining: 23500};
  const chapters = timestamps(cueSection(main, /^Chapters$/i), id, 100, budget);
  const transcript = timestamps(cueSection(main, /^(?:Episode )?Transcript$/i), id, 48, budget);
  return {description, duration, date, chapters, transcript};
}

// Only offer links that Spotify itself associates with this episode and time.
// Do not read surrounding cards, the player, or hidden transcript panels.
function timestamps(region: Element | undefined, id: string, limit: number, budget: {remaining: number}) {
  const rows: {seconds: number; title: string}[] = [];
  for (const link of links(region)) {
    if (link.pathname.replace(/^\/intl-[a-z-]+\//, '/').replace(/\/$/, '') !== '/episode/' + id) continue;
    const time = /^\?t=(0|[1-9]\d{0,4})$/.exec(link.search)?.[1];
    if (!time || +time >= 86400 || link.hash || link.querySelector('button,input,textarea,[role="progressbar"]')) continue;
    const title = label(link).slice(0, 160);
    if (!title) continue;
    if (rows.length && +time <= rows[rows.length - 1].seconds) return [];
    const row = {seconds: +time, title};
    const bytes = escapedSize(row) + 1;
    if (bytes > budget.remaining) break;
    budget.remaining -= bytes;
    rows.push(row);
    if (rows.length === limit) break;
  }
  return rows;
}

// A book and a podcast can share the same /show route. A chapter tab
// inside a podcast episode is not a book. Bind the header to this page
// before reading any author credit, chapter link or saved position.
type BookLink = { path: string; title: string };
const spotify = 'https://open.spotify.com';
const pathOf = (path: string) => path.replace(/^\/intl-[a-z-]+\//, '/').replace(/\/$/, '');
const bookRoute = /^\/(show|author)\/([A-Za-z0-9]{22})$/;
const chapterRoute = /^\/(chapter|episode)\/[A-Za-z0-9]{22}$/;
const rowSelector = '[role="row"],[role="group"],li,[data-testid="track-row"],[data-testid="listrow"]';

function bookHeader(doc: Document) {
  const path = pathOf(doc.location.pathname);
  const match = bookRoute.exec(path);
  if (!match || doc.location.origin !== spotify) return;
  const main = doc.querySelector('main,[role="main"]');
  if (!main) return;
  const headings = Array.from(main.querySelectorAll('h1,[role="heading"][aria-level="1"]')).filter(visible);
  if (headings.length !== 1) return;
  const header = headings[0].closest('[data-testid="entity-header"],header,[data-testid="show-header"]');
  if (!header || !main.contains(header) || !visible(header)) return;
  const title = label(headings[0]).slice(0, 160);
  const uri = header.getAttribute('data-uri');
  const canonical = doc.querySelector<HTMLLinkElement>('link[rel="canonical"]')?.href;
  if (!title || (uri && uri !== 'spotify:' + match[1] + ':' + match[2])) return;
  if (canonical) {
    try {
      const url = new URL(canonical);
      if (url.origin !== spotify || url.username || url.password || pathOf(url.pathname) !== path) return;
    } catch { return; }
  } else if (!uri) return;
  return {path, title, header, main, author: match[1] === 'author'};
}

// The header can change while the previous chapter rows remain mounted.
const linkPages = new WeakMap<Element, string>();
function bookLinks(region: Element | undefined, pattern: RegExp, limit: number, page: string) {
  const entries = new Map<string, { link: HTMLAnchorElement; item: BookLink }>();
  const duplicates = new Set<string>();
  for (const link of links(region, 240)) {
    const path = pathOf(link.pathname);
    if (!pattern.test(path) || link.hash || new URLSearchParams(link.search).has('t')) continue;
    const identity = page + ' ' + path;
    const first = linkPages.get(link);
    if (first && first !== identity) continue;
    linkPages.set(link, identity);
    const title = field(link, 'h3,h4,[data-testid="card-title"],[id^="listrow-title-"]', 160) ||
      (link.childElementCount === 0 ? label(link).slice(0, 160) : '');
    if (!title) continue;
    if (entries.has(path)) {
      if (entries.get(path)?.item.title !== title || entries.get(path)?.link.closest(rowSelector) !== link.closest(rowSelector))
        duplicates.add(path);
    } else entries.set(path, {link, item: {path, title}});
  }
  return Array.from(entries.values()).filter(({item}) => !duplicates.has(item.path)).slice(0, limit);
}

function bookSections(doc: Document) {
  const page = bookHeader(doc);
  if (!page) return;
  const {main, header, author} = page;
  if (author) {
    const region = section(main, /^(?:All )?Audiobooks$/i);
    if (region) return {...page, region, authors: [], entries: bookLinks(region, /^\/show\/[A-Za-z0-9]{22}$/, 32, page.path)};
    return;
  }
  const region = section(main, /^(?:All )?Chapters$/i);
  const authors = bookLinks(header, /^\/author\/[A-Za-z0-9]{22}$/, 6, page.path).map(({item}) => item);
  const entries = bookLinks(region, chapterRoute, 100, page.path);
  const named = Array.from(header.querySelectorAll('span,p,[data-testid="entity-type"]'))
    .some(el => visible(el) && /^Audiobook$/i.test(label(el)));
  if (!named && !(region && (authors.length || entries.some(e => e.item.path.startsWith('/chapter/'))))) return;
  return {...page, region, authors, entries};
}

// This projection runs in the public browse context. Never include a
// listening position, a lock or a claim of entitlement here.
export function bookPage(doc: Document) {
  const page = bookSections(doc);
  if (!page) return;
  const {path, title, header, author, authors, entries} = page;
  const samples = Array.from(header.querySelectorAll('button,[role="button"]')).filter(button =>
    visible(button) && !button.closest('[disabled],[aria-disabled=true]') &&
    /^(?:Play |Listen to )?(?:a )?(sample|trailer|preview)$/i.test(button.getAttribute('aria-label') || label(button)));
  const sample = !author && samples.length === 1 ?
    (samples[0].getAttribute('aria-label') || label(samples[0])).split(' ').pop()?.toLowerCase() : '';
  let budget = 26000 - escapedSize(authors);
  const rows = [];
  for (const {item} of entries) {
    budget -= escapedSize(item) + 1;
    if (budget < 0) break;
    rows.push(item);
  }
  return {path, title, authors, rows, sample};
}

function chapterStatus(row: Element) {
  const finished = Array.from(row.querySelectorAll('[aria-label],[data-testid="completion-status"]'))
    .some(el => visible(el) && !el.closest('button,[role="button"]') &&
      /^(?:Completed|Finished|Played)$/i.test(el.getAttribute('aria-label') || label(el)));
  const bars = Array.from(row.querySelectorAll('[role="progressbar"]')).filter(el => visible(el) &&
    /^(?:Chapter|Listening|Playback) progress$/i.test(el.getAttribute('aria-label') ?? ''));
  if (!bars.length) return finished ? 'Completed' : '';
  if (bars.length !== 1) return '';
  const read = (name: string) => {
    const value = bars[0].getAttribute('aria-value' + name);
    return value && /^\d{1,7}(?:\.\d{1,6})?$/.test(value) ? Number(value) : NaN;
  };
  const now = read('now'), max = read('max');
  if ((bars[0].hasAttribute('aria-valuemin') && read('min') !== 0) || !(max > 0 && now >= 0 && now <= max)) return '';
  if (finished) return now === max ? 'Completed' : '';
  // Rounding and a full bar are not a completion receipt.
  if (now === 0 || now === max) return now === 0 ? '0%' : '100%';
  return now / max < 0.01 ? '<1%' : Math.floor(now / max * 100) + '%';
}

// The current account feed owns this projection. Read the website's
// saved progress again on every visit and never write a local checkpoint.
export function bookLibrary(doc: Document, owner: string, ownerOf: (doc: Document) => string | false | null) {
  if (!owner || ownerOf(doc) !== owner || Array.from(doc.querySelectorAll('[data-testid="queue-panel"],[data-testid="queue-page"]')).some(visible)) return;
  const page = bookSections(doc);
  if (!page || page.author) return;
  const {header, region, entries} = page;
  const bound = header.getAttribute('data-uri') || links(header).some(a => pathOf(a.pathname) === page.path);
  const rows: {key: string; value: Record<string, string | boolean>}[] = [];
  let budget = 27000;
  for (const {link, item} of entries) {
    const row = link.closest(rowSelector);
    const scoped = bound && row && region?.contains(row) &&
      links(row).filter(a => chapterRoute.test(pathOf(a.pathname))).length === 1;
    const progress = scoped ? chapterStatus(row) : '';
    const unavailable = !!(scoped && (row.matches('[aria-disabled=true]') ||
      Array.from(row.querySelectorAll('[aria-label="Locked"],[aria-label="Unavailable"]')).some(visible)));
    const value = {title: item.title, destination: item.path, kind: item.path.split('/')[1], source: 'page',
      section: 'Chapters', heading: page.title, chapter: true, progress, unavailable};
    const entry = {key: page.path + item.path, value};
    budget -= encoder.encode(JSON.stringify(entry)).length + 1;
    if (budget < 0) break;
    rows.push(entry);
  }
  return ownerOf(doc) === owner ? rows : [];
}
