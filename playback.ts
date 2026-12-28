export function pauseLocal(doc: Document) {
  const local = Array.from(doc.querySelectorAll<HTMLMediaElement>('audio,video'))
    .filter(item => item.remote?.state !== 'connected');
  for (const item of local) if (!item.paused) item.pause();
  return { paused: local.every(item => item.paused), observed: local.length };
}

type Request = { action?: string; generation?: string; expected?: string };

// The opaque handle lives only while this document owns the same player item.
let previous = '';
let generation = '';
let previousRoot: Element | null = null;

export function playback(request: Request, document: Document) {
  if (document.location.origin !== 'https://open.spotify.com') return {};
  if (request.action === 'stopLocal') return pauseLocal(document);
  const media = Array.from(document.querySelectorAll<HTMLMediaElement>('audio,video'));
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
  // A paused element can remain at the handoff point after a Connect transfer.
  // Keep it available for pause confirmation, never for controlling another device.
  if (label === 'Play' && request.action) return {};
  // Episode buttons often use the same identifiers as track navigation.
  // Only advertise a time jump when the website explicitly states the interval.
  function jump(button: HTMLButtonElement | null, direction: 'back' | 'forward') {
    const label = button?.getAttribute('aria-label')?.trim() ?? '';
    const match = /^(?:skip |jump )?(back(?:ward)?|forward) (\d{1,2}) seconds?$/i.exec(label);
    if (!match || !match[1].toLowerCase().startsWith(direction)) return 0;
    return Number(match[2]);
  }
  const forward = jump(next, 'forward');
  const rewind = jump(back, 'back');
  const episode = item.pathname.includes('/episode/');
  const canAdvance = !!next && (!episode || forward > 0);
  const canReturn = !!back && (!episode || rewind > 0);
  // Seek only through a time-labelled control whose range agrees with the
  // active local clock. Never treat a volume slider as a timeline.
  const sliders = root.querySelectorAll<HTMLInputElement>(
    'input[type=range][data-testid="playback-progressbar"],[data-testid="npv-progress-bar"] input[type=range]');
  const slider = sliders.length === 1 ? sliders[0] : null;
  const canSeek = !!slider && !slider.disabled && !slider.closest('[aria-disabled=true],[hidden],[inert],[aria-hidden=true]') &&
    Number(slider.min) === 0 && Math.abs(Number(slider.max) - seconds(times[1])) < 2 &&
    Math.abs(slider.valueAsNumber - seconds(times[0])) < 2 && Number(slider.max) > 1;
  const shuffle = enabled('shuffle');
  const repeat = enabled('repeat');
  // Use only reversible, state-labelled site controls. Never replay an uncertain click.
  function mode(button: HTMLButtonElement | null, name: string) {
    const label = button?.getAttribute('aria-label')?.trim() ?? '';
    return label.toLowerCase().includes(name) && label.length <= 64 ? label : '';
  }
  const shuffleLabel = mode(shuffle, 'shuffle');
  const repeatLabel = mode(repeat, 'repeat');
  if (request.action) {
    if (request.generation !== generation) return {};
    if (request.action === 'Seek' && canSeek && slider) {
      if (!/^[0-9]{1,7}$/.test(request.expected ?? '')) return {};
      const target = Number(request.expected);
      if (target >= Number(slider.max)) return {};
      slider.valueAsNumber = target;
      slider.dispatchEvent(new Event('input', { bubbles: true }));
      slider.dispatchEvent(new Event('change', { bubbles: true }));
      return { dispatched: true };
    }
    const target = request.action === 'Shuffle' && shuffleLabel && request.expected === shuffleLabel ? shuffle :
      request.action === 'Repeat' && repeatLabel && request.expected === repeatLabel ? repeat :
      request.action === label ? toggle :
      request.action === 'Next' && canAdvance && request.expected === String(forward) ? next :
      request.action === 'Previous' && canReturn && request.expected === String(rewind) ? back : null;
    if (!target) return {};
    target.click();
    return { dispatched: true };
  }
  return { generation, canSeek, episode, item: item.pathname.split("/").filter(Boolean).pop(), label, forward, rewind, shuffleLabel, repeatLabel, elapsed: times[0], duration: times[1], next: canAdvance, back: canReturn };
}
