import { test } from 'node:test';
import assert from 'node:assert/strict';
import { currentOwner, currentTrack, visibleCollection } from './collection.ts';
import { linkedResults, rememberLinks } from './search.ts';
import { playerReader } from './playback.ts';
import * as output from './output.ts';

const { playback, pauseLocal } = playerReader(currentOwner, output);

const origin = 'https://open.spotify.com';
const id = 'A'.repeat(22);
function node(overrides = {}) {
  return {
    origin, childElementCount: 0, closest: () => null, getClientRects: () => [{}],
    getAttribute: () => null, querySelector: () => null, matches: () => false, ...overrides,
  };
}

function page(links, pathname = '/') {
  const grid = node({ querySelectorAll: () => links });
  const region = node({ querySelectorAll: () => links, querySelector: s =>
    s.includes('playlist-tracklist') && pathname.startsWith('/playlist/') ? grid : null });
  const login = node();
  const doc = {
    location: { origin, pathname },
    querySelector: selector => selector.startsWith('main') ? region : null,
    querySelectorAll: selector => selector.includes('login-button') ? [login] : [],
  };
  return doc;
}

test('guest Home excludes private collections, redirects and foreign links', () => {
  const track = node({ pathname: '/track/' + id, innerText: 'A song' });
  const doc = page([track, { ...track, pathname: '/collection/tracks' },
    { ...track, username: 'example' }, { ...track, origin: 'https://invalid.example' }]);
  assert.equal(currentOwner(doc), false);
  assert.deepEqual(visibleCollection(doc, true).map(row => row.value.title), ['A song']);
  doc.querySelectorAll = () => [];
  assert.equal(currentOwner(doc), null);
  assert.deepEqual(visibleCollection(doc, true), []);
});

test('only one visible account anchor proves the owner', () => {
  const doc = page([]);
  const profile = node({ pathname: '/user/fixtureA' });
  let widgets = [profile];
  doc.querySelectorAll = selector => selector.includes('user-widget-link') ? widgets : [];
  assert.equal(currentOwner(doc), 'fixtureA');
  widgets = [{ ...profile, pathname: '/user/..' }];
  assert.equal(currentOwner(doc), null);
  widgets = [profile, profile];
  assert.equal(currentOwner(doc), null);
  widgets = [{ ...profile, getClientRects: () => [] }];
  assert.equal(currentOwner(doc), null);
  widgets = [{ ...profile, origin: 'https://invalid.example' }];
  assert.equal(currentOwner(doc), null);
});

test('playlist rows retain duplicate occurrences and enforce a read budget', () => {
  const song = node({ pathname: '/track/' + id, innerText: 'One'.repeat(80) });
  const doc = page(Array.from({ length: 200 }, () => ({ ...song })), '/playlist/' + id);
  const rows = visibleCollection(doc);
  assert.ok(rows.length > 1 && rows.length <= 100);
  assert.equal(new Set(rows.map(row => row.key)).size, rows.length);
  assert.equal(rows[0].value.destination, rows[1].value.destination);
  assert.equal(rows[0].value.title.length, 160);
  assert.deepEqual(visibleCollection(doc, true), []);
});

test('mixed search checks the input, kind, origin and occurrence before publishing', () => {
  const a = node({ pathname: '/artist/' + id, innerText: 'Fixture' });
  const links = [a, a, { ...a, pathname: '/album/' + id }, { ...a, pathname: '/user/..' },
    { ...a, origin: 'https://invalid.example' }, { ...a, pathname: '/genre/mood' }];
  const doc = page(links, '/search/fixture');
  const body = { ownerDocument: doc, querySelector: doc.querySelector, querySelectorAll: () => [node({ value: ' Fixture ' })] };
  assert.deepEqual(linkedResults(body, 'wrong'), []);
  assert.deepEqual(linkedResults(body, 'fixture').map(hit => hit.kind), ['artist', 'album', 'genre']);
  rememberLinks(body);
  doc.location.pathname = '/search/new';
  body.querySelectorAll = () => [node({ value: 'new' })];
  assert.deepEqual(linkedResults(body, 'new'), []);
  links.push({ ...a, innerText: 'New artist' });
  assert.deepEqual(linkedResults(body, 'new').map(hit => hit.title), ['New artist']);
});

