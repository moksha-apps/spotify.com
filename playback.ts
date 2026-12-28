const origin = 'https://open.spotify.com';
type Request = { action?: string; generation?: string; expected?: string; previousRate?: string };

type OutputReader = typeof import('./output');

export function playerReader(currentOwner: (doc: Document) => string | false | null,
    { visible, belongsTo, outputState }: OutputReader) {
  // The opaque handle is valid only while the same player and local clock
  // remain observable. A transfer away and back retires the old controls.
  let previous: { root: Element; item: string; media: HTMLMediaElement; generation: string } | undefined;

  // Losing a remote label does not make a retained clock local again.
  const transferred = new WeakSet<HTMLMediaElement>();

  function readOutput(doc: Document, media: HTMLMediaElement[], owner: string) {
    const route = outputState(doc, media, owner);
    if (route.output && route.output !== 'here') {
      for (const item of media) transferred.add(item);
    }
    return route;
  }

  function playback(request: Request, document: Document) {
    const before = previous;
    previous = undefined;
    if (document.location.origin !== origin) return {};
    if (request.action === 'stopLocal') return pauseLocal(document);
    if (document.hidden || document.defaultView?.navigator.onLine === false) return {};
    const owner = currentOwner(document);
    if (!owner) return {};
    const media = Array.from(document.querySelectorAll<HTMLMediaElement>('audio,video'));
    const route = readOutput(document, media, owner);
    const clock = !route.output || route.output === 'here' ? matchingClock(document, media, visible) : undefined;
    if (currentOwner(document) !== owner) return {};
    if (!clock || !belongsTo(clock.item, owner) || !belongsTo(clock.local, owner))
      return !request.action && (route.output || route.picker || route.volume) ? route : {};
    const { root, item, local } = clock;
    if (route.output === 'here') transferred.delete(local);
    if (transferred.has(local)) return request.action ? {} : { output: 'unknown' };
    const generation = before && before.root === root && before.item === item.pathname && before.media === local
      ? before.generation : crypto.randomUUID();
    previous = { root, item: item.pathname, media: local, generation };
    const controls = localTransport(request, clock, generation, visible);
    return request.action ? controls : { ...route, ...controls };
  }

  // Safety pause on backgrounding or timer expiry acts on the local media
  // element only. Never click the site's toggle or pause a remote session.
  function pauseLocal(doc: Document) {
    previous = undefined;
    const unknown = { paused: false, observed: 0 };
    if (doc.location.origin !== origin) return unknown;
    const media = Array.from(doc.querySelectorAll<HTMLMediaElement>('audio,video'));
    const { output } = readOutput(doc, media, '');
    if (output && output !== 'here') return unknown;
    const clock = matchingClock(doc, media, visible);
    if (!clock || transferred.has(clock.local)) return unknown;
    const owner = currentOwner(doc);
    if (!doc.hidden && !owner) return unknown;
    if (owner && (!belongsTo(clock.item, owner) || !belongsTo(clock.local, owner))) return unknown;
    if (!clock.local.paused) clock.local.pause();
    return { paused: clock.local.paused, observed: 1 };
  }

  return { playback, pauseLocal };
}

const seconds = (time: string) => time.split(':').reduce((sum, part) => sum * 60 + Number(part), 0);

function matchingClock(document: Document, media: HTMLMediaElement[], visible: OutputReader['visible']) {
  const roots = Array.from(document.querySelectorAll('[data-testid="npv-container"]')).filter(visible);
  if (roots.length !== 1) return;
  const root = roots[0];
  const items = Array.from(root.querySelectorAll<HTMLAnchorElement>(
    '[data-testid="npv-metadata-container"] a:is([href*="/track/"],[href*="/episode/"])')).filter(visible);
  const item = items[0];
  if (items.length !== 1 || item.origin !== origin || item.username || item.password ||
      !/^\/(?:intl-[a-z-]+\/)?(?:track|episode)\/[A-Za-z0-9]{22}\/?$/.test(item.pathname)) return;
  function enabled(name: string) {
    const buttons = root.querySelectorAll<HTMLButtonElement>('button[data-testid="npv-' + name + '-button"]');
    const button = buttons[0];
    return buttons.length === 1 && !button.disabled && visible(button) && !button.closest('[aria-disabled=true]')
      ? button : null;
  }
  const toggle = enabled('play');
  const label = toggle?.getAttribute('aria-label');
  if (!toggle || (label !== 'Pause' && label !== 'Play')) return;
  const times = Array.from(root.querySelectorAll('[data-testid="npv-progress-bar-time-labels"] > span'), node =>
    node.textContent?.trim() ?? '');
  if (times.length !== 2 || !times.every(time => /^(?:\d{1,3}:)?\d{1,3}:[0-5]\d$/.test(time)) ||
      !seconds(times[1]) || seconds(times[0]) > seconds(times[1])) return;
  const local = media.filter(element => !element.ended && !element.error &&
    element.readyState >= 2 && element.paused === (label === 'Play') &&
    (!element.remote || element.remote.state === 'disconnected') &&
    Math.abs(element.duration - seconds(times[1])) < 2 &&
    Math.abs(element.currentTime - seconds(times[0])) < 2);
  if (local.length !== 1) return;
  return { root, item, toggle, times, label, enabled, local: local[0] };
}

