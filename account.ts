const origin = 'https://open.spotify.com';
const hidden = '[hidden],[inert],[aria-hidden="true"]';
const drawn = (node: Element) => node.getClientRects().length > 0 && !node.closest(hidden);
/** Whether a person could see it right now. Something faded out still has its place on the page. */
export const seen = (node: Element) => drawn(node) && (node.checkVisibility?.(
  { checkOpacity: true, checkVisibilityCSS: true, opacityProperty: true, visibilityProperty: true }) ?? true);
const widgets = 'button[data-testid="user-widget-link"]';
const menus = '[data-testid="user-widget-menu"]';
const signOut = '[data-testid="user-widget-dropdown-logout"],[data-testid="settings-menu-logout"]';

// The account Spotify named in its own account menu, for this document only.
// The label is compared, never returned or stored anywhere else. The phone layout
// draws no account button, so its label is empty.
const proofs = new WeakMap<Document, { id: string; label: string }>();
// Documents that have shown somebody's account, whatever they show now.
const named = new WeakSet<Document>();
export const nameSeen = (doc: Document) => { named.add(doc); };
export const hasNamed = (doc: Document) => named.has(doc);

// How often a document has lost its proof. An answer that was asked for before the last time is too old to use.
const losses = new WeakMap<Document, number>();
export const lost = (doc: Document) => losses.get(doc) ?? 0;
export const forgetOwner = (doc: Document) => { proofs.delete(doc); losses.set(doc, lost(doc) + 1); };
// Documents that have said nobody is signed in. Whatever they went on showing since then is no evidence.
// They are counted, since the page can take one back before anybody has heard of it.
type Denial = { count: number; kind: 'expired' | 'guest'; now: boolean };
const denied = new WeakMap<Document, Denial>();
export const wasDenied = (doc: Document) => denied.has(doc);
/** How often this document has said so, and what it said the last time. */
export const denials = (doc: Document) => ({ count: denied.get(doc)?.count ?? 0, kind: denied.get(doc)?.kind ?? '' });
const alarms = new Set<() => void>();
/** Runs [listen] each time a page says that nobody is signed in, before anything else on it can change. */
export function onDenial(listen: () => void) {
  alarms.add(listen);
  return () => { alarms.delete(listen); };
}

const account = '[data-testid="user-widget"],[data-testid="user-widget-link"]';
const words = (node: Element) => node.textContent?.replace(/\s+/g, ' ').trim() ?? '';

// An account button that Spotify keeps on the page but doesn't show says nothing.
export function guest(doc: Document) {
  if (doc.location.origin !== origin || !Array.from(doc.querySelectorAll('[data-testid="login-button"]')).some(seen)) return false;
  const button = doc.querySelector(account);
  return !button || !(seen(button) || Array.from(doc.querySelectorAll(account)).some(seen));
}

export function expired(doc: Document) {
  return Array.from(doc.querySelectorAll('[role="alert"],[data-testid="session-expired"]')).some(node =>
    /^(?:Your )?session (?:has )?expired[.!]?(?: Please (?:log|sign) in again[.!]?)?$/i.test(words(node)) && seen(node));
}

// Spotify can draw its signed-out header while it loads and replace it once it knows better.
export function hydrating(doc: Document) {
  const clock = doc.defaultView?.performance;
  const load = clock?.getEntriesByType?.('navigation')[0] as PerformanceNavigationTiming | undefined;
  if (!clock || !load) return false;
  return clock.now() < Math.min(load.loadEventEnd > 0 ? load.loadEventEnd + 2500 : Infinity, 10_000);
}

/** Whether the page says right now that nobody is signed in. Seeing that ends the proof, however short it lasts. */
export function denial(doc: Document): 'expired' | 'guest' | '' {
  if (doc.location.origin !== origin) return '';
  const state = expired(doc) ? 'expired' : guest(doc) && (named.has(doc) || !hydrating(doc)) ? 'guest' : '';
  const last = denied.get(doc);
  if (!state) { if (last) last.now = false; return state; }
  forgetOwner(doc);
  const known = last?.now && last.kind === state;
  denied.set(doc, { count: (last?.count ?? 0) + (known ? 0 : 1), kind: state, now: true });
  if (!known) for (const listen of [...alarms]) listen();
  return state;
}

