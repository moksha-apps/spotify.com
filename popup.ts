// The menu Spotify opens from an item's own "More options" button. Only one is ever open, and it
// counts as that item's menu only while the button that opened it still says so.
const covered = '[hidden],[inert],[aria-hidden="true"]';
const drawn = (node: Element) => node.isConnected && node.getClientRects().length > 0 && !node.closest(covered);
const entries = '[role^="menuitem"]';
const words = (node?: Element | null) => node?.textContent?.trim().replace(/\s+/g, ' ').slice(0, 160) ?? '';
export type Popup = { opener: HTMLElement; root: Element; lists?: Element };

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
  drawn(popup.root) && (!popup.lists || drawn(popup.lists));

/** The label without the shortcut letter Spotify draws after it. */
export const entryLabel = (entry: Element) => words(entry.querySelector('span')) || words(entry);
export const menuEntries = (popup: Popup) => Array.from(popup.root.querySelectorAll(entries))
  .filter(e => drawn(e) && e.getAttribute('aria-disabled') !== 'true')
  .map(element => ({ element, label: entryLabel(element) }));

/** The person's own playlists in the picker, without its button for a new one. */
export const listEntries = (popup: Popup) => !popup.lists ? [] : Array.from(popup.lists.querySelectorAll(entries))
  .filter(e => drawn(e) && e.getAttribute('aria-disabled') !== 'true')
  .map(element => ({ element, label: entryLabel(element) }))
  .filter(e => e.label && e.label !== 'New playlist').slice(0, 60);

export async function openPopup(opener: HTMLElement): Promise<Popup | undefined> {
  const doc = opener.ownerDocument;
  for (let turn = 0; turn < 2; turn++) {
    // A menu that is still closing would lend its rows to this one.
    if (await until(() => !anyMenu(doc), 2000) !== true || !drawn(opener)) return;
    opener.click();
    const root = await until(() => claims(opener) && anyMenu(doc), 1000);
    if (root) return { opener, root };
    // Pressed too soon after another menu closed, the button opens one without saying it is its own.
    if (anyMenu(doc) && opener.isConnected) opener.click();
    await pause(300);
  }
}

export async function openLists(popup: Popup) {
  const entry = menuEntries(popup).filter(e => e.label === 'Add to playlist');
  if (entry.length !== 1) return false;
  (entry[0].element as HTMLElement).click();
  const doc = popup.opener.ownerDocument;
  popup.lists = await until(() => Array.from(doc.querySelectorAll('[role="menu"][aria-label^="Add to playlist"]'))
    .find(menu => drawn(menu) && !popup.root.contains(menu)), 1500);
  return !!popup.lists;
}

export async function closePopup(popup: Popup) {
  const doc = popup.opener.ownerDocument;
  if (drawn(popup.root) && popup.opener.isConnected && claims(popup.opener)) popup.opener.click();
  await until(() => !drawn(popup.root) && !anyMenu(doc), 1500);
}
