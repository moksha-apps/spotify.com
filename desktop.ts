// Artist, show and episode pages in the signed-in desktop layout. Spotify moves between them without
// loading a document, and its canonical link keeps the first address. Each page is bound to its own
// identity instead: an artist page carries its address, and a show or an episode links back to itself.
const origin = 'https://open.spotify.com';
const drawn = (node: Element) => node.getClientRects().length > 0 &&
  !node.closest('nav,aside,footer,[role="dialog"],[hidden],[inert],[aria-hidden=true]');
const words = (node?: Element | null, limit = 160) => {
  const value = node?.textContent?.replace(/\s+/g, ' ').trim() ?? '';
  return value.length > limit ? value.slice(0, limit - 1) + '…' : value;
};
const first = (root: Element | undefined, selector: string) => Array.from(root?.querySelectorAll(selector) ?? []).find(drawn);
const only = (root: Element, selector: string) => {
  const found = Array.from(root.querySelectorAll(selector)).filter(drawn);
  return found.length === 1 ? found[0] : undefined;
};

function target(link: Element | null | undefined, kind: string) {
  const a = link as HTMLAnchorElement | null | undefined;
  if (!a?.href || a.origin !== origin || a.username || a.password) return;
  const [, type, id] = /^\/(?:intl-[a-z-]+\/)?([a-z]+)\/([A-Za-z0-9]{22})\/?$/.exec(a.pathname) ?? [];
  return type === kind ? id : undefined;
}

// The key of a public picture, never its address.
function picture(root?: Element | null) {
  const image = root?.querySelector<HTMLImageElement>('img[src^="https://i.scdn.co/image/"]');
  return /\/image\/([a-f0-9]{40})$/.exec(image?.src ?? '')?.[1] ?? '';
}

const encoder = new TextEncoder();
function within<T>(rows: T[], bytes: number) {
  const kept: T[] = [];
  for (const row of rows) {
    bytes -= encoder.encode(JSON.stringify(JSON.stringify(row))).length + 1;
    if (bytes < 0) break;
    kept.push(row);
  }
  return kept;
}

function shelf(page: Element, name: RegExp, kind: string, limit: number) {
  const region = Array.from(page.querySelectorAll('[data-testid="component-shelf"]'))
    .find(node => drawn(node) && name.test(words(node.querySelector('h2'))));
  const rows = new Map<string, { id: string; title: string; art: string; note: string }>();
  for (const card of region?.querySelectorAll('[data-encore-id="card"]') ?? []) {
    const title = card.querySelector('[data-encore-id="cardTitle"]');
    const id = target(title?.closest('a') ?? title?.querySelector('a') ?? card.querySelector('a[href]'), kind);
    if (!id || !words(title) || rows.has(id)) continue;
    rows.set(id, { id, title: words(title, 120), art: picture(card), note: words(card.querySelector('[data-encore-id="cardSubtitle"]'), 60) });
    if (rows.size === limit) break;
  }
  return [...rows.values()];
}

/** Addresses the page itself links to outside Spotify, such as a podcast's own site. Nothing is made up from text. */
function outward(root: Element) {
  const found = new Map<string, { title: string; url: string }>();
  for (const a of root.querySelectorAll<HTMLAnchorElement>('a[href^="https://"]')) {
    if (found.size === 6) break;
    if (!a.hostname || a.protocol !== 'https:' || a.username || a.password || a.port || a.href.length > 600 || !drawn(a) || !words(a) ||
        /(^|\.)(spotify\.com|spotify\.link|scdn\.co|spotifycdn\.com|spoti\.fi)$/i.test(a.hostname)) continue;
    if (!found.has(a.href)) found.set(a.href, { title: words(a, 80), url: a.href });
  }
  return found.size ? { links: [...found.values()] } : {};
}