function player() {
  const events = [];
  const media = { paused: false, currentTime: 10, duration: 120, readyState: 3,
    remote: { state: 'disconnected' }, pause() { this.paused = true; } };
  const item = node({ pathname: '/episode/' + id });
  const toggle = node({ getAttribute: () => media.paused ? 'Play' : 'Pause', click: () => events.push('toggle') });
  const slider = node({ min: '0', max: '120', valueAsNumber: 10, dispatchEvent: e => events.push(e.type) });
  const root = node({
    querySelectorAll: s => s.includes('time-labels') ? [{ textContent: '0:10' }, { textContent: '2:00' }] :
      s.includes('metadata') ? [item] : s.includes('npv-play-button') ? [toggle] : s.includes('range') ? [slider] : [],
  });
  const profile = node({ pathname: '/user/fixture' });
  const view = { signals: [], controls: [], profiles: [profile], clocks: [media], roots: [root] };
  const doc = {
    location: { origin }, querySelector: () => null,
    querySelectorAll: s => {
      if (s === 'audio,video') return view.clocks;
      if (s.includes('user-widget-link')) return view.profiles;
      if (s.includes('connect-bar')) return view.signals;
      if (s.includes('role="slider"')) return view.controls;
      if (s === '[data-testid="npv-container"]') return view.roots;
      return [];
    },
  };
  return { media, slider, events, item, doc, view, profile, root };
}

test('only a matching local clock permits a bounded seek', () => {
  const { doc, events, slider } = player();
  const state = playback({}, doc);
  assert.ok(state.canSeek && state.episode);
  const seek = expected => playback({ action: 'Seek', generation: state.generation, expected }, doc);
  for (const invalid of ['120', '-1', 'NaN', '5.5']) assert.deepEqual(seek(invalid), {});
  slider.max = '1';
  assert.equal(playback({}, doc).canSeek, false);
  assert.deepEqual(seek('30'), {});
  slider.max = '120';
  assert.deepEqual(seek('30'), { dispatched: true });
  assert.deepEqual(events, ['input', 'change']);
  assert.equal(slider.valueAsNumber, 30);
});

test('remote playback, paused handoff and replaced items cannot receive old commands', () => {
  const { doc, media, item, events, view } = player();
  const { generation } = playback({}, doc);
  media.remote.state = 'connected';
  assert.equal(playback({}, doc).output, 'remote');
  assert.equal(pauseLocal(doc).observed, 0);
  assert.equal(media.paused, false);
  media.remote.state = 'disconnected';
  assert.equal(pauseLocal(doc).observed, 0);
  view.signals = [device('This device')];
  assert.ok(playback({}, doc).generation);
  assert.deepEqual(pauseLocal(doc), { observed: 1, paused: true });
  assert.deepEqual(playback({ action: 'Play', generation }, doc), {});
  media.paused = false;
  item.pathname = '/track/' + 'B'.repeat(22);
  assert.deepEqual(playback({ action: 'Pause', generation }, doc), {});
  assert.deepEqual(events, []);
});

function device(label, overrides = {}) {
  return node({ getAttribute: key => key === 'aria-label' ? label : null,
    click: () => assert.fail('unexpected device action'), ...overrides });
}

test('device status works without a clock and never exports names or dispatches a remote action', () => {
  const { doc, view, media, events } = player();
  const picker = device('Connect to a device', { matches: s => s.startsWith('button') });
  const volume = device('Volume', { matches: s => s.includes('slider') });
  view.controls = [picker, volume];
  for (const [label, output] of [
    ['Spotify Connect, Listening on Fixture speaker', 'connect'], ['Playing on Fixture', 'remote'], ['Casting to Fixture television', 'cast'],
    ['Connecting to Fixture speaker…', 'pending'], ['Playback transfer failed', 'failed'],
    ['Transfer timed out', 'timeout'], ['Unrecognized destination', 'unknown'],
  ]) {
    const { generation } = playback({}, doc);
    assert.ok(generation);
    view.signals = [device(label)];
    assert.deepEqual(playback({ action: 'Pause', generation }, doc), {});
    const state = playback({}, doc);
    assert.equal(state.output, output);
    assert.equal(state.generation, undefined);
    assert.ok(!JSON.stringify(state).includes('Fixture'));
    assert.equal(pauseLocal(doc).observed, 0);
    assert.equal(media.paused, false);
    view.clocks = [];
    assert.equal(playback({}, doc).output, output);
    view.signals = [];
    view.clocks = [media];
    assert.deepEqual(playback({ action: 'Pause', generation }, doc), {});
    assert.equal(playback({}, doc).output, 'unknown');
    view.signals = [device('This device')];
  }
  assert.deepEqual(events, []);
});

test('only unique enabled and labeled Spotify controls allow a device or volume hint', () => {
  const { doc, view } = player();
  const picker = device('Connect to a device', { matches: s => s.startsWith('button') });
  const volume = device('Volume', { matches: s => s.includes('slider') });
  view.clocks = [];
  view.signals = [device('Casting to Fixture')];
  view.controls = [picker, volume];
  assert.deepEqual(playback({}, doc), { output: 'cast', picker: true, volume: true });
  view.controls = [picker, picker, volume, volume];
  assert.deepEqual(playback({}, doc), { output: 'cast', picker: false, volume: false });
  view.controls = [{ ...picker, closest: () => ({}) }, { ...volume, getClientRects: () => [] },
    device('Playback position', { matches: () => true }), device('Volume', { matches: () => false })];
  assert.deepEqual(playback({}, doc), { output: 'cast', picker: false, volume: false });
});

