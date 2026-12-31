import { test } from 'node:test';
import assert from 'node:assert/strict';
import { actionReader, completeList } from './actions.ts';

const origin = 'https://open.spotify.com';
const song = '/track/' + 'A'.repeat(22);
const other = '/track/' + 'B'.repeat(22);
const playlist = '/playlist/' + 'C'.repeat(22);
function element(attrs = {}) {
  return {
    getClientRects: () => [{ width: 40, height: 40 }], closest: () => null,
    querySelectorAll: () => [], querySelector: () => null, matches: () => false,
    getAttribute: name => attrs[name] ?? null, hasAttribute: name => name in attrs,
  };
}
function fixture() {
  const rows = [];
  const attrs = { 'aria-rowcount': '0', 'aria-label': 'Next in queue' };
  const grid = { ...element(attrs), contains: e => entries.includes(e), querySelectorAll: () => entries };
  const entries = [];
  const creator = { ...element(), origin, pathname: '/user/owner' };
  const header = { ...element({ 'data-uri': 'spotify:playlist:' + playlist.split('/')[2] }),
    querySelector: () => ({ textContent: 'Demo list' }),
    querySelectorAll: s => s.includes('creator-link') ? [creator] : [] };
  const doc = {
    location: { origin, href: origin + playlist, pathname: playlist }, owner: 'owner',
    querySelectorAll: s => s.includes('entity-header') ? [header] : s.includes('queue-tracklist')
      ? (doc.queue ? [grid] : []) : s.includes('playlist-tracklist') ? (doc.queue ? [] : [grid]) : rows,
  };
  function add(path, name, group = 'catalog') {
    const link = { ...element(), origin, pathname: path, innerText: 'Song' };
    const attributes = { 'aria-rowindex': String(entries.length + 1) };
    const row = { ...element(attributes), closest: s => s.startsWith('main') ||
      (group === 'inline' && s.includes('inline-curation')) ? grid : null,
      querySelectorAll: s => s === 'a[href]' ? [link] : row.controls };
    const labels = { 'aria-label': name };
    const button = { ...element(labels), parentElement: row, closest: s => s.includes('track-row') ? row : null };
    row.children = row.controls = [button];
    rows.push(row);
    if (group === 'list') {
      entries.push(row);
      attrs['aria-rowcount'] = String(entries.length);
    }
    return { row, button, labels, link, attributes };
  }
  const reader = actionReader(d => d.owner);
  function plan(label) {
    const option = reader.options(doc).find(x => x.label === label);
    assert.ok(option, label);
    const args = { target: 'item', submissionId: 'one', attemptId: 'attempt', token: option.token };
    return { args, plan: reader.plan({ document: doc }, args) };
  }
  return { doc, rows, add, plan, reader, entries, attrs, grid, creator };
}

test('commands require the original visible button, unchanged account and current document', () => {
  const f = fixture();
  const item = f.add(song, 'Add to Liked Songs');
  const { plan, args } = f.plan('Add to Liked Songs');
  assert.equal(plan.steps.length, 1);
  assert.equal(plan.steps[0].input, 'trusted');
  assert.equal(plan.guard({ ...item.button }), false);
  f.doc.owner = 'new';
  assert.equal(plan.guard(item.button), false);
  assert.throws(() => f.reader.plan({ document: f.doc }, args));
  f.doc.owner = null;
  assert.deepEqual(f.reader.options(f.doc), []);
  f.doc.owner = 'owner';
  item.link.pathname = other;
  assert.equal(plan.guard(item.button), false);
  item.link.pathname = song;
  assert.throws(() => f.reader.plan({ document: f.doc }, args));
  const fresh = f.plan('Add to Liked Songs');
  f.doc.location.href += '?different';
  assert.equal(fresh.plan.guard(item.button), false);
});