/** Undefined when this layout is absent, null while it still shows another artist. */
export function desktopArtist(doc: Document, id: string) {
  const page = Array.from(doc.querySelectorAll('main [data-testid="artist-page"][data-test-uri]')).find(drawn);
  if (!page) return;
  if (page.getAttribute('data-test-uri') !== 'spotify:artist:' + id) return null;
  const header = first(page, '[data-testid="entity-header"]') ?? page;
  const name = words(first(header, '[data-testid="adaptiveEntityTitle"] [data-encore-id="adaptiveTitle"],h1'));
  if (!name) return null;
  const heading = Array.from(page.querySelectorAll('h2')).find(node => drawn(node) && /^Popular$/i.test(words(node)));
  const grid = first(page, '[data-testid="track-list"]');
  const popular = [];
  // The list under this heading is the artist's own. Suggestions for the listener have another heading.
  if (heading && grid && heading.compareDocumentPosition(grid) & 4)
    for (const row of grid.querySelectorAll('[role="row"]')) {
      const link = row.querySelector('a[data-testid="internal-track-link"]');
      const track = target(link, 'track');
      if (!track || !words(link)) continue;
      const cells = Array.from(row.querySelectorAll('[role="gridcell"]')).map(cell => words(cell, 40));
      popular.push({ id: track, title: words(link), art: picture(row),
        plays: cells.find(cell => /^\d{1,3}(?:[,.\u00a0 ]\d{3})+$|^\d{1,3}$/.test(cell) && cell !== cells[0]) ?? '',
        explicit: !!row.querySelector('[data-testid="explicit-label"],[aria-label="Explicit"]') });
      if (popular.length === 10) break;
    }
  const about = Array.from(page.querySelectorAll('h2')).find(node => drawn(node) && /^About$/i.test(words(node)));
  const bio = Array.from(about?.parentElement?.querySelectorAll('button p,button div,button span') ?? [])
    .filter(node => drawn(node) && !node.querySelector('div,p') && words(node, 9999).length > 80)
    .map(node => words(node, 1200))[0] ?? '';
  const heard = /(\d[\d,.]*[KMB]?) monthly listeners/i.exec(Array.from(header.querySelectorAll('span,div,p'))
    .filter(node => !node.childElementCount).map(node => words(node, 60)).find(line => /\d monthly listeners$/i.test(line)) ?? '')?.[1] ?? '';
  const plain = ({ id, title, art }: { id: string; title: string; art: string }) => ({ id, title, art });
  return { artistId: id, name, listeners: heard, bio, popular,
    releases: within(shelf(page, /^(Discography|Popular releases)$/i, 'album', 24), 9000),
    appearances: shelf(page, /^Appears on$/i, 'album', 8).map(plain),
    related: shelf(page, /^Fans also like$/i, 'artist', 8).filter(row => row.id !== id).map(plain), ...outward(page) };
}

function rowDate(row: Element) {
  const lines = Array.from(row.querySelectorAll('p,span')).filter(node => !node.childElementCount && drawn(node)).map(node => words(node, 40));
  return lines.find(day) ?? '';
}
const day = (line: string) => /^(?:Today|Yesterday|(?:Mon|Tues|Wednes|Thurs|Fri|Satur|Sun)day|(?:(?:Jan|Feb|Mar|Apr|May|June?|July?|Aug|Sept?|Oct|Nov|Dec)[a-z]*\.? \d{1,2}|\d{1,2} (?:Jan|Feb|Mar|Apr|May|June?|July?|Aug|Sept?|Oct|Nov|Dec)[a-z]*)(?:,? \d{4})?|(?:Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)[a-z]* \d{4})$/i.test(line);
// The length of an episode nobody has started. A started one shows the time left, which is private.
const length = (root: Element) => {
  const value = words(root.querySelector('[data-testid="episode-progress-not-played"]'), 40);
  return /^\d+ (?:hr|min|sec)(?: \d+ (?:min|sec))?$/.test(value) ? value : '';
};

