import test from 'node:test';
import assert from 'node:assert/strict';
import { artistInfo, episodeInfo, showInfo } from './details.ts';

const first = 'A'.repeat(22), second = 'B'.repeat(22);
const node = (innerText, hidden = false) => ({
  innerText, getClientRects: () => hidden ? [] : [1], childElementCount: 0,
  closest: () => null, querySelector: () => null, querySelectorAll: () => [],
});
function link(path, title) {
  const {origin, username, password, pathname, search, hash} = new URL(path, 'https://open.spotify.com');
  return {...node(title), origin, username, password, pathname, search, hash};
}
function main(sections, fields = {}) {
  const headings = sections.map(([title, links, text]) => {
    const heading = node(title);
    const region = {...node(''), querySelectorAll: selector => selector === 'a[href]' ? links :
      selector === 'p' ? text ? [node(text)] : [] : [heading]};
    heading.closest = selector => selector === 'section' ? region : null;
    return heading;
  });
  return {contains: () => true, querySelectorAll: selector => selector.startsWith('h2') ? headings :
    Object.entries(fields).find(([key]) => selector.includes(key))?.[1] ?? []};
}

test('biography, appearances and other artists stay in their public sections', () => {
  const page = main([
    ['About', [], 'A public biography'],
    ['Appears On', [link('/album/' + first, 'Another album'), link('/track/' + first, 'Not an album')]],
    ['Fans also like', [link('/artist/' + first, 'Self'), link('/intl-en/artist/' + second, 'Other artist'),
      link('/artist/' + second, 'Duplicate'), link('https://example.org/artist/' + first, 'Outside')]],
    ['Made for you', [link('/album/' + second, 'Private')]],
  ]);
  assert.deepEqual(artistInfo(page, first), {bio: 'A public biography',
    appearances: [{id: first, title: 'Another album'}], related: [{id: second, title: 'Other artist'}]});
});

test('ambiguous sections and hidden descriptions do not become public metadata', () => {
  const page = main([['About', [], 'One'], ['About', [], 'Two']],
    {'artist-bio': [node('Hidden', true)], 'show-rating': [node('Rated by you')]});
  assert.equal(artistInfo(page, first).bio, '');
  assert.deepEqual(showInfo(page), {description: '', rating: ''});
  assert.deepEqual(showInfo(main([], {'show-description': [node('A weekly show')], 'show-rating': [node('4.6 (21)')]})),
    {description: 'A weekly show', rating: '4.6 (21)'});
});

test('chapter navigation requires a bounded timestamp on the same episode and origin', () => {
  const path = '/episode/' + first;
  const page = main([['Chapters', [
    link(path + '?t=0', 'Start'), link(path + '?t=-5', 'Invalid'), link(path + '?t=86400', 'Beyond'),
    link('/episode/' + second + '?t=10', 'Other episode'), link('https://example.org' + path + '?t=20', 'Foreign'),
    link(path + '?t=25&next=30', 'Extra parameters'), link(path + '?t=90', 'Interview'),
  ]], ['Description', [], 'Episode summary']], {'episode-duration': [node('24 min')]});
  assert.deepEqual(episodeInfo(page, first), {description: 'Episode summary', date: '', duration: '24 min', transcript: [],
    chapters: [{seconds: 0, title: 'Start'}, {seconds: 90, title: 'Interview'}]});
});

test('overlapping or duplicate chapter links do not identify a chapter list', () => {
  const path = '/episode/' + first + '?t=';
  for (const next of [5, 10]) {
    const page = main([['Chapters', [link(path + '10', 'One'), link(path + next, 'Two')]]]);
    assert.deepEqual(episodeInfo(page, first).chapters, []);
  }
});

test('transcript links match the same episode independently of chapter times', () => {
  const path = '/episode/' + first + '?t=';
  const page = main([['Chapters', [link(path + '0', 'Intro')]], ['Episode transcript', [
    link(path + '0', 'Welcome'), link(path + '6', 'The first question'),
    link('/episode/' + second + '?t=7', 'Another episode'),
    link('https://example.org' + path + '9', 'Another site'),
    link(path + '10&x=1', 'Extra parameter'), link(path + '15#x', 'Fragment'),
    {...link(path + '20', 'Hidden'), getClientRects: () => []},
    {...link(path + '25', 'Private progress'), querySelector: () => node('Saved')},
  ]], ['More episodes', [link(path + '30', 'Unrelated')]]]);
  const info = episodeInfo(page, first);
  assert.deepEqual(info.chapters, [{seconds: 0, title: 'Intro'}]);
  assert.deepEqual(info.transcript, [{seconds: 0, title: 'Welcome'}, {seconds: 6, title: 'The first question'}]);
});

test('ambiguous transcript panels and out-of-order timestamps do not produce jump targets', () => {
  const path = '/episode/' + first + '?t=';
  const part = ['Transcript', [link(path + '8', 'Hello')]];
  assert.deepEqual(episodeInfo(main([part, part]), first).transcript, []);
  for (const time of ['4', '8']) {
    const page = main([['Transcript', [link(path + '8', 'Hello'), link(path + time, 'Again')]]]);
    assert.deepEqual(episodeInfo(page, first).transcript, []);
  }
});

test('transcript previews are bounded and never follow a different episode', () => {
  const links = Array.from({length: 70}, (_, i) => link('/episode/' + first + '?t=' + i, 'a'.repeat(300)));
  const page = main([['Transcript', links]]);
  const rows = episodeInfo(page, first).transcript;
  assert.equal(rows.length, 48);
  assert.ok(rows.every((row, index) => row.seconds === index && row.title.length === 160));
  assert.deepEqual(episodeInfo(page, second).transcript, []);
});