export function userId(link: HTMLAnchorElement) {
  if (link.origin !== origin || link.username || link.password || !drawn(link)) return null;
  const id = /^\/(?:intl-[a-z-]+\/)?user\/([a-zA-Z0-9_.-]{1,128})\/?$/.exec(link.pathname)?.[1] ?? null;
  return id === '.' || id === '..' ? null : id;
}

function widget(doc: Document) {
  if (doc.location.origin !== origin) return;
  const found = Array.from(doc.querySelectorAll<HTMLButtonElement>(widgets)).filter(drawn);
  const label = found.length === 1 ? found[0].getAttribute('aria-label')?.trim() : '';
  if (!label) return;
  named.add(doc);
  return { button: found[0], label };
}

/** The proven owner, while the button that opened the account menu still names the same account. */
export function provenOwner(doc: Document) {
  const proof = proofs.get(doc);
  if (!proof || denial(doc) || doc.location.origin !== origin) return null;
  // The phone layout has no account button to compare, so its way to log in ends the proof.
  // Once either button has shown, coming back without it proves nothing, so the account is read again.
  if (!proof.label && (widget(doc) || shown(doc, '[data-testid="login-button"]'))) { forgetOwner(doc); return null; }
  return (widget(doc)?.label ?? '') === proof.label ? proof.id : null;
}

// Only the menu that also signs the account out belongs to the account. A creator,
// a suggestion or a profile page can link to a person, but not from in there.
function profileIn(doc: Document) {
  const open = Array.from(doc.querySelectorAll(menus)).filter(drawn);
  if (open.length !== 1 || !open[0].querySelector(signOut)) return null;
  const links = open[0].querySelectorAll<HTMLAnchorElement>('[role="menu"] a[href*="/user/"]');
  return links.length === 1 && links[0].textContent?.trim() === 'Profile' ? userId(links[0]) : null;
}

const pause = (ms: number) => new Promise(done => setTimeout(done, ms));

async function until<T>(read: () => T | null | undefined | false, ms: number) {
  for (const end = Date.now() + ms; Date.now() < end; await pause(40)) {
    const found = read();
    if (found) return found;
  }
}

// Everything a person has done on a document, counted from its start.
const inputs = new WeakMap<Document, { count: number; at: number }>();
const input = (doc: Document) => inputs.get(doc) ?? { count: 0, at: 0 };
function watchInput(doc: Document) {
  for (const kind of ['pointerdown', 'touchstart', 'keydown', 'wheel'])
    doc.addEventListener(kind, event => { if (event.isTrusted) inputs.set(doc, { count: input(doc).count + 1, at: Date.now() }); },
      { capture: true, passive: true });
}

/** How the page stood when a look at its account began. Nothing is clicked once any of it is different. */
type Look = { path: string; lost: number; input: number };
const look = (doc: Document): Look => ({ path: doc.location.pathname, lost: lost(doc), input: input(doc).count });
const untouched = (doc: Document, from: Look) => input(doc).count === from.input;
const same = (doc: Document, from: Look) =>
  untouched(doc, from) && doc.location.pathname === from.path && !denial(doc) && lost(doc) === from.lost;

type Goal = (path: string) => boolean;
/**
 * The one control that answers to [selector], if a person could see and press it and the press does nothing but its own.
 * That is a button that sends no form, acts for no other element and holds no other control. With [goal] it can also
 * be a plain link, which has to say itself that it goes there, carry nothing else in its address and report to nobody.
 */
