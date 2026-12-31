import { locator } from './actions.ts';
import { sight } from './sight.ts';

const origin = 'https://open.spotify.com';
type Request = { action?: string; generation?: string; expected?: string; previousRate?: string; path?: string; item?: string; turn?: number;
  page?: string; until?: number };

type StartRequest = Request & { submissionId?: string; attemptId?: string; target?: string };

type OutputReader = typeof import('./output');
const route = (path: string) => path.replace(/^\/intl-[a-z-]+(?=\/|$)/, '').replace(/\/$/, '') || '/';

// What can be asked for while playing from the applet is off. None of it starts or changes what plays.
const harmless = ['where', 'sight', 'stopLocal', 'sounding', 'idle', 'Close'];

/** With [on] false every command that could start or change what plays is refused here, whoever sends it. */
export function playerReader(currentOwner: (doc: Document) => string | false | null,
    { visible, belongsTo, outputState, destination }: OutputReader, on = true) {
  // The opaque handle is valid only while the same player and local clock
  // remain observable. A transfer away and back retires the old controls.
  let previous: { root: Element; item: string; owner: string; media?: HTMLMediaElement; generation: string } | undefined;

  // Losing a remote label does not make a retained clock local again.
  const transferred = new WeakSet<Element>();

  // Where playback stopped after a pause asked for here. Only that same element,
  // still at that same second, may be started again from outside the page.
  const stoppedAt = new WeakMap<HTMLMediaElement, number>();

  function resumable(media: HTMLMediaElement, output: string) {
    const at = stoppedAt.get(media);
    return media.paused && (output === 'here' || (at !== undefined && Math.abs(media.currentTime - at) < 1));
  }

  function readOutput(doc: Document, media: HTMLMediaElement[], owner: string) {
    const route = outputState(doc, media, owner);
    if (route.output && route.output !== 'here') {
      for (const item of media) transferred.add(item);
      const root = doc.querySelector('[data-testid="npv-container"]');
      if (root) transferred.add(root);
    }
    return route;
  }

  // Every press the applet sends carries a number that only grows. One number at
  // a time is armed here, and a stop disarms it for good. So a press, a tap or a
  // control that arrives after its stop does nothing, however late it is.
  const page = crypto.randomUUID();
  const born = Date.now();
  let floor = 0;
  let armed: number | undefined;
  const current = (turn?: number) => turn === undefined || turn === armed;
  // A press of Play counts only up to this moment on the page's own clock, down to the click itself.
  let until = 0;
  const ripe = (turn?: number) => turn !== undefined && turn === armed && performance.now() < until;

  // A start that did reach the page. It is over once what it asked for was seen
  // to play and that same item then stands paused. Other items say nothing.
  let landed: { turn: number; request: Request; item?: string } | undefined;

  function follow(doc: Document) {
    if (!landed) return;
    const media = Array.from(doc.querySelectorAll<HTMLMediaElement>('audio,video'));
    const clock = matchingClock(doc, media, visible);
    if (!clock) return;
    const item = route(clock.item.pathname);
    if (clock.label === 'Play') {
      if (landed.item === item) landed = undefined;
      return;
    }
    const { request } = landed;
    const wanted = /^\/(?:track|episode)\/[A-Za-z0-9]{22}$/.exec(request.item ?? request.path ?? '')?.[0];
    if (wanted === item) landed.item = item;
  }

  // Once a press was armed here, this document belongs to it for good. The page is out of sight then, so every real
  // press comes from the applet, and only one may pass: the one click on the bound control, with everything about it
  // still true at that very moment. Anything else is stopped before the page or its handlers get to see it, however
  // late it comes. No timer and no stop opens the document again. Only another document does.
  let sealed = false;
  let bound: { control: Element; turn: number; request: Request; fit: () => boolean } | undefined;

  function stands(event: Event) {
    const path = event.composedPath();
    return !!bound && path.includes(bound.control) && path.indexOf(bound.control) <=
      path.findIndex(node => (node as Element).matches?.('a,button,input,select,textarea,[role="button"],[role="link"]')) &&
      ripe(bound.turn) && bound.fit();
  }

  /** Watches [doc] from its first moment, ahead of every handler of the page. */
  function watch(doc: Document) {
    const view = doc.defaultView;
    if (!on || !view) return;
    const check = (event: Event) => {
      if (!sealed || !event.isTrusted) return;
      const click = event.type === 'click';
      // Keys never belong to a start.
      if (!event.type.startsWith('key') && !odd.includes(event.type) && stands(event)) {
        if (click) { landed = { turn: bound!.turn, request: bound!.request }; bound = undefined; }
        return;
      }
      event.stopImmediatePropagation();
      if (event.cancelable) event.preventDefault();
    };
    for (const type of [...presses, ...odd, 'keydown', 'keypress', 'keyup'])
      view.addEventListener(type, check, { capture: true, passive: false });
  }

  // Reads what stands on the page and leaves it, and everything remembered here, alone.
  function look(doc: Document, request: Request) {
    const base = { page, now: performance.now() };
    const owner = currentOwner(doc);
    if (!owner || doc.hidden || doc.defaultView?.navigator.onLine === false) return base;
    const media = Array.from(doc.querySelectorAll<HTMLMediaElement>('audio,video'));
    const seen = sight(doc, { visible, idle: idle(doc), output: destination(doc, media, owner), owner,
      item: request.item, place: occurrence(request, doc, visible) });
    return currentOwner(doc) === owner ? { ...base, member: true, ...seen } : base;
  }

  function playback(request: Request, document: Document) {
    if (document.location.origin !== origin) { previous = undefined; return {}; }
    // The same goes for a document that a press was armed in. What that press started can only be stopped.
    if ((!on || sealed) && request.action && !harmless.includes(request.action)) return {};
    if (request.action === 'arm') {
      // It is meant for this very document, once in its life, and never for longer than half a minute.
      if (request.turn === undefined || request.turn <= floor || request.page !== page) return {};
      const left = (request.until ?? NaN) - performance.now();
      if (!(left > 0 && left <= 30_000)) return {};
      until = request.until!;
      armed = floor = request.turn;
      sealed = true;
      return { armed, page };
    }
    if (request.action === 'where')
      return { page, born, there: !!request.path && route(decodeURI(document.location.pathname)) === route(decodeURI(request.path)) };
    if (request.action === 'sight') return look(document, request);
    follow(document);
    const before = previous;
    previous = undefined;
    if (request.action === 'stopLocal') {
      if (request.turn !== undefined && request.turn > floor) floor = request.turn;
      if (armed === undefined || request.turn === undefined || armed <= request.turn) armed = undefined;
      const sounding = !idle(document);
      const media = Array.from(document.querySelectorAll<HTMLMediaElement>('audio,video'));
      const { output } = readOutput(document, media, '');
      const end = pauseLocal(document);
      follow(document);
      const remote = ['remote', 'connect', 'cast'].includes(output);
      // It looks as if something plays, and nothing on this page could be paused for it.
      const unresolved = sounding && !remote && !end.paused && media.every(item => item.paused || item.ended);
      return { ...end, sounding, page, remote, ...(unresolved && { unresolved }), ...(landed && { landed: landed.turn }) };
    }
    if (!current(request.turn)) return {};
    if (request.action === 'sounding') return { sounding: !idle(document) };
    // A page that has not drawn its player yet looks quiet too, so only a signed-in one can say so.
    if (request.action === 'idle') return { idle: !document.hidden && !!currentOwner(document) && idle(document) };
    if (document.hidden || document.defaultView?.navigator.onLine === false) return {};
    const owner = currentOwner(document);
    if (!owner) return {};
    if (request.action === 'Close') return closePlayer(document, visible);
    const media = Array.from(document.querySelectorAll<HTMLMediaElement>('audio,video'));
    const output = readOutput(document, media, owner);
    const clock = !output.output || output.output === 'here' ? matchingClock(document, media, visible) : undefined;
    if (currentOwner(document) !== owner) return {};
    if (!clock || !belongsTo(clock.item, owner) || !belongsTo(clock.local ?? clock.root, owner)) {
      const folded = !request.action && miniBar(document, visible) ? { folded: true } : {};
      return !request.action && (output.output || output.picker || output.volume) ? { ...output, ...folded } : folded;
    }
    const { root, item, local } = clock;
    const source = local ?? root;
    if (output.output === 'here') transferred.delete(source);
    if (transferred.has(source)) return request.action ? {} : { output: 'unknown' };
    const generation = before && before.root === root && before.owner === owner && before.item === item.pathname && before.media === local
      ? before.generation : crypto.randomUUID();
    previous = { root, item: item.pathname, owner, media: local, generation };
    const controls = localTransport(request, clock, generation, visible, !local || resumable(local, output.output));
    if (request.action === 'Play' && request.turn !== undefined && 'dispatched' in controls)
      landed = { turn: request.turn, request: { path: route(item.pathname) } };
    if (local && request.action === 'Pause' && 'dispatched' in controls) stoppedAt.set(local, local.currentTime);
    return request.action ? controls : { ...output, ...controls };
  }

  // Safety pause on backgrounding or timer expiry acts on the local media
  // element and on nothing else. The phone layout keeps its sound out of the
  // document. There Spotify's own button could pause another device or start the
  // music again, so it is only read. Muting the page is up to the applet.
  function pauseLocal(doc: Document) {
    previous = undefined;
    const unknown = { paused: false, observed: 0 };
    if (doc.location.origin !== origin) return unknown;
    const media = Array.from(doc.querySelectorAll<HTMLMediaElement>('audio,video'));
    const { output } = readOutput(doc, media, '');
    if (output && output !== 'here') return unknown;
    const clock = matchingClock(doc, media, visible);
    if (!clock || transferred.has(clock.local ?? clock.root)) return unknown;
    const owner = currentOwner(doc);
    if (!doc.hidden && !owner) return unknown;
    if (owner && (!belongsTo(clock.item, owner) || !belongsTo(clock.local ?? clock.root, owner))) return unknown;
    if (!clock.local) return { paused: clock.label === 'Play', observed: 1 };
    if (!clock.local.paused) {
      clock.local.pause();
      stoppedAt.set(clock.local, clock.local.currentTime);
    }
    return { paused: clock.local.paused, observed: 1 };
  }

  // A browser lets a page start sound only from a real press, so starting is a
  // command that sends one, for the proven owner and for exactly this page or row.
  let revision = 1;
  let pressed: { args: StartRequest; accepted: () => boolean } | undefined;

  function startPlan({ document: doc }: { document: Document }, args: StartRequest) {
    const owner = currentOwner(doc);
    const href = doc.location.href;
    const found = occurrence(args, doc, visible);
    const same = () => doc.location.href === href && currentOwner(doc) === owner;
    // Everything the press relies on, read from the page as it stands now.
    const fit = () => {
      const now = occurrence(args, doc, visible);
      const seen = look(doc, args);
      return same() && !!now && now.control === found?.control && now.row === found.row && 'output' in seen &&
        seen.action === 'Play' && ['neutral', 'none'].includes(seen.output) && seen.idle && !seen.doubt;
    };
    if (!on || !sealed || landed || !owner || !found || !ripe(args.turn) || !fit() || !args.submissionId || !args.attemptId || !args.target)
      throw Error('Nothing to play here');
    // Spotify took the press once a play button turns into Pause. Whether anything sounds is for the player's clock to say.
    const accepted = () => same() && Array.from(doc.querySelectorAll('[data-testid="npv-play-button"],[data-testid="control-button-playpause"]'))
      .some(node => /^Pause\b/.test(node.getAttribute('aria-label')?.trim() ?? ''));
    return {
      steps: [{ op: 'click', input: 'trusted', target: { css: locator(found.control) } }],
      guard(element: Element | null) {
        bound = undefined;
        if (landed || element !== found.control || !ripe(args.turn) || !fit()) return false;
        pressed = { args, accepted };
        bound = { control: found.control, turn: args.turn!, request: args, fit };
        return true;
      },
      until: accepted, deadlineMs: 6000,
    };
  }

  function startEvidence(_doc: Document, input?: unknown) {
    const args = input as StartRequest | undefined;
    if (pressed && args?.submissionId === pressed.args.submissionId && args.attemptId === pressed.args.attemptId &&
        args.target === pressed.args.target && pressed.accepted()) {
      pressed = undefined;
      return { revision: String(++revision), target: args.target, submissionId: args.submissionId,
        attemptId: args.attemptId, accepted: true };
    }
    return { revision: String(revision) };
  }

  return { playback, pauseLocal, startPlan, startEvidence, watch };
}

