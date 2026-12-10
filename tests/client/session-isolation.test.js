import { test } from 'node:test';
import assert from 'node:assert/strict';
import { installDOM, FakeSocket, deferred, tick } from './helpers.js';

installDOM();
globalThis.history = window.history;
globalThis.WebSocket = FakeSocket;
window.scrollTo = () => {};
document.body.prepend(Object.assign(document.createElement('header'), { id: 'header' }));
location.hash = '#/profile/history';

const { api } = await import('../../src/main/resources/static/js/api.js');
const { emit, store } = await import('../../src/main/resources/static/js/store.js');
const { state: gameState } = await import('../../src/main/resources/static/js/game-state.js');
const root = document.querySelector('#view');
const session = (userId, displayName, theme = 'light') => ({
  authenticated: true, guest: false,
  user: { userId, displayName, avatar: 'fox', level: { level: 1 }, preferences: { theme, accent: 'indigo' } },
});
const alice = session(1, 'Alice', 'dark');
const bob = session(2, 'Bob');
const profile = who => ({
  ...who.user,
  standings: Object.fromEntries(['easy', 'medium', 'hard'].map(d => [d, { rating: 1000, position: 1 }])),
});
const emptyHistory = { rows: [], stats: { games: 0, winRate: 0 }, total: 0, pages: 0 };
const aliceHistory = {
  rows: [{ mode: 'ranked', difficulty: 'easy', opponent: 'AliceOpponent', result: 'win', endedAt: '2026-12-01T00:00:00Z', durationMillis: 1000, ratingAfter: 1016, ratingChange: 16 }],
  stats: { games: 1, winRate: 100 }, total: 1, pages: 1,
};
let serverSession = alice;
let historyResponse = () => Promise.resolve(aliceHistory);
api.get = url => {
  if (url === '/api/session') return Promise.resolve(serverSession);
  if (url === '/api/catalog') return Promise.resolve({});
  if (url === '/api/profile') return Promise.resolve(profile(serverSession));
  if (url.startsWith('/api/profile/history?')) return historyResponse();
  throw new Error(`Unexpected request: ${url}`);
};
await import('../../src/main/resources/static/js/app.js');
await tick();

test('refreshing into a new account clears history, pending replies and game state', async () => {
  assert.match(root.textContent, /AliceOpponent/);
  const lateAlice = deferred();
  historyResponse = () => lateAlice.promise;
  root.querySelectorAll('.chip-btn')[1].click();
  const bobHistory = deferred();
  historyResponse = () => bobHistory.promise;
  serverSession = bob;
  gameState.queue = { mode: 'ranked' };
  gameState.game = { status: 'over' };
  const oldSocket = FakeSocket.instances.at(-1);

  emit('player.updated');
  await tick();
  assert.equal(store.session.user.userId, 2);
  assert.match(document.querySelector('#header').textContent, /Bob/);
  assert(!root.textContent.includes('AliceOpponent'));
  assert.equal(gameState.game, null);
  assert.equal(gameState.queue, null);
  assert.equal(oldSocket.readyState, 3);
  assert.notEqual(FakeSocket.instances.at(-1), oldSocket);
  assert.equal(document.documentElement.dataset.board, 'light');

  bobHistory.resolve(emptyHistory);
  await tick();
  assert.match(root.textContent, /No games yet/);
  lateAlice.resolve(aliceHistory);
  await tick();
  assert.match(root.textContent, /0 games/);
  assert(!root.textContent.includes('AliceOpponent'));
});

test('returning to a tab rechecks the account and replaces its history', async () => {
  serverSession = alice;
  historyResponse = () => Promise.resolve(aliceHistory);
  window.dispatchEvent(new window.Event('focus'));
  await tick();
  assert.equal(store.session.user.userId, 1);
  assert.match(root.textContent, /AliceOpponent/);

  serverSession = bob;
  historyResponse = () => Promise.resolve(emptyHistory);
  window.dispatchEvent(new window.Event('focus'));
  await tick();
  assert.equal(store.session.user.userId, 2);
  assert.match(root.textContent, /No games yet/);
  assert(!root.textContent.includes('AliceOpponent'));
});

test('an expired session removes private history and routes to login', async () => {
  serverSession = { authenticated: false, guest: false };
  emit('player.updated');
  await tick();
  assert.equal(store.session.authenticated, false);
  assert.equal(location.hash, '#/login');
  assert(!root.textContent.includes('match history'));
  assert(root.querySelector('input[name="username"]'));
});
