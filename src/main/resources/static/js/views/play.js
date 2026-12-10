// The lobby: choose a game mode and difficulty, then find a match or start practising.
import { h, mount, formatClock, capitalize } from '../dom.js';
import { icon } from '../icons.js';
import { difficultyIcon } from '../board.js';
import { store, on, cache, isGuest, currentUser } from '../store.js';
import { state, joinQueue, leaveQueue, startPractice } from '../game-state.js';

const MODES = [
  { id: 'ranked', label: 'Ranked', blurb: 'Rated 1-on-1. Win to climb the leaderboard for this difficulty.' },
  { id: 'casual', label: 'Casual', blurb: 'Unrated 1-on-1 against anyone, guests included. Earns XP.' },
  { id: 'practice', label: 'Practice', blurb: 'A solo puzzle at your own pace. Earns a little XP.' },
];
const BOARDS = [
  { id: 'individual', label: 'Individual boards', blurb: 'Rated 1-on-1. Race to solve the same puzzle on your own board.' },
  { id: 'shared', label: 'Shared board', blurb: 'Rated 1-on-1 on one board. Claim cells with correct entries; each mistake costs a point.' },
];
const DIFFICULTIES = ['easy', 'medium', 'hard'];

/** Lobby label for a queue or game mode; a shared board is a kind of ranked match. */
export function modeLabel(mode) {
  return mode === 'shared' ? 'Ranked · shared board' : capitalize(mode);
}

