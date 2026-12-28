import { test } from 'node:test';
import assert from 'node:assert/strict';
import { currentOwner, visibleCollection } from './collection.ts';
import { linkedResults, rememberLinks } from './search.ts';
import { pauseLocal, playback } from './playback.ts';

const origin = 'https://open.spotify.com';
const id = 'A'.repeat(22);
function node(overrides = {}) {
  return {
    origin, childElementCount: 0, closest: () => null, getClientRects: () => [{}],
    getAttribute: () => null, querySelector: () => null, matches: () => false, ...overrides,
  };
}

function page(links, pathname = '/') {
  const region = node({ querySelectorAll: () => links });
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
  const body = { ownerDocument: doc, querySelector: doc.querySelector, querySelectorAll: () => [{ value: ' Fixture ' }] };
  assert.deepEqual(linkedResults(body, 'wrong'), []);
  assert.deepEqual(linkedResults(body, 'fixture').map(hit => hit.kind), ['artist', 'album', 'genre']);
  rememberLinks(body);
  doc.location.pathname = '/search/new';
  body.querySelectorAll = () => [{ value: 'new' }];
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
  const root = {
    querySelector: s => s.includes('metadata') ? item : s.includes('npv-play-button') ? toggle : null,
    querySelectorAll: s => s.includes('time-labels') ? [{ textContent: '0:10' }, { textContent: '2:00' }] : [slider],
  };
  return { media, slider, events, item, doc: {
    location: { origin }, querySelectorAll: () => [media], querySelector: () => root,
  } };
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
  const { doc, media, item, events } = player();
  const { generation } = playback({}, doc);
  media.remote.state = 'connected';
  assert.deepEqual(playback({}, doc), {});
  assert.equal(pauseLocal(doc).observed, 0);
  assert.equal(media.paused, false);
  media.remote.state = 'disconnected';
  assert.deepEqual(pauseLocal(doc), { observed: 1, paused: true });
  assert.deepEqual(playback({ action: 'Play', generation }, doc), {});
  media.paused = false;
  item.pathname = '/track/' + 'B'.repeat(22);
  assert.deepEqual(playback({ action: 'Pause', generation }, doc), {});
  assert.deepEqual(events, []);
});

test('guest shelves disappear when an account widget replaces the login marker', () => {
  const doc = page([node({ innerText: 'A show', pathname: '/show/' + id })]);
  assert.equal(visibleCollection(doc, true).length, 1);
  const original = doc.querySelector;
  doc.querySelector = selector => selector.includes('user-widget') ? node() : original(selector);
  assert.deepEqual(visibleCollection(doc, true), []);
});

test('a mismatched clock or ambiguous local audio hides transport', () => {
  const { doc, media } = player();
  media.currentTime = 45;
  assert.deepEqual(playback({}, doc), {});
  media.currentTime = 10;
  doc.querySelectorAll = () => [media, { ...media }];
  assert.deepEqual(playback({}, doc), {});
});

test('a long mixed result still fits one feed window', () => {
  const links = Array.from({ length: 200 }, (_, n) => node({
    pathname: '/playlist/' + String(n).padStart(22, '0'),
    innerText: '長'.repeat(180),
  }));
  const doc = page(links, '/search/list');
  const body = { ownerDocument: doc, querySelector: doc.querySelector, querySelectorAll: () => [{ value: 'list' }] };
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
  const body = { ownerDocument: doc, querySelector: () => root, querySelectorAll: () => [{ value: 'jazz' }] };
  assert.equal(linkedResults(body, 'jazz')[0].kind, 'album');
  subtitle.textContent = 'Playlist • Fixture';
  assert.equal(linkedResults(body, 'jazz')[0].kind, 'playlist');
  subtitle.textContent = 'Unknown';
  assert.deepEqual(linkedResults(body, 'jazz'), []);
  subtitle.textContent = 'Song';
  doc.location.pathname = '/search/other';
  body.querySelectorAll = () => [{ value: 'other' }];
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