// True when nothing here could make a sound: every element is paused, and the
// site's own button and media session agree.
function idle(doc: Document) {
  return Array.from(doc.querySelectorAll<HTMLMediaElement>('audio,video')).every(media => media.paused || media.ended) &&
    doc.defaultView?.navigator.mediaSession?.playbackState !== 'playing' &&
    !Array.from(doc.querySelectorAll('[data-testid="control-button-playpause"],[data-testid="npv-play-button"]'))
      .some(button => /^Pause\b/.test(button.getAttribute('aria-label')?.trim() ?? ''));
}

// The phone layout shows the clock only in its full player. While just the small bar
// stands there, what plays can't be read, and only the person opens the player.
function miniBar(doc: Document, visible: OutputReader['visible']) {
  if (Array.from(doc.querySelectorAll('[data-testid="npv-container"]')).some(visible)) return;
  const bars = Array.from(doc.querySelectorAll('[data-testid="floating-now-playing-bar"]')).filter(visible);
  return bars.length === 1;
}

function closePlayer(doc: Document, visible: OutputReader['visible']) {
  const buttons = Array.from(doc.querySelectorAll<HTMLButtonElement>('[data-testid="npv-container"] button'))
    .filter(button => visible(button) && button.getAttribute('aria-label') === 'Close');
  if (buttons.length !== 1) return {};
  buttons[0].click();
  return { dispatched: true };
}

