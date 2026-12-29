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

// Open the account menu once, unseen, and close it again. Spotify names the
// account nowhere else on the page.
async function prove(doc: Document) {
  const before = widget(doc);
  if (!before || before.button.getAttribute('aria-expanded') === 'true') return false;
  const { button, label } = before;
  const round = lost(doc);
  const focused = doc.activeElement as HTMLElement | null;
  const cloak = doc.createElement('style');
  cloak.textContent = '[data-tippy-root]:has(' + menus + '),#context-menu:has(' + menus + ')' +
    '{opacity:0!important;pointer-events:none!important}';
  doc.head.append(cloak);
  try {
    button.click();
    // Spotify draws the button before its own code listens to it, and that first press goes nowhere.
    let pressed = Date.now();
    const id = await until(() => {
      if (Date.now() - pressed > 500 && button.isConnected && button.getAttribute('aria-expanded') === 'false' && !doc.querySelector(menus)) {
        pressed = Date.now();
        button.click();
      }
      return profileIn(doc);
    }, 2500);
    const after = widget(doc);
    if (id && after?.button === button && after.label === label && !denial(doc) && lost(doc) === round) { proofs.set(doc, { id, label }); named.add(doc); tell(); }
  } finally {
    if (doc.querySelector(menus) && button.isConnected) button.click();
    await until(() => !doc.querySelector(menus), 1000);
    cloak.remove();
    if (focused?.isConnected && focused !== doc.body) focused.focus({ preventScroll: true });
  }
  return proofs.has(doc);
}

const gears = 'button[data-testid="gears-button"]';
const settings = '#settings-menu';
const consent = '#onetrust-banner-sdk,#onetrust-consent-sdk';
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
  if (doc.location.origin !== origin || !view || widget(doc) || denial(doc) === 'expired') return 'unknown';
  if (shown(doc, '[data-testid="login-button"]')) return 'guest';
  const round = lost(doc);
  const start = doc.location.href;
  const menu = () => shown(doc, settings);
  try {
    if (!shown(doc, gears)) {
      const home = shown(doc, '[data-testid="bottom-tab-navigation"] a[href="/"]');
      if (!home || doc.location.pathname === '/') return 'unknown';
      // Before Spotify's own code is ready the link would load a new document and stop the music.
      let handled = false;
      const hold = (event: Event) => { handled = event.defaultPrevented; event.preventDefault(); };
      view.addEventListener('click', hold, { once: true });
      home.click();
      view.removeEventListener('click', hold);
      if (!handled) return 'unknown';
    }
    const button = await until(() => shown(doc, gears), 4000);
    if (!button || doc.location.pathname.includes('/user/')) return 'unknown';
    if (!menu()) button.click();
    const item = (name: string) => shown(doc, settings + ' [data-testid="settings-menu-' + name + '"]');
    // A menu that offers no way to sign out belongs to nobody.
    const profile = await until(() => item('logout') && item('profile'), 3000);
    if (!profile) return menu() ? 'guest' : 'unknown';
    profile.click();
    const id = await until(() => /^\/(?:intl-[a-z-]+\/)?user\/([a-zA-Z0-9_.-]{1,128})\/?$/.exec(doc.location.pathname)?.[1], 3000);
    if (!id || id === '.' || id === '..' || widget(doc) || shown(doc, '[data-testid="login-button"]')) return 'unknown';
    if (denial(doc) || lost(doc) !== round) return 'unknown';
    proofs.set(doc, { id, label: '' });
    named.add(doc);
    return 'member';
  } finally {
    if (menu()) shown(doc, settings + ' [data-testid="cancel-button"]')?.click();
    for (let step = 0; step < 4 && doc.location.href !== start; step++) {
      const from = doc.location.href;
      view.history.back();
      await until(() => doc.location.href !== from, 1500);
    }
  }
}

const listeners = new Set<() => void>();
const tell = () => { for (const listen of [...listeners]) listen(); };
let offered = 0;

/** What the page says about its account without being touched, or nothing while it has yet to say. */
function said(doc: Document) {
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
  let touched = 0;
  let wait = 250;
  let next = 0;
  let checking = false;
  for (const kind of ['pointerdown', 'keydown'])
    doc.addEventListener(kind, event => { if (event.isTrusted) touched = Date.now(); }, true);
  doc.addEventListener('click', event => {
    if (event.target instanceof Element && event.target.closest(signOut)) forgetOwner(doc);
  }, true);
  doc.defaultView?.addEventListener('pageshow', event => { if (event.persisted) forgetOwner(doc); });
  // Never open the menu over something the person is doing on the page.
  const busy = () => doc.hidden || Date.now() - touched < 2000 ||
    !!doc.activeElement?.matches('input,textarea,select,[contenteditable="true"]') ||
    Array.from(doc.querySelectorAll('[role="menu"],[role="dialog"],[role="alertdialog"]'))
      .some(node => drawn(node) && !node.closest(consent));
  async function check() {
    if (checking) return;
    checking = true;
    window.clearTimeout(next);
    try {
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
