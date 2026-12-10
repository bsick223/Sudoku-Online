import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createMachine, createRequestState, gameTransitions, previewTransitions } from '../../src/main/resources/static/js/state-machine.js';

test('game completion is terminal, including a forfeit before countdown ends', () => {
  for (const start of [false, true]) {
    const game = createMachine('game', 'countdown', gameTransitions);
    if (start) assert(game.send('start'));
    assert(game.send('finish'));
    assert.equal(game.state, 'over');
    assert.equal(game.send('start'), false);
    assert.equal(game.send('finish'), false);
  }
});

test('preview votes have a single decision and cannot reopen after completion', () => {
  const preview = createMachine('preview', 'voting', previewTransitions);
  assert(preview.send('allow'));
  assert.equal(preview.send('deny'), false);
  assert(preview.send('end'));
  assert.equal(preview.send('allow'), false);
});

test('request generations reject older replies and all replies after view disposal', () => {
  const request = createRequestState();
  const first = request.begin();
  const next = request.begin();
  assert.equal(request.settle(first), false);
  assert(request.settle(next));
  assert.equal(request.state, 'ready');
  const retry = request.begin();
  assert(request.settle(retry, 'fail'));
  assert.equal(request.state, 'error');
  const last = request.begin();
  request.dispose();
  assert.equal(request.settle(last), false);
  assert.equal(request.begin(), null);
});

test('invalid definitions fail early and unknown events do not mutate state', () => {
  assert.throws(() => createMachine('bad', 'missing', { idle: {} }));
  assert.throws(() => createMachine('bad', 'idle', { idle: { go: 'missing' } }));
  const machine = createMachine('valid', 'idle', { idle: {} });
  assert.equal(machine.send('toString'), false);
  assert.equal(machine.state, 'idle');
});
