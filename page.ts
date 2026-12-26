import { definePageModule, list, startAgent } from '@moksha/page';

function text(node: Element | null): string {
  return node?.textContent?.replace(/\s+/g, ' ').trim().slice(0, 240) ?? '';
}

// Only the album's public catalogue fields cross into Compose. The account,
// player, recommendations and any sign-in form remain inside the website.
function album(body: Element) {
  const location = body.ownerDocument.location;
  const id = location.origin === 'https://open.spotify.com'
    && /^\/(?:intl-[a-z-]+\/)?album\/([A-Za-z0-9]{22})\/?$/.exec(location.pathname)?.[1];
  if (!id) return { album: '' };
  const page = body.querySelector('main [data-testid="album-page"]');
  const header = page?.querySelector('[data-testid="entity-header"]');
  const title = text(header?.querySelector('h1') ?? null);
  const grid = page?.querySelector('[data-testid="track-list"]');
  if (!title || !grid) return { album: '' };
  const tracks = [];
  for (const row of grid.querySelectorAll('[role="row"][aria-rowindex]')) {
    const link = row.querySelector('a[data-testid="internal-track-link"]');
    const name = text(link);
    const index = Number(row.getAttribute('aria-rowindex')) - 1;
    if (!name || !Number.isInteger(index) || index < 1) continue;
    const artists = Array.from(row.querySelectorAll('a[href^="/artist/"]'))
      .slice(0, 8).map(text).filter(Boolean).join(', ').slice(0, 240);
    const time = text(row.querySelector('[role="gridcell"]:last-child'));
    tracks.push({ index, name, artists, duration: /^(?:\d+:)?\d+:\d{2}$/.test(time) ? time : '' });
    if (tracks.length >= 50) break;
  }
  if (!tracks.length) return { album: '' };
  const byline = text(header?.querySelector('[data-testid="creator-link"]') ?? null);
  return { album: JSON.stringify({ id, title, byline, tracks }) };
}

startAgent(definePageModule({
  readers: {
    catalogue: list({
      root: 'html', items: 'body', key: () => 'visible-album', read: album,
    }),
  },
}));