function control(doc: Document, selector: string, goal?: Goal) {
  const found = Array.from(doc.querySelectorAll<HTMLElement>(selector)).filter(seen);
  if (found.length !== 1) return;
  const [node] = found;
  if (node.getAttribute('aria-disabled') === 'true' ||
      node.parentElement?.closest('a[href],button,label,summary,[role="button"],[role="link"]')) return;
  if (node.matches('button')) {
    const button = node as HTMLButtonElement;
    return button.disabled || button.form && button.type !== 'button' || button.matches('[form],[popovertarget],[commandfor]') ||
      button.querySelector('a[href],button,label,input,select,textarea,[role="button"],[role="link"]') ? undefined : node;
  }
  const link = node as HTMLAnchorElement;
  return goal && link.matches('a[href]:not([target],[download],[ping],[href*="?"],[href*="#"])') && link.origin === origin && !link.username && !link.password &&
    goal(link.pathname) ? node : undefined;
}

const consent = '#onetrust-banner-sdk,#onetrust-consent-sdk';
/** A menu or a question that stands open and isn't part of what [mine] selects. */
const other = (doc: Document, mine: string) => Array.from(doc.querySelectorAll('[role="menu"],[role="dialog"],[role="alertdialog"]'))
  .some(node => drawn(node) && !node.closest(consent + ',' + mine) && !node.querySelector(mine));

/** Finds a control again and clicks it, or leaves everything alone when the page isn't as it was. */
function press(doc: Document, from: Look, selector: string, mine: string, fits: (button: HTMLElement) => boolean = () => true, goal?: Goal) {
  const button = control(doc, selector, goal);
  if (!button || !fits(button) || !same(doc, from) || other(doc, mine)) return;
  button.click();
  return button;
}

// The menu a look opened itself and had to leave, because the page changed before it could be closed. Without
// [menu] it had yet to come when the look ended.
let left: { menu?: Element; label: string; input: number } | undefined;
/** Whether [menu] was opened by an earlier look, with no person's input since. */
const mine = (doc: Document, menu?: Element) => !!menu && !!left && (left.menu ?? menu) === menu && left.input === input(doc).count;
const labelled = (label: string) => (button: HTMLElement) => button.getAttribute('aria-label')?.trim() === label;

/** Closes the account menu that a look opened. */
async function close(doc: Document, from: Look, label: string, menu: Element) {
  const open = () => menu.isConnected && drawn(menu);
  const own = (button: HTMLElement) => labelled(label)(button) && button.getAttribute('aria-expanded') !== 'false';
  if (open() && doc.querySelectorAll(menus).length === 1) press(doc, from, widgets, menus, own);
  await until(() => !open(), 1000);
  left = open() ? { menu, label, input: from.input } : undefined;
}

/** Closes a menu left from before, now that the page stands still. Once a person has touched the page it is theirs. */
async function tidy(doc: Document) {
  if (!left) return;
  const { label, input: then } = left;
  const menu = left.menu ?? Array.from(doc.querySelectorAll(menus)).find(drawn);
  if (input(doc).count !== then || menu && !menu.isConnected) left = undefined;
  else if (menu) await close(doc, look(doc), label, menu);
}