test('contradictory signals, retained account nodes, loss of proof and disconnect hide output details', () => {
  const { doc, view, profile } = player();
  const { generation } = playback({}, doc);
  const a = device('Spotify Connect, Playing on Fixture A');
  view.signals = [a, device('Spotify Connect, Playing on Fixture B')];
  assert.deepEqual(playback({}, doc), { output: 'unknown' });
  view.signals = [a, device('Casting to Fixture B', { getClientRects: () => [] })];
  assert.equal(playback({}, doc).output, 'connect');
  profile.pathname = '/user/second';
  assert.deepEqual(playback({}, doc), { output: 'unknown' });
  view.signals = [];
  assert.deepEqual(playback({}, doc), {});
  assert.deepEqual(playback({ action: 'Pause', generation }, doc), {});
  view.signals = [device('Casting to Fixture C')];
  assert.equal(playback({}, doc).output, 'cast');
  doc.hidden = true;
  assert.deepEqual(playback({}, doc), {});
  doc.hidden = false;
  doc.defaultView = { navigator: { onLine: false } };
  assert.deepEqual(playback({}, doc), {});
  view.profiles = [];
  doc.defaultView.navigator.onLine = true;
  assert.deepEqual(playback({}, doc), {});
});

test('a device label alone cannot unlock transport and local controls expire on clock or account changes', () => {
  const { doc, view, events, media, root } = player();
  view.signals = [device('This device')];
  const { generation } = playback({}, doc);
  assert.ok(generation);
  media.currentTime = 55;
  assert.deepEqual(playback({}, doc), { output: 'here', picker: false, volume: false });
  assert.equal(pauseLocal(doc).observed, 0);
  media.currentTime = 10;
  assert.deepEqual(playback({ action: 'Pause', generation }, doc), {});
  view.roots = [root, root];
  assert.equal(playback({}, doc).generation, undefined);
  view.roots = [root];
  view.clocks = [{ ...media }];
  const current = playback({}, doc);
  assert.ok(current.generation);
  assert.deepEqual(playback({ action: 'Pause', generation }, doc), {});
  view.profiles = [];
  assert.deepEqual(playback({ action: 'Pause', generation: current.generation }, doc), {});
  view.profiles = [node({ pathname: '/user/fixture' })];
  assert.notEqual(playback({}, doc).generation, current.generation);
  assert.deepEqual(events, []);
});

test('browser remote state never implies Cast, transfer success or local playback', () => {
  const { doc, view, media } = player();
  media.remote.state = 'connecting';
  assert.equal(playback({}, doc).output, 'pending');
  media.remote.state = 'connected';
  assert.equal(playback({}, doc).output, 'remote');
  view.signals = [device('This device')];
  assert.deepEqual(playback({}, doc), { output: 'unknown' });
  view.signals = [device('Casting to Fixture')];
  assert.equal(playback({}, doc).output, 'cast');
  view.signals = [device('Transfer failed')];
  assert.equal(playback({}, doc).output, 'failed');
  view.signals = [];
  media.remote.state = 'disconnected';
  assert.equal(playback({}, doc).output, 'unknown');
  view.clocks = [{ ...media }];
  assert.ok(playback({}, doc).generation);
});

test('the device picker cannot obscure a visible output or reconcile conflicting labels', () => {
  const { doc, view } = player();
  view.signals = [device('Connect to a device', { innerText: 'Listening on Fixture speaker',
    matches: s => s.includes('connect-bar') })];
  assert.equal(playback({}, doc).output, 'connect');
  view.signals = [device('This device', { innerText: 'Casting to Fixture television' })];
  assert.deepEqual(playback({}, doc), { output: 'unknown' });
  view.signals = [device('Transfer failed'), device('Transfer timed out')];
  assert.deepEqual(playback({}, doc), { output: 'unknown' });
  view.signals = [device('Transfer failed'), device('Playing on Fixture')];
  assert.equal(playback({}, doc).output, 'failed');
  view.signals = [device('No other devices found')];
  assert.equal(playback({}, doc).output, 'unknown');
});

test('a switched account cannot pause the retained local clock', () => {
  const { doc, profile, media } = player();
  const { generation } = playback({}, doc);
  profile.pathname = '/user/replacement';
  assert.deepEqual(playback({ action: 'Pause', generation }, doc), {});
  assert.equal(playback({ action: 'stopLocal' }, doc).observed, 0);
  assert.equal(media.paused, false);
});

test('a proof change during the device read discards the entire result', () => {
  const { doc, profile, view } = player();
  view.signals = [device('Casting to Fixture', { getClientRects() {
    profile.pathname = '/user/other';
    return [{}];
  } })];
  assert.deepEqual(playback({}, doc), {});
});

