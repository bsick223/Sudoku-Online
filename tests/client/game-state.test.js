import { test, beforeEach, afterEach } from 'node:test';
import assert from 'node:assert/strict';
import { installDOM, FakeSocket } from './helpers.js';
installDOM();
globalThis.WebSocket = FakeSocket;
// Toast timers should not keep the test process alive.
const timeout = globalThis.setTimeout;
globalThis.setTimeout = (...args) => { const timer = timeout(...args); timer.unref(); return timer; };
const socket = await import('../../src/main/resources/static/js/socket.js');
const game = await import('../../src/main/resources/static/js/game-state.js');
let ws;
const found = { type: 'match.found', matchId: '42', mode: 'casual', difficulty: 'easy', puzzle: '0'.repeat(81), total: 81, previews: { offered: true, voteMs: 10000, uses: 3 } };
beforeEach(() => {
  game.resetGameState();
  socket.connect(); ws = FakeSocket.instances.at(-1); ws.open();
});
afterEach(() => socket.disconnect());

test('join and practice requests are exclusive until acknowledged or failed', () => {
  assert(game.joinQueue('casual', 'easy'));
  assert.equal(game.state.request, 'joining');
  assert.equal(game.joinQueue('casual', 'hard'), false);
  assert.equal(game.startPractice('easy'), false);
  assert.equal(ws.sent.length, 1);
  ws.message({ type: 'queue.error', message: 'Try again' });
  assert.equal(game.state.request, 'idle');
  assert(game.startPractice('easy'));
  ws.end();
  assert.equal(game.state.request, 'idle');
});

test('late start, duplicate finish and active snapshots cannot revive completed games', () => {
  ws.message(found);
  ws.message({ type: 'match.over', matchId: '42', result: 'win', durationMs: 100 });
  const result = game.state.game.result;
  ws.message({ type: 'match.started', matchId: '42' });
  ws.message({ type: 'match.over', matchId: '42', result: 'loss' });
  ws.message({ ...found, type: 'match.state', status: 'in_progress', board: '0'.repeat(81) });
  assert.equal(game.state.game.status, 'over');
  assert.equal(game.state.game.result, result);
  assert.equal(game.canEdit(0), false);
});

test('preview decision is single-use and resume restores the decided phase', () => {
  ws.message(found);
  ws.message({ type: 'previews.decided', matchId: '42', enabled: true, uses: 3, durationMs: 5000 });
  ws.message({ type: 'previews.decided', matchId: '42', enabled: false, uses: 0 });
  assert(game.state.game.previews.enabled);
  ws.message({ ...found, type: 'match.state', status: 'in_progress', board: '0'.repeat(81), previews: { offered: true, voting: false, enabled: true, usesLeft: 2 } });
  assert.equal(game.state.game.status, 'playing');
  assert.equal(game.state.game.previews.voting, false);
  assert.equal(game.state.game.previews.enabled, true);
  assert.equal(game.state.game.previews.usesLeft, 2);
});

test('a delayed practice-left acknowledgement does not clear a newer session', () => {
  const { matchId, ...practice } = found;
  ws.message({ ...practice, type: 'practice.started', sessionId: 'practice-new' });
  ws.message({ type: 'practice.left', sessionId: 'practice-old' });
  assert.equal(game.state.game.id, 'practice-new');
});

test('terminal snapshots stay uneditable and clear matchmaking', () => {
  assert(game.joinQueue('casual', 'easy'));
  ws.message({ ...found, type: 'match.state', status: 'completed', board: '0'.repeat(81), outcome: { result: 'win' } });
  assert.equal(game.state.game.status, 'over');
  assert.equal(game.state.queue, null);
  assert.equal(game.state.request, 'idle');
  assert.equal(game.canEdit(0), false);
});

test('one preview request may be in flight and finishing cancels preview state', () => {
  ws.message(found);
  ws.message({ type: 'previews.decided', matchId: '42', enabled: true, uses: 3 });
  ws.message({ type: 'match.started', matchId: '42' });
  game.requestPreview(); game.requestPreview();
  assert.equal(ws.sent.filter(m => m.type === 'preview').length, 1);
  assert.equal(game.state.game.peek.state, 'requesting');
  ws.message({ type: 'preview.show', matchId: '42', cells: '0'.repeat(81), usesLeft: 2, durationMs: 5000 });
  assert.equal(game.state.game.peek.state, 'visible');
  assert.equal(game.expirePreview(Date.now() + 6000), true);
  assert.equal(game.state.game.peek.state, 'hidden');
  game.requestPreview();
  ws.message({ type: 'match.over', matchId: '42', result: 'win' });
  ws.message({ type: 'preview.show', matchId: '42', cells: '0'.repeat(81), usesLeft: 1 });
  assert.equal(game.state.game.preview, null);
  assert.equal(game.state.game.peek.state, 'hidden');
});

test('late board messages cannot alter a completed board', () => {
  ws.message(found);
  ws.message({ type: 'match.over', matchId: '42', result: 'win' });
  ws.message({ type: 'move.result', matchId: '42', row: 0, col: 0, value: 5, correct: true });
  ws.message({ type: 'board.update', matchId: '42', row: 0, col: 0, value: 6, correct: true });
  assert.equal(game.state.game.board[0], 0);
});


test('a provisional completed snapshot can receive final XP and rating details once', () => {
  ws.message({ ...found, type: 'match.state', status: 'completed', board: '0'.repeat(81), outcome: { result: 'win' } });
  assert.equal(game.state.game.resultDelivery.state, 'provisional');
  ws.message({ type: 'match.over', matchId: '42', result: 'win', xpGained: 80, ratingAfter: 1016 });
  assert.equal(game.state.game.resultDelivery.state, 'final');
  assert.equal(game.state.game.result.xpGained, 80);
  ws.message({ type: 'match.over', matchId: '42', result: 'loss', xpGained: 0 });
  assert.equal(game.state.game.result.xpGained, 80);
});


test('a final completed snapshot contains usable results without waiting for another delivery', () => {
  ws.message({ ...found, type: 'match.state', status: 'completed', board: '0'.repeat(81), outcomeFinal: true, outcome: { result: 'win', xpGained: 80 } });
  assert.equal(game.state.game.resultDelivery.state, 'final');
  assert.equal(game.state.game.result.xpGained, 80);
});
