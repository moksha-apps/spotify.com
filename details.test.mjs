import test from 'node:test';
import assert from 'node:assert/strict';
import { artistInfo, bookPage, bookLibrary, episodeInfo, showInfo } from './details.ts';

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
    const region = {...node(''), contains: row => links.some(a => a.row === row), querySelectorAll: selector => selector === 'a[href]' ? links :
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

const origin = 'https://open.spotify.com';
const author = '/author/' + second;
const book = '/show/' + first;
const chapter = '/episode/' + second;

function tagged(text, attrs = {}) {
  return {...node(text), getAttribute: key => attrs[key] ?? null, hasAttribute: key => key in attrs};
}
function chapterLink(path, title) {
  const anchor = link(path, title);
  const row = {...node(''), bars: [], markers: [], links: [anchor], matches: () => false,
    querySelectorAll: s => s === 'a[href]' ? row.links : s === '[role="progressbar"]' ? row.bars :
      s.includes('completion-status') ? row.markers : []};
  anchor.row = row;
  anchor.closest = selector => selector.startsWith('[role="row"]') ? row : null;
  return anchor;
}

function bookDoc(sections, path = book) {
  const attrs = {'data-uri': 'spotify:' + path.slice(1).replace('/', ':')};
  const title = node('A public title');
  const credit = link(author, 'An author');
  const header = {...tagged('', attrs), credits: [credit], badges: [node('Audiobook')], buttons: [],
    querySelectorAll: s => s === 'a[href]' ? header.credits :
      s.startsWith('span') ? header.badges : s.startsWith('button') ? header.buttons : []};
  title.closest = s => s.startsWith('[data-testid="entity-header"]') ? header : null;
  const content = main(sections, {h1: [title]});
  const canonical = {href: origin + path};
  const doc = {location: {origin, pathname: path}, querySelector: s => s.startsWith('main') ? content : canonical,
    querySelectorAll: () => [], owner: 'fixture'};
  return {doc, attrs, header, canonical};
}

const library = doc => bookLibrary(doc, 'fixture', d => d.owner);
const bar = (now, max = '100', name = 'Listening progress') => tagged('', {
  'aria-label': name, 'aria-valuenow': now, 'aria-valuemax': max,
});

test('audiobook navigation keeps author links, chapters and sample labels separate', () => {
  const guide = chapterLink(chapter, 'Opening');
  guide.row.bars = [bar('46')];
  const {doc, header} = bookDoc([['Chapters', [guide, link('/chapter/' + first, 'Second chapter'),
    link('https://example.org' + chapter, 'Elsewhere'), link('/episode/' + first + '?t=32', 'Timestamp')]],
    ['Recommended', [link('/episode/' + first, 'Unrelated')]]]);
  header.buttons = [tagged('Play trailer')];
  assert.deepEqual(bookPage(doc), {path: book, title: 'A public title', sample: 'trailer',
    authors: [{path: author, title: 'An author'}], rows: [
      {path: chapter, title: 'Opening'}, {path: '/chapter/' + first, title: 'Second chapter'}]});
  header.buttons[0].closest = selector => selector.startsWith('[disabled]') ? header : null;
  assert.equal(bookPage(doc).sample, '');
  assert.equal(library(doc)[0].value.progress, '46%');
});

test('an author lists only named books under Audiobooks with bounded unique targets', () => {
  const books = Array.from({length: 48}, (_, i) => link('/show/' + String(i).padStart(22, 'A'), 'Book ' + i));
  const {doc} = bookDoc([['Audiobooks', [link('/album/' + first, 'Not a book'), ...books]],
    ['Related', [link(book, 'Someone else')]]], author);
  const page = bookPage(doc);
  assert.equal(page.rows.length, 32);
  assert.equal(page.rows[0].title, 'Book 0');
  assert.deepEqual(page.authors, []);
  assert.equal(library(doc), undefined);
  const duplicate = bookDoc([['Audiobooks', [link(book, 'One'), link(book, 'Two')]]], author);
  assert.deepEqual(bookPage(duplicate.doc).rows, []);
});

test('a podcast, an ambiguous chapter panel or a stale address cannot supply book chapters', () => {
  const part = ['Chapters', [chapterLink(chapter, 'Chapter')]];
  const {doc, header, canonical, attrs} = bookDoc([part]);
  header.badges = header.credits = [];
  assert.equal(bookPage(doc), undefined);
  header.badges = [node('Audiobook')];
  canonical.href = origin + '/show/' + second;
  assert.equal(bookPage(doc), undefined);
  canonical.href = origin + book;
  attrs['data-uri'] = 'spotify:show:' + second;
  assert.equal(bookPage(doc), undefined);
  assert.deepEqual(bookPage(bookDoc([part, part]).doc).rows, []);
  assert.equal(bookPage(bookDoc([part], chapter).doc), undefined);
});

test('chapter status follows account proof, row identity and the current value only', () => {
  const entry = chapterLink(chapter, 'Chapter one');
  const {doc, attrs} = bookDoc([['Chapters', [entry]]]);
  const read = () => library(doc)[0].value.progress;
  entry.row.bars = [bar('12', '60')];
  assert.equal(read(), '20%');
  entry.row.bars = [bar('99.9')];
  assert.equal(read(), '99%');
  entry.row.bars = [bar('100')];
  assert.equal(read(), '100%');
  entry.row.markers = [tagged('Completed')];
  assert.equal(read(), 'Completed');
  entry.row.bars = [bar('20')];
  assert.equal(read(), '');
  entry.row.markers = [];
  entry.row.links.push(link('/chapter/' + first, 'Other chapter'));
  assert.equal(read(), '');
  entry.row.links.pop();
  delete attrs['data-uri'];
  assert.equal(read(), '');
  doc.owner = false;
  assert.equal(library(doc), undefined);
  doc.owner = 'other';
  assert.equal(library(doc), undefined);
  let calls = 0;
  assert.deepEqual(bookLibrary(doc, 'fixture', () => ++calls === 1 ? 'fixture' : null), []);
});

test('unrelated progress, ambiguous bars and invalid numbers give no reading position', () => {
  const entry = chapterLink(chapter, 'Chapter one');
  const {doc} = bookDoc([['Chapters', [entry]]]);
  for (const bars of [[bar('20', '100', 'Download progress')], [bar('10'), bar('20')],
    [bar('14', '0')], [bar('-3')], [bar('120')], [bar('')], [bar('x')]]) {
    entry.row.bars = bars;
    assert.equal(library(doc)[0].value.progress, '');
  }
  entry.row.bars = [bar('0.1')];
  assert.equal(library(doc)[0].value.progress, '<1%');
  entry.row.matches = () => true;
  assert.equal(library(doc)[0].value.unavailable, true);
  assert.equal(bookPage(doc).rows[0].unavailable, undefined);
});

test('a retained row cannot transfer chapter progress to a different book', () => {
  const chapterRow = chapterLink(chapter, 'Part one');
  chapterRow.row.bars = [bar('42')];
  const page = bookDoc([['Chapters', [chapterRow]]]);
  assert.equal(library(page.doc)[0].value.progress, '42%');
  page.doc.location.pathname = '/show/' + second;
  page.canonical.href = origin + page.doc.location.pathname;
  page.attrs['data-uri'] = 'spotify:show:' + second;
  assert.deepEqual(library(page.doc), []);
  assert.deepEqual(bookPage(page.doc).rows, []);
});

test('only a selected transcript tab can supply its own visible panel', () => {
  const attrs = {'aria-selected': 'true', 'aria-controls': 'lines'};
  const tab = {...tagged('Transcript', attrs), id: 'words'};
  const panelAttrs = {'aria-labelledby': 'words'};
  const panel = {...tagged('', panelAttrs), id: 'lines', querySelectorAll: s => s === 'a[href]' ?
    [link('/episode/' + first + '?t=12', 'Line'), link('/episode/' + second + '?t=19', 'Other')] : []};
  const fields = {'[role="tab"]': [tab], '[role="tabpanel"]': [panel]};
  const content = main([['Transcript', [link('/episode/' + first + '?t=1', 'Old panel')]]], fields);
  const read = () => episodeInfo(content, first).transcript;
  assert.deepEqual(read(), [{seconds: 12, title: 'Line'}]);
  attrs['aria-selected'] = 'false';
  assert.deepEqual(read(), []);
  attrs['aria-selected'] = 'true';
  attrs['aria-controls'] = 'elsewhere';
  assert.deepEqual(read(), []);
  attrs['aria-controls'] = 'lines';
  panelAttrs['aria-labelledby'] = 'someone-else';
  assert.deepEqual(read(), []);
  panelAttrs['aria-labelledby'] = 'words';
  fields['[role="tabpanel"]'].push(panel);
  assert.deepEqual(read(), []);
  fields['[role="tabpanel"]'].pop();
  panel.getClientRects = () => [];
  assert.deepEqual(read(), []);
});

test('long chapter tabs keep a bounded order and reject duplicate tab identities', () => {
  const tab = tagged('Chapters', {'aria-selected': 'true', 'aria-controls': 'times'});
  const rows = Array.from({length: 115}, (_, i) => link('/episode/' + first + '?t=' + i, 'Part ' + i));
  const panel = {...tagged(''), id: 'times', querySelectorAll: () => rows};
  const tabs = [tab];
  const content = main([], {'[role="tab"]': tabs, '[role="tabpanel"]': [panel]});
  assert.equal(episodeInfo(content, first).chapters.at(-1).seconds, 99);
  tabs.push(tab);
  assert.deepEqual(episodeInfo(content, first).chapters, []);
});

test('the combined transcript and chapter payload fits one escaped feed row', () => {
  const rows = Array.from({length: 110}, (_, i) => link('/episode/' + first + '?t=' + i, '"'.repeat(160)));
  const info = episodeInfo(main([['Chapters', rows], ['Transcript', rows]], {'episode-description': [node('"'.repeat(1200))]}), first);
  assert.ok(info.chapters.length > 0);
  assert.ok(Buffer.byteLength(JSON.stringify({payload: JSON.stringify(info)})) < 31000);
});

test('expanded books include late chapters, bound the snapshot and keep progress private', () => {
  const chapters = Array.from({length: 136}, (_, i) =>
    chapterLink('/chapter/' + String(i).padStart(22, 'B'), 'Part ' + i));
  chapters[63].row.bars = [bar('26')];
  const {doc} = bookDoc([['Chapters', chapters]]);
  const page = bookPage(doc);
  assert.equal(page.rows.length, 100);
  assert.equal(page.rows.at(-1).title, 'Part 99');
  assert.equal(page.rows[63].progress, undefined);
  assert.equal(library(doc)[63].value.progress, '26%');
  for (const row of chapters) row.innerText = '"'.repeat(160);
  assert.ok(Buffer.byteLength(JSON.stringify(library(doc))) < 28000);
  const limited = bookPage(doc);
  assert.ok(limited.rows.length > 0 && limited.rows.length < 100);
  assert.ok(Buffer.byteLength(JSON.stringify({payload: JSON.stringify(limited)})) < 31000);
});
