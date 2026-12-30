// What a page shows about playing, read without pressing, opening or changing anything.
// Everything here is either seen on the page or left out. What is missing is never a yes.

const origin = 'https://open.spotify.com';
const bars = ':is([data-testid="now-playing-bar"],[data-testid="npv-container"],[data-testid="floating-now-playing-bar"])';
const titles = ':is([data-testid="npv-metadata-container"],[data-testid="now-playing-widget"],[data-testid="floating-now-playing-bar"]) a[href]';
const ads = bars + ' :is([data-testid^="ad-"],[data-testid*="-ad-"],[data-testid$="-ad"],[data-testid*="advertis"])';
const one = /^\/(?:track|episode)\/[A-Za-z0-9]{22}$/;

type Seen = {
  visible: (node: Element) => boolean;
  idle: boolean;
  output: string;
  /** The one control or row that would start [item], when there is exactly one. */
  button?: HTMLElement;
  item?: string;
};

const ids = new WeakMap<HTMLMediaElement, string>();

function address(link: HTMLAnchorElement) {
  if (link.origin !== origin || link.username || link.password) return '';
  const path = link.pathname.replace(/^\/intl-[a-z-]+\//, '/').replace(/\/$/, '');
  return one.test(path) ? path : '';
}

// The row around the control has to state the item's own address, and no other one.
// That the page stands at the right address says nothing about what a button on it plays.
function aimed(button: HTMLElement, item: string) {
  const row = button.closest('[data-testid="track-row"],[role="row"]');
  if (!row) return false;
  const named = new Set(Array.from(row.querySelectorAll<HTMLAnchorElement>('a[href]'), address).filter(Boolean));
  const uri = /spotify:(track|episode):([A-Za-z0-9]{22})$/.exec(row.getAttribute('aria-labelledby')?.split(' ')[0] ?? '');
  if (uri) named.add('/' + uri[1] + '/' + uri[2]);
  return named.size === 1 && named.has(item);
}

const seconds = (text?: string | null) => {
  const time = text?.trim() ?? '';
  return /^(?:\d{1,3}:)?\d{1,3}:[0-5]\d$/.test(time) ? time.split(':').reduce((sum, part) => sum * 60 + Number(part), 0) : NaN;
};

// The clock that is drawn next to the title. Two clocks that differ are no clock.
function clock(doc: Document, visible: Seen['visible']) {
  const read = (selector: string) => {
    const times = new Set(Array.from(doc.querySelectorAll(selector)).filter(visible).map(node => seconds(node.textContent)));
    return times.size === 1 ? [...times][0] : NaN;
  };
  const labels = bars + ' [data-testid="npv-progress-bar-time-labels"] > span';
  const at = read(bars + ' [data-testid="playback-position"],' + labels + ':first-child');
  const length = read(bars + ' [data-testid="playback-duration"],' + labels + ':last-child');
  return at >= 0 && length > 0 && at <= length ? { at, length } : undefined;
}

// Whether no player shows anything that was, is or could be playing. A page that nobody has played on yet has its
// controls switched off and names nothing. Anything else is somebody's song, here or on another device.
function rests(doc: Document, media: HTMLMediaElement[], visible: Seen['visible']) {
  const seen = (selector: string) => Array.from(doc.querySelectorAll<HTMLElement>(selector)).filter(visible);
  const off = '[disabled],[aria-disabled="true"]';
  return !media.some(element => element.currentSrc || element.srcObject || element.readyState > 0) &&
    !seen('[data-testid="npv-container"],[data-testid="floating-now-playing-bar"],' + titles).length &&
    !seen('[data-testid^="control-button-"]:not([data-testid="control-button-queue"])').some(node => !node.closest(off)) &&
    !seen('button[aria-label^="Pause"],[role="button"][aria-label^="Pause"]').length &&
    !seen('input[type="range"],[role="slider"]').some(node => /^Volume\b/i.test(node.getAttribute('aria-label')?.trim() ?? '') && !node.closest(off));
}

export function sight(doc: Document, { visible, idle, output, button, item }: Seen) {
  const media = Array.from(doc.querySelectorAll<HTMLMediaElement>('audio,video'));
  const active = media.filter(element => !element.paused && !element.ended);
  const links = Array.from(doc.querySelectorAll<HTMLAnchorElement>(titles)).filter(visible).map(address).filter(Boolean);
  const names = new Set(links);
  const time = clock(doc, visible);
  const [element] = active;
  const local = active.length === 1 && names.size === 1 && !!time && !element.error && element.readyState >= 2 &&
    (!element.remote || element.remote.state === 'disconnected') &&
    Math.abs(element.duration - time.length) < 2 && Math.abs(element.currentTime - time.at) < 2;
  if (local && !ids.has(element)) ids.set(element, crypto.randomUUID());
  // Something plays that this can't tie to one item, or more than one thing is named.
  const doubt = Array.from(doc.querySelectorAll(ads)).some(visible) || names.size > 1 || (active.length > 0 && !local);
  const word = button?.getAttribute('aria-label')?.trim() ?? '';
  return {
    output, idle: idle && rests(doc, media, visible), doubt,
    aimed: !!button && !!item && aimed(button, item),
    // A row that only plays when tapped doesn't say so, and then its action isn't known.
    action: /^(Play|Pause)\b/.exec(word)?.[1] ?? '',
    ...(local && { sample: { element: ids.get(element), item: [...names][0], at: element.currentTime } }),
  };
}
