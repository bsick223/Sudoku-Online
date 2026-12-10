import { test } from 'node:test';
import assert from 'node:assert/strict';
import { installDOM, deferred, tick } from './helpers.js';
installDOM();
const { api } = await import('../../src/main/resources/static/js/api.js');
const { store, sessionState } = await import('../../src/main/resources/static/js/store.js');
const { leaderboardView } = await import('../../src/main/resources/static/js/views/leaderboard.js');
const root = document.querySelector('#view');
const response = name => ({ entries: [{ userId: 1, username: name, avatar: 'fox', position: 1, rating: 1000 }], me: null, myPage: null, total: 21, size: 20 });

test('identity states derive from the authoritative payload, including anonymous and guest', () => {
  store.session = null; assert.equal(sessionState(), 'loading');
  store.session = { authenticated: false, guest: true }; assert.equal(sessionState(), 'anonymous');
  store.session = { authenticated: true, guest: true }; assert.equal(sessionState(), 'guest');
  store.session = { authenticated: true, guest: false }; assert.equal(sessionState(), 'registered');
  store.session = { authenticated: false, guest: false };
});

test('latest leaderboard selection wins and ready-state pagination is enabled', async () => {
  const first = deferred(), second = deferred();
  let calls = 0;
  api.get = () => (++calls === 1 ? first.promise : second.promise);
  const cleanup = leaderboardView(root, new URLSearchParams('d=easy'));
  root.querySelectorAll('.pill')[2].click();
  second.resolve(response('HardPlayer')); await tick();
  assert.match(root.textContent, /HardPlayer/);
  assert.equal(root.querySelector('.pager .controls button:last-child').disabled, false);
  first.resolve(response('EasyPlayer')); await tick();
  assert.match(root.textContent, /HardPlayer/);
  assert(!root.textContent.includes('EasyPlayer'));
  cleanup();
});

test('a disposed leaderboard never renders a late response', async () => {
  const request = deferred();
  api.get = () => request.promise;
  const cleanup = leaderboardView(root, new URLSearchParams('d=easy'));
  cleanup();
  const before = root.textContent;
  request.resolve(response('LatePlayer')); await tick();
  assert.equal(root.textContent, before);
});

test('appearance edits made during saving remain a draft and revert to the saved theme on exit', async () => {
  const { profileView } = await import('../../src/main/resources/static/js/views/profile.js');
  const { on, applyPrefs } = await import('../../src/main/resources/static/js/store.js');
  store.catalog = {
    themes: [{ id: 'light', label: 'Classic' }, { id: 'dark', label: 'Midnight' }, { id: 'paper', label: 'Paper' }],
    accents: [{ id: 'indigo', label: 'Indigo', description: '#5555cc' }],
  };
  store.session = { authenticated: true, guest: false, user: { userId: 1, displayName: 'Alice', preferences: { theme: 'light', accent: 'indigo' } } };
  const off = on('session.replace', session => { store.session = session; applyPrefs(session.user.preferences); });
  const pending = deferred();
  api.put = () => pending.promise;
  const cleanup = profileView(root, new URLSearchParams(), 'appearance');
  root.querySelectorAll('.theme-card')[1].click();
  [...root.querySelectorAll('button')].find(button => button.textContent === 'save changes').click();
  await tick();
  root.querySelectorAll('.theme-card')[2].click();
  pending.resolve({ userId: 1, displayName: 'Alice', preferences: { theme: 'dark', accent: 'indigo' } });
  await tick();
  assert.equal(document.documentElement.dataset.board, 'paper');
  cleanup();
  assert.equal(document.documentElement.dataset.board, 'dark');
  off();
});

test('a profile save for a previous identity cannot overwrite a newly signed-in player', async () => {
  const { profileView } = await import('../../src/main/resources/static/js/views/profile.js');
  const { on } = await import('../../src/main/resources/static/js/store.js');
  store.session = { authenticated: true, guest: false, user: { userId: 1, preferences: { theme: 'light', accent: 'indigo' } } };
  let replacements = 0;
  const off = on('session.replace', () => replacements++);
  const pending = deferred();
  api.put = () => pending.promise;
  const cleanup = profileView(root, new URLSearchParams(), 'appearance');
  root.querySelectorAll('.theme-card')[1].click();
  [...root.querySelectorAll('button')].find(button => button.textContent === 'save changes').click();
  await tick();
  cleanup();
  store.session = { authenticated: true, guest: false, user: { userId: 2, preferences: { theme: 'paper', accent: 'indigo' } } };
  document.documentElement.dataset.board = 'paper';
  pending.resolve({ userId: 1, preferences: { theme: 'dark', accent: 'indigo' } });
  await tick();
  assert.equal(replacements, 0);
  assert.equal(store.session.user.userId, 2);
  assert.equal(document.documentElement.dataset.board, 'paper');
  off();
});
