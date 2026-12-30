import { denial, expired, forgetOwner, guest, hydrating, nameSeen, provenOwner, seen, userId, wasDenied } from './account.ts';

const origin = 'https://open.spotify.com';
const hidden = '[hidden],[inert],[aria-hidden="true"]';
const visible = (node: Element) => node.getClientRects().length > 0 && !node.closest(hidden);

const account = '[data-testid="user-widget"],[data-testid="user-widget-link"]';

/**
 * What the page says right now: "guest" when it offers to log in, "expired" when it says that a sign-in ran out,
 * "clear" when nothing on it says either, and "unknown" while it can't be told. Only a page that is still loading and has shown no account yet gets
 * time for its header. One that has named somebody is believed at once.
 */
export function standing(doc: Document) {
  if (doc.location.origin !== origin) return 'unknown';
  const no = denial(doc);
  if (no) return no;
  if (guest(doc)) return 'unknown';
  if (Array.from(doc.querySelectorAll(account)).some(seen)) { nameSeen(doc); return 'clear'; }
  if (provenOwner(doc)) return 'clear';
  return !hydrating(doc) && Array.from(doc.querySelectorAll('main,[role="main"]')).some(visible) ? 'clear' : 'unknown';
}

// Describe visible landing screens without copying offer or consent text.
// A browser permission prompt is outside this document and cannot be inferred.
export function landing(doc: Document) {
  if (doc.location.origin !== origin) return 'unavailable';
  if (Array.from(doc.querySelectorAll('#onetrust-banner-sdk,#onetrust-consent-sdk [role="dialog"]')).some(visible))
    return 'cookies';
  if (expired(doc)) return 'expired';
  const links = doc.querySelectorAll('button,a[href],[role="button"]');
  for (let i = 0; i < Math.min(links.length, 65); i++) {
    const label = clean(links[i].getAttribute('aria-label') || links[i].textContent);
    if (/^(?:Open (?:the )?(?:Spotify )?app|Get Premium|Try Premium|Explore Premium)$/i.test(label) && visible(links[i]))
      return 'offer';
  }
  return guest(doc) ? 'guest' : 'unknown';
}

// A creator, a byline and the name on a menu button do not prove identity.
export function currentOwner(doc: Document) {
  if (doc.location.origin !== origin) return null;
  const no = denial(doc);
  if (guest(doc)) {
    forgetOwner(doc);
    return false;
  }
  if (no) return null;
  const widget = doc.querySelectorAll<HTMLAnchorElement>(
    'a[data-testid="user-widget-link"], [data-testid="user-widget"] a[href*="/user/"]');
  const proven = provenOwner(doc);
  // What the page names now wins over what it named before. Two answers are no answer.
  if (proven && Array.from(widget).some(link => (userId(link) ?? proven) !== proven)) {
    forgetOwner(doc);
    return null;
  }
  if (proven && !doc.querySelector('[data-testid="login-button"]')) return proven;
  if (doc.querySelector('[data-testid="login-button"]') || widget.length > 1) return null;
  // What stood here through a sign-out or an expiry proves nothing. Only the account menu, opened anew, does.
  if (wasDenied(doc)) return null;
  let profile = widget[0];
  if (!profile) {
    // Accept only an explicitly associated, open account menu. A profile
    // suggestion or a creator elsewhere on the page cannot identify the owner.
    const controls = doc.querySelectorAll('button[data-testid="user-widget-link"][aria-expanded="true"][aria-controls]');
    if (controls.length !== 1 || !visible(controls[0])) return null;
    const id = controls[0].getAttribute('aria-controls');
    const menu = id && doc.getElementById(id);
    if (!menu || !menu.matches('[role="menu"]') || !visible(menu)) return null;
    const links = menu.querySelectorAll<HTMLAnchorElement>('a[href*="/user/"]');
    if (links.length !== 1 || links[0].innerText?.trim() !== 'Profile') return null;
    profile = links[0];
  }
  return userId(profile);
}