const presses = ['pointerdown', 'pointerup', 'touchstart', 'touchend', 'mousedown', 'mouseup', 'click'];
// Nothing here ever sends one of these.
const odd = ['auxclick', 'dblclick', 'contextmenu', 'dragstart', 'beforeinput', 'wheel'];

const plain = (text?: string | null) => text?.replace(/\s+/g, ' ').trim() ?? '';

/**
 * The one place on a public list where the wanted song stands, with the one control there that says exactly what it
 * does to that song. The whole-list button, a row that only plays when tapped, a song that stands there twice and a
 * control with any other words are nothing this may press.
 */
function occurrence(request: Request, doc: Document, visible: OutputReader['visible']) {
  if (!/^\/(?:album|artist|playlist)\/[A-Za-z0-9]{22}$/.test(request.path ?? '') || route(doc.location.pathname) !== request.path) return;
  if (!/^\/track\/[A-Za-z0-9]{22}$/.test(request.item ?? '')) return;
  const mains = doc.querySelectorAll('main,[role="main"]');
  if (mains.length !== 1) return;
  const links = Array.from(mains[0].querySelectorAll<HTMLAnchorElement>('a[href]'));
  const names = (link: HTMLAnchorElement) => link.origin === origin && !link.username && !link.password ? route(link.pathname) : '';
  // Hidden ones count too. Wherever else the song stands, it isn't certain which of them a press would start.
  const own = links.filter(link => names(link) === request.item);
  const row = own[0]?.closest('[data-testid="tracklist-row"],[data-testid="track-row"],[role="row"]');
  if (!row || !visible(row) || own.some(link => !row.contains(link)) || row.querySelector('[role="row"]')) return;
  if (links.some(link => row.contains(link) && /^\/(?:track|episode)\//.test(names(link)) && names(link) !== request.item)) return;
  const controls = Array.from(row.querySelectorAll<HTMLElement>('button,[role="button"]'))
    .filter(node => /^(?:Play|Pause|Resume)\b/i.test(plain(node.getAttribute('aria-label')) || plain(node.innerText)));
  const [control] = controls;
  if (controls.length !== 1 || !control.matches('button:not([disabled])') || !visible(control) ||
      control.closest('[aria-disabled="true"],a') || control.querySelector('a,button,input,[role="button"]')) return;
  const label = plain(control.getAttribute('aria-label'));
  const title = plain(own.find(link => plain(link.innerText))?.innerText);
  // "Play next" and its like do something else, also where a song happens to be called that.
  if (/^Play (?:next|last|later|all|now)$/i.test(label)) return;
  const [, action, rest] = /^(Play|Pause)(?: (.+))?$/.exec(label) ?? [];
  if (!action || rest && (!title || rest !== title && !rest.startsWith(title + ' by '))) return;
  return { row, control, action };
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
  // The phone layout has no audio element to compare with. Its own connect
  // button must be there, since that is what names another device.
  if (!media.length && enabled('connect')) return { root, item, toggle, times, label, enabled, local: undefined };
  const local = media.filter(element => !element.ended && !element.error &&
    element.readyState >= 2 && element.paused === (label === 'Play') &&
    (!element.remote || element.remote.state === 'disconnected') &&
    Math.abs(element.duration - seconds(times[1])) < 2 &&
    Math.abs(element.currentTime - seconds(times[0])) < 2);
  if (local.length !== 1) return;
  return { root, item, toggle, times, label, enabled, local: local[0] };
}

function localTransport(request: Request, clock: NonNullable<ReturnType<typeof matchingClock>>,
    generation: string, visible: OutputReader['visible'], resume: boolean) {
  const { root, item, local, toggle, times, label, enabled } = clock;
  const next = enabled('skip-forward');
  const back = enabled('skip-previous');
  // A paused element can remain at the handoff point after a Connect transfer.
  // Keep it available for pause confirmation. The only command it accepts is Play,
  // and only when this device is confirmed or the pause came from here.
  if (label === 'Play' && request.action && !(request.action === 'Play' && resume)) return {};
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
    'input[type=range][data-testid="playback-progressbar"],[data-testid="npv-progress-bar"] input[type=range],[data-testid="npv-progress-bar-wrapper"] input[type=range]');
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
  const rate = episode && local ? String(local.playbackRate) : '';
  if (rate && Number.isFinite(local?.playbackRate)) {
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
  const byline = Array.from(metadata?.querySelectorAll<HTMLAnchorElement>('a:is([href*="/artist/"],[href*="/show/"])') ?? [])
    .filter(visible).map(link => link.innerText?.trim()).filter(Boolean).slice(0, 6).join(', ').slice(0, 140);
  const extra = { ...(byline && { byline }), ...(label === 'Play' && resume && { resume }) };
  return { ...extra, generation, canSeek, episode, cover, title, rate, speeds: [...speedChoices.keys()], item: item.pathname.split("/").filter(Boolean).pop(), label, forward, rewind, shuffleLabel, repeatLabel, elapsed: times[0], duration: times[1], next: canAdvance, back: canReturn };
}
