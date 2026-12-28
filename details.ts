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

function links(root?: Element) {
  return Array.from(root?.querySelectorAll<HTMLAnchorElement>('a[href]') ?? []).slice(0, 100)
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

export function episodeInfo(main: Element, id: string) {
  const about = section(main, /^(About this episode|Episode description|Description)$/i);
  const description = field(main, '[data-testid="episode-description"],[data-testid="expandable-description"]') ||
    (about ? field(about, 'p') : '');
  const duration = field(main, '[data-testid="episode-duration"]', 50);
  const date = field(main, '[data-testid="episode-date"],[data-testid="episode-release-date"]', 60);
  const chapters = timestamps(section(main, /^Chapters$/i), id);
  const transcript = timestamps(section(main, /^(?:Episode )?Transcript$/i), id);
  return {description, duration, date, chapters, transcript};
}

// Only offer links that Spotify itself associates with this episode and time.
// Do not read surrounding cards, the player, or hidden transcript panels.
function timestamps(region: Element | undefined, id: string) {
  const rows: {seconds: number; title: string}[] = [];
  for (const link of links(region)) {
    if (link.pathname.replace(/^\/intl-[a-z-]+\//, '/').replace(/\/$/, '') !== '/episode/' + id) continue;
    const time = /^\?t=(0|[1-9]\d{0,4})$/.exec(link.search)?.[1];
    if (!time || +time >= 86400 || link.hash || link.querySelector('button,input,textarea,[role="progressbar"]')) continue;
    const title = label(link).slice(0, 160);
    if (!title) continue;
    if (rows.length && +time <= rows[rows.length - 1].seconds) return [];
    rows.push({seconds: +time, title});
    if (rows.length === 48) break;
  }
  return rows;
}
