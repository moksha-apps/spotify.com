const origin = 'https://open.spotify.com';
const hidden = '[hidden],[inert],[aria-hidden="true"]';
const drawn = (node: Element) => node.getClientRects().length > 0 && !node.closest(hidden);
const widgets = 'button[data-testid="user-widget-link"]';
const menus = '[data-testid="user-widget-menu"]';
const signOut = '[data-testid="user-widget-dropdown-logout"],[data-testid="settings-menu-logout"]';

// The account Spotify named in its own account menu, for this document only.
// The label is compared, never returned or stored anywhere else. The phone layout
// draws no account button, so its label is empty.
const proofs = new WeakMap<Document, { id: string; label: string }>();

export function userId(link: HTMLAnchorElement) {
  if (link.origin !== origin || link.username || link.password || !drawn(link)) return null;
  const id = /^\/(?:intl-[a-z-]+\/)?user\/([a-zA-Z0-9_.-]{1,128})\/?$/.exec(link.pathname)?.[1] ?? null;
  return id === '.' || id === '..' ? null : id;
}

function widget(doc: Document) {
  if (doc.location.origin !== origin) return;
  const found = Array.from(doc.querySelectorAll<HTMLButtonElement>(widgets)).filter(drawn);
  const label = found.length === 1 ? found[0].getAttribute('aria-label')?.trim() : '';
  return label ? { button: found[0], label } : undefined;
}

/** The proven owner, while the button that opened the account menu still names the same account. */
export function provenOwner(doc: Document) {
  const proof = proofs.get(doc);
  if (!proof || doc.location.origin !== origin) return null;
  // The phone layout has no account button to compare, so its way to log in ends the proof.
  // Once either button has shown, coming back without it proves nothing, so the account is read again.
  if (!proof.label && (widget(doc) || shown(doc, '[data-testid="login-button"]'))) { proofs.delete(doc); return null; }
  return (widget(doc)?.label ?? '') === proof.label ? proof.id : null;
}

export const forgetOwner = (doc: Document) => { proofs.delete(doc); };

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
  const focused = doc.activeElement as HTMLElement | null;
  const cloak = doc.createElement('style');
  cloak.textContent = '[data-tippy-root]:has(' + menus + '),#context-menu:has(' + menus + ')' +
    '{opacity:0!important;pointer-events:none!important}';
  doc.head.append(cloak);
  try {
    button.click();
    const id = await until(() => profileIn(doc), 2500);
    const after = widget(doc);
    if (id && after?.button === button && after.label === label) proofs.set(doc, { id, label });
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
  if (doc.location.origin !== origin || !view || widget(doc)) return 'unknown';
  if (shown(doc, '[data-testid="login-button"]')) return 'guest';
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
    proofs.set(doc, { id, label: '' });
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

/** Keeps the proof current: found soon after Spotify draws the account, dropped as it leaves. */
export function watchAccount(doc: Document) {
  let touched = 0;
  let wait = 250;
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
    const now = widget(doc);
    if (!now && proofs.get(doc)?.label) forgetOwner(doc);
    if (!now) wait = 400;
    else if (provenOwner(doc) === null && !busy()) wait = await prove(doc) ? 1000 : Math.min(wait * 2, 15000);
    else if (provenOwner(doc) !== null) wait = 1000;
    setTimeout(check, wait);
  }
  void check();
}
