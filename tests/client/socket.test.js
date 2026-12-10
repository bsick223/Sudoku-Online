import { test, afterEach } from 'node:test';
import assert from 'node:assert/strict';
import { installDOM, FakeSocket } from './helpers.js';
installDOM();
globalThis.WebSocket = FakeSocket;
const socket = await import('../../src/main/resources/static/js/socket.js');
afterEach(() => socket.disconnect());

test('connect is idempotent, and callbacks from a signed-out identity are ignored', () => {
  socket.connect();
  const old = FakeSocket.instances.at(-1);
  socket.connect();
  assert.equal(FakeSocket.instances.at(-1), old);
  socket.disconnect();
  socket.connect();
  const current = FakeSocket.instances.at(-1);
  current.open();
  old.open();
  old.end(1008);
  old.message({ type: 'session.replaced' });
  assert.equal(socket.connectionState(), 'open');
  assert(socket.send({ type: 'ping' }));
  assert.equal(current.sent.length, 1);
});

test('replaced connections stay stopped until explicitly taken over', () => {
  socket.connect();
  const first = FakeSocket.instances.at(-1);
  first.open();
  first.message({ type: 'session.replaced' });
  assert.equal(socket.connectionState(), 'replaced');
  assert.equal(socket.send({ type: 'move' }), false);
  first.end();
  document.dispatchEvent(new window.Event('visibilitychange'));
  assert.equal(socket.connectionState(), 'replaced');
  socket.reconnectNow();
  assert.equal(socket.connectionState(), 'connecting');
  FakeSocket.instances.at(-1).open();
  assert(socket.isOpen());
});

test('policy closure waits for reauthentication; transport loss permits retry', () => {
  socket.connect();
  FakeSocket.instances.at(-1).open();
  FakeSocket.instances.at(-1).end(1008);
  assert.equal(socket.connectionState(), 'unauthorized');
  socket.reconnectNow();
  assert.equal(socket.connectionState(), 'unauthorized');
  socket.connect();
  FakeSocket.instances.at(-1).open();
  FakeSocket.instances.at(-1).end();
  assert.equal(socket.connectionState(), 'reconnecting');
  socket.reconnectNow();
  FakeSocket.instances.at(-1).open();
  assert.equal(socket.connectionState(), 'open');
});