function localTransport(request: Request, clock: NonNullable<ReturnType<typeof matchingClock>>,
    generation: string, visible: OutputReader['visible']) {
  const { root, item, local, toggle, times, label, enabled } = clock;
  const next = enabled('skip-forward');
  const back = enabled('skip-previous');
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
  const canSeek = !!slider && visible(slider) && !slider.disabled && !slider.closest('[aria-disabled=true],[hidden],[inert],[aria-hidden=true]') &&
    Number(slider.min) === 0 && Math.abs(Number(slider.max) - seconds(times[1])) < 2 &&
    Math.abs(slider.valueAsNumber - seconds(times[0])) < 2 && Number(slider.max) > 1;
  function uniqueControl(name: string) {
    const matches = root?.querySelectorAll<HTMLButtonElement>(
      'button[data-testid="npv-' + name + '-button"],button[data-testid="control-button-' + name + '"]');
    const button = matches?.length === 1 ? matches[0] : null;
    return button && !button.disabled && visible(button) &&
      !button.closest('[aria-disabled=true],[hidden],[inert],[aria-hidden=true]') ? button : null;
  }
  const shuffle = uniqueControl('shuffle');
  const repeat = uniqueControl('repeat');
  // Use only reversible, state-labelled site controls. Never replay an uncertain click.
  function mode(button: HTMLButtonElement | null, name: string) {
    const label = button?.getAttribute('aria-label')?.trim() ?? '';
    const pattern = name === 'shuffle' ? /^(?:Enable|Disable|Turn on|Turn off) (?:Smart )?Shuffle$/i
      : /^(?:(?:Enable|Disable|Turn on|Turn off) Repeat(?: one| all)?|Repeat (?:one|all|off))$/i;
    return pattern.test(label) ? label : '';
  }
  const shuffleLabel = mode(shuffle, 'shuffle');
  const repeatLabel = mode(repeat, 'repeat');
  const speedChoices = new Map<string, HTMLButtonElement>();
  const rate = episode ? String(local.playbackRate) : '';
  if (episode && Number.isFinite(local.playbackRate)) {
    const buttons = root.querySelectorAll<HTMLButtonElement>(
      '[data-testid="playback-speed"] button,button[data-testid="playback-speed-option"]');
    for (const button of buttons) {
      if (button.disabled || !visible(button) ||
          button.closest('[aria-disabled=true],[hidden],[inert],[aria-hidden=true]')) continue;
      const label = (button.getAttribute('aria-label') || button.textContent || '').trim();
      const match = /^(?:Playback speed )?(\d(?:\.\d{1,2})?)\s*[x×]$/i.exec(label);
      if (!match || Number(match[1]) < 0.5 || Number(match[1]) > 3) continue;
      const value = String(Number(match[1]));
      if (speedChoices.has(value)) { speedChoices.clear(); break; }
      speedChoices.set(value, button);
    }
  }
  if (request.action) {
    if (request.generation !== generation) return {};
    if (request.action === 'Speed') {
      const button = speedChoices.get(request.expected ?? '');
      if (!button || request.previousRate !== rate || request.expected === rate) return {};
      button.click();
      return { dispatched: true };
    }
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
  const metadata = root.querySelector('[data-testid="npv-metadata-container"]');
  const art = metadata?.querySelector<HTMLImageElement>('img');
  const cover = /^https:\/\/i\.scdn\.co\/image\/([a-f0-9]{40})$/.exec(art?.currentSrc || art?.src || '')?.[1] ?? '';
  const title = item.innerText?.trim().slice(0, 140) ?? '';
  return { generation, canSeek, episode, cover, title, rate, speeds: [...speedChoices.keys()], item: item.pathname.split("/").filter(Boolean).pop(), label, forward, rewind, shuffleLabel, repeatLabel, elapsed: times[0], duration: times[1], next: canAdvance, back: canReturn };
}