export function desktopShow(doc: Document, id: string, limit = 30) {
  const name = Array.from(doc.querySelectorAll('main h1 [data-testid="show-title"]')).find(drawn);
  const list = Array.from(doc.querySelectorAll('main [data-testid="show-all-episode-list"]')).filter(drawn);
  if (!name || list.length !== 1) return;
  const episodes = new Map<string, Record<string, string>>();
  for (const row of list[0].querySelectorAll('[data-testid^="episode-"]')) {
    if (!/^episode-\d+$/.test(row.getAttribute('data-testid')!)) continue;
    const link = row.querySelector('h3 a[href],a[href] h3')?.closest('a') ?? row.querySelector('h3 a[href]');
    const key = target(link, 'episode');
    if (!key || episodes.has(key)) continue;
    const owner = Array.from(row.querySelectorAll('a[href]')).map(a => target(a, 'show')).filter(Boolean);
    if (!owner.length || owner.some(show => show !== id)) return null;
    const label = link!.cloneNode(true) as Element;
    label.querySelectorAll('[aria-label="New episode"]').forEach(mark => mark.remove());
    const title = words(label);
    if (!title) continue;
    episodes.set(key, { id: key, title, date: rowDate(row), duration: length(row),
      summary: words(row.querySelector('[data-encore-id="listRowDetails"]'), 220) });
    if (episodes.size === limit) break;
  }
  if (!episodes.size) return null;
  const main = name.closest('main')!;
  const about = Array.from(main.querySelectorAll('h2')).find(node => drawn(node) && /^About$/i.test(words(node)));
  const story = Array.from(about?.parentElement?.querySelectorAll('div,p') ?? [])
    .filter(node => drawn(node) && !node.querySelector('div,p,h2') && words(node, 9999).length > 20)[0];
  const [, stars, votes] = /^([0-5](?:[.,]\d)?) stars?(?:, ([\d.,]+[KM]?)(?: ratings?)?)?$/.exec(Array.from(main.querySelectorAll('button[aria-label*="star"]'))
    .filter(drawn).map(node => node.getAttribute('aria-label')!.trim())[0] ?? '') ?? [];
  return { showId: id, title: words(name), author: words(only(main, '[data-testid="entity-header"] [data-testid="entityAuthor"]'), 120),
    description: words(story, 1200).replace(/\s*…?\s*Show more$/, '…'), rating: stars ? stars + (votes ? ` (${votes})` : '') : '', ...outward(main),
    more: Array.from(main.querySelectorAll('button')).some(button => drawn(button) && /^Load more episodes$/i.test(words(button))),
    episodes: limit > 30 ? [...episodes.values()] : within([...episodes.values()], 22000) };
}

// Spotify keeps the last page up for a moment after the address changes.
let read: { id: string; header: Element; title: string } | undefined;
function left(id: string, header: Element, title: string) {
  if (read && read.id !== id && read.header === header && read.title === title) return true;
  read = { id, header, title };
  return false;
}

/** Asks Spotify for the next episodes and answers with everything it then lists. */
export async function moreEpisodes(input: unknown, doc: Document) {
  const id = (input as { id?: unknown })?.id;
  const here = () => typeof id === 'string' && doc.location.pathname.replace(/\/$/, '').endsWith('/show/' + id);
  const known = here() ? desktopShow(doc, id as string, 200) : undefined;
  if (!known) return { state: 'gone' };
  const next = Array.from(doc.querySelectorAll<HTMLElement>('main button')).filter(button =>
    drawn(button) && /^Load more episodes$/i.test(words(button)) && !button.matches('[disabled],[aria-disabled=true]'));
  if (next.length !== 1) return { state: 'all' };
  next[0].click();
  for (let turn = 0; turn < 28; turn++) {
    await new Promise(done => setTimeout(done, 150));
    if (!here()) return { state: 'gone' };
    const now = desktopShow(doc, id as string, 200);
    const seen = new Set(known.episodes.map(row => row.id));
    const added = now?.episodes.filter(row => !seen.has(row.id)) ?? [];
    if (added.length) return { state: 'more', episodes: within(added, 22000) };
  }
  return { state: 'slow' };
}

export function desktopEpisode(doc: Document, id: string) {
  const page = Array.from(doc.querySelectorAll('main [data-testid="episode"]')).find(drawn);
  const name = page && first(page, 'h1 [data-testid="episodeTitle"]');
  if (!page || !name) return;
  const more = page.querySelector<HTMLAnchorElement>('a[href*="/more-like-this"]');
  if (more ? !more.pathname.endsWith('/episode/' + id + '/more-like-this')
    : left(id, name.closest('[data-testid="entity-header"]') ?? name, words(name))) return null;
  const bar = first(page, '[data-testid="action-bar-row"]') ?? page;
  const date = Array.from(page.querySelectorAll('p')).filter(node => drawn(node) && !node.closest('[data-testid^="episode-"]'))
    .map(node => words(node, 40)).find(day) ?? '';
  const panel = page.querySelector('[role="tabpanel"]#description-panel');
  return { title: words(name), date, duration: length(bar) || length(page),
    description: panel && drawn(panel) ? words(panel, 4000).replace(/\s*…?\s*Show more$/, '…') : '' };
}
