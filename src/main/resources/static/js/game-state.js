// Client-side game state: matchmaking status and the current match or practice puzzle.
// The server is the authority on every cell. The player's own entries appear immediately
// (optimistically) and are confirmed, marked wrong, or rolled back by the server's reply.
// Pencil notes and undo/redo history live only in the browser.
// In a shared-board match (mode 'shared', a kind of ranked match) both players fill one board and
// see each other's changes: a correct entry claims and locks the cell; a wrong entry stays (in red)
// until either player types over it or its author erases it.

import { onMessage, send } from './socket.js';
import { emit, on } from './store.js';
import { createMachine, gameTransitions, previewTransitions, previewDisplayTransitions } from './state-machine.js';
import { toast } from './dom.js';

const intent = createMachine('game request', 'idle', {
  idle: { join: 'joining', practice: 'starting_practice', leave: 'leaving', reset: 'idle' },
  joining: { settle: 'idle', reset: 'idle', leave: 'leaving' },
  starting_practice: { settle: 'idle', reset: 'idle' },
  leaving: { settle: 'idle', reset: 'idle' },
});

export const state = {
  get request() { return intent.state; },
  queue: null,     // { mode, difficulty, since, rating }
  game: null,      // see newGame()
  notesMode: false,
};

function newGame(message, mode) {
  const givens = [...message.puzzle].map(Number);
  const lifecycle = createMachine('game', 'countdown', gameTransitions);
  return {
    id: String(message.matchId ?? message.sessionId),
    mode,
    difficulty: message.difficulty,
    givens,
    board: givens.slice(),            // what the player sees
    confirmed: givens.slice(),        // last value the server accepted
    sent: new Array(81).fill(null),   // latest value sent and not yet answered, per cell
    wrong: new Set(),
    notes: new Array(81).fill(0),     // bit d set = pencil mark d
    you: message.you,
    opponent: message.opponent || null,
    opponentProgress: { correct: 0, total: message.total, rows: 0, cols: 0, boxes: 0 },
    opponentConnected: true,
    opponentGraceUntil: null,
    total: message.total,
    correctCells: 0,
    mistakes: 0,
    shared: mode === 'shared',
    owners: new Array(81).fill(0),    // shared board: 1 = claimed by you, 2 = by the opponent
    by: new Array(81).fill(0),        // shared board: who made a cell's wrong entry (1 you, 2 opponent)
    score: { entries: 0, mistakes: 0, points: 0 },
    opponentScore: { entries: 0, mistakes: 0, points: 0 },
    filled: 0,                        // shared board: claimed cells
    previews: newPreviews(message.previews),
    peek: createMachine('preview display', 'hidden', previewDisplayTransitions),
    preview: null,                    // the preview on screen: { cells, progress, until }
    lifecycle,
    get status() { return lifecycle.state; },
    countdownEnds: Date.now() + (message.countdownMs || 0),
    startedAt: null,
    timeLimitMs: message.timeLimitMs || null,
    resultDelivery: createMachine('result delivery', 'pending', {
      pending: { snapshot: 'provisional', final: 'final' },
      provisional: { final: 'final' },
      final: {},
    }),
    result: null,
    history: [],
    future: [],
  };
}

// Previews: before an individual-board match both players answer "allow previews?". If both agree,
// each may see which cells the opponent has filled (never the numbers) a few times, briefly.
function newPreviews(p) {
  const offered = Boolean(p?.offered);
  const initial = !offered ? 'unavailable' : p.voting === false ? (p.enabled ? 'enabled' : 'disabled') : 'voting';
  const lifecycle = createMachine('previews', initial, previewTransitions);
  return {
    lifecycle,
    get offered() { return lifecycle.state !== 'unavailable'; },
    get voting() { return lifecycle.state === 'voting'; },
    get enabled() { return lifecycle.state === 'enabled'; },
    voteEnds: initial === 'voting' ? Date.now() + (p.voteMsLeft ?? p.voteMs ?? 0) : null,
    yourVote: p?.yourVote ?? null,
    opponentVote: p?.opponentVote ?? null,
    uses: p?.uses ?? 3,
    usesLeft: p?.usesLeft ?? 0,
    durationMs: p?.durationMs ?? 5000,
  };
}