// Open the account menu once, unseen, and close it again. Spotify names the
// account nowhere else on the page.
async function prove(doc: Document) {
  const label = widget(doc)?.label;
  if (!label || doc.querySelector(menus)) return false;
  const from = look(doc);
  const shut = (button: HTMLElement) => labelled(label)(button) && button.getAttribute('aria-expanded') !== 'true';
  const focused = doc.activeElement as HTMLElement | null;
  const cloak = doc.createElement('style');
  cloak.textContent = '[data-tippy-root]:has(' + menus + '),#context-menu:has(' + menus + ')' +
    '{opacity:0!important;pointer-events:none!important}';
  doc.head.append(cloak);
  let menu: Element | undefined;
  let button: HTMLElement | undefined;
  try {
    button = press(doc, from, widgets, menus, shut);
    if (!button) return false;
    // Spotify draws the button before its own code listens to it, and that first press goes nowhere.
    let pressed = Date.now();
    const id = await until(() => {
      // Only a menu that came without any help from the person is this look's own.
      if (!menu && untouched(doc, from)) menu = Array.from(doc.querySelectorAll(menus)).find(drawn);
      if (Date.now() - pressed > 500 && !doc.querySelector(menus)) {
        pressed = Date.now();
        button = press(doc, from, widgets, menus, shut) ?? button;
      }
      return menu && profileIn(doc);
    }, 2500);
    const after = widget(doc);
    if (id && after?.button === button && after.label === label && untouched(doc, from) && !denial(doc) && lost(doc) === from.lost) {
      proofs.set(doc, { id, label }); named.add(doc); tell();
    }
  } finally {
    if (menu) await close(doc, from, label, menu);
    else if (button) left = { label, input: from.input };
    cloak.remove();
    if (untouched(doc, from) && focused?.isConnected && focused !== doc.body) focused.focus({ preventScroll: true });
  }
  return proofs.has(doc);
}

const settings = '#settings-menu';
const gears = 'button[data-testid="gears-button"]';
const shown = (doc: Document, selector: string) => Array.from(doc.querySelectorAll<HTMLElement>(selector)).find(drawn);
let checking: Promise<string> | undefined;
let visits = 0;

/**
 * Proves the account on Spotify's phone layout, which names it only at the address its own Profile
 * item leads to. That moves the page, so the applet asks for this while Spotify is covered. The
 * document stays, so music carries on, and the page ends where it began. A higher [visit] says the
 * person has used the page since, so the account is read again instead of remembered.
 */
export async function checkAccount(doc: Document, visit = 0): Promise<string> {
  if (visit > visits) {
    await checking;
    if (visit > visits) { visits = visit; forgetOwner(doc); }
  }
  checking ??= phone(doc).catch(() => 'unknown').finally(() => { checking = undefined; });
  return checking;
}