test('stale, ambiguous and hidden toggles offer no input', () => {
  const f = fixture();
  const item = f.add(song, 'Add to Liked Songs');
  const pending = f.plan('Add to Liked Songs');
  item.labels['aria-label'] = 'Remove from Liked Songs';
  assert.equal(pending.plan.guard(item.button), false);
  assert.deepEqual(f.reader.evidence(f.doc, pending.args), { revision: '1' });
  item.row.controls.push(item.button);
  assert.deepEqual(f.reader.options(f.doc), []);
  item.row.controls.pop();
  item.button.getClientRects = () => [];
  assert.deepEqual(f.reader.options(f.doc), []);
});

test('both toggle directions require the inverse on the same item and exact submission', () => {
  const f = fixture();
  const item = f.add(song, 'Add to Liked Songs');
  for (const inverse of ['Remove from Liked Songs', 'Add to Liked Songs']) {
    const { plan, args } = f.plan(item.labels['aria-label']);
    assert.equal(plan.guard(item.button), true);
    const baseline = f.reader.evidence(f.doc);
    assert.equal(plan.until(), false);
    item.labels['aria-label'] = inverse;
    assert.equal(plan.until(), true);
    assert.deepEqual(f.reader.evidence(f.doc, { ...args, attemptId: 'old' }), baseline);
    f.doc.owner = 'new';
    assert.deepEqual(f.reader.evidence(f.doc, args), baseline);
    f.doc.owner = 'owner';
    const answer = f.reader.evidence(f.doc, args);
    assert.equal(answer.accepted, true);
    assert.equal(+answer.revision, +baseline.revision + 1);
    assert.equal(f.reader.evidence(f.doc, args).accepted, undefined);
  }
});

test('playlist edits reject a different creator, virtualized rows and duplicate recordings', () => {
  const f = fixture();
  const item = f.add(song, 'Remove from this playlist', 'list');
  const { plan } = f.plan('Remove from this playlist');
  f.creator.pathname = '/user/other';
  assert.equal(plan.guard(item.button), false);
  assert.deepEqual(f.reader.options(f.doc), []);
  f.creator.pathname = '/user/owner';
  f.attrs['aria-rowcount'] = '3';
  assert.equal(completeList(f.grid), undefined);
  assert.deepEqual(f.reader.options(f.doc), []);
  f.add(song, 'Remove from this playlist', 'list');
  assert.deepEqual(f.reader.options(f.doc), []);
  assert.equal(plan.guard(item.button), false);
});

test('inline playlist Add verifies the exact resulting order and blocks a second Add', () => {
  const f = fixture();
  f.add(other, '', 'list');
  const item = f.add(song, 'Add', 'inline');
  const { plan } = f.plan('Add to this playlist');
  assert.ok(plan.guard(item.button));
  const inserted = f.add(other, '', 'list');
  assert.equal(plan.until(), false);
  inserted.link.pathname = song;
  assert.equal(plan.until(), true);
  assert.equal(plan.guard(item.button), false);
  assert.deepEqual(f.reader.options(f.doc), []);
});

test('queue moves need a complete list, adjacent row and exact resulting order', () => {
  const f = fixture();
  f.doc.queue = true;
  const first = f.add(song, 'Move down', 'list');
  const second = f.add(other, 'Move down', 'list');
  assert.equal(f.reader.options(f.doc).length, 1);
  const { plan } = f.plan('Move down');
  assert.ok(plan.guard(first.button));
  f.entries.reverse();
  assert.equal(plan.until(), false);
  first.attributes['aria-rowindex'] = '2';
  second.attributes['aria-rowindex'] = '1';
  assert.equal(plan.until(), true);
});

test('queue clear, removal and addition require the manual queue and changed membership', () => {
  for (const label of ['Clear queue', 'Remove from queue', 'Add to queue']) {
    const f = fixture();
    f.doc.queue = true;
    const item = f.add(song, label, label === 'Add to queue' ? 'catalog' : 'list');
    if (label === 'Clear queue') {
      item.row.controls = [];
      item.button.closest = () => null;
      f.grid.querySelectorAll = s => s.startsWith('button') ? [item.button] : f.entries;
    }
    f.attrs['aria-label'] = 'Next from album';
    assert.deepEqual(f.reader.options(f.doc), []);
    f.attrs['aria-label'] = 'Next in queue';
    const { plan } = f.plan(label);
    assert.ok(plan.guard(item.button));
    assert.equal(plan.until(), false);
    if (label === 'Add to queue') f.add(song, '', 'list');
    else {
      f.entries.pop();
      f.attrs['aria-rowcount'] = '0';
    }
    assert.equal(plan.until(), true);
  }
});

