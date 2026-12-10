// Connection lifecycle: closed -> connecting -> open -> reconnecting.
// Replaced and unauthorized are terminal until an explicit reconnect/sign-in.
import { emit } from './store.js';
import { createMachine, connectionTransitions } from './state-machine.js';

const lifecycle = createMachine('connection', 'closed', connectionTransitions);
let socket = null;
let attempt = 0;
let heartbeat = null;
let reconnectTimer = null;
const handlers = new Map();

function transition(event) {
  if (!lifecycle.send(event)) return false;
  emit('socket.status', lifecycle.state);
  return true;
}

export function connectionState() { return lifecycle.state; }

export function onMessage(type, handler) {
  if (!handlers.has(type)) handlers.set(type, new Set());
  handlers.get(type).add(handler);
  return () => handlers.get(type)?.delete(handler);
}

export function connect() {
  if (!transition('connect')) return;
  attempt = 0;
  open();
}

export function disconnect() {
  clearTimeout(reconnectTimer);
  clearInterval(heartbeat);
  const previous = socket;
  socket = null; // invalidate every callback from the old identity before closing it
  previous?.close(1000, 'Signed out');
  transition('disconnect');
}

export function isOpen() {
  return lifecycle.state === 'open' && socket?.readyState === WebSocket.OPEN;
}

/** Sends a message; returns false if the connection is down (the caller can tell the player). */
export function send(message) {
  if (!isOpen()) return false;
  socket.send(JSON.stringify(message));
  return true;
}

function retry() {
  if (!transition('retry')) return;
  attempt += 1;
  const delay = Math.min(8000, 400 * 2 ** Math.min(attempt, 5)) + Math.random() * 300;
  reconnectTimer = setTimeout(open, delay);
}

function open() {
  if (!['connecting', 'reconnecting'].includes(lifecycle.state)) return;
  if (socket && (socket.readyState === WebSocket.OPEN || socket.readyState === WebSocket.CONNECTING)) return;
  clearTimeout(reconnectTimer);
  const url = `${location.protocol === 'https:' ? 'wss' : 'ws'}://${location.host}/ws`;
  let ws;
  try { ws = new WebSocket(url); } catch { retry(); return; }
  socket = ws;
  ws.onopen = () => {
    if (socket !== ws) return;
    attempt = 0;
    if (!transition('opened')) return;
    clearInterval(heartbeat);
    heartbeat = setInterval(() => send({ type: 'ping' }), 20000);
  };
  ws.onmessage = (event) => {
    if (socket !== ws || lifecycle.state !== 'open') return;
    let message;
    try { message = JSON.parse(event.data); } catch { return; }
    if (!message || typeof message.type !== 'string') return;
    if (message.type === 'session.replaced') {
      clearInterval(heartbeat);
      transition('replaced');
    }
    for (const handler of [...(handlers.get(message.type) || []), ...(handlers.get('*') || [])]) {
      try { handler(message); } catch (error) { console.error(error); }
    }
  };
  ws.onclose = (event) => {
    if (socket !== ws) return;
    clearInterval(heartbeat);
    socket = null;
    if (lifecycle.state === 'replaced') return;
    if (event.code === 1008) {
      transition('unauthorized');
      return;
    }
    retry();
  };
}

/** Explicitly takes over a replaced session, or retries an interrupted connection now. */
export function reconnectNow() {
  if (lifecycle.state === 'replaced') {
    const previous = socket;
    socket = null;
    previous?.close(1000, 'Reconnecting');
    connect();
  } else if (lifecycle.state === 'reconnecting') {
    attempt = 0;
    open();
  }
}

document.addEventListener('visibilitychange', () => {
  if (document.visibilityState === 'visible' && lifecycle.state === 'reconnecting') reconnectNow();
});