const changed = (what) => emit('game.changed', what);

// ------------------------------------------------------------------ server messages

onMessage('welcome', (m) => {
  intent.send('settle');
  state.queue = m.queue ? { mode: m.queue.mode, difficulty: m.queue.difficulty, since: Date.now() - (m.queue.waitedMs || 0) } : null;
  if (!m.inGame && state.game && state.game.status !== 'over') {
    state.game = null; // the game ended while we were away
  }
  changed('queue');
});

onMessage('queue.joined', (m) => {
  if (state.game && state.game.status !== 'over') return;
  intent.send('settle');
  state.queue = { mode: m.mode, difficulty: m.difficulty, since: Date.now() - (m.waitedMs || 0), rating: m.rating };
  changed('queue');
});

onMessage('queue.left', () => {
  intent.send('settle');
  state.queue = null;
  changed('queue');
});

onMessage('queue.error', (m) => {
  intent.send('settle');
  state.queue = null;
  toast(m.message, 'error');
  changed('queue');
});

onMessage('match.found', (m) => {
  intent.send('settle');
  state.queue = null;
  state.notesMode = false;
  state.game = newGame(m, m.mode);
  if (state.game.previews.voting) state.game.countdownEnds = Infinity; // starts after both answer
  changed('found');
  emit('navigate', '#/game');
});

onMessage('match.started', (m) => {
  const game = state.game;
  if (!game || game.id !== String(m.matchId) || game.status === 'over') return;
  if (!game.lifecycle.send('start')) return;
  game.startedAt = Date.now() - (m.elapsedMs || 0);
  changed('started');
});

onMessage('practice.started', (m) => {
  intent.send('settle');
  state.queue = null;
  state.notesMode = false;
  const game = newGame(m, 'practice');
  game.lifecycle.send('start');
  game.startedAt = Date.now();
  state.game = game;
  changed('found');
  emit('navigate', '#/game');
});

onMessage('match.state', (m) => {
  // Full state after a reload or reconnect.
  const previous = state.game && state.game.id === String(m.matchId) ? state.game : null;
  if (previous?.status === 'over') return; // delayed snapshots cannot revive a finished game
  intent.send('settle');
  state.queue = null;
  const game = newGame(m, m.mode);
  const board = [...m.board].map(Number);
  game.board = board.slice();
  game.confirmed = board.slice();
  game.wrong = new Set(m.incorrect || []);
  game.mistakes = m.mistakes || 0;
  game.correctCells = m.correctCells || 0;
  game.opponentConnected = m.opponentConnected !== false;
  if (m.opponentProgress) game.opponentProgress = m.opponentProgress;
  if (m.owners) game.owners = [...m.owners].map(Number);
  if (m.previews) {
    const p = m.previews;
    Object.assign(game.previews, {
      yourVote: p.yourVote ?? null, uses: p.uses, usesLeft: p.usesLeft, durationMs: p.durationMs,
    });
  }
  if (m.wrongBy) game.by = [...m.wrongBy].map(Number);
  applyScores(game, m);
  if (m.status === 'waiting') {
    game.countdownEnds = game.previews.voting ? Infinity : Date.now() + (m.countdownMs || 0);
  } else if (['completed', 'abandoned', 'cancelled'].includes(m.status)) {
    game.lifecycle.send('finish');
    game.resultDelivery.send(m.outcomeFinal ? 'final' : 'snapshot');
    game.result = previous?.result || m.outcome || (m.status === 'cancelled' ? { result: 'no_contest' } : {});
    game.endedAt = Date.now();
  } else {
    game.lifecycle.send('start');
    game.startedAt = Date.now() - (m.elapsedMs || 0);
  }
  if (previous) {
    game.notes = previous.notes;
    game.history = previous.history;
    game.future = previous.future;
  }
  state.game = game;
  changed('state');
  if (!location.hash.startsWith('#/game')) emit('navigate', '#/game');
});