test('playlist visibility is bound to its header, URI and unique creator', () => {
  const f = fixture();
  const header = f.doc.querySelectorAll('entity-header')[0];
  const original = header.querySelectorAll;
  const button = { ...element({ 'aria-label': 'Make public' }), parentElement: header };
  header.children = [button];
  header.querySelectorAll = s => s.startsWith('button') ? [button] : original(s);
  const { plan } = f.plan('Make public');
  f.creator.pathname = '/user/other';
  assert.equal(plan.guard(button), false);
  f.creator.pathname = '/user/owner';
  header.getAttribute = () => 'spotify:playlist:' + 'Z'.repeat(22);
  assert.equal(plan.guard(button), false);
  assert.deepEqual(f.reader.options(f.doc), []);
});

test('a missing result and a repeated grant cannot masquerade as a confirmed edit', () => {
  const f = fixture();
  const item = f.add(song, 'Save to Your Library');
  const { plan, args } = f.plan('Save to Your Library');
  assert.ok(plan.guard(item.button));
  item.row.controls = [];
  assert.deepEqual(f.reader.evidence(f.doc, args), { revision: '1' });
  assert.equal(plan.guard(item.button), false);
  assert.equal(plan.until(), false);
});

test('a recycled button moved to an identical row loses its previous handle', () => {
  const f = fixture();
  const item = f.add(song, 'Save to Your Library');
  const { args } = f.plan('Save to Your Library');
  const clone = { ...item.row };
  f.rows[0] = clone;
  item.button.parentElement = clone;
  item.button.closest = s => s.includes('track-row') ? clone : null;
  assert.throws(() => f.reader.plan({ document: f.doc }, args));
  assert.notEqual(f.reader.options(f.doc)[0].token, args.token);
});

test('manual playlist order needs matching tracks and a continuing creator link', () => {
  const f = fixture();
  const first = f.add(song, 'Move down', 'list');
  const second = f.add(other, 'Move up', 'list');
  const { plan, args } = f.plan('Move up');
  assert.ok(plan.guard(second.button));
  f.entries.reverse();
  first.attributes['aria-rowindex'] = '2';
  second.attributes['aria-rowindex'] = '1';
  f.creator.pathname = '/user/another';
  assert.equal(plan.until(), false);
  assert.equal(f.reader.evidence(f.doc, args).accepted, undefined);
  f.creator.pathname = '/user/owner';
  assert.equal(plan.until(), true);
});

test('private session reads only the linked account switch and verifies both states', () => {
  const f = fixture();
  const query = f.doc.querySelectorAll;
  const widget = element({ 'aria-controls': 'account' });
  const state = { 'aria-label': 'Private session', 'aria-checked': 'false' };
  const control = element(state);
  const menu = { ...element(), matches: s => s === '[role="menu"]', querySelectorAll: () => [control], children: [control] };
  control.parentElement = menu;
  f.doc.querySelectorAll = s => s.includes('user-widget-link') ? [widget] : query(s);
  f.doc.getElementById = () => null;
  assert.deepEqual(f.reader.options(f.doc), []);
  f.doc.getElementById = id => id === 'account' ? menu : null;
  for (const label of ['Start private session', 'End private session']) {
    const { plan } = f.plan(label);
    assert.ok(plan.guard(control));
    assert.equal(plan.until(), false);
    state['aria-checked'] = state['aria-checked'] === 'true' ? 'false' : 'true';
    assert.ok(plan.until());
  }
  state['aria-checked'] = 'mixed';
  assert.deepEqual(f.reader.options(f.doc), []);
});

