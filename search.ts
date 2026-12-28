// Inspect the search document only. Never infer a result type from its art
// or copy an entire card, which may also contain private playback state.
const origins = new WeakMap<Element, string>();
const mobileTypes = new Map([
  ['song', 'track'], ['album', 'album'], ['single', 'album'], ['ep', 'album'],
  ['artist', 'artist'], ['playlist', 'playlist'], ['podcast', 'show'],
  ['show', 'show'], ['audiobook', 'show'], ['episode', 'episode'],
]);

export function rememberLinks(body: Element) {
  const root = body.querySelector('[data-testid="search-page"]') ?? body.querySelector('main,[role="main"]');
  const links = root?.querySelectorAll('a[href],p[id^="listrow-title-"]');
  if (!links) return;
  for (let i = 0; i < Math.min(links.length, 320); i++) {
    if (!origins.has(links[i])) origins.set(links[i], body.ownerDocument.location.pathname);
  }
}

export function linkedResults(body: Element, term: string) {
  const doc = body.ownerDocument;
  const path = doc.location.pathname;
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
    const match = /^\/(?:intl-[a-z-]+\/)?(?:(track|artist|album|playlist|show|episode)\/([A-Za-z0-9]{22})|(genre|user)\/([A-Za-z0-9_.-]{1,80}))\/?$/.exec(anchor.pathname);
    if (!match) continue;
    const kind = match[1] || match[3];
    const id = match[2] || match[4];
    if (id === '.' || id === '..' || (kind === 'genre' && id.includes('.'))) continue;
    const original = origins.get(anchor);
    if (original && original !== path) continue;
    origins.set(anchor, path);
    const container = anchor.closest('[data-testid="card-container"],[data-testid="track-row"],[role="group"]') ?? anchor;
    const node = anchor.querySelector('h3,h4,[id^="listrow-title-"],[data-testid="episode-title"]');
    const title = (node?.textContent || anchor.getAttribute('aria-label') ||
      (anchor.childElementCount <= 1 ? anchor.innerText : '') || '').trim().replace(/\s+/g, ' ').slice(0, 140);
    if (!title) continue;
    const image = container.querySelector<HTMLImageElement>('img');
    const art = /^https:\/\/i\.scdn\.co\/image\/([a-f0-9]{40})$/.exec(image?.currentSrc || image?.src || '')?.[1] ?? '';
    const heading = container.closest('section')?.querySelector('h2')?.textContent?.trim() ?? '';
    const byline = kind === 'show' && /audiobooks?/i.test(heading) ? 'Audiobook' :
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
    const subtitle = node.parentElement?.nextElementSibling;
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
  const inputs = body.querySelectorAll<HTMLInputElement>('input[data-testid="search-input"],input[role="searchbox"]');
  const normalize = (text: string) => text.trim().replace(/\s+/g, ' ').toLowerCase();
  if (inputs.length !== 1 || normalize(inputs[0].value) !== normalize(term)) return [];
  return [...found.values()];
}
