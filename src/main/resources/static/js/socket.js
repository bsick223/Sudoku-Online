// The live connection to the game server (WebSocket at /ws). Reconnects automatically with
// backoff; a heartbeat keeps idle connections open. Incoming messages are dispatched by "type".

import { emit } from './store.js';

let socket = null;
let wanted = false;
let attempt = 0;
let heartbeat = null;
let reconnectTimer = null;
let replaced = false;
const handlers = new Map();

export function onMessage(type, handler) {
  if (!handlers.has(type)) handlers.set(type, new Set());
  handlers.get(type).add(handler);
  return () => handlers.get(type)?.delete(handler);
}

export function connect() {
  wanted = true;
  replaced = false;
  open();
}

export function disconnect() {
  wanted = false;
  clearTimeout(reconnectTimer);
  clearInterval(heartbeat);
  if (socket) {
    socket.onclose = null;
    socket.close(1000, 'Signed out');
  }
  socket = null;
  emit('socket.status', 'closed');
}

export function isOpen() {
  return socket?.readyState === WebSocket.OPEN;
}

/** Sends a message; returns false if the connection is down (the caller can tell the player). */
export function send(message) {
  if (!isOpen()) return false;
  socket.send(JSON.stringify(message));
  return true;
}

function open() {
  if (socket && (socket.readyState === WebSocket.OPEN || socket.readyState === WebSocket.CONNECTING)) return;
  clearTimeout(reconnectTimer);
  const url = `${location.protocol === 'https:' ? 'wss' : 'ws'}://${location.host}/ws`;
  emit('socket.status', attempt === 0 ? 'connecting' : 'reconnecting');
  const ws = new WebSocket(url);
  socket = ws;
  ws.onopen = () => {
    attempt = 0;
    emit('socket.status', 'open');
    clearInterval(heartbeat);
    heartbeat = setInterval(() => send({ type: 'ping' }), 20000);
  };
  ws.onmessage = (event) => {
    let message;
    try { message = JSON.parse(event.data); } catch { return; }
    if (message.type === 'session.replaced') replaced = true;
    for (const handler of [...(handlers.get(message.type) || [])]) {
      try { handler(message); } catch (error) { console.error(error); }
    }
    for (const handler of [...(handlers.get('*') || [])]) {
      try { handler(message); } catch (error) { console.error(error); }
    }
  };
  ws.onclose = (event) => {
    clearInterval(heartbeat);
    if (socket !== ws) return;
    socket = null;
    if (!wanted || replaced) {
      emit('socket.status', replaced ? 'replaced' : 'closed');
      return;
    }
    if (event.code === 1008) { // policy violation: no longer signed in
      emit('socket.status', 'unauthorized');
      return;
    }
    emit('socket.status', 'reconnecting');
    attempt += 1;
    const delay = Math.min(8000, 400 * 2 ** Math.min(attempt, 5)) + Math.random() * 300;
    reconnectTimer = setTimeout(open, delay);
  };
}

/** Reconnect right away (e.g. after "use Sudoku Online here" or the tab becoming visible). */
export function reconnectNow() {
  replaced = false;
  if (wanted && !isOpen()) {
    attempt = 0;
    open();
  }
}

document.addEventListener('visibilitychange', () => {
  if (document.visibilityState === 'visible' && wanted && !isOpen() && !replaced) reconnectNow();
});