// A visible player link identifies the selection, not the output device.
// Keep it out of the public album and search snapshots.
export function currentTrack(doc: Document, owner: string) {
  if (!owner || currentOwner(doc) !== owner) return [];
  const anchors = doc.querySelectorAll<HTMLAnchorElement>(
    '[data-testid="npv-metadata-container"] a[href], [data-testid="floating-now-playing-bar"] a[href], ' +
    '[data-testid="now-playing-widget"] a[href]');
  const tracks = new Set<string>();
  if (anchors.length > 32) return [];
  for (const anchor of anchors) {
    if (!visible(anchor) || anchor.origin !== origin || anchor.username || anchor.password) continue;
    const path = anchor.pathname.replace(/^\/intl-[a-z-]+\//, '/');
    if (/^\/(?:episode|chapter)\//.test(path)) return [];
    const id = /^\/track\/([A-Za-z0-9]{22})\/?$/.exec(path)?.[1];
    if (id) tracks.add(id);
  }
  if (tracks.size !== 1 || currentOwner(doc) !== owner) return [];
  const [track] = tracks;
  return [{key: 'current', value: {track}}];
}

const route = /^\/(?:intl-[a-z-]+\/)?(?:(album|artist|author|track|episode|show|playlist)\/([a-zA-Z0-9]{22})|collection\/(tracks|episodes)|genre\/([a-zA-Z0-9_-]{1,80}))\/?$/;
function clean(value?: string | null) {
  return value?.trim().replace(/\s+/g, ' ').slice(0, 160) ?? '';
}

export function visibleCollection(doc: Document, publicHome = false) {
  if (doc.location.origin !== origin) return [];
  const path = doc.location.pathname.replace(/^\/intl-[a-z-]+\//, '/');
  const concerts = /^\/(?:concerts|genre\/concerts)\/?$/.test(path);
  const topics = /^\/(?:search|genre\/[a-zA-Z0-9_-]{1,80})\/?$/.test(path);
  if (publicHome && ((!concerts && !topics && path !== '/') || !guest(doc))) return [];
  const profile = /^\/user\/([a-zA-Z0-9_.-]{1,128})(?:\/(following|followers))?\/?$/.exec(path);
  const owner = publicHome ? null : currentOwner(doc);
  if ((profile || concerts || path === '/recently-played' || path === '/content-feed') && !publicHome && !owner) return [];
  const panel = owner && doc.querySelector('[data-testid="queue-panel"],[data-testid="queue-page"]');
  const queue = panel && visible(panel) ? panel : null;
  const folderPage = /^\/folder\/[a-zA-Z0-9]{22}\/?$/.test(path);
  if (folderPage && !owner) return [];
  const library = folderPage || /^\/collection(?:\/[a-z-]+)?\/?$/.test(path);
  const detail = /^\/(?:playlist|show|artist)\/[A-Za-z0-9]{22}\/?$/.test(path);
  if (!topics && !queue && !library && !detail && !profile && !concerts && !['/', '/content-feed', '/recently-played', '/search'].includes(path)) return [];
  const main = doc.querySelector('main,[role="main"]');
  if (!main || !visible(main)) return [];
  const saved = owner && !queue && path === '/collection/episodes' && main.querySelector('[data-testid="your-episodes-page"]');
  if (saved) return savedEpisodes(saved, owner);
  const activity = concerts ? 'Concerts' : topics ? 'Browse' : profile ? (profile[2] === 'following' ? 'Following' :
    profile[2] === 'followers' ? 'Followers' : 'Profile') : path === '/recently-played' ? 'Recently played' :
    path === '/content-feed' ? 'What’s new' : '';
  const header = detail && !queue ? main.querySelector('[data-testid="entity-header"]') : null;
  const heading = queue ? 'Queue' : clean((folderPage ? main : header)?.querySelector('h1')?.textContent);
  const author = header?.querySelector<HTMLAnchorElement>('a[data-testid="creator-link"]');
  const byline = author && author.origin === origin && visible(author) ? clean(author.innerText) : '';
  const headerArt = header?.querySelector<HTMLImageElement>('img');
  const cover = /^https:\/\/i\.scdn\.co\/image\/([a-f0-9]{40})$/.exec(headerArt?.currentSrc || headerArt?.src || '')?.[1] ?? '';
  const details = header ? ['visibility', 'track-count', 'duration'].map(name =>
    clean(header.querySelector('[data-testid="entity-' + name + '"]')?.textContent)).filter(Boolean).join(' · ') : '';
  const entries: { key: string; value: Record<string, string | boolean> }[] = [];
  const groups = new Set<Element>();
  const occurrences = new Map<string, number>();
  let budget = 36000;
  const playlist = main.querySelector('[data-testid="playlist-tracklist"]');
  const isPlaylist = path.startsWith('/playlist/');
  const people = isPlaylist && owner && !queue ? main.querySelector('[data-testid="playlist-collaborators"]') : null;
  const source = queue ?? (isPlaylist ? playlist : main);
  const links = (node: Element | null, max: number) => node && visible(node) ?
    Array.prototype.slice.call(node.querySelectorAll<HTMLAnchorElement>('a[href]'), 0, max) as HTMLAnchorElement[] : [];
  const contributors = links(people, 20);
  const anchors = [...contributors, ...links(source, 400)];
  for (let i = 0; i < Math.min(anchors.length, 400) && entries.length < 100; i++) {
    const anchor = anchors[i];
    if (anchor.origin !== origin || anchor.username || anchor.password || !visible(anchor) ||
        (!queue && anchor.closest('nav,aside,footer,[role="dialog"],[data-testid="npv-container"],[data-testid="playlist-inline-curation-loaded-results"]'))) continue;
    // Whoever made the list is named above it, and is not one of its rows.
    if (library && anchor.closest('[data-testid="entity-header"]')) continue;
    const match = route.exec(anchor.pathname);
    const folder = library && owner && /^\/(?:intl-[a-z-]+\/)?folder\/[a-zA-Z0-9]{22}\/?$/.test(anchor.pathname);
    const member = i < contributors.length;
    const event = concerts && /^\/(?:intl-[a-z-]+\/)?concert\/([a-zA-Z0-9]{22})\/?$/.exec(anchor.pathname);
    const person = owner && /^\/(?:intl-[a-z-]+\/)?user\/([a-zA-Z0-9_.-]{1,128})(?:\/(following|followers))?\/?$/.exec(anchor.pathname);
    if (queue ? !match : concerts ? !event : !match && !person && !folder) continue;
    if (member && (!person || person[2])) continue;
    if (person && (['.', '..'].includes(person[1]) || (person[2] && person[1] !== owner))) continue;
    if (publicHome && match?.[3]) continue;
    if (path === '/search' && !match?.[4]) continue;
    if (!member && (queue || isPlaylist) && !['track', 'episode'].includes(match?.[1] ?? '')) continue;
    if (profile?.[2] && !person && match?.[1] !== 'artist') continue;
    const parent = anchor.closest('[data-testid="track-row"],[role=row],[role=group],[data-testid="card-container"],[data-testid="concert-card"],[data-testid="event-card"]');
    if (parent && groups.has(parent)) continue;
    const title = clean(anchor.querySelector('h3,h4,[id^=listrow-title-]')?.textContent ||
      anchor.getAttribute('aria-label') || anchor.innerText);
    if (!title) continue;
    const destination = anchor.pathname.replace(/^\/intl-[a-z-]+\//, '/').replace(/\/$/, '');
    const kind = destination.split('/')[1];
    if (path === destination) continue;
    if (parent) groups.add(parent);
    const section = clean(anchor.closest('section')?.querySelector('h2,[role=heading]')?.textContent);
    const queueGroup = queue ? clean(anchor.closest('[aria-label][role="grid"],[data-testid="queue-tracklist"]')?.getAttribute('aria-label')) || section : '';
    if (queue && !/^(Now playing|Next in queue|Added to queue|Next from .+)$/i.test(queueGroup)) continue;
    const card = parent ?? anchor;
    const image = card.querySelector<HTMLImageElement>('img');
    const art = /^https:\/\/i\.scdn\.co\/image\/([a-f0-9]{40})$/.exec(image?.currentSrc || image?.src || '')?.[1] ?? '';
    const creator = card.querySelector<HTMLAnchorElement>('a[href*="/artist/"],a[href*="/user/"]');
    const artist = creator && creator !== anchor && creator.origin === origin ? clean(creator.innerText) : '';
    const duration = clean(card.querySelector('[role="gridcell"]:last-child')?.textContent);
    const date = card.querySelector('time')?.getAttribute('datetime') ?? '';
    const venue = event ? clean(card.querySelector('[data-testid="venue"],[data-testid="event-venue"],[itemprop="location"]')?.textContent) : '';
    const time = event && /^\d{4}-\d{2}-\d{2}T[0-2]\d:[0-5]\d/.test(date) && Number.isFinite(Date.parse(date))
      ? date.slice(11, 16) : '';
    const release = card.querySelector<HTMLAnchorElement>('a[href*="/album/"]');
    const linked = (a: HTMLAnchorElement | null) => a && a !== anchor && a.origin === origin && !a.username &&
      !a.password && route.test(a.pathname) && visible(a) ? a.pathname.replace(/^\/intl-[a-z-]+\//, '/').replace(/\/$/, '') : '';
    const value = { title, destination, kind, artist: member ? 'Collaborator' : artist, art, venue, time, activity: queue ? '' : activity, heading, queueGroup,
      byline: entries.length ? '' : byline, cover: entries.length ? '' : cover, details: entries.length ? '' : details,
      creatorLink: linked(creator), albumLink: linked(release), album: linked(release) ? clean(release?.innerText) : '',
      owned: !!owner && !!creator && creator.origin === origin && !creator.username && !creator.password &&
        visible(creator) && creator.pathname.replace(/^\/intl-[a-z-]+\//, '/').replace(/\/$/, '') === '/user/' + owner,
      current: card.matches('[aria-current="true"],[data-playing="true"]'),
      profile: owner && !entries.length ? '/user/' + owner : '',
      section: section || (library ? 'Your Library' : path === '/' ? 'Home' : 'From this page'),
      source: queue ? 'page' : activity ? 'activity' : library ? 'library' : path === '/' ? 'home' : 'page',
      duration: /^(?:\d+:)?\d+:[0-5]\d$/.test(duration) ? duration : '',
      date: /^\d{4}-\d{2}-\d{2}/.test(date) && Number.isFinite(Date.parse(date)) ? date.slice(0, 10) : '',
      explicit: !!card.querySelector('[data-testid="explicit-label"],[aria-label="Explicit"]'),
      unavailable: card.matches('[aria-disabled="true"]') };
    budget -= JSON.stringify(value).length * 3;
    if (budget < 0) break;
    const count = occurrences.get(destination) ?? 0;
    occurrences.set(destination, count + 1);
    entries.push({ key: destination + ':' + count, value });
  }
  return entries;
}

// The desktop layout names each saved episode on its row and links only the podcast it is from.
function savedEpisodes(page: Element, owner: string) {
  const heading = clean(page.querySelector('[data-testid="entity-header"] h1')?.textContent);
  const entries: { key: string; value: Record<string, string | boolean> }[] = [];
  let budget = 36000;
  for (const node of page.querySelectorAll('[role="row"] [id^="listrow-title-"]')) {
    const id = /spotify:episode:([A-Za-z0-9]{22})$/.exec(node.id)?.[1];
    // The title itself is hidden from screen readers, because the row repeats it.
    const row = node.closest('[role="row"]');
    const title = clean(node.textContent);
    if (!id || !row || !title || !visible(row) || entries.some(entry => entry.key === '/episode/' + id + ':0')) continue;
    // A row that links a different episode than the one it names can stand for neither.
    if (Array.from(row.querySelectorAll<HTMLAnchorElement>('a[href]')).some(a => {
      const other = a.origin === origin ? route.exec(a.pathname) : null;
      return other?.[1] === 'episode' && !a.pathname.replace(/\/$/, '').endsWith('/' + id);
    })) continue;
    const show = Array.from(row.querySelectorAll<HTMLAnchorElement>('[id^="listrow-subtitle-"] a[href]'))
      .find(a => a.origin === origin && route.exec(a.pathname)?.[1] === 'show');
    const length = row.querySelector('[data-testid="episode-progress-not-played"]');
    const art = /^https:\/\/i\.scdn\.co\/image\/([a-f0-9]{40})$/.exec(row.querySelector<HTMLImageElement>('img')?.src ?? '')?.[1] ?? '';
    const value = { title, destination: '/episode/' + id, kind: 'episode', artist: clean(show?.textContent), art,
      venue: clean(length?.previousElementSibling?.textContent), time: clean(length?.textContent), activity: '', heading, queueGroup: '',
      byline: '', cover: '', details: '', creatorLink: '', albumLink: '', album: '', owned: false, current: false,
      profile: entries.length ? '' : '/user/' + owner, section: 'Your Library', source: 'library', duration: '', date: '',
      explicit: !!row.querySelector('[aria-label="Explicit"]'), unavailable: row.matches('[aria-disabled="true"]') };
    budget -= JSON.stringify(value).length * 3;
    if (budget < 0 || entries.length === 100) break;
    entries.push({ key: '/episode/' + id + ':0', value });
  }
  return entries;
}

// A playlist without songs, or Your Episodes without episodes, draws no list at all, only its name and a place to search.
// Spotify's own address on the page tells it apart from one that is still opening.
export function emptyPlaylist(doc: Document) {
  const saved = /^\/(?:intl-[a-z-]+\/)?collection\/episodes\/?$/.test(doc.location.pathname) &&
    doc.querySelector('[data-testid="your-episodes-page"]');
  if (saved) {
    // Spotify offers this link in place of the rows, and never beside them.
    const offer = saved.querySelector('a[href="/genre/podcasts-web"]');
    const heading = clean(saved.querySelector('[data-testid="entity-header"] h1')?.textContent);
    return offer && visible(offer) && heading && !saved.querySelector('[role="row"],[id^="listrow-title-"]')
      ? { empty: true, heading, byline: '' } : undefined;
  }
  if (/^\/(?:intl-[a-z-]+\/)?collection\/tracks\/?$/.test(doc.location.pathname)) {
    // Only Spotify's own count of none says so. A list without rows may still be opening.
    const main = doc.querySelector('main');
    const header = main?.querySelector('[data-testid="entity-header"]');
    const heading = clean(header?.querySelector('h1')?.textContent);
    const count = header?.querySelector('[data-testid="entity-track-count"]');
    return main && heading && count && visible(count) && /^0(?![\d.,])/.test(clean(count.textContent)) &&
      !main.querySelector('[role="row"],[data-testid="track-row"],[id^="listrow-title-"],a[href*="/track/"],[aria-busy="true"],[role="progressbar"]')
      ? { empty: true, heading, byline: '' } : undefined;
  }
  const id = /^\/(?:intl-[a-z-]+\/)?playlist\/([A-Za-z0-9]{22})\/?$/.exec(doc.location.pathname)?.[1];
  const page = id && doc.querySelector('[data-testid="playlist-page"][data-test-uri="spotify:playlist:' + id + '"]');
  if (!page || !visible(page) || Array.from(page.querySelectorAll('[data-testid="playlist-tracklist"],[data-testid="track-row"],[data-testid="tracklist-row"]'))
        // Suggestions sit below the list once Spotify has some. They are not in it.
        .some(row => !row.closest('[data-testid^="playlist-inline-curation"],[data-testid="recommended-track"]')) ||
      !page.querySelector('[data-testid="playlist-inline-curation-results"],[data-testid="recommended-track"]')) return;
  const header = page.querySelector('[data-testid="entity-header"]');
  const heading = clean(header?.querySelector('h1')?.textContent);
  if (!heading) return;
  return { empty: true, heading, byline: clean(header?.querySelector<HTMLElement>('a[data-testid="creator-link"]')?.innerText) };
}

let gaveUp: { picture: Element; text: string; since: number } | undefined;

/**
 * Whether Spotify's Home says that it could not be made: the page has loaded and stands around it, and in place of every
 * list there is one picture with two lines of text and nothing to press. The words can be in any language, so only what
 * the page is made of counts. "soon" until that has stayed for a second. It says nothing about who is signed in.
 */
export function homeFailed(doc: Document): 'no' | 'soon' | 'yes' {
  const found = () => {
    if (doc.location.origin !== origin || doc.readyState !== 'complete' || !/^\/(?:intl-[a-z-]+\/?)?$/.test(doc.location.pathname)) return;
    const mains = Array.from(doc.querySelectorAll('main,[role="main"]')).filter(visible);
    if (mains.length !== 1) return;
    const main = mains[0];
    if (main.querySelector('section,[role="grid"],[role="listbox"],[role="row"],[role="progressbar"],[aria-busy="true"],' +
      '[data-testid="infinite-scroll-list"],[data-testid="card-container"]')) return;
    const pictures = Array.from(main.querySelectorAll('svg[role="img"]')).filter(node => visible(node) &&
      !node.closest('a,button,[role="button"],nav,footer,header'));
    if (pictures.length !== 1) return;
    let block = pictures[0].parentElement;
    while (block && block !== main && !block.querySelector('p')) block = block.parentElement;
    if (!block || block === main || block.querySelector('a,button,[role="button"],input,h1,h2')) return;
    const lines = Array.from(block.querySelectorAll('p'));
    if (lines.length !== 2 || !lines.every(line => visible(line) && clean(line.textContent))) return;
    return { picture: pictures[0], text: lines.map(line => line.textContent).join('\n') };
  };
  const now = found();
  if (!now) { gaveUp = undefined; return 'no'; }
  if (gaveUp?.picture !== now.picture || gaveUp.text !== now.text) gaveUp = { ...now, since: Date.now() };
  return Date.now() - gaveUp.since < 1000 ? 'soon' : 'yes';
}

// Keep an offline preview in memory for this verified browser document only.
// No website controls, user profile paths or queue entries survive in the copy.
export function listPreview(rows: ReturnType<typeof visibleCollection>) {
  return rows.filter(({ value }) => !value.queueGroup && value.kind !== 'user' &&
    (value.source === 'library' || value.source === 'page')).map(({ value }, index) => ({
      key: 'offline-' + index, value: { offline: true, title: value.title, artist: value.artist, art: value.art, kind: value.kind,
        duration: value.duration, heading: value.heading, explicit: value.explicit },
    }));
}