export function playView(root) {
  const guest = isGuest();
  const saved = cache.lobby();
  const savedMode = MODES.some((m) => m.id === saved.mode) ? saved.mode : 'ranked';
  let mode = guest && savedMode === 'ranked' ? 'casual' : savedMode;
  let difficulty = DIFFICULTIES.includes(saved.difficulty) ? saved.difficulty : 'easy';
  let boardStyle = saved.board === 'shared' ? 'shared' : 'individual';

  const modeButtons = MODES.map((m) => {
    const locked = guest && m.id === 'ranked';
    const button = h('button', {
      type: 'button', 'aria-pressed': 'false', disabled: locked,
      title: locked ? 'Create an account to play ranked matches' : null,
    }, locked ? icon('lock') : null, m.label);
    button.addEventListener('click', () => {
      if (state.queue || state.request !== 'idle') return;
      mode = m.id; persist(); render();
    });
    return { mode: m.id, button };
  });
  const boardButtons = BOARDS.map((b) => {
    const button = h('button', { type: 'button', 'aria-pressed': 'false' }, b.label);
    button.addEventListener('click', () => {
      if (state.queue || state.request !== 'idle') return; // can't switch while searching
      boardStyle = b.id; persist(); render();
    });
    return { board: b.id, button };
  });
  const boardSwitch = h('div', { class: 'mode-switch sub', role: 'group', 'aria-label': 'Ranked board style' },
    boardButtons.map((b) => b.button));
  const blurb = h('p', { class: 'mode-blurb' });

  const cards = DIFFICULTIES.map((d) => {
    const info = store.catalog?.difficulties?.find((x) => x.id === d);
    const button = h('button', { type: 'button', class: 'diff-card', 'aria-pressed': 'false' },
      difficultyIcon(d), d,
      info ? h('span', { class: 'clues' }, `${info.minClues}–${info.maxClues} clues`) : null);
    button.addEventListener('click', () => {
      if (state.queue || state.request !== 'idle') return; // can't switch while searching
      difficulty = d; persist(); render();
    });
    return { difficulty: d, button };
  });

  const action = h('div', { class: 'search-box' });
  const resumeBanner = h('div', { class: 'guest-banner', hidden: true });
  const summary = h('div');

  function persist() {
    cache.saveLobby({ mode, difficulty, board: boardStyle });
  }

  function render() {
    for (const { mode: id, button } of modeButtons) {
      button.disabled = (guest && id === 'ranked') || Boolean(state.queue) || state.request !== 'idle';
      button.classList.toggle('on', id === mode);
      button.setAttribute('aria-pressed', String(id === mode));
    }
    const searching = state.queue;
    boardSwitch.hidden = mode !== 'ranked';
    for (const { board: id, button } of boardButtons) {
      const on = searching ? (searching.mode === 'shared') === (id === 'shared') : id === boardStyle;
      button.classList.toggle('on', on);
      button.setAttribute('aria-pressed', String(on));
      button.disabled = (Boolean(searching) || state.request !== 'idle') && !on;
    }
    blurb.textContent = mode === 'ranked' ? BOARDS.find((b) => b.id === boardStyle).blurb : MODES.find((m) => m.id === mode).blurb;
    for (const { difficulty: d, button } of cards) {
      const on = searching ? searching.difficulty === d : d === difficulty;
      button.classList.toggle('on', on);
      button.setAttribute('aria-pressed', String(on));
      button.disabled = (Boolean(searching) || state.request !== 'idle') && !on;
    }
    renderAction();
    renderSummary();
    const active = state.game && state.game.status !== 'over';
    resumeBanner.hidden = !active;
    if (active) {
      resumeBanner.replaceChildren(
        h('span', null, icon('swords'), ' You have a game in progress.'),
        h('a', { class: 'btn small', href: '#/game' }, 'return to game'));
    }
  }

  function renderAction() {
    const searching = state.queue;
    if (state.request !== 'idle') {
      const label = { joining: 'joining queue…', starting_practice: 'starting puzzle…', leaving: 'leaving queue…' }[state.request];
      mount(action, h('button', { class: 'btn lav', type: 'button', disabled: true, 'aria-live': 'polite' }, label));
      return;
    }
    if (searching) {
      const waited = h('span', { class: 'search-meta' }, h('span', { class: 'pulse' }),
        `${modeLabel(searching.mode)} · ${searching.difficulty} · `, h('span', { 'data-wait': 'true' }, formatClock(Date.now() - searching.since)));
      const cancel = h('button', { class: 'link', type: 'button' }, 'cancel');
      cancel.addEventListener('click', () => leaveQueue());
      mount(action, h('button', { class: 'btn lav', type: 'button', disabled: true, 'aria-live': 'polite' }, 'searching…'), waited, cancel);
      return;
    }
    const label = mode === 'practice' ? 'start puzzle' : 'find match';
    const go = h('button', { class: 'btn', type: 'button' }, label);
    go.addEventListener('click', () => {
      if (state.game && state.game.status !== 'over') {
        location.hash = '#/game';
        return;
      }
      if (mode === 'practice') startPractice(difficulty);
      else joinQueue(mode, difficulty, mode === 'ranked' ? boardStyle : undefined);
    });
    mount(action, go);
  }

  function renderSummary() {
    if (guest) {
      const info = store.session?.guestInfo;
      mount(summary, h('div', { class: 'guest-banner' },
        h('div', null,
          h('b', null, `Playing as ${info?.name || 'a guest'}`),
          h('div', { class: 'muted' }, info ? `Level ${info.level.level} · ${info.level.totalXp} XP · ${info.played} matches played` : ''),
          h('div', { class: 'muted' }, 'Create an account to play ranked, keep a profile, and appear on the leaderboard.')),
        h('a', { class: 'btn small', href: '#/register' }, 'create account')));
      return;
    }
    const user = currentUser();
    if (!user) return;
    const level = user.level;
    const pct = Math.round((level.xpIntoLevel / level.xpForNextLevel) * 100);
    mount(summary, h('div', { class: 'summary' },
      h('div', { class: 'level-badge', 'aria-label': `Level ${level.level}` }, h('span', null, 'level'), h('b', null, String(level.level))),
      h('div', null,
        h('div', { class: 'meta' }, `${level.xpIntoLevel} / ${level.xpForNextLevel} XP to level ${level.level + 1}`),
        h('div', { class: 'bar accent', style: { marginTop: '8px' }, role: 'progressbar', 'aria-valuenow': pct, 'aria-valuemin': 0, 'aria-valuemax': 100 },
          h('i', { style: { width: `${pct}%` } }))),
      h('div', { class: 'rating' },
        h('b', null, String(user.ratings[difficulty])),
        h('span', null, `${difficulty} rating`))));
  }

  mount(root, h('div', { class: 'page center' },
    h('div', { class: 'mode-switch', role: 'group', 'aria-label': 'Game mode' }, modeButtons.map((m) => m.button)),
    boardSwitch,
    blurb,
    h('div', { class: 'diff-cards', role: 'group', 'aria-label': 'Difficulty' }, cards.map((c) => c.button)),
    action,
    resumeBanner,
    summary));
  render();

  const offGame = on('game.changed', () => render());
  const offSession = on('session.updated', () => render());
  const timer = setInterval(() => {
    const el = action.querySelector('[data-wait]');
    if (el && state.queue) el.textContent = formatClock(Date.now() - state.queue.since);
  }, 500);
  return () => { offGame(); offSession(); clearInterval(timer); };
}
