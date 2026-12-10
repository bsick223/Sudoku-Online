// Sudoku Online front end: boot, routing, header, and session handling.
import { api } from './api.js';
import { h, mount, toast, closeModal, openModal } from './dom.js';
import { icon, avatar } from './icons.js';
import { store, on, emit, cache, applyPrefs, isGuest, isSignedIn, currentUser } from './store.js';
import { connect, disconnect } from './socket.js';
import { state as gameState, resetGameState } from './game-state.js';
import { loginView, registerView, forgotView, sentView, resetView } from './views/auth.js';
import { playView } from './views/play.js';
import { gameView } from './views/game.js';
import { leaderboardView } from './views/leaderboard.js';
import { profileView } from './views/profile.js';

const view = document.getElementById('view');
const header = document.getElementById('header');
let cleanup = null;
let currentPath = '';

const ROUTES = {
  login: { render: loginView, title: 'Log in', public: true },
  register: { render: registerView, title: 'Create account', public: true },
  forgot: { render: forgotView, title: 'Forgot password', public: true },
  'forgot/sent': { render: sentView, title: 'Check your email', public: true },
  reset: { render: resetView, title: 'New password', public: true },
  leaderboard: { render: leaderboardView, title: 'Leaderboard', public: true },
  play: { render: playView, title: 'Play' },
  game: { render: gameView, title: 'Match' },
  profile: { render: (root, p) => profileView(root, p, 'overview'), title: 'Profile' },
  'profile/edit': { render: (root, p) => profileView(root, p, 'edit'), title: 'Edit profile' },
  'profile/history': { render: (root, p) => profileView(root, p, 'history'), title: 'Match history' },
  'profile/achievements': { render: (root, p) => profileView(root, p, 'achievements'), title: 'Achievements' },
  'profile/appearance': { render: (root, p) => profileView(root, p, 'appearance'), title: 'Appearance' },
  'profile/gameplay': { render: (root, p) => profileView(root, p, 'gameplay'), title: 'Gameplay' },
};