onMessage('move.result', (m) => {
  const game = state.game;
  if (!game || game.id !== String(m.matchId) || game.status === 'over') return;
  const index = m.row * 9 + m.col;
  game.confirmed[index] = m.value;
  // Apply the reply only if it answers the newest value sent for this cell; if the player has
  // typed again since, the reply for that newer value is still on its way.
  if (game.sent[index] === null || game.sent[index] === m.value) {
    game.sent[index] = null;
    game.board[index] = m.value;
    if (m.value !== 0 && !m.correct) game.wrong.add(index); else game.wrong.delete(index);
  }
  game.correctCells = m.correctCells;
  game.mistakes = m.mistakes;
  if (game.shared) {
    if (m.value !== 0 && m.correct) {
      game.owners[index] = 1;
      game.notes[index] = 0;
    }
    game.by[index] = m.value !== 0 && !m.correct ? 1 : 0;
  }
  applyScores(game, m);
  if (m.value !== 0 && m.correct) clearPeerNotes(game, index, m.value);
  changed({ cell: index, correct: m.correct, value: m.value });
});

// Shared board: the opponent claimed a cell, made a wrong entry, or erased their wrong entry.
onMessage('board.update', (m) => {
  const game = state.game;
  if (!game || game.id !== String(m.matchId) || game.status === 'over') return;
  applyScores(game, m);
  const index = m.row * 9 + m.col;
  game.board[index] = m.value;
  game.confirmed[index] = m.value;
  game.sent[index] = null;
  if (m.correct) {
    game.owners[index] = 2;
    game.by[index] = 0;
    game.notes[index] = 0;
    game.wrong.delete(index);
    clearPeerNotes(game, index, m.value);
  } else if (m.value !== 0) {
    game.by[index] = 2;
    game.wrong.add(index);
  } else {
    game.by[index] = 0;
    game.wrong.delete(index);
  }
  changed({ cell: index, correct: m.correct, value: m.value, opponent: true });
});

function applyScores(game, m) {
  if (m.score) game.score = m.score;
  if (m.opponentScore) game.opponentScore = m.opponentScore;
  if (m.filled !== undefined) game.filled = m.filled;
}

onMessage('move.rejected', (m) => {
  const game = state.game;
  if (!game || game.id !== String(m.matchId) || game.status === 'over') return;
  if (m.row >= 0 && m.row < 9 && m.col >= 0 && m.col < 9) {
    const index = m.row * 9 + m.col;
    game.board[index] = game.confirmed[index];
    game.sent[index] = null;
  }
  if (game.status === 'playing') toast(m.reason, 'error');
  changed('rejected');
});

onMessage('opponent.progress', (m) => {
  const game = state.game;
  if (!game || game.id !== String(m.matchId) || game.status === 'over') return;
  game.opponentProgress = m.progress;
  changed('opponent');
});

onMessage('previews.decided', (m) => {
  const game = state.game;
  if (!game || game.id !== String(m.matchId) || game.status === 'over') return;
  if (!game.previews.lifecycle.send(m.enabled ? 'allow' : 'deny')) return;
  Object.assign(game.previews, {
    usesLeft: m.uses, durationMs: m.durationMs,
    yourVote: m.yourVote ?? null, opponentVote: m.opponentVote ?? null,
  });
  game.countdownEnds = Date.now() + (m.countdownMs || 0);
  if (m.enabled) toast(`Previews are on: you can peek at ${game.opponent?.name || 'your opponent'}'s board ${m.uses} times.`, 'success');
  else if (m.yourVote === true) toast(m.opponentVote === false ? 'Previews are off: your opponent said no.' : "Previews are off: your opponent didn't answer.");
  changed('previews');
});

onMessage('preview.show', (m) => {
  const game = state.game;
  if (!game || game.id !== String(m.matchId) || game.status === 'over') return;
  if (!game.peek.send('show')) return;
  game.previews.usesLeft = m.usesLeft;
  game.preview = { cells: m.cells, progress: m.progress, until: Date.now() + (m.durationMs || 5000) };
  changed('preview');
});