test('a hidden player can pause only the unique matching local clock', () => {
  const { doc, media, view } = player();
  doc.hidden = true;
  view.profiles = [];
  assert.deepEqual(playback({}, doc), {});
  assert.deepEqual(pauseLocal(doc), { observed: 1, paused: true });
  media.paused = false;
  view.signals = [device('Casting to Fixture')];
  assert.equal(pauseLocal(doc).observed, 0);
  assert.equal(media.paused, false);
});

test('guest shelves disappear when an account widget replaces the login marker', () => {
  const doc = page([node({ innerText: 'A show', pathname: '/show/' + id })]);
  assert.equal(visibleCollection(doc, true).length, 1);
  const original = doc.querySelector;
  doc.querySelector = selector => selector.includes('user-widget') ? node() : original(selector);
  assert.deepEqual(visibleCollection(doc, true), []);
});

test('a mismatched clock or ambiguous local audio hides transport', () => {
  const { doc, media, view } = player();
  media.currentTime = 45;
  assert.deepEqual(playback({}, doc), {});
  media.currentTime = 10;
  view.clocks = [media, { ...media }];
  assert.deepEqual(playback({}, doc), {});
});

test('a long mixed result still fits one feed window', () => {
  const links = Array.from({ length: 200 }, (_, n) => node({
    pathname: '/playlist/' + String(n).padStart(22, '0'),
    innerText: '長'.repeat(180),
  }));
  const doc = page(links, '/search/list');
  const body = { ownerDocument: doc, querySelector: doc.querySelector, querySelectorAll: () => [node({ value: 'list' })] };
  const hits = linkedResults(body, 'list');
  assert.ok(hits.length > 0 && hits.length <= 72);
  const row = { payload: JSON.stringify({ term: 'list', kind: 'all', hits }) };
  assert.ok(Buffer.byteLength(JSON.stringify(row)) < 32768);
});

test('a mobile title needs a visible explicit type and a fresh row', () => {
  const doc = page([], '/search/jazz');
  const subtitle = node({ textContent: 'Album • Fixture' });
  const card = node({ contains: other => other === subtitle, querySelectorAll: () => [title] });
  const title = node({
    id: 'listrow-title-' + id, textContent: 'Public title',
    closest: selector => selector.startsWith('[role="group"]') ? card : null,
    parentElement: { nextElementSibling: subtitle },
  });
  const root = node({ querySelectorAll: selector => selector === 'a[href]' ? [] : [title] });
  const body = { ownerDocument: doc, querySelector: () => root, querySelectorAll: () => [node({ value: 'jazz' })] };
  assert.equal(linkedResults(body, 'jazz')[0].kind, 'album');
  subtitle.textContent = 'Playlist • Fixture';
  assert.equal(linkedResults(body, 'jazz')[0].kind, 'playlist');
  subtitle.textContent = 'Unknown';
  assert.deepEqual(linkedResults(body, 'jazz'), []);
  subtitle.textContent = 'Song';
  doc.location.pathname = '/search/other';
  body.querySelectorAll = () => [node({ value: 'other' })];
  assert.deepEqual(linkedResults(body, 'other'), []);
});

test('a menu profile proves the owner only inside the visibly expanded widget’s own menu', () => {
  const doc = page([]);
  const button = node({ getAttribute: key => key === 'aria-controls' ? 'account-menu' : null });
  const profile = node({ pathname: '/user/demo', innerText: 'Profile' });
  const menu = node({ matches: s => s === '[role="menu"]', querySelectorAll: () => [profile] });
  doc.querySelectorAll = s => s.startsWith('button') ? [button] : [];
  doc.getElementById = key => key === 'account-menu' ? menu : null;
  assert.equal(currentOwner(doc), 'demo');
  profile.innerText = 'Recommended';
  assert.equal(currentOwner(doc), null);
  profile.innerText = 'Profile';
  menu.querySelectorAll = () => [profile, profile];
  assert.equal(currentOwner(doc), null);
  doc.getElementById = () => null;
  assert.equal(currentOwner(doc), null);
});

function accountPage(links, path) {
  const doc = page(links, path);
  doc.querySelectorAll = selector => selector.startsWith('a[data-testid="user-widget-link"]')
    ? [node({ pathname: '/user/example' })] : [];
  return doc;
}