test('only visible, exact and reversible episode controls qualify', () => {
  const f = fixture();
  const item = f.add('/episode/' + 'D'.repeat(22), 'Mark as played');
  const { plan } = f.plan('Mark as played');
  assert.equal(plan.guard(item.button), true);
  item.labels['aria-label'] = 'Mark as unplayed';
  assert.equal(plan.until(), true);
  item.labels['aria-label'] = 'Mark all as played';
  assert.deepEqual(f.reader.options(f.doc), []);
  item.labels['aria-label'] = 'Save to Your Episodes';
  item.link.pathname = song;
  assert.deepEqual(f.reader.options(f.doc), []);
});

test('collaboration changes require an owned list, another person and a matching collaborator region', () => {
  const f = fixture();
  const person = f.add('/user/member', 'Make collaborator');
  assert.deepEqual(f.reader.options(f.doc), []);
  const closest = person.row.closest;
  person.row.closest = s => s.includes('playlist-collaborators') ? person.row : closest(s);
  const { plan } = f.plan('Make collaborator');
  f.creator.pathname = '/user/not-owner';
  assert.equal(plan.guard(person.button), false);
  f.creator.pathname = '/user/owner';
  assert.ok(plan.guard(person.button));
  person.labels['aria-label'] = 'Remove as collaborator';
  assert.ok(plan.until());
  person.link.pathname = '/user/owner';
  assert.deepEqual(f.reader.options(f.doc), []);
});

test('a group of saves cannot continue through connection loss, an owner switch or a reused row', () => {
  const f = fixture();
  const first = f.add(song, 'Add to Liked Songs');
  const second = f.add(other, 'Add to Liked Songs');
  const options = f.reader.options(f.doc);
  assert.equal(options.length, 2);
  const make = index => f.reader.plan({ document: f.doc }, { token: options[index].token,
    target: 'item' + index, submissionId: 'submission' + index, attemptId: 'attempt' + index });
  const plan = make(0);
  assert.ok(plan.guard(first.button));
  first.labels['aria-label'] = 'Remove from Liked Songs';
  assert.ok(plan.until());
  f.doc.defaultView = { navigator: { onLine: false } };
  assert.deepEqual(f.reader.options(f.doc), []);
  assert.throws(() => make(1));
  f.doc.defaultView.navigator.onLine = true;
  const next = make(1);
  f.doc.owner = 'new-owner';
  assert.equal(next.guard(second.button), false);
  f.doc.owner = 'owner';
  second.link.pathname = song;
  assert.equal(next.guard(second.button), false);
});

test('folder pins need a real folder link and the opposite control', () => {
  const f = fixture();
  const item = f.add(song, 'Pin folder');
  assert.deepEqual(f.reader.options(f.doc), []);
  item.link.pathname = '/folder/' + 'F'.repeat(22);
  const { plan } = f.plan('Pin folder');
  assert.ok(plan.guard(item.button));
  assert.equal(plan.until(), false);
  item.labels['aria-label'] = 'Unpin folder';
  assert.ok(plan.until());
});

function editor(profile = false, combined = false, disabled = false) {
  const f = fixture();
  const { doc, reader } = f;
  const previous = doc.querySelectorAll;
  const header = previous('entity-header')[0];
  const heading = {textContent: 'Original'};
  const type = profile ? 'user' : 'playlist';
  const path = profile ? '/user/owner' : playlist;
  const uri = 'spotify:' + type + ':' + path.split('/')[2];
  doc.location.pathname = path;
  doc.location.href = origin + path;
  header.getAttribute = key => key === 'data-uri' ? uri : null;
  header.querySelector = key => key === 'h1' ? heading : null;
  const attrs = {'data-uri': uri, 'aria-label': profile ? 'Edit profile' : 'Edit details'};
  const input = {...element({'aria-label': 'Name'}), type: 'text', validity: {valid: true}, maxLength: 50, value: 'Original'};
  const save = element({'aria-label': 'Save'});
  if (disabled) save.getClientRects = () => [];
  const dialog = {...element(attrs), matches: s => s === '[role="dialog"]', querySelectorAll: s => {
    if (s === 'input') return [input];
    if (s.startsWith('input,')) return combined ? [input, element()] : [input];
    if (s.startsWith('button')) return [save];
    return [];
  }};
  const open = [dialog];
  doc.querySelectorAll = s => s === '[role="dialog"]' ? open : previous(s);
  const request = {name: 'Updated', target: 'item', submissionId: 'one', attemptId: 'edit',
    token: reader.options(doc)[0]?.token};
  const plan = () => reader.plan({document: doc}, request);
  return {...f, header, heading, request, plan, open, input, save, attrs};
}

