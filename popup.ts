// The menu Spotify opens from an item's own "More options" button. Only one is ever open, and it
// counts as that item's menu only while the button that opened it still says so.
const covered = '[hidden],[inert],[aria-hidden="true"]';
const drawn = (node: Element) => node.isConnected && node.getClientRects().length > 0 && !node.closest(covered);
const entries = '[role^="menuitem"]';
const words = (node?: Element | null) => node?.textContent?.trim().replace(/\s+/g, ' ').slice(0, 160) ?? '';
export type Popup = { opener: HTMLElement; root: Element };

const pause = (ms: number) => new Promise<void>(done => setTimeout(done, ms));
export async function until<T>(read: () => T | null | undefined | false, ms: number) {
  for (const end = Date.now() + ms; ; await pause(50)) {
    const found = read();
    if (found || Date.now() > end) return found || undefined;
  }
}

// Spotify sets aria-expanded on a button's first menu only, and this mark on every one.
const claims = (opener: Element) => opener.getAttribute('data-context-menu-open') === 'true' || opener.getAttribute('aria-expanded') === 'true';
const anyMenu = (doc: Document) => Array.from(doc.querySelectorAll('#context-menu')).find(drawn);
export const alive = (popup: Popup) => claims(popup.opener) && drawn(popup.opener) &&
  drawn(popup.root);

/**
 * Whether the page itself says this button controls this menu. Being the first menu to appear after a
 * press is enough to read it, and never enough to change something with it.
 */
export function tied({ opener, root }: Popup) {
  const doc = opener.ownerDocument;
  const id = opener.getAttribute('aria-controls') ?? '';
  if (!/^[\w:.-]{1,120}$/.test(id) || root.id !== id || root.ownerDocument !== doc) return false;
  const roots = doc.querySelectorAll(`[id="${id}"]`);
  const openers = Array.from(doc.querySelectorAll(`[aria-controls="${id}"]`))
    .filter(e => e === opener || e.getAttribute('aria-expanded') === 'true');
  return opener.getAttribute('aria-expanded') === 'true' && drawn(opener) && drawn(root) &&
    roots.length === 1 && roots[0] === root && openers.length === 1 && openers[0] === opener;
}

/** The label without the shortcut letter Spotify draws after it. */
export const entryLabel = (entry: Element) => words(entry.querySelector('span')) || words(entry);
export const menuEntries = (popup: Popup) => Array.from(popup.root.querySelectorAll(entries))
  .filter(e => drawn(e) && e.getAttribute('aria-disabled') !== 'true')
  .map(element => ({ element, label: entryLabel(element) }));

/** [same] says whether the button still stands for the item it was chosen for. It is asked right before every press. */
export async function openPopup(opener: HTMLElement, same: () => boolean): Promise<Popup | undefined> {
  const doc = opener.ownerDocument;
  for (let turn = 0; turn < 2; turn++) {
    // A menu that is still closing would lend its rows to this one.
    if (await until(() => !anyMenu(doc), 2000) !== true || !drawn(opener) || !same()) return;
    opener.click();
    const root = await until(() => claims(opener) && anyMenu(doc), 1000);
    if (root) return { opener, root };
    // Pressed too soon after another menu closed, the button opens one without saying it is its own.
    if (anyMenu(doc)) { if (!drawn(opener) || !same()) return; opener.click(); }
    await pause(300);
  }
}

export async function closePopup(popup: Popup, same: () => boolean) {
  const doc = popup.opener.ownerDocument;
  if (drawn(popup.root) && popup.opener.isConnected && claims(popup.opener) && same()) popup.opener.click();
  await until(() => !drawn(popup.root) && !anyMenu(doc), 1500);
}