onMessage('preview.used', (m) => {
  const game = state.game;
  if (!game || game.id !== String(m.matchId) || game.status === 'over') return;
  toast(`${m.by} previewed your board (${m.usesLeft} left).`);
});

onMessage('preview.rejected', (m) => {
  const game = state.game;
  if (!game || game.id !== String(m.matchId) || game.status === 'over') return;
  game.peek.send('reject');
  toast(m.reason, 'error');
  changed('preview');
});

onMessage('opponent.status', (m) => {
  const game = state.game;
  if (!game || game.id !== String(m.matchId) || game.status === 'over') return;
  game.opponentConnected = m.connected;
  game.opponentGraceUntil = m.connected ? null : Date.now() + (m.graceMs || 0);
  changed('opponent');
});

onMessage('match.over', (m) => finish(m));
onMessage('practice.over', (m) => finish(m));

onMessage('practice.left', (m) => {
  if (state.game && state.game.id !== String(m.sessionId)) return;
  intent.send('settle');
  state.game = null;
  changed('left');
});

onMessage('no.game', () => {
  if (state.game && state.game.status !== 'over') {
    state.game = null;
    changed('left');
  }
});

onMessage('leaderboard.updated', (m) => emit('leaderboard.updated', m.difficulty));

onMessage('error', (m) => {
  intent.send('settle');
  changed('request');
  toast(m.message, 'error');
  emit('server.error', m);
});

function finish(message) {
  const game = state.game;
  if (!game || game.id !== String(message.matchId ?? message.sessionId)) return;
  if (!game.resultDelivery.send('final')) return;
  game.lifecycle.send('finish');
  game.previews.lifecycle.send('end');
  game.peek.send('end');
  game.preview = null;
  intent.send('settle');
  game.result = message;
  game.endedAt = Date.now();
  if (message.opponentProgress) game.opponentProgress = message.opponentProgress;
  applyScores(game, message);
  changed('over');
  emit('player.updated', message);
}

// ------------------------------------------------------------------ player actions

/** Joins matchmaking; board is 'individual' or 'shared' for ranked matches. */
export function joinQueue(mode, difficulty, board) {
  if ((state.game && state.game.status !== 'over') || state.queue || !intent.send('join')) return false;
  if (mode === 'shared') {
    mode = 'ranked';
    board = 'shared';
  }
  if (!send({ type: 'queue.join', mode, difficulty, ...(board ? { board } : {}) })) {
    intent.send('settle');
    toast('Not connected to the game server yet. Try again in a moment.', 'error');
    return false;
  }
  changed('request');
  return true;
}

export function leaveQueue() {
  if (!intent.send('leave')) return;
  if (!send({ type: 'queue.leave' })) intent.send('settle');
  state.queue = null;
  changed('queue');
}

export function startPractice(difficulty) {
  if ((state.game && state.game.status !== 'over') || state.queue || !intent.send('practice')) return false;
  if (!send({ type: 'practice.start', difficulty })) {
    intent.send('settle');
    toast('Not connected to the game server yet. Try again in a moment.', 'error');
    return false;
  }
  changed('request');
  return true;
}

export function forfeit() {
  const game = state.game;
  if (!game) return;
  send({ type: game.mode === 'practice' ? 'practice.leave' : 'forfeit' });
}

/** Answers "allow previews?" at the start of a match. */
export function votePreviews(allow) {
  const game = state.game;
  if (!game || !game.previews.voting || game.previews.yourVote !== null) return;
  if (!send({ type: 'previews.vote', allow })) {
    toast('Connection lost. Try again in a moment.', 'error');
    return;
  }
  game.previews.yourVote = allow;
  changed('previews');
}

/** Peeks at the opponent's board (filled cells only) for a few seconds. */
export function requestPreview() {
  const game = state.game;
  if (!game || game.status !== 'playing' || !game.previews.enabled || game.previews.usesLeft <= 0) return;
  if (!game.peek.send('request')) return;
  if (!send({ type: 'preview' })) game.peek.send('reject');
  changed('preview');
}