test('concert links retain their own venue and date without exposing external ticket addresses', () => {
  const when = node({ getAttribute: () => '2027-02-15T19:30:00+05:30' });
  const card = node({ querySelector: s => s.includes('venue') ? { textContent: 'Demo Hall' } : s === 'time' ? when : null });
  const event = node({ innerText: 'Band', pathname: '/concert/' + id, closest: s => s.includes('event-card') ? card : null });
  const doc = page([{ ...event, origin: 'https://tickets.invalid' }, { ...event, pathname: '/artist/' + id }, event], '/concerts');
  const rows = visibleCollection(doc, true);
  assert.equal(rows.length, 1);
  assert.equal(rows[0].value.venue, 'Demo Hall');
  assert.equal(rows[0].value.date, '2027-02-15');
  assert.equal(rows[0].value.time, '19:30');
  assert.equal(rows[0].value.kind, 'concert');
  when.getAttribute = () => 'invalid';
  assert.equal(visibleCollection(doc, true)[0].value.time, '');
  doc.location.pathname = '/';
  assert.deepEqual(visibleCollection(doc, true).map(x => x.value.kind), ['artist']);
});

test('recent and social lists require proof and exclude unrelated following links', () => {
  const links = [node({ pathname: '/user/other', innerText: 'Friend' }),
    node({ pathname: '/user/other/following', innerText: 'Someone else' }),
    node({ pathname: '/user/..', innerText: 'Bad path' }),
    node({ pathname: '/track/' + id, innerText: 'Track' })];
  const path = '/user/example/following';
  assert.deepEqual(visibleCollection(page(links, path), true), []);
  assert.deepEqual(visibleCollection(page(links, path)), []);
  const verified = accountPage(links, path);
  const list = visibleCollection(verified);
  assert.deepEqual(list.map(x => x.value.destination), ['/user/other']);
  assert.equal(list[0].value.activity, 'Following');
  verified.location.pathname = '/recently-played';
  assert.equal(visibleCollection(verified)[1].value.activity, 'Recently played');
  verified.querySelectorAll = () => [];
  assert.deepEqual(visibleCollection(verified), []);
});

test('playlist rows show verified album and creator links and retain the playing marker', () => {
  const album = node({ pathname: '/album/' + id, innerText: 'Demo album' });
  const artist = node({ pathname: '/artist/' + id, innerText: 'Demo artist' });
  const card = node({ matches: s => s.includes('aria-current'),
    querySelector: s => s.includes('/album/') ? album : s.includes('/artist/') ? artist : null });
  const track = node({ innerText: 'Track', pathname: '/track/' + id, closest: s => s.includes('track-row') ? card : null });
  const doc = accountPage([artist, track, album], '/playlist/' + id);
  const rows = visibleCollection(doc);
  assert.equal(rows.length, 1);
  assert.equal(rows[0].value.albumLink, '/album/' + id);
  assert.equal(rows[0].value.creatorLink, '/artist/' + id);
  assert.ok(rows[0].value.current);
  album.origin = 'https://foreign.invalid';
  assert.equal(visibleCollection(doc)[0].value.albumLink, '');
});

test('queue groups separate now playing, additions and source continuation', () => {
  const rows = ['Now playing', 'Next in queue', 'Next from Demo', 'Elsewhere'].map(label =>
    node({ pathname: '/track/' + id, innerText: label, closest: s => s.includes('queue-tracklist') ?
      node({ getAttribute: () => label }) : null }));
  const panel = node({ querySelectorAll: () => rows });
  const doc = accountPage([], '/');
  const query = doc.querySelector;
  doc.querySelector = s => s.includes('queue-panel') ? panel : query(s);
  assert.deepEqual(visibleCollection(doc).map(x => x.value.queueGroup), ['Now playing', 'Next in queue', 'Next from Demo']);
  doc.querySelectorAll = () => [];
  assert.deepEqual(visibleCollection(doc), []);
});

test('speed only changes through a unique visible episode option at the original local rate', () => {
  const { media, doc, item, view } = player();
  media.playbackRate = 1;
  const root = doc.querySelectorAll('[data-testid="npv-container"]')[0];
  const query = root.querySelectorAll;
  let clicks = 0;
  const button = node({ textContent: '1.5×', click: () => { clicks++; media.playbackRate = 1.5; } });
  let speeds = [button];
  root.querySelectorAll = s => s.includes('playback-speed') ? speeds : query(s);
  const before = playback({}, doc);
  const request = { generation: before.generation, action: 'Speed', previousRate: '1', expected: '1.5' };
  assert.deepEqual(before.speeds, ['1.5']);
  speeds = [button, button];
  assert.deepEqual(playback(request, doc), {});
  speeds = [button];
  media.remote.state = 'connected';
  assert.deepEqual(playback(request, doc), {});
  media.remote.state = 'disconnected';
  assert.deepEqual(playback(request, doc), {});
  view.signals = [device('This device')];
  request.generation = playback({}, doc).generation;
  assert.deepEqual(playback(request, doc), { dispatched: true });
  assert.equal(playback({}, doc).rate, '1.5');
  assert.deepEqual(playback(request, doc), {});
  item.pathname = '/track/' + id;
  assert.deepEqual(playback({}, doc).speeds, []);
  assert.equal(clicks, 1);
});