async function phone(doc: Document) {
  if (shown(doc, '[data-testid="error-page"]')) return 'broken';
  if (provenOwner(doc)) return 'member';
  const view = doc.defaultView;
  const notice = noticeOnly(doc);
  if (notice) return notice;
  if (doc.location.origin !== origin || !view || widget(doc) || denial(doc) === 'expired') return 'unknown';
  if (shown(doc, '[data-testid="login-button"]')) return 'guest';
  const from = look(doc);
  const menu = () => shown(doc, settings);
  // The moves that this look was seen to make, and the only ones it takes back.
  const steps: { from: string; to: string }[] = [];
  /** Clicks what leads to another address and follows it there. Any other address isn't this look's doing. */
  const go = async (selector: string, there: Goal, guard = (click: () => void) => { click(); return true; },
    fits?: (button: HTMLElement) => boolean) => {
    const start = from.path;
    let gone: HTMLElement | undefined;
    if (!guard(() => { gone = press(doc, from, selector, settings, fits, there); }) || !gone) return false;
    await until(() => doc.location.pathname !== start, 3000);
    const to = doc.location.pathname;
    if (to === start || !there(to) || !untouched(doc, from)) return false;
    steps.push({ from: start, to });
    from.path = to;
    return true;
  };
  // A menu that already stands open is the person's.
  if (menu() && !mine(doc, menu())) return 'unknown';
  let opened = menu();
  let asked = !!opened;
  const whole = (root: Element) => root.isConnected && drawn(root) && Array.from(doc.querySelectorAll(settings)).filter(drawn).length === 1;
  try {
    if (!opened && !shown(doc, gears)) {
      if (from.path === '/') return 'unknown';
      // Before Spotify's own code is ready the link would load a new document and stop the music.
      const held = (click: () => void) => {
        let handled = false;
        const hold = (event: Event) => { handled = event.defaultPrevented; event.preventDefault(); };
        view.addEventListener('click', hold, { once: true });
        click();
        view.removeEventListener('click', hold);
        return handled;
      };
      if (!await go('[data-testid="bottom-tab-navigation"] a[href="/"]', path => path === '/', held)) return 'unknown';
    }
    if (!opened) {
      const button = await until(() => control(doc, gears), 4000);
      if (!button || from.path.includes('/user/') || !press(doc, from, gears, settings)) return 'unknown';
      asked = true;
      opened = await until(() => untouched(doc, from) ? menu() : undefined, 3000);
      if (!opened) return 'unknown';
    }
    const root = opened;
    // Both items count only in the very menu that this look opened, while it is the only one.
    const item = (name: string) => settings + ' [data-testid="settings-menu-' + name + '"]';
    const inside = (name: string) => whole(root) && Array.from(root.querySelectorAll<HTMLElement>(item(name))).find(drawn);
    const user = (path: string) => /^\/(?:intl-[a-z-]+\/)?user\/([a-zA-Z0-9_.-]{1,128})\/?$/.exec(path)?.[1];
    // A menu without both may still be loading, so it says nothing about who is here.
    const profile = await until(() => inside('logout') && inside('profile') && control(doc, item('profile'), path => !!user(path)), 3000);
    if (!profile) return 'unknown';
    // A link says where it goes before it is clicked. A button can't.
    let goal: string | undefined;
    const fits = (button: HTMLElement) => {
      goal = button.matches('a') ? user((button as HTMLAnchorElement).pathname) : undefined;
      return button === profile && !!inside('logout') && inside('profile') === button;
    };
    if (!await go(item('profile'), path => !!user(path) && (!goal || user(path) === goal), undefined, fits)) return 'unknown';
    const id = user(from.path);
    if (!id || id === '.' || id === '..' || widget(doc) || shown(doc, '[data-testid="login-button"]')) return 'unknown';
    if (!same(doc, from)) return 'unknown';
    proofs.set(doc, { id, label: '' });
    named.add(doc);
    return 'member';
  } finally {
    if (opened && menu() === opened) {
      const root = opened;
      press(doc, from, settings + ' [data-testid="cancel-button"]', settings, button => whole(root) && root.contains(button));
      await until(() => menu() !== opened, 1000);
    }
    left = asked && (!opened || menu() === opened) ? { menu: opened, label: '', input: from.input } : undefined;
    for (const step of steps.reverse()) {
      if (!untouched(doc, from) || doc.location.pathname !== step.to) break;
      view.history.back();
      if (!await until(() => doc.location.pathname === step.from, 1500)) break;
    }
  }
}

// Whatever a page that works would have, or one that waits for a person.
const parts = 'main,[role="main"],nav,[role="navigation"],form,input,textarea,select,audio,video,iframe,[role="dialog"],[role="alertdialog"],' +
  '[data-testid="login-button"],[data-testid="now-playing-bar"],' + account;
const large = (node: Element) => { const box = node.getBoundingClientRect(); return box.width > 1 && box.height > 1; };
const notes = new WeakMap<Document, { text: string; since: number }>();

/**
 * Spotify sometimes puts one short notice in place of its whole page, and loading the page again brings it back. That
 * is told from what the page has: it has loaded, a few lines of text are all there is, and they stay for a second.
 * "used" once a person has touched the page. It says nothing about who is signed in.
 */
function noticeOnly(doc: Document): 'notice' | 'used' | '' {
  const only = () => {
    if (doc.location.origin !== origin || doc.readyState !== 'complete' || !doc.body) return '';
    if (Array.from(doc.querySelectorAll(parts)).some(node => drawn(node) && large(node))) return '';
    if (Array.from(doc.querySelectorAll('a[href],button,[role="button"]')).filter(drawn).length > 3) return '';
    const text = (doc.body.innerText ?? '').trim();
    return text.length >= 20 && text.length <= 600 && text.split(/\n+/).length <= 8 ? text : '';
  };
  const text = only();
  const last = notes.get(doc);
  if (!text) { notes.delete(doc); return ''; }
  if (last?.text !== text) { notes.set(doc, { text, since: Date.now() }); return ''; }
  return Date.now() - last.since < 1000 ? '' : input(doc).count ? 'used' : 'notice';
}