test('name changes verify the editor, accepted text, closed dialog and updated heading', () => {
  for (const profile of [false, true]) {
    const f = editor(profile);
    const plan = f.plan();
    assert.deepEqual(plan.steps.map(s => s.op), ['fill', 'click']);
    assert.equal(plan.steps[0].value, 'Updated');
    assert.equal(plan.guard(f.input, 0), true);
    assert.equal(plan.guard(f.save, 1), false);
    f.input.value = 'Updated';
    f.input.validity.valid = false;
    assert.equal(plan.guard(f.save, 1), false);
    f.input.validity.valid = true;
    assert.equal(plan.guard(f.save, 1), true);
    assert.equal(plan.until(), false);
    f.open.length = 0;
    assert.equal(plan.until(), false);
    f.heading.textContent = 'Updated';
    assert.equal(plan.until(), true);
    assert.equal(f.reader.evidence(f.doc, f.request).accepted, true);
  }
});

test('a combined edit form can only receive a draft, never a Save click', () => {
  const f = editor(false, true);
  assert.equal(f.reader.options(f.doc)[0].label, 'Draft playlist name');
  const plan = f.plan();
  assert.deepEqual(plan.steps.map(s => s.op), ['fill']);
  assert.equal(plan.guard(f.input, 0), true);
  f.input.value = 'Updated';
  assert.equal(plan.guard(f.save, 1), false);
  assert.equal(plan.until(), true);
  assert.equal(f.heading.textContent, 'Original');
});

test('name edits refuse a replaced dialog, changed owner, wrong target or existing draft', () => {
  for (const mutate of [
    f => { f.creator.pathname = '/user/other'; },
    f => { f.doc.owner = 'other'; },
    f => { f.open[0] = {...f.open[0]}; },
    f => { f.open.push(f.open[0]); },
    f => { f.attrs['data-uri'] = 'spotify:playlist:' + 'D'.repeat(22); },
    f => { f.input.value = 'Unsaved text'; },
    f => { f.heading.textContent = 'Changed elsewhere'; },
  ]) {
    const f = editor();
    const plan = f.plan();
    mutate(f);
    assert.equal(plan.guard(f.input, 0), false);
    assert.throws(f.plan);
  }
});

test('name edits stop between fill and save on owner loss or input truncation', () => {
  const f = editor(true);
  const plan = f.plan();
  assert.equal(plan.guard(f.input, 0), true);
  f.input.value = 'Update';
  assert.equal(plan.guard(f.save, 1), false);
  f.input.value = 'Updated';
  f.doc.owner = null;
  assert.equal(plan.guard(f.save, 1), false);
  assert.equal(f.reader.evidence(f.doc, f.request).accepted, undefined);
  const invalid = editor();
  for (const name of ['', 'Original', 'Too\nlong', 'x'.repeat(51)]) {
    invalid.request.name = name;
    assert.throws(invalid.plan);
  }
});

test('enabling Save after a draft does not upgrade consent to publish', () => {
  const f = editor(false, false, true);
  const plan = f.plan();
  assert.equal(plan.steps.length, 1);
  assert.equal(plan.guard(f.input, 0), true);
  f.input.value = 'Updated';
  f.save.getClientRects = () => [{width: 10, height: 10}];
  assert.equal(plan.until(), true);
  assert.equal(plan.guard(f.save, 1), false);
  f.doc.owner = null;
  assert.equal(plan.until(), false);
});