test('shuffle and repeat reject ambiguous names and stale desired state', () => {
  const { doc } = player();
  const root = doc.querySelectorAll('[data-testid="npv-container"]')[0];
  const query = root.querySelectorAll;
  let shuffle = 'Enable shuffle';
  let repeat = 'Enable repeat one';
  const toggle = node({ getAttribute: () => shuffle, click: () => { shuffle = 'Disable shuffle'; } });
  const loop = node({ getAttribute: () => repeat, click: () => { repeat = 'Disable repeat'; } });
  root.querySelectorAll = s => s.includes('shuffle') ? [toggle] : s.includes('repeat') ? [loop] : query(s);
  const initial = playback({}, doc);
  for (const [action, expected] of [['Shuffle', initial.shuffleLabel], ['Repeat', initial.repeatLabel]]) {
    const request = { action, generation: initial.generation, expected };
    assert.deepEqual(playback(request, doc), { dispatched: true });
    assert.deepEqual(playback(request, doc), {});
  }
  shuffle = 'Shuffle unavailable';
  repeat = 'More repeat options';
  const next = playback({}, doc);
  assert.equal(next.shuffleLabel, '');
  assert.equal(next.repeatLabel, '');
});

test('an empty playlist never shows recommendations as its own tracks', () => {
  const song = node({ pathname: '/track/' + id, innerText: 'Recommendation' });
  const doc = accountPage([song], '/playlist/' + id);
  const main = doc.querySelector('main');
  main.querySelector = () => null;
  assert.deepEqual(visibleCollection(doc), []);
});

import { searchRoute, searchSnapshot } from './search.ts';
import { landing } from './collection.ts';

function phoneSearch(path, term) {
  const doc = page([], path);
  const input = node({ value: term });
  const filter = node({ textContent: 'Podcasts & Shows' });
  const links = [node({ pathname: '/show/' + id, innerText: 'Science review' })];
  const root = node({ querySelectorAll: selector => {
    if (selector.startsWith('button')) return [filter];
    if (selector.startsWith('p[')) return [];
    return links;
  } });
  const body = { ownerDocument: doc, querySelector: () => root,
    querySelectorAll: s => s.includes('combobox') ? [input] : [] };
  return { doc, body, links, filter, input };
}

test('a matching phone search needs no All chip, with or without a category in the address', () => {
  for (const route of ['/search', '/search/all/Science%20podcasts', '/search/science%20podcasts',
    '/intl-en/search/Science%20podcasts/shows', '/search/show/science%20podcasts']) {
    const { body } = phoneSearch(route, 'Science podcasts');
    const result = searchSnapshot(body);
    assert.equal(result.term.toLowerCase(), 'science podcasts');
    assert.deepEqual(result.filters, ['show']);
    assert.deepEqual(result.hits.map(hit => hit.kind), ['show']);
  }
});

test('a matching filter remains usable when Spotify has no identifiable item links', () => {
  const { body, links, filter } = phoneSearch('/search', 'Science podcasts');
  links.length = 0;
  assert.deepEqual(searchSnapshot(body), { term: 'Science podcasts', kind: 'all', filters: ['show'], hits: [] });
  filter.textContent = 'Browse all';
  assert.equal(searchSnapshot(body), undefined);
});

test('a retained phone result cannot move across terms on a stationary search route', () => {
  const { body, input, links, doc } = phoneSearch('/search', 'Science podcasts');
  rememberLinks(body);
  input.value = 'Latest releases';
  assert.deepEqual(searchSnapshot(body).hits, []);
  links.push(node({ pathname: '/album/' + id, innerText: 'New album' }));
  assert.deepEqual(searchSnapshot(body).hits.map(x => x.kind), ['album']);
  doc.location.pathname = '/search/science%20podcasts';
  assert.equal(searchSnapshot(body), undefined);
  doc.location.origin = 'https://example.invalid';
  assert.equal(searchSnapshot(body), undefined);
});

test('a filtered result excludes unrelated rows, retained links and contradictory categories', () => {
  const { body, links, filter, doc } = phoneSearch('/search/Science%20podcasts/artists', 'Science podcasts');
  links.push(node({ pathname: '/artist/' + id, innerText: 'Speaker' }));
  assert.deepEqual(searchSnapshot(body).hits.map(hit => hit.kind), ['artist']);
  filter.matches = () => true;
  assert.equal(searchSnapshot(body), undefined);
  doc.location.pathname = '/search/science%20podcasts';
  assert.deepEqual(searchSnapshot(body).hits, []);
  links[0] = { ...links[0] };
  assert.deepEqual(searchSnapshot(body).hits.map(hit => hit.kind), ['show']);
  assert.equal(searchRoute('/search/unknown/category'), undefined);
  assert.equal(searchRoute('/search/%FF'), undefined);
  assert.equal(searchRoute('/search/album/..'), undefined);
});

