import { test, afterEach } from 'node:test';
import assert from 'node:assert/strict';
import { installDOM, tick, deferred } from './helpers.js';
installDOM();
const { h, openModal, closeModal, isModalOpen } = await import('../../src/main/resources/static/js/dom.js');
const { createBoard } = await import('../../src/main/resources/static/js/board.js');
const { busy } = await import('../../src/main/resources/static/js/forms.js');
afterEach(closeModal);
const key = (type, key, extra = {}) => document.activeElement.dispatchEvent(new window.KeyboardEvent(type, { key, bubbles: true, cancelable: true, ...extra }));

test('Escape confirmation waits for release, cancels safely, and cannot outlive its modal', async () => {
  let confirmations = 0, accepted = false;
  window.confirm = () => { confirmations++; return accepted; };
  document.querySelector('#outside').focus();
  const show = () => openModal(h('button', null, 'Lobby'), { dismissible: false, keyboardDismissConfirmation: 'Leave?' });
  show();
  assert(document.activeElement.classList.contains('modal'));
  document.querySelector('.modal-backdrop').click();
  assert(isModalOpen());
  key('keydown', 'Escape');
  key('keydown', 'Escape', { repeat: true });
  assert.equal(confirmations, 0);
  key('keyup', 'Escape');
  assert.equal(confirmations, 0);
  await tick();
  assert.equal(confirmations, 1);
  assert(isModalOpen());
  accepted = true;
  key('keydown', 'Escape'); key('keyup', 'Escape'); await tick();
  assert.equal(confirmations, 2);
  assert(!isModalOpen());
  assert.equal(document.activeElement.id, 'outside');
  show();
  key('keydown', 'Escape'); key('keyup', 'Escape'); closeModal(); await tick();
  assert.equal(confirmations, 2);
});

test('result actions confirm keyboard activation, retain pointer actions and trap Tab', () => {
  let confirmations = 0, actions = 0, accepted = false;
  window.confirm = () => { confirmations++; return accepted; };
  const action = h('button', { onClick: () => { actions++; closeModal(); } }, 'Lobby');
  const look = h('button', { onClick: closeModal }, 'Board');
  const show = () => openModal([action, look], { dismissible: false, keyboardDismissConfirmation: 'Leave?' });
  show();
  action.focus(); action.click();
  assert.equal(actions, 0);
  look.focus(); key('keydown', 'Tab');
  assert.equal(document.activeElement, action);
  key('keydown', 'Tab', { shiftKey: true });
  assert.equal(document.activeElement, look);
  accepted = true;
  action.click();
  assert.equal(actions, 1);
  show();
  const before = confirmations;
  action.dispatchEvent(new window.MouseEvent('click', { bubbles: true, detail: 1 }));
  assert.equal(actions, 2);
  assert.equal(confirmations, before);
});

test('all board cells remain navigable forward and backward after lifecycle refactoring', () => {
  const game = { board: Array(81).fill(0), givens: Array(81).fill(0), notes: Array(81).fill(0), wrong: new Set() };
  const board = createBoard(index => board.update(game, index));
  document.querySelector('#view').replaceChildren(board.el);
  board.update(game, 0); board.cells[0].focus();
  for (let i = 1; i < 81; i++) {
    assert.equal(key('keydown', 'Tab'), false);
    assert.equal(document.activeElement, board.cells[i]);
  }
  assert.equal(key('keydown', 'Tab'), true);
  for (let i = 79; i >= 0; i--) {
    key('keydown', 'Tab', { shiftKey: true });
    assert.equal(document.activeElement, board.cells[i]);
  }
  assert.equal(key('keydown', 'Tab', { shiftKey: true }), true);
});

test('submission state coalesces duplicate requests and recovers after failure', async () => {
  const button = h('button', null, 'Save');
  const pending = deferred();
  let calls = 0;
  const first = busy(button, 'Saving', () => { calls++; return pending.promise; });
  const second = busy(button, 'Saving', () => { calls++; });
  assert.equal(first, second);
  assert(button.disabled);
  await tick();
  assert.equal(calls, 1);
  pending.reject(new Error('Offline'));
  await assert.rejects(first, /Offline/);
  assert.equal(button.dataset.state, 'failed');
  assert.equal(button.disabled, false);
  assert.equal(button.textContent, 'Save');
  await busy(button, 'Saving', () => 'done');
  assert.equal(button.dataset.state, 'succeeded');
});