const listeners = new Set<() => void>();
const tell = () => { for (const listen of [...listeners]) listen(); };
let offered = 0;

/** What the page says about its account without being touched, or nothing while it has yet to say. */
function said(doc: Document) {
  const notice = noticeOnly(doc);
  // It may be one, and is about to tell.
  if (notice || notes.has(doc)) return notice;
  if (shown(doc, '[data-testid="error-page"]')) return 'broken';
  if (provenOwner(doc)) return 'member';
  // Spotify can draw its signed-out header for a moment while it loads, so an offer to log in has to stay.
  const guest = doc.readyState !== 'loading' && !widget(doc) && shown(doc, 'main,[role="main"]') && shown(doc, '[data-testid="login-button"]');
  if (!guest) { offered = 0; return ''; }
  offered ||= Date.now();
  return Date.now() - offered >= 1500 ? 'guest' : '';
}

/** Answers as soon as the page can say whose it is, and with "waiting" when it can't within [ms]. */
export function accountNews(doc: Document, ms = 4000): Promise<string> {
  const end = Date.now() + ms;
  return new Promise(done => {
    const look = () => {
      const state = said(doc);
      if (!state && Date.now() < end) return;
      listeners.delete(look);
      window.clearInterval(timer);
      done(state || 'waiting');
    };
    listeners.add(look);
    // Nothing on the page announces that an offer to log in has stayed, or that time is up.
    const timer = window.setInterval(look, 250);
    look();
  });
}

/** Keeps the proof current: found as soon as Spotify draws the account, dropped as it leaves. */
export function watchAccount(doc: Document) {
  let wait = 250;
  let next = 0;
  let checking = false;
  watchInput(doc);
  doc.addEventListener('click', event => {
    if (event.target instanceof Element && event.target.closest(signOut)) forgetOwner(doc);
  }, true);
  doc.defaultView?.addEventListener('pageshow', event => { if (event.persisted) forgetOwner(doc); });
  // Never open the menu over something the person is doing on the page.
  const busy = () => doc.hidden || Date.now() - input(doc).at < 2000 ||
    !!doc.activeElement?.matches('input,textarea,select,[contenteditable="true"]') ||
    Array.from(doc.querySelectorAll('[role="menu"],[role="dialog"],[role="alertdialog"]'))
      .some(node => drawn(node) && !node.closest(consent));
  async function check() {
    if (checking) return;
    checking = true;
    window.clearTimeout(next);
    try {
      if (left?.label) await tidy(doc);
      const now = widget(doc);
      if (!now && proofs.get(doc)?.label) forgetOwner(doc);
      if (denial(doc) || !now) wait = 400;
      else if (provenOwner(doc) === null && !busy()) wait = await prove(doc) ? 1000 : Math.min(wait * 2, 15000);
      else if (provenOwner(doc) !== null) wait = 1000;
    } finally { checking = false; }
    next = window.setTimeout(check, wait);
  }
  // A sign-in that ran out can say so and take the words away again between two looks of anything else.
  new MutationObserver(() => { denial(doc); }).observe(doc, { subtree: true, childList: true, characterData: true, attributes: true,
    attributeFilter: ['hidden', 'inert', 'aria-hidden', 'class', 'style', 'role', 'data-testid'] });
  // The account button appears while the page is still being drawn. The first one is worth reading at once,
  // and after that the clock above is enough.
  let soon = 0;
  const drawing = new MutationObserver(() => {
    if (!soon) soon = window.setTimeout(() => {
      soon = 0;
      if (!widget(doc)) return;
      drawing.disconnect();
      void check();
    }, 60);
  });
  drawing.observe(doc, { subtree: true, childList: true });
  void check();
}