test('guest Home distinguishes marketing and cookie banners without inferring a permission decision', () => {
  const doc = page([]);
  const guestLinks = doc.querySelectorAll;
  assert.equal(landing(doc), 'guest');
  doc.querySelectorAll = s => s.startsWith('button') ? [node({ textContent: 'Open app' })] : guestLinks(s);
  assert.equal(landing(doc), 'offer');
  doc.querySelectorAll = s => s.startsWith('#onetrust') ? [node()] : guestLinks(s);
  assert.equal(landing(doc), 'cookies');
  doc.location.origin = 'https://accounts.spotify.com';
  assert.equal(landing(doc), 'unavailable');
});

test('public Browse shows only genre links and excludes recent items', () => {
  const genre = node({ pathname: '/genre/focus', innerText: 'Focus' });
  const doc = page([genre, node({ pathname: '/track/' + id, innerText: 'Song' })], '/search');
  assert.deepEqual(visibleCollection(doc, true).map(x => x.value.destination), ['/genre/focus']);
  doc.location.pathname = '/genre/focus';
  assert.deepEqual(visibleCollection(doc, true).map(x => x.value.destination), ['/track/' + id]);
});

import { listPreview } from './collection.ts';

test('offline reading keeps only display fields, never actions, profile paths or the queue', () => {
  const track = node({ pathname: '/track/' + id, innerText: 'Saved song' });
  const doc = accountPage([track], '/collection/tracks');
  const rows = visibleCollection(doc);
  const original = rows[0].value;
  assert.ok(original.profile);
  const preview = listPreview([...rows, { key: 'person', value: { ...original, kind: 'user' } },
    { key: 'queue', value: { ...original, queueGroup: 'Next in queue' } }]);
  assert.equal(preview.length, 1);
  assert.equal(preview[0].value.title, 'Saved song');
  assert.equal(preview[0].value.offline, true);
  for (const field of ['destination', 'profile', 'current', 'owned', 'creatorLink']) {
    assert.equal(field in preview[0].value, false);
  }
  assert.deepEqual(listPreview(visibleCollection(page([track]), true)), []);
});

test('a nested folder only exposes actual Spotify children under account proof', () => {
  const folder = node({ pathname: '/folder/' + 'B'.repeat(22), innerText: 'Nested' });
  const list = node({ pathname: '/playlist/' + id, innerText: 'Mix' });
  const doc = accountPage([folder, list, { ...folder, origin: 'https://example.invalid' }], '/folder/' + id);
  assert.deepEqual(visibleCollection(doc).map(row => row.value.kind), ['folder', 'playlist']);
  doc.querySelectorAll = () => [];
  assert.deepEqual(visibleCollection(doc), []);
  assert.deepEqual(visibleCollection(page([folder]), true), []);
});

test('a playlist projects only members from its collaborator region', () => {
  const member = node({ pathname: '/user/guest', innerText: 'Collaborator' });
  const doc = accountPage([member], '/playlist/' + id);
  const main = doc.querySelector('main');
  const region = node({ querySelectorAll: () => [member, { ...member, pathname: '/album/' + id }] });
  main.querySelector = s => s.includes('playlist-collaborators') ? region : null;
  assert.deepEqual(visibleCollection(doc).map(row => row.value.artist), ['Collaborator']);
  doc.querySelectorAll = () => [];
  assert.deepEqual(visibleCollection(doc), []);
});

test('ambiguous visible search inputs cannot confirm an otherwise matching route', () => {
  const { body, input } = phoneSearch('/search/Science%20podcasts', 'Science podcasts');
  body.querySelectorAll = () => [input, node({ value: 'Other' })];
  assert.equal(searchSnapshot(body), undefined);
  body.querySelectorAll = () => [input, node({ value: 'Other', getClientRects: () => [] })];
  assert.equal(searchSnapshot(body).hits.length, 1);
});

test('empty search requires Spotify to name the current query and no matching rows', () => {
  const { body, links } = phoneSearch('/search/Long%20query', 'Long query');
  const root = body.querySelector();
  const original = root.querySelectorAll;
  const marker = node({ textContent: 'No results found for “Long query”' });
  root.querySelectorAll = selector => selector.startsWith('h1') ? [marker] : original(selector);
  assert.equal(searchSnapshot(body).empty, undefined);
  links.length = 0;
  assert.equal(searchSnapshot(body).empty, true);
  marker.textContent = 'No results for "Long"';
  assert.equal(searchSnapshot(body).empty, undefined);
  marker.textContent = 'No results for "Long query"';
  marker.getClientRects = () => [];
  assert.equal(searchSnapshot(body).empty, undefined);
});

