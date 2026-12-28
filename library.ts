import { currentOwner } from './collection.ts';

const visible = (node: Element) => node.getClientRects().length > 0 && !node.closest('[hidden],[inert],[aria-hidden="true"]');
const clean = (value?: string | null) => value?.trim().replace(/\s+/g, ' ').slice(0, 160) ?? '';

// The pin beside a row is a picture with its own name, which is not part of the text.
const words = (line?: Element) => clean(Array.from(line?.querySelectorAll('span') ?? [])
  .filter(node => !node.childElementCount && !node.closest('svg')).map(node => node.textContent).join(' ')) ||
  clean(line?.textContent);

/**
 * Your Library as the desktop layout keeps it beside every page. Its rows are buttons without links,
 * so each one is named by the Spotify address in its own hint.
 */
export function sideLibrary(doc: Document, owner: string) {
  if (!owner || currentOwner(doc) !== owner) return [];
  const grids = Array.from(doc.querySelectorAll('nav [role="grid"][aria-label]')).filter(visible);
  if (grids.length !== 1) return [];
  const entries: { key: string; value: Record<string, string | boolean> }[] = [];
  const seen = new Set<string>();
  for (const row of grids[0].querySelectorAll('[role="row"]')) {
    if (entries.length === 100) break;
    const button = row.querySelector('[role="button"][aria-describedby^="onClickHintspotify:"]');
    if (!button || !visible(button)) continue;
    const uri = button.getAttribute('aria-describedby')!.slice('onClickHintspotify:'.length);
    const item = /^(playlist|album|artist|show|folder):([A-Za-z0-9]{22})$/.exec(uri);
    const destination = item ? '/' + item[1] + '/' + item[2] : /(?:^|:)collection(?::tracks)?$/.test(uri) ? '/collection/tracks' :
      /(?:^|:)collection:(?:your-)?episodes$/.test(uri) ? '/collection/episodes' : '';
    const lines = row.querySelectorAll('p');
    const title = clean(lines[0]?.textContent);
    if (!destination || !title || seen.has(destination)) continue;
    seen.add(destination);
    const image = row.querySelector<HTMLImageElement>('img');
    entries.push({ key: 'library-' + destination, value: { title, destination, kind: destination.split('/')[1],
      artist: words(lines[1]), art: /^https:\/\/i\.scdn\.co\/image\/([a-f0-9]{40})$/.exec(image?.currentSrc || image?.src || '')?.[1] ?? '',
      section: 'Your Library', source: 'library', page: '/collection', activity: '', heading: '', queueGroup: '', byline: '', cover: '',
      details: '', creatorLink: '', albumLink: '', album: '', owned: false, current: false, duration: '', date: '', venue: '', time: '',
      profile: entries.length ? '' : '/user/' + owner, explicit: false, unavailable: false } });
  }
  return entries;
}
