// Resolve the route from the player or its device picker. Device names
// are private. Compare them only within this read, never return or retain them.
const pickerPanel = ':is([data-testid="connect-device-picker"],[data-testid="connect-device-list"],' +
  '[role="dialog"][aria-label="Connect to a device"])';
const panel = ':is([data-testid="npv-container"],[data-testid="now-playing-bar"],' +
  '[data-testid="floating-now-playing-bar"],' + pickerPanel + ')';
const status = '[data-testid="connect-bar"],' + pickerPanel + ' [aria-current="true"],' +
  panel + ' :is([data-testid="active-device"],' +
  '[data-testid="connect-status"],[data-testid="cast-status"],[data-testid="transfer-error"],' +
  '[data-testid="connect-button"],[data-testid="control-button-connect-device"],' +
  '[data-testid="npv-connect-button"],[data-testid="cast-button"])';
const notices = pickerPanel + ' :is([role="alert"],[role="status"])';
const controls = panel + ' :is(button,[role="button"],input[type="range"],[role="slider"])';
// Any part of a player, drawn or not.
const player = panel + ',[data-testid^="npv-"],[data-testid^="control-button-"],[data-testid^="playback-"],[data-testid^="connect-"],' +
  '[data-testid^="now-playing-"],[aria-label="Connect to a device"]';
const disabled = '[disabled],[aria-disabled="true"]';
const owners = new WeakMap<Element, string>();

export function visible(node: Element) {
  if (!node.getClientRects().length || node.closest('[hidden],[inert],[aria-hidden="true"]')) return false;
  const style = node.ownerDocument?.defaultView?.getComputedStyle(node);
  return !style || (style.visibility === 'visible' && style.opacity !== '0');
}

// A retained node after a same-document account switch may still describe
// the last account. Wait for a replacement rather than rebinding it.
export function belongsTo(node: Element, owner: string) {
  if (!owners.has(node)) owners.set(node, owner);
  return owners.get(node) === owner;
}