test('live suggestions reject a stale input even when the route already changed', () => {
  const { body, input, links, doc } = phoneSearch('/search/sci', 'sci');
  assert.equal(searchSnapshot(body).hits.length, 1);
  doc.location.pathname = '/search/science';
  assert.equal(searchSnapshot(body), undefined);
  input.value = 'science';
  assert.deepEqual(searchSnapshot(body).hits, []);
  links[0] = node({ pathname: '/artist/' + id, innerText: 'Science' });
  assert.deepEqual(searchSnapshot(body).hits.map(x => x.title), ['Science']);
});

test('only a visible Spotify session message signals expiry', () => {
  const doc = page([]);
  const original = doc.querySelectorAll;
  const alert = node({ textContent: 'Your session has expired. Please log in again.' });
  doc.querySelectorAll = selector => selector.startsWith('[role="alert"]') ? [alert] : original(selector);
  assert.equal(landing(doc), 'expired');
  alert.getClientRects = () => [];
  assert.equal(landing(doc), 'guest');
  alert.getClientRects = () => [{}];
  alert.textContent = 'Your offer has expired.';
  assert.equal(landing(doc), 'guest');
});

test('author search keeps matching public author links separate from shows and artists', () => {
  const {body, links, filter} = phoneSearch('/search/Robin/authors', 'Robin');
  filter.textContent = 'Authors';
  links.push(node({pathname: '/author/' + id, innerText: 'Robin'}),
    node({pathname: '/artist/' + id, innerText: 'Robin'}),
    node({pathname: '/author/' + id, origin: 'https://example.org', innerText: 'Other'}));
  assert.deepEqual(searchSnapshot(body).hits.map(hit => hit.kind), ['author']);
});

test('direct searches keep the requested type on mobile and desktop and isolate books from shows', () => {
  for (const [prefix, suffix, expected, path] of [
    ['episode', 'episodes', 'episode', '/episode/' + id],
    ['audiobook', 'audiobooks', 'book', '/show/' + id],
    ['user', 'users', 'user', '/user/sample.name'],
    ['genre', 'genres', 'genre', '/genre/sleep'],
  ]) {
    for (const route of ['/search/' + prefix + '/space', '/search/space/' + suffix]) {
      const {body, links, input} = phoneSearch(route, 'space');
      links.splice(0, 1, node({pathname: path, innerText: 'Sample',
        closest: s => s === 'section' ? {querySelector: () => ({textContent: 'Audiobooks'})} : null}),
        node({pathname: '/show/' + 'B'.repeat(22), innerText: 'Podcast'}),
        node({pathname: '/track/' + id, innerText: 'Song'}));
      const result = searchSnapshot(body);
      assert.equal(result.kind, expected);
      assert.deepEqual(result.hits.map(h => h.title), ['Sample']);
      input.value = 'a different term';
      assert.equal(searchSnapshot(body), undefined);
    }
  }
});

test('a podcast in mixed results never proves a book or an empty audiobook search', () => {
  const {body, filter} = phoneSearch('/search/space/audiobooks', 'space');
  filter.textContent = 'Audiobooks';
  assert.deepEqual(searchSnapshot(body), {term: 'space', kind: 'book', hits: [], filters: ['book']});
});

test('album selection requires one visible player track and continuing account proof', () => {
  const doc = accountPage([], '/album/' + id);
  const track = node({pathname: '/track/' + id});
  const anchors = [track, {...track}, {...track, origin: 'https://example.invalid'},
    {...track, pathname: '/track/' + 'B'.repeat(22), getClientRects: () => []}];
  const read = doc.querySelectorAll;
  doc.querySelectorAll = s => s.includes('npv-metadata') ? anchors : read(s);
  assert.deepEqual(currentTrack(doc, 'example'), [{key: 'current', value: {track: id}}]);
  assert.deepEqual(currentTrack(doc, 'another'), []);
  for (const kind of ['track', 'episode', 'chapter']) {
    anchors.push(node({pathname: '/' + kind + '/' + 'B'.repeat(22)}));
    assert.deepEqual(currentTrack(doc, 'example'), []);
    anchors.pop();
  }
  doc.querySelectorAll = s => s.includes('npv-metadata') ? anchors : [];
  assert.deepEqual(currentTrack(doc, 'example'), []);
});

test('a category word as a query uses the visible field to distinguish mobile and desktop paths', () => {
  const {body, input, links} = phoneSearch('/search/artist/episodes', 'Artist');
  links.splice(0, 1, node({pathname: '/episode/' + id, innerText: 'Interview'}));
  assert.equal(searchSnapshot(body).kind, 'episode');
  assert.equal(searchSnapshot(body).hits[0].title, 'Interview');
  input.value = 'episodes';
  links.push(node({pathname: '/artist/' + id, innerText: 'A performer'}));
  assert.equal(searchSnapshot(body).kind, 'artist');
  assert.deepEqual(searchSnapshot(body).hits.map(row => row.title), ['A performer']);
  input.value = 'wrong';
  assert.equal(searchSnapshot(body), undefined);
});