function parseHash() {
  const raw = location.hash.replace(/^#\/?/, '');
  const [path, query = ''] = raw.split('?');
  return { path, params: new URLSearchParams(query) };
}

function route() {
  const { path, params } = parseHash();
  const signedIn = isSignedIn();
  let target = ROUTES[path] ? path : (signedIn ? 'play' : 'login');
  if (!signedIn && !ROUTES[target].public) target = 'login';
  if (signedIn && !isGuest() && (target === 'login' || target === 'register')) target = 'play';
  if (target !== path) history.replaceState(null, '', `#/${target}`);

  if (cleanup) cleanup();
  cleanup = null;
  closeModal();
  currentPath = target;
  renderHeader();
  if (target !== 'game') window.scrollTo(0, 0);
  document.title = `${ROUTES[target].title} · Sudoku Online`;
  const result = ROUTES[target].render(view, target === path ? params : new URLSearchParams());
  cleanup = typeof result === 'function' ? result : null;
}

function renderHeader() {
  const signedIn = isSignedIn();
  const path = currentPath;
  const link = (label, href, active) => h('a', { href, class: active ? 'active' : null, 'aria-current': active ? 'page' : null }, label);
  const nav = signedIn ? h('nav', { class: 'nav', 'aria-label': 'Main' },
    link('play', '#/play', path === 'play' || path === 'game'),
    link('leaderboard', '#/leaderboard', path === 'leaderboard'),
    link('profile', '#/profile', path.startsWith('profile'))) : null;

  let chip = null;
  const signOut = h('button', { class: 'icon-btn', type: 'button', title: isGuest() ? 'Leave guest session' : 'Log out', 'aria-label': isGuest() ? 'Leave guest session' : 'Log out' }, icon('logout'));
  signOut.addEventListener('click', () => logout());
  if (signedIn && !isGuest()) {
    const user = currentUser();
    chip = h('div', { class: 'user-chip' },
      h('a', { href: '#/profile', style: { display: 'flex', alignItems: 'center', gap: '10px', textDecoration: 'none' } },
        avatar(user.avatar, 'sm'), h('span', { class: 'name' }, user.displayName)),
      h('span', { class: 'muted' }, `lvl ${user.level.level}`),
      signOut);
  } else if (isGuest()) {
    chip = h('div', { class: 'user-chip' }, avatar('guest', 'sm'), h('span', { class: 'name' }, store.session.guestInfo?.name || 'Guest'),
      h('a', { class: 'btn small', href: '#/register' }, 'sign up'), signOut);
  } else if (path === 'leaderboard') {
    chip = h('div', { class: 'user-chip' }, h('a', { class: 'btn small', href: '#/login' }, 'log in'));
  }
  mount(header, chip, h('a', { class: 'brand', href: signedIn ? '#/play' : '#/login' }, 'sudoku online'), nav);
}

/** Applies a new session: theme, local cache, and a fresh game connection for the new identity. */
function startSession(session, reconnect = true) {
  // Dispose requests and remove private content before installing another session.
  if (cleanup) cleanup();
  cleanup = null;
  closeModal();
  mount(view);
  store.session = session;
  const user = session.user;
  if (user) {
    applyPrefs(user.preferences);
    cache.savePrefs(user.userId, user.preferences);
  } else {
    applyPrefs(null);
    cache.clearPrefs(); // never show one player's cached settings to the next
  }
  resetGameState();
  if (session.authenticated) {
    if (reconnect) disconnect();
    connect();
  } else {
    disconnect();
  }
  emit('session.updated');
}

function identityChanged(previous, session) {
  return previous?.authenticated !== session.authenticated
    || previous?.guest !== session.guest
    || previous?.user?.userId !== session.user?.userId;
}

async function logout() {
  if (gameState.game && gameState.game.status !== 'over') {
    const confirmed = await new Promise((resolve) => {
      const yes = h('button', { class: 'btn danger', type: 'button' }, 'leave anyway');
      const no = h('button', { class: 'btn secondary', type: 'button' }, 'stay');
      yes.addEventListener('click', () => { resolve(true); closeModal(); });
      no.addEventListener('click', () => { resolve(false); closeModal(); });
      openModal([h('h2', null, 'leave your game?'), h('p', { class: 'reason' }, 'Signing out now counts as leaving the match.'), h('div', { class: 'actions center' }, no, yes)],
        { onClose: () => resolve(false) });
    });
    if (!confirmed) return;
  }
  try {
    await api.post('/api/auth/logout');
  } catch {
    // signed out locally either way
  }
  startSession({ authenticated: false, guest: false }, false);
  location.hash = '#/login';
  route();
}

async function refreshSession() {
  const previous = store.session;
  try {
    const session = await api.get('/api/session');
    if (store.session !== previous) return;
    if (identityChanged(previous, session)) {
      startSession(session);
      route();
      if (previous?.authenticated && !session.authenticated) {
        toast('Your session ended. Please log in again.', 'error');
      }
      return;
    }
    store.session = session;
    if (session.user) cache.savePrefs(session.user.userId, session.user.preferences);
    renderHeader();
    emit('session.updated');
  } catch {
    // keep the current view; the next action will report connectivity problems
  }
}

// ------------------------------------------------------------------ app events

on('session.changed', ({ session, next, welcome }) => {
  startSession(session);
  if (location.hash === next) route(); else location.hash = next;
  if (welcome) toast('Welcome! Choose an avatar and make your profile yours.', 'success', 5000);
});

on('session.replace', (session) => {
  if (identityChanged(store.session, session)) {
    startSession(session);
    route();
    return;
  }
  store.session = session;
  const user = session.user;
  if (user) {
    applyPrefs(user.preferences);
    cache.savePrefs(user.userId, user.preferences);
  }
  renderHeader();
  emit('session.updated');
});

on('player.updated', () => refreshSession());
on('logout', () => logout());
on('toast', ({ message, kind }) => toast(message, kind));
on('navigate', (hash) => {
  if (location.hash === hash) route(); else location.hash = hash;
});
on('socket.status', (status) => {
  if (status === 'unauthorized') refreshSession();
});

// Cookies are shared across tabs. Revalidate when returning after signing in elsewhere.
window.addEventListener('focus', () => { if (store.session !== null) refreshSession(); });
document.addEventListener('visibilitychange', () => {
  if (document.visibilityState === 'visible' && store.session !== null) refreshSession();
});

// ------------------------------------------------------------------ boot

async function boot() {
  applyPrefs(cache.prefs()); // show last time's board theme immediately; data still needs a session
  try {
    const [session, catalog] = await Promise.all([api.get('/api/session'), api.get('/api/catalog')]);
    store.catalog = catalog;
    startSession(session, false);
  } catch {
    mount(view, h('div', { class: 'page narrow' }, h('div', { class: 'card raised center' },
      h('h2', null, "Can't reach the server"),
      h('p', { class: 'lede' }, 'Make sure the Sudoku Online server is running, then try again.'),
      h('button', { class: 'btn', type: 'button', onClick: () => location.reload() }, 'try again'))));
    return;
  }
  window.addEventListener('hashchange', route);
  route();
}

boot();