function classify(label: string, node: Element) {
  if (/^(?:Playback transfer failed|Transfer failed|Could(?:n['’]t| not) (?:transfer playback|connect to .{1,100})|Failed to transfer playback)[.!]?$/i.test(label))
    return 'failed';
  if (/^(?:Playback transfer|Transfer|Connection) timed out[.!]?$/i.test(label)) return 'timeout';
  if (/^(?:Transferring playback|Connecting(?: to .{1,100})?)(?:…|\.{3})?$/i.test(label)) return 'pending';
  if (/^This (?:device|web browser|computer)$/i.test(label)) return 'here';
  if (/^(Listening|Playing) on This (device|web browser|computer)$/i.test(label)) return 'unknown';
  if (/^(?:Casting to|Connected via (?:Google )?Cast to) .{1,100}$/i.test(label)) return 'cast';
  if (/^Spotify Connect[,:] (?:Listening|Playing) on .{1,100}$/i.test(label)) return 'connect';
  if (/^(?:Listening|Playing) on .{1,100}$/i.test(label)) {
    if (node.matches('[data-testid="connect-bar"],[data-testid="connect-status"]')) return 'connect';
    if (node.matches('[data-testid="cast-status"]')) return 'cast';
    return 'remote';
  }
  if (/^(?:Connect to a device|Select a device|Choose a device|Connect|Cast|Devices available|No other devices (?:found|available))$/i.test(label))
    return '';
  return 'unknown';
}

// Spotify's own words about an output, wherever they stand and whatever they say.
const marks = ['active-device', 'connect-status', 'cast-status', 'transfer-error', 'connect-bar']
  .map(name => '[data-testid="' + name + '"]').join();
const pickers = pickerPanel + ',[role="dialog"],[role="alertdialog"],dialog[open],[role="menu"],[role="listbox"]';
const news = '[role="status"],[role="alert"],[aria-live]:not([aria-live="off"])';
const rows = '[role="row"],[role="gridcell"],[role="listitem"],li,[data-testid="track-row"],[data-testid="tracklist-row"]';
const lists = 'main,[role="main"],nav';

/**
 * Where a press would be heard, for a press that has not happened. "neutral" is Spotify's own control saying that no
 * device is chosen. On the wide page it has no test ID, so it is looked for everywhere. It proves no local output.
 * An open picker and any mark of a device refuse by themselves, whatever they say. "none" is a page without any
 * player, "missing" one with a player that says nothing.
 */
export function destination(doc: Document, media: HTMLMediaElement[], owner: string) {
  const { output } = outputState(doc, media, owner);
  if (output) return output;
  const seen = (selector: string) => Array.from(doc.querySelectorAll<HTMLElement>(selector)).filter(visible);
  const texts = (node: HTMLElement) => [node.getAttribute('aria-label'), node.innerText]
    .map(text => text?.replace(/\s+/g, ' ').trim() ?? '').filter(Boolean);
  // The results of a search can be a list box too, but only among the lists.
  if (seen(pickers).some(node => !node.matches('[role="listbox"]') || node.matches(pickerPanel) || !node.closest(lists))) return 'unknown';
  if (seen(marks).length) return 'unknown';
  // Songs and lists are named by anybody, so what stands in their rows is never about a device.
  const named = (node: HTMLElement, text: string) =>
    !['', 'unknown'].includes(classify(text, node)) || /^(?:Listening|Playing) on\b/i.test(text);
  if (seen('button,[role="button"]').some(node => !node.closest(lists + ',' + rows) && texts(node).some(text => named(node, text)))) return 'unknown';
  if (seen(news).some(node => !node.closest(rows) && texts(node).some(text => named(node, text) ||
    /\b(?:(?:playing|listening) on|connect(?:ed|ing|ion)?|cast(?:ing)?|transfer\w*)\b/i.test(text)))) return 'unknown';
  const free = seen('[aria-label="Connect to a device"]');
  const [button] = free;
  if (free.length === 1 && button.matches('button') && !button.innerText?.trim() && button.getAttribute('aria-pressed') === 'false' &&
      !button.closest(disabled) && belongsTo(button, owner)) return 'neutral';
  return media.length || doc.querySelector(player) ? 'missing' : 'none';
}

export function outputState(doc: Document, media: HTMLMediaElement[], owner: string) {
  const signals = doc.querySelectorAll<HTMLElement>(status + ',' + notices);
  if (signals.length > 32) return { output: 'unknown' };
  let output = '';
  let destination = '';
  let failure = '';
  for (const node of signals) {
    if (!visible(node)) continue;
    // A button can say "Connect to a device" while its visible text
    // identifies the active output. Do not let one mask the other.
    const labels = [node.getAttribute('aria-label')?.trim(), node.innerText?.trim()];
    if (!labels.some(Boolean)) return { output: 'unknown' };
    for (const label of labels) {
      if (!label) continue;
      const kind = classify(label, node);
      if (!kind) continue;
      if (owner && !belongsTo(node, owner)) return { output: 'unknown' };
      if (kind === 'failed' || kind === 'timeout') {
        if (failure && failure !== kind) return { output: 'unknown' };
        failure = kind;
        continue;
      }
      if (kind === 'unknown' || (output && (kind !== output || destination !== label)))
        return { output: 'unknown' };
      destination = label;
      output = kind;
    }
  }
  const routes = media.filter(item => !item.ended && item.remote && item.remote.state !== 'disconnected');
  if (routes.length > 1) return { output: 'unknown' };
  if (routes.length) {
    const remote = routes[0].remote.state === 'connected' ? 'remote' : 'pending';
    if (output && !(remote === 'remote' && output === 'cast') && remote !== output)
      return { output: 'unknown' };
    output ||= remote;
  }
  if (failure) output = failure;
  let picker = 0;
  let volume = 0;
  if (!owner) return { output };
  const buttons = doc.querySelectorAll<HTMLElement>(controls);
  if (buttons.length > 80) return { output };
  for (const node of buttons) {
    const label = node.getAttribute('aria-label')?.trim() ?? '';
    const isPicker = /^(Connect to a device|Cast|Select a device|Choose a device)$/i.test(label) &&
      node.matches('button,[role="button"]');
    const isVolume = /^(Volume|Volume control)$/i.test(label) && node.matches('input[type="range"],[role="slider"]');
    if ((!isPicker && !isVolume) || !visible(node) || node.closest(disabled) || !belongsTo(node, owner)) continue;
    if (isPicker) picker++;
    if (isVolume) volume++;
  }
  return { output, picker: picker === 1, volume: volume === 1 };
}
