type Request = { action?: string; generation?: string };

// The opaque handle lives only while this document owns the same player item.
let previous = '';
let generation = '';
let previousRoot: Element | null = null;

export function playback(request: Request, document: Document) {
  if (document.location.origin !== 'https://open.spotify.com') return {};
  const media = Array.from(document.querySelectorAll<HTMLMediaElement>('audio,video'));
  if (request.action === 'stopLocal') {
    const playing = media.filter(element => !element.paused && element.remote?.state !== 'connected');
    for (const element of playing) element.pause();
    return { paused: playing.filter(element => element.paused).length };
  }
  const root = document.querySelector('[data-testid="npv-container"]');
  const item = root?.querySelector<HTMLAnchorElement>(
    '[data-testid="npv-metadata-container"] a:is([href*="/track/"],[href*="/episode/"])');
  if (!root || !item ||
      item.origin !== document.location.origin ||
      !/^\/(?:intl-[a-z-]+\/)?(?:track|episode)\/[A-Za-z0-9]{22}\/?$/.test(item.pathname)) {
    previousRoot = null;
    previous = '';
    return {};
  }
  if (root !== previousRoot || item.pathname !== previous) {
    generation = crypto.randomUUID();
    previousRoot = root;
    previous = item.pathname;
  }
  function enabled(name: string) {
    const button = root?.querySelector<HTMLButtonElement>(`button[data-testid="npv-${name}-button"]`);
    return button && !button.disabled && !button.closest('[aria-disabled=true],[hidden],[inert],[aria-hidden=true]')
      ? button : null;
  }
  const toggle = enabled('play');
  const label = toggle?.getAttribute('aria-label');
  if (!toggle || (label !== 'Pause' && label !== 'Play')) return {};
  const next = enabled('skip-forward');
  const back = enabled('skip-previous');
  const times = Array.from(root.querySelectorAll('[data-testid="npv-progress-bar-time-labels"] > span'), node =>
    node.textContent?.trim() ?? '');
  if (times.length !== 2 || !times.every(time => /^(?:\d{1,3}:)?\d{1,3}:[0-5]\d$/.test(time))) return {};
  // A Connect mirror alone is insufficient. Require a local media clock in sync.
  const seconds = (time: string) => time.split(':').reduce((sum, part) => sum * 60 + Number(part), 0);
  const local = media.filter(element => !element.ended && !element.error &&
    element.readyState >= 2 && element.paused === (label === 'Play') &&
    element.remote?.state !== 'connected' &&
    Math.abs(element.duration - seconds(times[1])) < 2 &&
    Math.abs(element.currentTime - seconds(times[0])) < 2);
  if (local.length !== 1) return {};
  if (request.action) {
    if (request.generation !== generation) return {};
    const target = request.action === label ? toggle :
      request.action === 'Next' ? next : request.action === 'Previous' ? back : null;
    if (!target) return {};
    target.click();
    return { dispatched: true };
  }
  return { generation, label, elapsed: times[0], duration: times[1], next: !!next, back: !!back };
}
