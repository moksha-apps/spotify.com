// Only the site's own account widget can establish ownership. A playlist
// creator, byline, public profile or an arbitrary /user/ link is insufficient.
export function currentOwner(doc: Document) {
  if (doc.location.origin !== 'https://open.spotify.com') return null;
  const widget = doc.querySelectorAll<HTMLAnchorElement>(
    'a[data-testid="user-widget-link"], [data-testid="user-widget"] a[href*="/user/"]');
  if (widget.length !== 1 || doc.querySelector('[data-testid="login-button"]')) return null;
  const profile = widget[0];
  if (profile.origin !== doc.location.origin || !profile.getClientRects().length ||
      profile.closest('[hidden],[aria-hidden="true"],[inert]')) return null;
  return /^\/(?:intl-[a-z-]+\/)?user\/([a-zA-Z0-9_.-]{1,128})\/?$/.exec(profile.pathname)?.[1] ?? null;
}

const route = /^\/(?:intl-[a-z-]+\/)?(?:(album|artist|track|episode|show|playlist)\/([a-zA-Z0-9]{22})|collection\/(tracks|episodes))\/?$/;

export function visibleCollection(doc: Document) {
  const path = doc.location.pathname.replace(/^\/intl-[a-z-]+\//, '/');
  const library = /^\/collection(?:\/[a-z-]+)?\/?$/.test(path);
  const detail = /^\/(?:playlist|show|artist)\/[A-Za-z0-9]{22}\/?$/.test(path);
  if (!library && !detail && path !== '/') return [];
  const main = doc.querySelector('main,[role="main"]');
  if (!main || main.closest('[hidden],[inert],[aria-hidden=true]')) return [];
  const entries = [];
  const groups = new Set<Element>();
  let budget = 36000;
  for (const anchor of main.querySelectorAll<HTMLAnchorElement>('a[href]')) {
    if (entries.length >= 100 || budget <= 0) break;
    if (anchor.origin !== doc.location.origin || !anchor.getClientRects().length ||
        anchor.closest('[hidden],[inert],[aria-hidden=true],nav,footer,[data-testid="npv-container"]')) continue;
    const match = route.exec(anchor.pathname);
    if (!match) continue;
    const parent = anchor.closest('[data-testid="track-row"],[role=row],[role=group],[data-testid="card-container"]');
    if (parent && groups.has(parent)) continue;
    const title = (anchor.getAttribute('aria-label') || anchor.innerText || '').trim().replace(/\s+/g, ' ').slice(0, 160);
    if (!title) continue;
    const destination = match[3] ? '/collection/' + match[3] : '/' + match[1] + '/' + match[2];
    if (path === destination) continue;
    if (parent) groups.add(parent);
    const value = { title, destination, kind: match[1] || 'collection',
      section: library ? 'Your Library' : detail ? 'From this page' : 'Home' };
    budget -= JSON.stringify(value).length * 3;
    if (budget < 0) break;
    entries.push({ key: String(entries.length), value });
  }
  return entries;
}
