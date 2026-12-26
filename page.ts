import { playback } from './playback';
import { definePageModule, list, startAgent } from '@moksha/page';

function text(node: Element | null): string {
  return node?.textContent?.replace(/\s+/g, ' ').trim().slice(0, 240) ?? '';
}

// The route can change before Spotify replaces its track list.
let lastAlbum: { id: string; signature: string } | undefined;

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
  const selector = mobileList ? ':scope > [data-testid="track-row"][role="group"]' : '[role="row"][aria-rowindex]';
  for (const row of grid.querySelectorAll(selector)) {
    const link = row.querySelector<HTMLAnchorElement>(mobileList
      ? 'a[href*="/track/"]' : 'a[data-testid="internal-track-link"]');
    if (!link || link.origin !== location.origin || !/^\/(?:intl-[a-z-]+\/)?track\/[A-Za-z0-9]{22}\/?$/.test(link.pathname)) continue;
    const name = text(link);
    const number = text(row.querySelector('[aria-colindex="1"]'));
    if (!name) continue;
    const artists = Array.from(row.querySelectorAll<HTMLAnchorElement>('a[href]'))
      .filter(a => a.origin === location.origin && /^\/(?:intl-[a-z-]+\/)?artist\//.test(a.pathname))
      .slice(0, 8).map(text).filter(Boolean).join(', ').slice(0, 240);
    const time = text(row.querySelector('[role="gridcell"]:last-child'));
    tracks.push({ id: link.pathname.split('/').filter(Boolean).pop(), number: /^\d{1,4}$/.test(number) ? number : '', name, artists,
      duration: /^(?:\d+:)?\d+:\d{2}$/.test(time) ? time : '' });
    if (tracks.length >= 50) break;
  }
  if (!tracks.length) return { album: '' };
  const byline = text(header?.querySelector(mobileList ? 'a[href*="/artist/"]' : '[data-testid="creator-link"]') ?? null);
  const signature = JSON.stringify([title, byline, tracks.map(track => track.id)]);
  if (lastAlbum && lastAlbum.id !== id && lastAlbum.signature === signature) return { album: '' };
  lastAlbum = { id, signature };
  return { album: JSON.stringify({ id, title, byline, tracks }) };
}

startAgent(definePageModule({
  controls: { playback },
  readers: {
    catalogue: list({
      root: 'html', items: 'body', key: () => 'visible-album', read: album,
    }),
  },
}));
