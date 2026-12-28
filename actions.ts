// Only the current document can resolve these opaque handles. A name, row number
// or recording ID alone cannot distinguish a second copy of the same song.
type Owner = (doc: Document) => string | false | null;
type Request = { name?: string; token: string; target: string; submissionId: string; attemptId: string };
type Button = { element: Element; label: string };
type ListState = { root: Element; paths: string[] };
type Choice = Button & {
  key: string; token: string; path: string; title: string; scope: Element;
  edit?: { header: Element; input: HTMLInputElement; save?: Element };
  inverse: string; before?: ListState; after?: string[]; queue?: boolean;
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

function entity(doc: Document, owner: string) {
  const page = normalize(doc.location.pathname);
  const headers = Array.from(doc.querySelectorAll('main [data-testid="entity-header"]')).filter(drawn);
  const header = unique(headers);
  const creators = header && Array.from(header.querySelectorAll<HTMLAnchorElement>('a[data-testid="creator-link"]')).filter(drawn);
  const creator = creators && unique(creators);
  const title = clean(header?.querySelector('h1')?.textContent);
  // A route may change before the previous page unmounts. Match a site link
  // or URI in this header as well as the address before granting owner edits.
  const bound = header && title && (header.getAttribute('data-uri') === 'spotify:' + page.slice(1).replace('/', ':') ||
    Array.from(header.querySelectorAll<HTMLAnchorElement>('a[href]')).some(a => pathOf(a) === page));
  const owned = !!(bound && /^\/playlist\/[a-zA-Z0-9]{22}$/.test(page) && creator && pathOf(creator) === '/user/' + owner);
  return { page, header, bound, owned, title };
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

function scan(doc: Document, owner: string) {
  if (doc.defaultView?.navigator.onLine === false) return [];
  const { page, header, bound, owned, title } = entity(doc, owner);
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
  if (bound && header && /^\/(?:(?:playlist|album|show|artist|episode|track)\/[a-zA-Z0-9]{22}|user\/[a-zA-Z0-9_.-]{1,128})$/.test(page)) {
    candidates.unshift({ path: page, title, scope: header });
  }
  for (const { scope, path, title } of candidates) {
    if (choices.length >= 100) break;
    if (scope !== header && candidates.some(x => x.path === path && x.scope !== scope && x.scope !== header &&
        !!queue?.root.contains(x.scope) === !!queue?.root.contains(scope))) continue;
    const controls = buttons(scope);
    const inline = !!scope.closest('[data-testid="playlist-inline-curation-loaded-results"]');
    const inQueue = !!queue?.root.contains(scope);
    const inPlaylist = !!playlist?.root.contains(scope);
    function add(button: Button, key: string, inverse = '', before?: ListState, after?: string[], queue = false) {
      const stamp = JSON.stringify([owner, doc.location.href, path, title, key, button.label,
        nodeId(scope), nodeId(before?.root), before?.paths]);
      choices.push({ ...button, key, scope, token: handle(button.element, stamp), path, title, inverse, before, after, queue });
    }
    for (const [yes, no] of pairs) {
      const button = unique(controls.filter(b => b.label === yes || b.label === no));
      if (!button || inline || inQueue) continue;
      if (yes === 'Make collaborator' && (!owned || !path.startsWith('/user/') || path === '/user/' + owner ||
          !scope.closest('[data-testid="playlist-collaborators"]'))) continue;
      if (yes === 'Pin folder' && !path.startsWith('/folder/')) continue;
      if (yes === 'Make public' && (!owned || scope !== header)) continue;
      if (yes === 'Follow' && (!/^\/(artist|show|user)\//.test(path) || path === '/user/' + owner)) continue;
      if ((yes === 'Mark as played' || yes === 'Save to Your Episodes') && !path.startsWith('/episode/')) continue;
      if (yes === 'Add to Liked Songs' && !path.startsWith('/track/')) continue;
      add(button, yes, button.label === yes ? no : yes);
    }
    if (!/^\/(?:track|episode)\//.test(path)) continue;
    const named = (label: string) => unique(controls.filter(b => b.label === label));
    const moves = (list: ListState, isQueue: boolean) => {
      const index = list.paths.indexOf(path);
      if (index < 0 || index !== list.paths.lastIndexOf(path)) return;
      for (const [label, step] of [['Move up', -1], ['Move down', 1]] as const) {
        const move = named(label);
        if (!move || !list.paths[index + step]) continue;
        const order = list.paths.slice();
        [order[index], order[index + step]] = [order[index + step], path];
        add(move, (isQueue ? 'Queue ' : 'Playlist ') + label, '', list, order, isQueue);
      }
    };
    if (playlist && (inline || inPlaylist)) {
      if (inPlaylist && !inline) moves(playlist, false);
      const button = named(inline ? 'Add' : 'Remove from this playlist');
      const count = playlist.paths.filter(x => x === path).length;
      if (button && count === (inline ? 0 : 1)) {
        add(button, 'Playlist', '', playlist, inline ? [...playlist.paths, path] : playlist.paths.filter(x => x !== path));
      }
    }
    if (queue && !inline) {
      const button = named(inQueue ? 'Remove from queue' : 'Add to queue');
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
  function options(doc: Document) {
    const owner = ownerOf(doc);
    if (!owner) return [];
    const result = [];
    let budget = 36000;
    for (const { path, title, label, inverse, token } of scan(doc, owner)) {
      const item = { path, title, label: label === 'Add' ? 'Add to this playlist' : label, inverse, token };
      budget -= JSON.stringify(item).length * 3;
      if (budget < 0 || result.length >= 100) break;
      result.push(item);
    }
    return result;
  }
  function plan({ document: doc }: { document: Document }, args: Request) {
    const owner = ownerOf(doc);
    const href = doc.location.href;
    const choice = owner && unique(scan(doc, owner).filter(c => c.token === args.token));
    if (!choice || !owner || !args.submissionId || !args.attemptId || !args.target) throw Error('Action unavailable');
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
    const same = () => doc.location.href === href && ownerOf(doc) === owner && drawn(choice.scope);
    const matches = () => {
      if (doc.location.href !== href || ownerOf(doc) !== owner) return false;
      if (choice.before) {
        if (!choice.queue && !entity(doc, owner).owned) return false;
        const next = grid(doc, !!choice.queue);
        return next?.root === choice.before.root && JSON.stringify(next.paths) === JSON.stringify(choice.after);
      }
      return same() && scan(doc, owner).some(c => c.scope === choice.scope && c.path === choice.path &&
        c.title === choice.title && c.key === choice.key && c.label === choice.inverse);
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
  return { options, plan, evidence };
}
