import { alive, closePopup, listEntries, menuEntries, openLists, openPopup, until, type Popup } from './popup.ts';

// Only the current document can resolve these opaque handles. A name, row number
// or recording ID alone cannot distinguish a second copy of the same song.
type Owner = (doc: Document) => string | false | null;
type Request = { name?: string; again?: boolean; token: string; target: string; submissionId: string; attemptId: string };
type Button = { element: Element; label: string };
type ListState = { root: Element; paths: string[] };
type Choice = Button & {
  key: string; token: string; path: string; title: string; scope: Element;
  edit?: { header: Element; input: HTMLInputElement; save?: Element };
  inverse: string; before?: ListState; after?: string[]; queue?: boolean;
  /** Reached through the item's own menu, which has to be open to press it. */
  menu?: boolean;
  /** Puts the item in this playlist of the person's. */
  list?: string;
  /** The control's own row or page names the item, by its address rather than by its title. */
  exact?: boolean;
  /** Shown as a state only. Its own entry is in the menu. */
  shut?: boolean;
};

const site = 'https://open.spotify.com';
const rowSelector = '[data-testid="track-row"],[role="row"],[data-testid="card-container"],[data-testid="listrow"]';
const disabled = '[hidden],[inert],[aria-hidden="true"],[disabled],[aria-disabled="true"]';
const pairs = [
  ['Save to Your Library', 'Remove from Your Library'],
  ['Add to Liked Songs', 'Remove from Liked Songs'],
  ['Save to Your Episodes', 'Remove from Your Episodes'],
  ['Make collaborator', 'Remove as collaborator'], ['Pin folder', 'Unpin folder'],
  ['Follow', 'Unfollow'], ['Pin', 'Unpin'], ['Pin playlist', 'Unpin playlist'],
  ['Make public', 'Make private'], ['Mark as played', 'Mark as unplayed'],
  ['Exclude from your taste profile', 'Include in your taste profile'],
  ['Turn on notifications', 'Turn off notifications'], ['Hide song', 'Unhide song'],
  ["Don't play this artist", 'Allow to play this artist'],
] as const;
const clean = (s?: string | null) => s?.trim().replace(/\s+/g, ' ').slice(0, 160) ?? '';
const drawn = (e: Element) => !e.closest(disabled) && Array.from(e.getClientRects()).some(r => r.width > 0 && r.height > 0);
const unique = <T>(xs: T[]) => xs.length === 1 ? xs[0] : undefined;
const normalize = (path: string) => path.replace(/^\/intl-[a-z-]+\//, '/').replace(/\/$/, '');
function pathOf(a: HTMLAnchorElement) {
  if (a.origin !== site || a.username || a.password || !drawn(a)) return '';
  const path = normalize(a.pathname);
  return /^\/(?:(?:track|episode|show|artist|album|playlist|folder)\/[a-zA-Z0-9]{22}|user\/[a-zA-Z0-9_.-]{1,128})$/.test(path)
    && !path.endsWith('/..') && !path.endsWith('/.') ? path : '';
}

function buttons(scope: Element): Button[] {
  return Array.from(scope.querySelectorAll('button,[role="button"],[role="menuitem"]')).filter(e =>
    drawn(e) && (!e.closest(rowSelector) || e.closest(rowSelector) === scope)
  ).map(element => ({ element, label: clean(element.getAttribute('aria-label') || element.textContent) }));
}

function primary(row: Element) {
  const links = Array.from(row.querySelectorAll<HTMLAnchorElement>('a[href]')).filter(a => pathOf(a));
  const tracks = links.filter(a => /^\/(track|episode)\//.test(pathOf(a)));
  const candidates = tracks.length ? tracks : links.filter(a => !a.matches('[data-testid="creator-link"]'));
  if (new Set(candidates.map(pathOf)).size !== 1) return;
  const anchor = candidates.find(a => clean(a.innerText || a.getAttribute('aria-label')));
  // A saved episode's row links only its podcast. The row's buttons change the episode, so it must not stand for the podcast.
  const named = /spotify:(track|episode|show|artist|album|playlist):([a-zA-Z0-9]{22})$/.exec(row.querySelector('[id^="listrow-title-"]')?.id ?? '');
  if (anchor && named && pathOf(anchor) !== '/' + named[1] + '/' + named[2]) return;
  if (anchor) return { path: pathOf(anchor), title: clean(anchor.innerText || anchor.getAttribute('aria-label')) };
}

// A virtualized or partly hidden list cannot prove absence or order.
export function completeList(root: Element): ListState | undefined {
  const count = root.getAttribute('aria-rowcount');
  if (!count || !/^\d{1,3}$/.test(count)) return;
  const rows = Array.from(root.querySelectorAll('[role="row"]'));
  if (rows.length !== Number(count) || rows.length > 101 || !drawn(root)) return;
  const paths = [];
  for (const [i, row] of rows.entries()) {
    if (!drawn(row) || row.getAttribute('aria-rowindex') !== String(i + 1)) return;
    if (!i && row.querySelector('[role="columnheader"]')) continue;
    const item = primary(row);
    if (!item || !/^\/(track|episode)\//.test(item.path)) return;
    paths.push(item.path);
  }
  return { root, paths };
}

const handles = new WeakMap<Element, { stamp: string; token: string }>();
const nodeIds = new WeakMap<Element, string>();
function nodeId(element?: Element) {
  if (!element) return '';
  if (!nodeIds.has(element)) nodeIds.set(element, crypto.randomUUID());
  return nodeIds.get(element)!;
}
function handle(element: Element, stamp: string) {
  const old = handles.get(element);
  if (old?.stamp === stamp) return old.token;
  const token = crypto.randomUUID();
  handles.set(element, { stamp, token });
  return token;
}

function grid(doc: Document, queue: boolean) {
  const selector = queue ? '[data-testid="queue-tracklist"]' : '[data-testid="playlist-tracklist"]';
  const container = unique(Array.from(doc.querySelectorAll(selector)).filter(drawn));
  if (!container || (queue && !/^(?:Next in queue|Added to queue)$/i.test(clean(container.getAttribute('aria-label'))))) return;
  const root = container.hasAttribute('aria-rowcount') ? container :
    unique(Array.from(container.querySelectorAll('[aria-rowcount]')).filter(drawn));
  return root && completeList(root);
}

// Spotify names no address on some pages, and keeps the last page on screen for a moment after the
// address changes. Such a page counts once its heading has changed with the address, and has settled.
const settled = 700;
let shown: { path: string; header: Element; title: string; since: number; stale: boolean } | undefined;
function current(path: string, header: Element, title: string) {
  if (shown?.path !== path) {
    const stale = !!shown && shown.header === header && shown.title === title;
    shown = { path, header, title, since: Date.now(), stale };
  } else if (shown.header !== header || shown.title !== title) {
    shown = { path, header, title, since: Date.now(), stale: false };
  }
  return !shown.stale && Date.now() - shown.since >= settled;
}
/** Whether a page still has to settle before its own controls can be offered. */
export const settling = () => !!shown && !shown.stale && Date.now() - shown.since < settled;

function live(doc: Document, page: string, header: Element, title: string) {
  const bar = unique(Array.from(doc.querySelectorAll('main [data-testid="action-bar-row"]')).filter(e =>
    e.matches('[data-testid="action-bar-row"]') && drawn(e)));
  if (!bar) return;
  const uri = bar.closest('[data-test-uri]')?.getAttribute('data-test-uri');
  if (uri) return uri === 'spotify:' + page.slice(1).replace('/', ':') ? bar : undefined;
  const more = bar.closest('[data-testid="track-page"]')?.querySelector<HTMLAnchorElement>('a[href$="/more-like-this"]');
  if (more && normalize(more.pathname) !== page + '/more-like-this') return;
  return current(page, header, title) ? bar : undefined;
}

/** Whether the page itself names the item its own controls change, rather than only the address doing so. */
function named(page: string, header: Element, bar?: Element) {
  const uri = 'spotify:' + page.slice(1).replace('/', ':');
  const more = bar?.closest('[data-testid="track-page"]')?.querySelector<HTMLAnchorElement>('a[href$="/more-like-this"]');
  return bar?.closest('[data-test-uri]')?.getAttribute('data-test-uri') === uri || header.getAttribute('data-uri') === uri ||
    !!more && normalize(more.pathname) === page + '/more-like-this';
}

function entity(doc: Document, owner: string) {
  const page = normalize(doc.location.pathname);
  const headers = Array.from(doc.querySelectorAll('main [data-testid="entity-header"]')).filter(drawn);
  const header = unique(headers);
  const creators = header && Array.from(header.querySelectorAll<HTMLAnchorElement>('a[data-testid="creator-link"]')).filter(drawn);
  const creator = creators && unique(creators);
  const label = unique(Array.from(doc.querySelectorAll('main [data-testid="action-bar-row"] [data-testid="more-button"]')).filter(e =>
    e.matches('[data-testid="more-button"]') && drawn(e)))?.getAttribute('aria-label');
  // An artist's page has no heading, but its menu button names the artist.
  const title = clean(header?.querySelector('h1')?.textContent) || clean(/^More options for (.+)$/.exec(label ?? '')?.[1]);
  // A route may change before the previous page unmounts. Match a site link
  // or URI in this header as well as the address before granting owner edits.
  const bar = header && title ? live(doc, page, header, title) : undefined;
  const bound = header && title && (bar || header.getAttribute('data-uri') === 'spotify:' + page.slice(1).replace('/', ':') ||
    Array.from(header.querySelectorAll<HTMLAnchorElement>('a[href]')).some(a => pathOf(a) === page));
  const owned = !!(bound && /^\/playlist\/[a-zA-Z0-9]{22}$/.test(page) && creator && pathOf(creator) === '/user/' + owner);
  return { page, header, bound, owned, title, bar };
}

function privateSession(doc: Document, owner: string): Choice | undefined {
  const widget = unique(Array.from(doc.querySelectorAll(
    'button[data-testid="user-widget-link"][aria-expanded="true"][aria-controls]')).filter(drawn));
  const menuId = widget?.getAttribute('aria-controls');
  if (!menuId) return;
  const scope = doc.getElementById(menuId);
  if (!scope || !scope.matches('[role="menu"]') || !drawn(scope)) return;
  const element = unique(Array.from(scope.querySelectorAll('[role="menuitemcheckbox"],[role="switch"]'))
    .filter(e => drawn(e) && clean(e.getAttribute('aria-label') || e.textContent) === 'Private session'));
  const state = element?.getAttribute('aria-checked');
  if (!element || (state !== 'true' && state !== 'false')) return;
  const start = 'Start private session';
  const end = 'End private session';
  return { element, scope, key: 'Private session', path: '/settings', title: 'Listening privacy',
    label: state === 'true' ? end : start, inverse: state === 'true' ? start : end,
    token: handle(element, JSON.stringify([owner, doc.location.href, nodeId(scope), state])) };
}

function dialogs(doc: Document) {
  return Array.from(doc.querySelectorAll('[role="dialog"]')).filter(node => node.matches('[role="dialog"]') && drawn(node));
}

function nameEditor(doc: Document, owner: string, scope: Element): Choice | undefined {
  const { page, header, bound, owned, title } = entity(doc, owner);
  if (!bound || !header || (!owned && page !== '/user/' + owner) ||
      header.querySelector('h1')?.textContent?.trim() !== title || title.length > 100) return;
  const uri = scope.getAttribute('data-uri');
  if (uri ? uri !== 'spotify:' + page.slice(1).replace('/', ':') :
      !scope.id || doc.getElementById(scope.id) !== scope ||
      !unique(buttons(header).filter(b => /^(Edit details|Edit profile|Name & details)$/i.test(b.label) &&
        b.element.getAttribute('aria-controls') === scope.id))) return;
  const label = clean(scope.getAttribute('aria-label') || scope.querySelector('h2')?.textContent);
  if (!(owned ? /^(Edit details|Edit playlist|Name & details|Rename playlist)$/i : /^(Edit profile|Profile details|Edit display name)$/i).test(label)) return;
  const input = unique(Array.from(scope.querySelectorAll<HTMLInputElement>('input')).filter(e =>
    e.type === 'text' && !e.readOnly && drawn(e) && /^(Name|Display name|Playlist name|Add a name)$/i.test(
      clean(e.getAttribute('aria-label') || e.placeholder))));
  if (!input || input.getAttribute('aria-invalid') === 'true' || !input.validity.valid ||
      scope.querySelector('[role="alert"],[aria-invalid="true"]')) return;
  // A combined form can also change a photo, description or privacy.
  // In that case fill only the name and leave Save to the listener.
  const controls = buttons(scope);
  const onlyName = scope.querySelectorAll('input,textarea,select,[contenteditable="true"],[role="switch"],[role="checkbox"],img').length === 1 &&
    controls.every(b => /^(Save|Cancel|Close)$/i.test(b.label));
  const save = onlyName ? unique(controls.filter(b => b.label === 'Save'))?.element : undefined;
  const key = owned ? 'playlist name' : 'display name';
  return {element: input, scope, path: page, title, key, inverse: '', edit: {header, input, save},
    label: (save ? 'Change ' : 'Draft ') + key,
    token: handle(input, JSON.stringify([owner, doc.location.href, page, title, nodeId(header), nodeId(scope), nodeId(save)]))};
}

const synonyms: Record<string, string> = {
  'Add to Your Library': 'Save to Your Library', 'Add to Your Episodes': 'Save to Your Episodes',
};
// In one of the person's lists, though Spotify does not say here which.
export const kept = 'In your lists';
const adds = ['Add to Liked Songs', 'Save to Your Episodes'];
function labelled(button: Button, path: string): Button {
  const label = synonyms[button.label] ?? button.label;
  const checked = button.element.getAttribute('aria-checked') === 'true';
  if (label === 'Following') return { ...button, label: 'Unfollow' };
  if (label === 'Add to playlist' && checked && /^\/(?:track|episode)\//.test(path)) return { ...button, label: kept };
  return { ...button, label };
}

// Spotify answers this one with a notice. Its menu keeps the old wording until the page loads again,
// so the entry is left out from then on, and no undo is offered that would ask for the same thing twice.
const taste = /^(Exclude from|Include in) your taste profile$/;
const tasted = new WeakMap<Document, Set<string>>();

type Open = Popup & { owner: string; href: string; path: string; title: string; scope: Element };
const holds = (popup: Open | undefined, doc: Document, owner: string): popup is Open =>
  !!popup && popup.owner === owner && popup.href === doc.location.href && drawn(popup.scope) && alive(popup);

/** The row or page heading that stands for this item, when there is exactly one on the page. */
function subject(doc: Document, owner: string, path: string) {
  const { page, bound, title, bar } = entity(doc, owner);
  if (page === path) return bound && bar ? { path, title, scope: bar } : undefined;
  const rows = Array.from(doc.querySelectorAll(rowSelector)).slice(0, 160).filter(scope => drawn(scope) &&
    !scope.querySelector(rowSelector) && scope.closest('main,[role="main"]') && !scope.closest('nav,footer,[role="dialog"]'));
  const scope = unique(rows.filter(row => primary(row)?.path === path));
  return scope && { path, title: primary(scope)!.title, scope };
}
const openerOf = (scope: Element) => unique(Array.from(scope.querySelectorAll<HTMLElement>('[data-testid="more-button"]')).filter(drawn));

function scan(doc: Document, owner: string, popup?: Open) {
  if (doc.defaultView?.navigator.onLine === false) return [];
  const { page, header, bound, owned, title, bar } = entity(doc, owner);
  const top = bar ?? header;
  const sure = !!header && named(page, header, bar);
  const open = dialogs(doc);
  if (open.length) {
    const edit = open.length === 1 && nameEditor(doc, owner, open[0]);
    return edit && edit.edit?.input.value === edit.title ? [edit] : [];
  }
  const privacy = privateSession(doc, owner);
  const choices: Choice[] = privacy ? [privacy] : [];
  const playlist = owned ? grid(doc, false) : undefined;
  const queue = grid(doc, true);
  const rows = Array.from(doc.querySelectorAll(rowSelector));
  const candidates = rows.slice(0, 160).flatMap(scope => {
    if (!drawn(scope) || scope.querySelector(rowSelector) || scope.closest('nav,footer,[role="dialog"]') ||
        !scope.closest('main,[role="main"],[data-testid="queue-tracklist"],[data-testid="your-library"]')) return [];
    const item = primary(scope);
    return item ? [{ ...item, scope }] : [];
  });
  if (bound && top && /^\/(?:(?:playlist|album|show|artist|episode|track)\/[a-zA-Z0-9]{22}|user\/[a-zA-Z0-9_.-]{1,128})$/.test(page)) {
    candidates.unshift({ path: page, title, scope: top });
  }
  for (const { scope, path, title } of candidates) {
    if (choices.length >= 100) break;
    if (scope !== top && candidates.some(x => x.path === path && x.scope !== scope && x.scope !== top &&
        !!queue?.root.contains(x.scope) === !!queue?.root.contains(scope))) continue;
    const controls = buttons(scope).map(b => labelled(b, path));
    const inline = !!scope.closest('[data-testid="playlist-inline-curation-loaded-results"]');
    const inQueue = !!queue?.root.contains(scope);
    const inPlaylist = !!playlist?.root.contains(scope);
    function add(button: Button, key: string, inverse = '', before?: ListState, after?: string[], queue = false) {
      const stamp = JSON.stringify([owner, doc.location.href, path, title, key, button.label,
        nodeId(scope), nodeId(before?.root), before?.paths]);
      choices.push({ ...button, key, scope, token: handle(button.element, stamp), path, title, inverse, before, after, queue,
        exact: scope !== top || sure });
    }
    for (const [yes, no] of pairs) {
      const button = unique(controls.filter(b => b.label === yes || b.label === no));
      if (!button || inline || inQueue) continue;
      if (yes === 'Make collaborator' && (!owned || !path.startsWith('/user/') || path === '/user/' + owner ||
          !scope.closest('[data-testid="playlist-collaborators"]'))) continue;
      if (yes === 'Pin folder' && !path.startsWith('/folder/')) continue;
      if (yes === 'Make public' && (!owned || scope !== top)) continue;
      if (yes === 'Follow' && (!/^\/(artist|show|user)\//.test(path) || path === '/user/' + owner)) continue;
      if ((yes === 'Mark as played' || yes === 'Save to Your Episodes') && !path.startsWith('/episode/')) continue;
      if (yes === 'Add to Liked Songs' && !path.startsWith('/track/')) continue;
      add(button, yes, button.label === yes ? no : yes);
    }
    const mark = unique(controls.filter(b => b.label === kept));
    if (mark && !inline && !inQueue) {
      add(mark, path.startsWith('/track/') ? adds[0] : adds[1]);
      choices[choices.length - 1].shut = true;
    }
    if (!/^\/(?:track|episode)\//.test(path)) continue;
    const only = (label: string) => unique(controls.filter(b => b.label === label));
    const moves = (list: ListState, isQueue: boolean) => {
      const index = list.paths.indexOf(path);
      if (index < 0 || index !== list.paths.lastIndexOf(path)) return;
      for (const [label, step] of [['Move up', -1], ['Move down', 1]] as const) {
        const move = only(label);
        if (!move || !list.paths[index + step]) continue;
        const order = list.paths.slice();
        [order[index], order[index + step]] = [order[index + step], path];
        add(move, (isQueue ? 'Queue ' : 'Playlist ') + label, '', list, order, isQueue);
      }
    };
    if (playlist && (inline || inPlaylist)) {
      if (inPlaylist && !inline) moves(playlist, false);
      const button = only(inline ? 'Add' : 'Remove from this playlist');
      const count = playlist.paths.filter(x => x === path).length;
      if (button && count === (inline ? 0 : 1)) {
        add(button, 'Playlist', '', playlist, inline ? [...playlist.paths, path] : playlist.paths.filter(x => x !== path));
      }
    }
    if (queue && !inline) {
      const button = only(inQueue ? 'Remove from queue' : 'Add to queue');
      if (button && queue.paths.filter(x => x === path).length === (inQueue ? 1 : 0)) {
        add(button, 'Queue', '', queue, inQueue ? queue.paths.filter(x => x !== path) : [...queue.paths, path], true);
      }
      if (inQueue) moves(queue, true);
    }
  }
  if (queue?.paths.length) {
    const clear = unique(buttons(queue.root).filter(b => b.label === 'Clear queue'));
    if (clear) choices.push({ ...clear, key: 'Queue', scope: queue.root, path: '/queue', title: 'Added to queue',
      token: handle(clear.element, JSON.stringify([owner, doc.location.href, nodeId(queue.root), queue.paths])), inverse: '',
      before: queue, after: [], queue: true });
  }
  if (holds(popup, doc, owner) && candidates.some(c => c.scope === popup.scope && c.path === popup.path)) {
    const { path, scope } = popup;
    const list = scope !== top && owned ? scope.closest('[data-testid="playlist-tracklist"]') : null;
    const put = (button: Button, key: string, inverse: string, more: Partial<Choice> = {}) => choices.push({
      ...button, key, inverse, path, title: popup.title, scope, menu: true, ...more,
      token: handle(button.element, JSON.stringify([owner, popup.href, path, popup.title, key, button.label, nodeId(scope), nodeId(popup.root)])) });
    const found = menuEntries(popup).map(b => ({ ...b, label: synonyms[b.label] ?? b.label }));
    for (const [yes, no] of pairs) {
      const button = unique(found.filter(b => b.label === yes || b.label === no));
      if (!button || (yes === 'Make public' && (!owned || scope !== top))) continue;
      if (yes === 'Follow' && path === '/user/' + owner) continue;
      if (taste.test(yes) && tasted.get(doc)?.has(path)) continue;
      // The entry in the menu says more than the mark beside the title.
      const mark = choices.findIndex(c => c.key === yes && c.path === path);
      if (mark >= 0 && !choices[mark].shut) continue;
      if (mark >= 0) choices.splice(mark, 1);
      put(button, yes, taste.test(yes) ? '' : button.label === yes ? no : yes);
    }
    const out = list && unique(found.filter(b => b.label === 'Remove from this playlist'));
    if (out && !choices.some(c => c.key === 'Playlist' && c.path === path)) put(out, 'Playlist', '');
    listEntries(popup).forEach((entry, i) => put({ ...entry, label: 'Add to playlist' }, 'List ' + i, '', { list: entry.label }));
  }
  return choices.filter(c => choices.filter(x => x.key === c.key && x.path === c.path).length === 1);
}

export function locator(element: Element) {
  const parts: string[] = [];
  for (let e: Element | null = element; e?.parentElement; e = e.parentElement) {
    parts.unshift(':nth-child(' + (Array.prototype.indexOf.call(e.parentElement.children, e) + 1) + ')');
  }
  return 'html > ' + parts.join(' > ');
}

export function actionReader(ownerOf: Owner) {
  let revision = 1;
  let pending: { request: Request; matches: () => boolean } | undefined;
  let popup: Open | undefined;
  /** What Spotify answered instead of making the last change. */
  let answer = '';
  function options(doc: Document) {
    const owner = ownerOf(doc);
    if (!owner) return [];
    const result = [];
    let budget = 36000;
    for (const { path, title, label, inverse, token, menu = false, list = '', exact = false } of scan(doc, owner, popup)) {
      const item = { path, title, label: label === 'Add' ? 'Add to this playlist' : label, inverse, token, menu, list, exact };
      budget -= JSON.stringify(item).length * 3;
      if (budget < 0 || result.length >= 100) break;
      result.push(item);
    }
    return result;
  }
  function plan({ document: doc }: { document: Document }, args: Request) {
    const owner = ownerOf(doc);
    const href = doc.location.href;
    const choice = owner && unique(scan(doc, owner, popup).filter(c => c.token === args.token));
    if (!choice || choice.shut || !owner || !args.submissionId || !args.attemptId || !args.target) throw Error('Action unavailable');
    if (choice.edit) {
      const name = args.name;
      const {header, input, save} = choice.edit;
      if (typeof name !== 'string' || !name || name !== clean(name) || name === choice.title ||
          /[\u0000-\u001f\u007f]/.test(name) || name.length > 100 ||
          (input.maxLength >= 0 && name.length > input.maxLength)) throw Error('Invalid name');
      const current = () => doc.location.href === href && ownerOf(doc) === owner && doc.defaultView?.navigator.onLine !== false;
      const sameEditor = (draftFilled = false) => {
        if (!current() || unique(dialogs(doc)) !== choice.scope) return false;
        const next = nameEditor(doc, owner, choice.scope);
        if (!next || next.title !== choice.title || next.path !== choice.path ||
            next.edit?.input !== input || next.edit.header !== header) return false;
        // Filling a draft can enable Save. Never add a click to the plan.
        return draftFilled || (next.token === choice.token && next.edit.save === save);
      };
      const matches = () => {
        if (!save) return sameEditor(true) && input.value === name;
        if (!current() || dialogs(doc).length) return false;
        const after = entity(doc, owner);
        return !!after.bound && after.page === choice.path && (after.owned || after.page === '/user/' + owner) &&
          after.header?.querySelector('h1')?.textContent?.trim() === name;
      };
      const steps = [{op: 'fill', target: {css: locator(input)}, value: name},
        ...(save ? [{op: 'click', input: 'trusted', target: {css: locator(save)}}] : [])];
      return {
        steps,
        guard(element: Element | null, completed: number) {
          if (!sameEditor() || !drawn(header)) return false;
          if (completed === 0) {
            if (element !== input || input.value !== choice.title) return false;
          } else if (completed !== 1 || !save || element !== save || input.value !== name) return false;
          if (!save || completed === 1) pending = {request: args, matches};
          return true;
        },
        until: matches, deadlineMs: 6000,
      };
    }
    if (args.name !== undefined) throw Error('Unexpected name');
    if (choice.menu && popup) return pressEntry(doc, owner, choice, popup, args);
    const same = () => doc.location.href === href && ownerOf(doc) === owner && drawn(choice.scope);
    const matches = () => {
      if (doc.location.href !== href || ownerOf(doc) !== owner) return false;
      if (choice.before) {
        if (!choice.queue && !entity(doc, owner).owned) return false;
        const next = grid(doc, !!choice.queue);
        return next?.root === choice.before.root && JSON.stringify(next.paths) === JSON.stringify(choice.after);
      }
      return same() && scan(doc, owner).some(c => c.scope === choice.scope && c.path === choice.path &&
        c.title === choice.title && c.key === choice.key && (c.label === choice.inverse || (adds.includes(choice.label) && !!c.shut)));
    };
    return {
      steps: [{ op: 'click', input: 'trusted', target: { css: locator(choice.element) } }],
      guard(element: Element | null) {
        if (!same() || element !== choice.element || !scan(doc, owner).some(c =>
          c.scope === choice.scope && c.token === args.token && c.before?.root === choice.before?.root)) return false;
        pending = { request: args, matches };
        return true;
      },
      until: matches, deadlineMs: 4500,
    };
  }
  /** Presses one entry of the open menu, then lets Spotify's own page say what became of it. */
  function pressEntry(doc: Document, owner: string, choice: Choice, from: Open, args: Request) {
    const { scope, path, key } = choice;
    const rows = scope.closest('[aria-rowcount]');
    const count = Number(rows?.getAttribute('aria-rowcount'));
    const here = () => doc.location.href === from.href && ownerOf(doc) === owner;
    const alerts = () => Array.from(doc.querySelectorAll('[role="alert"]')).filter(drawn);
    const doubled = () => unique(dialogs(doc).filter(d => clean(d.getAttribute('aria-label')) === 'Already added'));
    const inList = !!choice.list;
    const again = inList && args.again === true;
    let before: Element[] = [];
    let done = false;
    answer = '';
    // Leaving the list the row was in. Its last row takes the whole list with it.
    const left = () => !!rows && count > 1 && !(drawn(scope) && primary(scope)?.path === path) &&
      (count === 2 ? !drawn(rows) || !rows.isConnected : rows.isConnected && Number(rows.getAttribute('aria-rowcount')) === count - 1);
    async function look() {
      if (inList) {
        const text = 'Added to ' + choice.list;
        await until(() => {
          if (!here()) return true;
          if (alerts().some(a => !before.includes(a) && clean(a.textContent) === text)) return done = true;
          const ask = again ? undefined : doubled();
          const no = ask && unique(buttons(ask).filter(b => b.label === "Don't add"));
          if (!no) return false;
          (no.element as HTMLElement).click();
          answer = 'already';
          return done = true;
        }, 5000);
        return;
      }
      if (taste.test(choice.label)) {
        const text = choice.label.startsWith('Exclude') ? /^Listening to this \w+ will have less impact on your taste profile/ :
          /^Listening to this \w+ will impact your taste profile/;
        await until(() => !here() || (done = alerts().some(a => !before.includes(a) && text.test(clean(a.textContent)))), 5000);
        if (done) tasted.set(doc, (tasted.get(doc) ?? new Set<string>()).add(path));
        return;
      }
      await until(() => !alive(from), 2000);
      for (let turn = 0; turn < 3 && here() && !done; turn++) {
        if (await until(() => !here() || left() || scan(doc, owner).some(c => c.scope === scope && c.path === path &&
            c.key === key && !!choice.inverse && c.label === choice.inverse), 700)) { done = here(); return; }
        const opener = drawn(scope) ? openerOf(scope) : undefined;
        const menu = choice.inverse && opener && await openPopup(opener);
        if (!menu) continue;
        done = here() && subject(doc, owner, path)?.scope === scope &&
          menuEntries(menu).some(e => (synonyms[e.label] ?? e.label) === choice.inverse);
        await closePopup(menu);
      }
    }
    const matches = () => done && here();
    const confirm = { op: 'click', target: { css: '[role="dialog"][aria-label="Already added"] button', text: 'Add anyway', exact: true }, timeoutMs: 3000 };
    return {
      steps: [{ op: 'click', target: { css: locator(choice.element) } }, ...(again ? [confirm] : [])],
      guard(element: Element | null, completed = 0) {
        if (!here()) return false;
        if (completed) return again && !!element && doubled()?.contains(element) === true;
        if (element !== choice.element || popup !== from ||
            !scan(doc, owner, from).some(c => c.scope === scope && c.token === args.token)) return false;
        before = alerts();
        pending = { request: args, matches };
        void look();
        return true;
      },
      until: matches, deadlineMs: 9000,
    };
  }

  /** Opens the menu of one item, or the list of playlists in it. Ends whatever menu was open before. */
  async function menu(input: { path?: string; lists?: boolean }, doc: Document) {
    const owner = ownerOf(doc);
    const path = input?.path;
    const old = popup;
    if (path && input.lists && old && !old.lists && owner && holds(old, doc, owner) && old.path === path && await openLists(old)) {
      return { state: 'open', lists: true };
    }
    popup = undefined;
    if (old) await closePopup(old);
    if (!path) return { state: 'closed', answer };
    if (!owner || dialogs(doc).length) return { state: 'busy' };
    const found = await until(() => subject(doc, owner, path), 1500);
    const opener = found && openerOf(found.scope);
    if (!found || !opener) return { state: 'none' };
    const href = doc.location.href;
    const next = await openPopup(opener);
    if (!next) return { state: 'none' };
    const ready = !input.lists || await openLists(next);
    if (!ready || doc.location.href !== href || ownerOf(doc) !== owner || subject(doc, owner, path)?.scope !== found.scope) {
      await closePopup(next);
      return { state: 'none' };
    }
    popup = { ...next, ...found, owner, href };
    const labels = menuEntries(popup).map(e => e.label);
    return { state: 'open', lists: labels.includes('Add to playlist') };
  }
  let line: Promise<unknown> = Promise.resolve();
  /** One request at a time, so two sheets never read one menu. */
  function itemMenu(input: { path?: string; lists?: boolean }, doc: Document) {
    const turn = line.then(() => menu(input, doc)).catch(() => ({ state: 'none' }));
    line = turn;
    return turn;
  }

  function evidence(_doc: Document, input?: unknown) {
    const request = input as Request | undefined;
    if (pending && request?.submissionId === pending.request.submissionId &&
        request.attemptId === pending.request.attemptId && request.target === pending.request.target && pending.matches()) {
      pending = undefined;
      return { revision: String(++revision), target: request.target, submissionId: request.submissionId,
        attemptId: request.attemptId, accepted: true };
    }
    return { revision: String(revision) };
  }
  return { options, plan, evidence, itemMenu, settling };
}
