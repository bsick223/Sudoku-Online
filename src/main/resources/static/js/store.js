// Shared client state, a tiny event bus, and local caching.
//
// The browser caches only what makes a reload feel instant (the last player's board theme and
// accent, the guest token, the last lobby choice). Cached data never stands in for signing in:
// every page still asks the server who is signed in.

export const store = {
  session: null,   // { authenticated, guest, user?, guestInfo? }
  catalog: null,   // avatars, themes, accents, shortcuts, achievements, rules
};

const listeners = new Map();

export function on(event, handler) {
  if (!listeners.has(event)) listeners.set(event, new Set());
  listeners.get(event).add(handler);
  return () => listeners.get(event)?.delete(handler);
}

export function emit(event, payload) {
  for (const handler of [...(listeners.get(event) || [])]) {
    try { handler(payload); } catch (error) { console.error(error); }
  }
}

export function currentUser() {
  return store.session?.user || null;
}

/** Identity is derived from the authoritative session, never maintained as parallel flags. */
export function sessionState() {
  if (store.session === null) return 'loading';
  if (!store.session.authenticated) return 'anonymous';
  return store.session.guest ? 'guest' : 'registered';
}

export function isGuest() {
  return sessionState() === 'guest';
}

export function isSignedIn() {
  return ['guest', 'registered'].includes(sessionState());
}

// ------------------------------------------------------------------ local storage (best effort)

function read(key) {
  try { return JSON.parse(localStorage.getItem(key)); } catch { return null; }
}
function write(key, value) {
  try { localStorage.setItem(key, JSON.stringify(value)); } catch { /* storage unavailable */ }
}
function remove(key) {
  try { localStorage.removeItem(key); } catch { /* storage unavailable */ }
}

const PREFS = 'sudoku.prefs';
const GUEST = 'sudoku.guestToken';
const LOBBY = 'sudoku.lobby';

export const cache = {
  prefs: () => read(PREFS)?.prefs || null,
  savePrefs: (userId, prefs) => write(PREFS, { userId, prefs }),
  clearPrefs: () => remove(PREFS),
  guestToken: () => read(GUEST),
  saveGuestToken: (token) => write(GUEST, token),
  clearGuestToken: () => remove(GUEST),
  lobby: () => read(LOBBY) || { mode: 'ranked', difficulty: 'easy' },
  saveLobby: (choice) => write(LOBBY, choice),
};

/** Applies board theme and accent color to the page. */
export function applyPrefs(prefs) {
  const root = document.documentElement;
  root.dataset.accent = prefs?.accent || 'indigo';
  root.dataset.board = prefs?.theme || 'light';
}

/** Default shortcut settings, used for guests and before the server answers. */
export function defaultPrefs() {
  return {
    theme: 'light', accent: 'indigo', keybindPreset: 'standard', timerEnabled: true,
    keybinds: { notes: 'N', erase: 'Backspace', undo: 'Ctrl+Z', redo: 'Ctrl+Y' },
  };
}

export function activePrefs() {
  return store.session?.user?.preferences || defaultPrefs();
}