/** Clears a preview whose time is up; returns whether one was cleared. */
export function expirePreview(now = Date.now()) {
  const game = state.game;
  if (!game || !game.preview || game.preview.until > now) return false;
  game.peek.send('expire');
  game.preview = null;
  return true;
}

export function resetGameState() {
  intent.send('reset');
  state.queue = null;
  state.game = null;
  state.notesMode = false;
}

on('socket.status', (status) => {
  if (status !== 'open' && status !== 'connecting') {
    intent.send('reset');
    changed('request');
  }
});

export function dismissGame() {
  state.game = null;
  changed('left');
}

export function canEdit(index) {
  const game = state.game;
  return Boolean(game && game.status === 'playing' && game.givens[index] === 0 && !game.owners[index]);
}

/** Enter a digit, or toggle it as a pencil note when notes mode is on. */
export function inputDigit(index, digit) {
  const game = state.game;
  if (!canEdit(index)) return;
  if (state.notesMode) {
    if (game.board[index] !== 0) return;
    record(game, index, game.board[index], game.notes[index] ^ (1 << digit));
    return;
  }
  if (game.board[index] === digit) return;
  record(game, index, digit, 0);
}

export function eraseCell(index) {
  const game = state.game;
  if (!canEdit(index)) return;
  if (game.board[index] === 0 && game.notes[index] === 0) return;
  if (game.shared && game.by[index] === 2) {
    toast("You can only erase your own entries. Type a number to replace it.", 'error');
    return;
  }
  record(game, index, 0, 0);
}

export function undo() {
  const game = state.game;
  if (!game || game.status !== 'playing') return;
  let step = game.history.pop();
  while (step && game.owners[step.index]) step = game.history.pop(); // claimed cells can't change any more
  if (!step) return;
  game.future.push(step);
  applyStep(game, step.index, step.before.value, step.before.notes);
}

export function redo() {
  const game = state.game;
  if (!game || game.status !== 'playing') return;
  let step = game.future.pop();
  while (step && game.owners[step.index]) step = game.future.pop();
  if (!step) return;
  game.history.push(step);
  applyStep(game, step.index, step.after.value, step.after.notes);
}

export function toggleNotes() {
  state.notesMode = !state.notesMode;
  changed('notes');
}

function record(game, index, value, notes) {
  const step = {
    index,
    before: { value: game.board[index], notes: game.notes[index] },
    after: { value, notes },
  };
  game.history.push(step);
  if (game.history.length > 300) game.history.shift();
  game.future = [];
  applyStep(game, index, value, notes);
}

function applyStep(game, index, value, notes) {
  const previous = game.board[index];
  game.notes[index] = notes;
  if (value !== previous) {
    game.board[index] = value;
    game.wrong.delete(index);
    game.sent[index] = value;
    const row = Math.floor(index / 9);
    const col = index % 9;
    const ok = value === 0 ? send({ type: 'erase', row, col }) : send({ type: 'move', row, col, value });
    if (!ok) {
      game.board[index] = previous;
      game.sent[index] = null;
      toast('Connection lost. Your move was not sent.', 'error');
    }
  }
  changed({ cell: index });
}

function clearPeerNotes(game, index, digit) {
  const row = Math.floor(index / 9);
  const col = index % 9;
  const bit = 1 << digit;
  for (const peer of peersOf(row, col)) game.notes[peer] &= ~bit;
}

export function peersOf(row, col) {
  const peers = new Set();
  for (let i = 0; i < 9; i++) {
    peers.add(row * 9 + i);
    peers.add(i * 9 + col);
  }
  const boxRow = row - (row % 3);
  const boxCol = col - (col % 3);
  for (let r = boxRow; r < boxRow + 3; r++) for (let c = boxCol; c < boxCol + 3; c++) peers.add(r * 9 + c);
  peers.delete(row * 9 + col);
  return peers;
}

/** How many times each digit is correctly placed (to dim finished numbers on the pad). */
export function digitCounts(game) {
  const counts = new Array(10).fill(0);
  for (let i = 0; i < 81; i++) {
    const value = game.board[i];
    if (value && !game.wrong.has(i)) counts[value]++;
  }
  return counts;
}
