// Profile: overview, edit profile, match history, achievements, appearance and gameplay settings.
import { api, ApiError } from '../api.js';
import { h, mount, formatClock, formatDate, signed, debounce, toast } from '../dom.js';
import { icon, avatar } from '../icons.js';
import { themePreview } from '../board.js';
import { field, alertBox, busy } from '../forms.js';
import { store, emit, currentUser, isGuest, applyPrefs } from '../store.js';
import { keyId, displayKey, movementLabel, isSupportedKey, presetMoveKeys } from '../keys.js';

import { createMachine, createRequestState } from '../state-machine.js';

const TABS = [
  ['overview', 'profile overview', '#/profile'],
  ['edit', 'edit profile', '#/profile/edit'],
  ['history', 'history', '#/profile/history'],
  ['achievements', 'achievements', '#/profile/achievements'],
  ['appearance', 'appearance', '#/profile/appearance'],
  ['gameplay', 'gameplay', '#/profile/gameplay'],
];

export function profileView(root, params, tab = 'overview') {
  document.body.classList.add('soft');
  if (isGuest()) {
    guestProfile(root);
    return () => document.body.classList.remove('soft');
  }
  const content = h('div', { class: 'page medium' }, h('div', { class: 'boot' }, 'Loading…'));
  mount(root,
    h('nav', { class: 'tabs', 'aria-label': 'Profile sections' },
      TABS.map(([id, label, href]) => h('a', { href, class: id === tab ? 'active' : null, 'aria-current': id === tab ? 'page' : null }, label))),
    content,
    h('p', { class: 'footnote' }, `${currentUser()?.displayName || ''} · Your progress and preferences stay with you.`));
  const sections = { overview, edit, history, achievements, appearance, gameplay };
  const cleanup = (sections[tab] || overview)(content, params);
  return () => {
    document.body.classList.remove('soft');
    if (typeof cleanup === 'function') cleanup();
  };
}

/** Saves profile changes and refreshes everything that shows them. */
async function saveProfile(changes) {
  const identity = currentUser()?.userId;
  const overviewData = await api.put('/api/profile', changes);
  if (currentUser()?.userId !== identity) return overviewData;
  const session = { ...store.session, user: { ...store.session.user, ...pickSessionUser(overviewData) } };
  emit('session.replace', session);
  return overviewData;
}

function pickSessionUser(p) {
  const { userId, username, displayName, email, avatar: a, preferences, level, ratings, createdAt } = p;
  return { userId, username, displayName, email, avatar: a, preferences, level, ratings, createdAt };
}

function catalogLabel(list, id) {
  return (store.catalog?.[list] || []).find((o) => o.id === id)?.label || id;
}

function card(...children) {
  return h('section', { class: 'card raised' }, ...children);
}

function errorCard(error) {
  return card(h('h2', null, "Couldn't load this page"), h('p', { class: 'lede' }, error.message));
}

// ------------------------------------------------------------------ overview

function overview(el) {
  const request = createRequestState();
  const ticket = request.begin();
  api.get('/api/profile').then((p) => {
    if (!request.settle(ticket)) return;
    const standings = p.standings;
    const best = ['easy', 'medium', 'hard'].reduce((a, b) => (standings[b].rating > standings[a].rating ? b : a), 'easy');
    const level = p.level;
    const logout = h('button', { class: 'btn secondary small', type: 'button' }, icon('logout'), 'log out');
    logout.addEventListener('click', () => emit('logout'));
    mount(el, card(
      h('div', { class: 'profile-head' },
        avatar(p.avatar, 'xl', `${p.displayName}'s avatar`),
        h('div', null, h('h1', null, p.displayName), h('div', { class: 'handle' }, `@${p.username}`)),
        h('a', { class: 'btn', href: '#/profile/edit' }, 'edit')),
      h('div', { class: 'tiles' },
        tile('Rating', standings[best].rating, `best: ${best}`),
        tile('Games', p.stats.games, `${p.stats.practiceSolved} practice solved`),
        tile('Win Rate', `${p.stats.winRate}%`, `${p.stats.wins}W · ${p.stats.losses}L${p.stats.draws ? ` · ${p.stats.draws}D` : ''}`)),
      levelCard(level),
      h('h2', { class: 'section-title' }, 'Current Ranking'),
      h('div', { class: 'standing-grid' }, ['easy', 'medium', 'hard'].map((d) => h('a', { class: 'standing', href: `#/leaderboard?d=${d}`, style: { textDecoration: 'none' } },
        h('span', null, h('span', { class: 'd' }, d), h('small', null, `#${standings[d].position} of ${standings[d].players}`)),
        h('span', { class: 'r' }, String(standings[d].rating))))),
      h('h2', { class: 'section-title' }, 'Recent Games'),
      p.recentGames.length
        ? h('ol', { class: 'mini-list' }, p.recentGames.map((g, i) => h('li', { class: 'mini-row' },
          h('span', { class: 'n' }, String(i + 1)),
          g.mode === 'practice' ? h('span', { class: 'avatar sm' }, icon('target')) : avatar(g.opponentAvatar, 'sm'),
          h('span', null, g.mode === 'practice' ? `practice · ${g.difficulty}` : `vs. ${g.opponent}`,
            h('span', { class: 'sub' }, `${modeName(g.mode)} · ${g.difficulty} · ${formatDate(g.endedAt)}`)),
          resultLabel(g.result))))
        : h('p', { class: 'muted' }, 'No games yet. ', h('a', { class: 'link strong', href: '#/play' }, 'Play your first match')),
      h('h2', { class: 'section-title' }, 'Achievements'),
      h('ol', { class: 'mini-list' }, p.achievements.highlights.map((a, i) => h('li', { class: 'mini-row' },
        h('span', { class: 'n' }, String(i + 1)),
        h('span', { class: 'ach-icon', style: { width: '36px', height: '36px' } }, icon(a.icon)),
        h('span', null, a.title, h('span', { class: 'sub' }, a.description)),
        a.earned ? h('span', { class: 'result win' }, 'Earned') : h('span', { class: 'muted' }, `${a.progress}/${a.target}`)))),
      h('p', { class: 'hint' }, `${p.achievements.earned} of ${p.achievements.total} earned · `, h('a', { class: 'link', href: '#/profile/achievements' }, 'see all')),
      h('h2', { class: 'section-title' }, 'Saved Preferences'),
      h('div', { class: 'pref-group' }, h('h3', null, 'Appearance'),
        h('div', { class: 'prefs-grid' },
          pref('Board Theme', catalogLabel('themes', p.preferences.theme)),
          pref('Accent', catalogLabel('accents', p.preferences.accent)))),
      h('div', { class: 'pref-group' }, h('h3', null, 'Gameplay'),
        h('div', { class: 'prefs-grid' },
          pref('Keybinds', (store.catalog?.keybindPresets || []).find((x) => x.id === p.preferences.keybindPreset)?.label || p.preferences.keybindPreset),
          pref('Timer', p.preferences.timerEnabled ? 'On' : 'Off'))),
      h('div', { class: 'actions' }, logout)));
  }).catch((error) => { if (request.settle(ticket, 'fail')) mount(el, errorCard(error)); });
  return () => request.dispose();
}

function tile(label, value, sub) {
  return h('div', { class: 'tile' }, h('div', { class: 'k' }, label), h('div', { class: 'v' }, String(value)), sub ? h('div', { class: 's' }, sub) : null);
}

function pref(label, value) {
  return h('div', { class: 'pref' }, h('div', { class: 'k' }, label), h('div', { class: 'v' }, value));
}

function levelCard(level) {
  const pct = Math.round((level.xpIntoLevel / level.xpForNextLevel) * 100);
  return h('div', { class: 'level-card' },
    h('div', { class: 'level-badge', 'aria-hidden': 'true' }, String(level.level)),
    h('div', { class: 'grow' },
      h('div', { class: 'row' }, h('b', null, `Level ${level.level}`), h('span', null, `${level.xpIntoLevel} / ${level.xpForNextLevel} XP to level ${level.level + 1}`)),
      h('div', { class: 'bar accent', role: 'progressbar', 'aria-valuenow': pct, 'aria-valuemin': 0, 'aria-valuemax': 100, 'aria-label': 'Progress to next level' },
        h('i', { style: { width: `${pct}%` } }))));
}

function resultLabel(result) {
  const text = { win: 'WON', loss: 'LOST', draw: 'DRAW', no_contest: 'NO CONTEST', solved: 'SOLVED' }[result] || result;
  return h('span', { class: `result ${result}` }, text);
}

// ------------------------------------------------------------------ edit profile

function edit(el) {
  const user = currentUser();
  let chosen = user.avatar;
  const alert = alertBox('success');
  const preview = h('div');
  const meta = h('div', { class: 'meta' });
  const displayName = field('display name', { value: user.displayName, maxlength: 40, autocomplete: 'nickname' });
  const username = field('username', { value: user.username, maxlength: 30, autocapitalize: 'none', spellcheck: 'false', autocomplete: 'username' },
    { hint: 'Use 3–30 letters, numbers, or underscores. You sign in with this name.' });
  const options = h('div', { class: 'avatar-picker', role: 'radiogroup', 'aria-label': 'Choose your avatar' });

  function drawAvatars() {
    preview.replaceChildren(avatar(chosen, 'xl', 'Current avatar'));
    options.replaceChildren(...(store.catalog?.avatars || []).map((a) => {
      const on = a.id === chosen;
      const option = h('button', { type: 'button', class: `avatar-option ${on ? 'on' : ''}`, role: 'radio', 'aria-checked': String(on) },
        avatar(a.id, 'lg'), h('span', { class: 'label' }, a.label), h('span', { class: 'state' }, on ? '✓ selected' : 'select'));
      option.addEventListener('click', () => { chosen = a.id; alert.hide(); drawAvatars(); });
      return option;
    }));
  }
  drawAvatars();

  api.get('/api/profile').then((p) => {
    const best = ['easy', 'medium', 'hard'].reduce((a, b) => (p.standings[b].rating > p.standings[a].rating ? b : a), 'easy');
    meta.textContent = `Rating ${p.standings[best].rating} · Rank ${p.standings[best].position} · ${p.stats.games} games`;
  }).catch(() => {});

  const checkName = debounce(async () => {
    const value = username.input.value.trim();
    if (!value || value === user.username) { username.setError(''); return; }
    try {
      const result = await api.get(`/api/auth/username-available?username=${encodeURIComponent(value)}`);
      if (username.input.value.trim() !== value) return;
      if (result.available) username.setHint(`${value} is available.`, 'ok'); else username.setError(result.reason);
    } catch { /* ignore */ }
  }, 350);
  username.input.addEventListener('input', () => { alert.hide(); checkName(); });
  displayName.input.addEventListener('input', () => alert.hide());

  const save = h('button', { class: 'btn', type: 'submit' }, 'save changes');
  const cancel = h('button', { class: 'btn secondary', type: 'button' }, 'cancel');
  cancel.addEventListener('click', () => {
    chosen = currentUser().avatar;
    displayName.input.value = currentUser().displayName;
    username.input.value = currentUser().username;
    displayName.setError('');
    username.setError('');
    alert.hide();
    drawAvatars();
  });

  const form = h('form', { class: 'card raised', novalidate: true },
    h('h1', null, 'edit profile'),
    h('p', { class: 'lede' }, 'Make yourself at home. This is how other players see you.'),
    h('div', { class: 'edit-head' }, preview, h('div', { style: { width: '100%' } }, displayName.wrap, meta,
      h('p', { class: 'hint' }, 'Current avatar · visible on your profile and in matches'))),
    h('h2', { class: 'section-title' }, 'choose your avatar'),
    options,
    h('div', { style: { marginTop: '24px' } }, username.wrap),
    alert.el,
    h('div', { class: 'actions' }, cancel, save));

  form.addEventListener('submit', async (event) => {
    event.preventDefault();
    alert.hide();
    displayName.setError('');
    username.setError('');
    try {
      await busy(save, 'saving…', () => saveProfile({
        displayName: displayName.input.value, username: username.input.value.trim(), avatar: chosen,
      }));
      alert.show('Profile saved · Your username and avatar are up to date.', 'success');
    } catch (error) {
      if (error instanceof ApiError && error.field === 'username') username.setError(error.message);
      else if (error instanceof ApiError && error.field === 'displayName') displayName.setError(error.message);
      else alert.show(error.message, 'error');
    }
  });

  mount(el, form);
}

// ------------------------------------------------------------------ history

function history(el) {
  const request = createRequestState();
  const filter = { result: 'all', period: 'all', mode: 'all', difficulty: 'all', page: 0 };
  const size = 8;
  const standing = h('div');
  const chips = ['all', 'wins', 'losses'].map((r) => {
    const button = h('button', { type: 'button', class: 'chip-btn', 'aria-pressed': 'false' }, r === 'all' ? 'all results' : r);
    button.addEventListener('click', () => { filter.result = r; filter.page = 0; load(); });
    return { r, button };
  });
  const period = select([['all', 'all time'], ['7d', 'last 7 days'], ['30d', 'last 30 days']], (v) => { filter.period = v; filter.page = 0; load(); }, 'Time period');
  const mode = select([['all', 'all modes'], ['ranked', 'ranked (all boards)'], ['shared', 'ranked · shared board'], ['casual', 'casual'], ['practice', 'practice']], (v) => { filter.mode = v; filter.page = 0; load(); }, 'Game mode');
  const tableBox = h('div', { class: 'table-wrap' });
  const pager = h('div', { class: 'pager' });
  const statsLine = h('span', { class: 'muted' });

  async function load() {
    const ticket = request.begin();
    if (ticket === null) return;
    tableBox.setAttribute('aria-busy', 'true');
    pager.querySelectorAll('button').forEach((button) => { button.disabled = true; });
    chips.forEach(({ r, button }) => {
      button.classList.toggle('on', r === filter.result);
      button.setAttribute('aria-pressed', String(r === filter.result));
    });
    try {
      const q = new URLSearchParams({ ...filter, size: String(size) });
      const data = await api.get(`/api/profile/history?${q}`);
      if (!request.settle(ticket)) return;
      statsLine.textContent = `${data.stats.games} ${data.stats.games === 1 ? 'game' : 'games'} · ${data.stats.winRate}% win rate`;
      if (!data.rows.length) {
        mount(tableBox, h('p', { class: 'lb-empty' }, filter.result === 'all' && filter.mode === 'all' && filter.period === 'all'
          ? 'No games yet. Your matches will appear here.' : 'No games match these filters.'));
      } else {
        mount(tableBox, h('table', { class: 'history' },
          h('thead', null, h('tr', null, ['opponent', 'result', 'date', 'time', 'rating', 'change'].map((c) => h('th', { scope: 'col' }, c)))),
          h('tbody', null, data.rows.map((g) => h('tr', null,
            h('td', { class: 'opp' }, g.mode === 'practice' ? 'practice puzzle' : `vs. ${g.opponent}`,
              h('span', { class: 'tag' }, `${modeName(g.mode)} · ${g.difficulty}`)),
            h('td', null, resultLabel(g.result)),
            h('td', null, formatDate(g.endedAt)),
            h('td', null, g.durationMillis !== null ? formatClock(g.durationMillis) : '—'),
            h('td', null, h('b', null, g.ratingAfter ?? '—')),
            h('td', null, g.ratingChange === null ? h('span', { class: 'muted' }, `+${g.xp} XP`)
              : h('span', { class: `delta ${g.ratingChange >= 0 ? 'up' : 'down'}` }, signed(g.ratingChange))))))));
      }
      const pages = Math.max(1, data.pages);
      const prev = h('button', { type: 'button', disabled: filter.page === 0 }, '← previous');
      const next = h('button', { type: 'button', disabled: filter.page >= pages - 1 }, 'next →');
      prev.addEventListener('click', () => { filter.page -= 1; load(); });
      next.addEventListener('click', () => { filter.page += 1; load(); });
      const from = data.total ? filter.page * size + 1 : 0;
      mount(pager, h('span', null, `Showing ${from}–${Math.min(data.total, (filter.page + 1) * size)} of ${data.total} retained games`),
        h('span', { class: 'controls' }, prev, h('b', null, `${filter.page + 1} / ${pages}`), next));
    } catch (error) {
      if (request.settle(ticket, 'fail')) {
        toast(error.message, 'error');
        pager.replaceChildren(h('button', { type: 'button', onClick: () => load() }, 'try again'));
      }
    } finally {
      if (request.state !== 'loading' && request.state !== 'disposed') tableBox.setAttribute('aria-busy', 'false');
    }
  }

  api.get('/api/profile').then((p) => {
    const best = ['easy', 'medium', 'hard'].reduce((a, b) => (p.standings[b].rating > p.standings[a].rating ? b : a), 'easy');
    mount(standing, h('div', { class: 'lb-row me' },
      h('span', { class: 'pos' }, String(p.standings[best].position)),
      avatar(p.avatar, 'sm'),
      h('span', { class: 'who' }, h('span', { class: 'uname' }, p.displayName), h('small', null, `${best} leaderboard`)),
      h('span', { class: 'rating' }, String(p.standings[best].rating))));
  }).catch(() => {});

  mount(el, card(
    h('h1', null, 'match history'),
    h('p', { class: 'lede' }, 'Every match is part of your story. Pick up where you left off.'),
    h('div', { class: 'shortcut-head', style: { marginTop: 0, marginBottom: '10px' } },
      h('b', { style: { color: 'var(--ink)', fontSize: '18px' } }, 'current competitive standing'), statsLine),
    standing,
    h('div', { class: 'filters' }, chips.map((c) => c.button), period, mode),
    tableBox,
    pager,
    h('p', { class: 'footnote', style: { textAlign: 'left' } }, 'Ratings change after each ranked match. Times show how long each game lasted.')));
  load();
  return () => request.dispose();
}

function select(options, onChange, label) {
  const sel = h('select', { class: 'input', 'aria-label': label }, options.map(([value, text]) => h('option', { value }, text)));
  sel.addEventListener('change', () => onChange(sel.value));
  return h('div', { class: 'select-wrap' }, sel, icon('chevronDown'));
}

// ------------------------------------------------------------------ achievements

function achievements(el) {
  api.get('/api/profile/achievements').then((list) => {
    const earned = list.filter((a) => a.earned).length;
    mount(el, card(
      h('h1', null, 'achievements'),
      h('p', { class: 'lede' }, 'Small steps, satisfying milestones. Keep your momentum going.'),
      h('div', { class: 'ach-summary' }, h('b', null, `${earned} of ${list.length} achievements earned`), h('span', { class: 'muted' }, 'Your milestones are saved to your profile')),
      h('div', { class: 'ach-grid' }, list.map((a) => {
        const pct = Math.round((a.progress / a.target) * 100);
        return h('article', { class: `ach-card ${a.earned ? '' : 'locked'}` },
          h('div', { class: 'top' }, h('div', { class: 'ach-icon' }, icon(a.icon)),
            h('div', null, h('h3', null, a.title), h('div', { class: `status ${a.earned ? 'earned' : ''}` }, a.earned ? '✓ earned' : 'locked'))),
          h('p', null, a.description),
          h('div', { class: 'prog' }, `${a.progress} / ${a.target} ${a.unit}`),
          h('div', { class: 'bar thin', role: 'progressbar', 'aria-valuenow': pct, 'aria-valuemin': 0, 'aria-valuemax': 100, 'aria-label': `${a.title} progress` },
            h('i', { style: { width: `${pct}%` } })),
          h('div', { class: 'when' }, a.earned ? `Earned ${formatDate(a.earnedAt)}` : `${a.target - a.progress} ${a.unit} to go`));
      }))));
  }).catch((error) => mount(el, errorCard(error)));
}

// ------------------------------------------------------------------ appearance

function appearance(el) {
  const saved = { ...currentUser().preferences };
  let theme = saved.theme;
  let accent = saved.accent;
  const draft = createMachine('appearance draft', 'clean', {
    clean: { edit: 'dirty', save: 'clean', discard: 'clean', dispose: 'disposed' },
    dirty: { edit: 'dirty', save: 'clean', discard: 'clean', dispose: 'disposed' },
    disposed: {},
  });
  const alert = alertBox('success');
  const themeBox = h('div', { class: 'theme-cards', role: 'radiogroup', 'aria-label': 'Board theme' });
  const accentBox = h('div', { class: 'accent-chips', role: 'radiogroup', 'aria-label': 'Accent color' });
  const accentHex = (id) => (store.catalog?.accents || []).find((a) => a.id === id)?.description || '#5b61c3';

  function draw() {
    if (draft.state === 'disposed') return;
    const persisted = currentUser()?.preferences;
    draft.send(theme === persisted?.theme && accent === persisted?.accent ? 'discard' : 'edit');
    applyPrefs({ theme, accent }); // live preview
    themeBox.replaceChildren(...(store.catalog?.themes || []).map((t) => {
      const on = t.id === theme;
      const option = h('button', { type: 'button', class: `theme-card ${on ? 'on' : ''}`, role: 'radio', 'aria-checked': String(on) },
        themePreview(t.id, accentHex(accent)),
        h('div', { class: 'row' }, h('b', null, t.label), h('span', null, on ? '✓ selected' : 'select')),
        h('p', null, t.description));
      option.addEventListener('click', () => { theme = t.id; alert.hide(); draw(); });
      return option;
    }));
    accentBox.replaceChildren(...(store.catalog?.accents || []).map((a) => {
      const on = a.id === accent;
      const option = h('button', { type: 'button', class: `accent-chip ${on ? 'on' : ''}`, role: 'radio', 'aria-checked': String(on) },
        h('span', { class: 'dot', style: { background: a.description } }), a.label, on ? ' ✓' : '');
      option.addEventListener('click', () => { accent = a.id; alert.hide(); draw(); });
      return option;
    }));
  }

  const save = h('button', { class: 'btn', type: 'button' }, 'save changes');
  const cancel = h('button', { class: 'btn secondary', type: 'button' }, 'cancel');
  cancel.addEventListener('click', () => { theme = currentUser().preferences.theme; accent = currentUser().preferences.accent; alert.hide(); draw(); });
  save.addEventListener('click', async () => {
    try {
      const changes = { theme, accent };
      await busy(save, 'saving…', () => saveProfile(changes));
      if (draft.state === 'disposed') return;
      draw(); // edits made while saving remain a draft of their own
      alert.show(`Saved to your profile · ${catalogLabel('themes', changes.theme)} board theme · ${catalogLabel('accents', changes.accent)} accent`, 'success');
    } catch (error) {
      alert.show(error.message, 'error');
    }
  });

  mount(el, card(
    h('h1', null, 'appearance'),
    h('p', { class: 'lede' }, 'A familiar puzzle, with a look that feels like you.'),
    h('h2', { class: 'section-title' }, 'board theme'),
    themeBox,
    h('p', { class: 'hint' }, 'Previews show the same puzzle. Your theme applies to every board you play and never changes the puzzle or what your opponent sees.'),
    h('h2', { class: 'section-title' }, 'accent color'),
    accentBox,
    h('p', { class: 'hint' }, 'Used for selected cells, notes, and highlights.'),
    alert.el,
    h('div', { class: 'actions' }, cancel, save)));
  draw();
  // Leaving without saving restores the saved look.
  return () => {
    if (draft.state === 'dirty') applyPrefs(currentUser()?.preferences);
    draft.send('dispose');
  };
}

// ------------------------------------------------------------------ gameplay

function gameplay(el) {
  const prefs = currentUser().preferences;
  let preset = prefs.keybindPreset;
  let timer = prefs.timerEnabled;
  let binds = { ...prefs.keybinds };
  const capture = createMachine('shortcut capture', 'idle', {
    idle: { record: 'recording', dispose: 'disposed' },
    recording: { record: 'recording', stop: 'idle', dispose: 'disposed' },
    disposed: {},
  });
  let captureAction = null;
  const alert = alertBox('success');
  const actions = store.catalog?.keybindActions || [];
  const defaults = store.catalog?.keybindDefaults || {};

  const presetSelect = h('select', { class: 'input', 'aria-label': 'Keybind preset' },
    (store.catalog?.keybindPresets || []).map((p) => h('option', { value: p.id, selected: p.id === preset }, p.label)));
  presetSelect.addEventListener('change', () => { preset = presetSelect.value; alert.hide(); draw(); });

  const timerOn = h('button', { type: 'button' });
  const timerOff = h('button', { type: 'button' });
  timerOn.addEventListener('click', () => { timer = true; alert.hide(); draw(); });
  timerOff.addEventListener('click', () => { timer = false; alert.hide(); draw(); });

  const list = h('ul', { class: 'shortcuts' });
  const status = h('p', { class: 'hint', 'aria-live': 'polite' });

  function conflicts() {
    const seen = new Map();
    const problems = new Set();
    const moveKeys = presetMoveKeys(preset);
    for (const [action, key] of Object.entries(binds)) {
      if (moveKeys.includes(key)) problems.add(action);
      if (seen.has(key)) { problems.add(action); problems.add(seen.get(key)); } else seen.set(key, action);
    }
    return problems;
  }

  function draw() {
    timerOn.className = timer ? 'on' : '';
    timerOff.className = timer ? '' : 'on';
    timerOn.replaceChildren(timer ? '✓ On' : 'On');
    timerOff.replaceChildren(!timer ? '✓ Off' : 'Off');
    const problems = conflicts();
    const fixed = [
      ['Move selection', 'Move between cells', movementLabel(preset)],
      ['Enter a number', 'Place a digit in the selected cell', '1–9'],
    ];
    list.replaceChildren(
      ...fixed.map(([title, sub, key]) => h('li', { class: 'shortcut' },
        h('div', null, h('b', null, title), h('span', null, sub)),
        h('span', { class: 'keycap' }, key),
        h('button', { class: 'edit', type: 'button', disabled: true, 'aria-label': `${title} is set by the preset` }, icon('lock')))),
      ...actions.map((a) => {
        const isListening = capture.state === 'recording' && captureAction === a.id;
        const keycap = h('span', { class: `keycap ${isListening ? 'listening' : ''} ${problems.has(a.id) ? 'conflict' : ''}` },
          isListening ? 'press a key…' : displayKey(binds[a.id]));
        const editButton = h('button', { class: 'edit', type: 'button', 'aria-label': `Change shortcut for ${a.label}` }, icon('pencil'));
        editButton.addEventListener('click', () => { capture.send(isListening ? 'stop' : 'record'); captureAction = a.id; alert.hide(); draw(); });
        return h('li', { class: 'shortcut' }, h('div', null, h('b', null, a.label), h('span', null, a.description)), keycap, editButton);
      }));
    status.replaceChildren();
    if (problems.size) {
      status.className = 'hint err';
      status.append(icon('alert', 'inline-icon'), 'Two shortcuts share a key, or a key is used for movement. Change it before saving.');
    } else {
      status.className = 'hint ok';
      status.append(icon('checkCircle', 'inline-icon'), 'No conflicts. Each shortcut must be unique; a duplicate assignment is flagged and must be changed before saving.');
    }
    save.disabled = problems.size > 0;
  }

  function onKey(event) {
    if (capture.state !== 'recording') return;
    event.preventDefault();
    event.stopPropagation();
    if (event.key === 'Escape') { capture.send('stop'); draw(); return; }
    const id = keyId(event);
    if (!id) return; // waiting for the non-modifier key
    if (!isSupportedKey(id)) {
      toast(`${displayKey(id)} can't be used as a shortcut. Try a letter, F-key, Delete, or a Ctrl combination.`, 'error');
      return;
    }
    binds = { ...binds, [captureAction]: id };
    capture.send('stop');
    draw();
  }
  document.addEventListener('keydown', onKey, true);

  const reset = h('button', { class: 'link', type: 'button' }, 'reset defaults');
  reset.addEventListener('click', () => { preset = 'standard'; presetSelect.value = preset; binds = { ...defaults }; capture.send('stop'); alert.hide(); draw(); });

  const save = h('button', { class: 'btn', type: 'button' }, 'save changes');
  const cancel = h('button', { class: 'btn secondary', type: 'button' }, 'cancel');
  cancel.addEventListener('click', () => {
    const p = currentUser().preferences;
    preset = p.keybindPreset; presetSelect.value = preset; timer = p.timerEnabled; binds = { ...p.keybinds }; capture.send('stop'); alert.hide(); draw();
  });
  save.addEventListener('click', async () => {
    try {
      await busy(save, 'saving…', () => saveProfile({ keybindPreset: preset, keybinds: binds, timerEnabled: timer }));
      const presetLabel = presetSelect.selectedOptions[0]?.textContent || preset;
      alert.show(`Preferences saved to your profile · ${presetLabel} keybinds · Timer ${timer ? 'On' : 'Off'}`, 'success');
    } catch (error) {
      alert.show(error.message, 'error');
    }
  });

  mount(el, card(
    h('h1', null, 'gameplay'),
    h('p', { class: 'lede' }, 'Set your own rhythm, from the first note to the final number.'),
    h('div', { class: 'two-col' },
      h('div', null, h('span', { class: 'label' }, 'keybind preset'), h('div', { class: 'select-wrap' }, presetSelect, icon('chevronDown'))),
      h('div', null, h('span', { class: 'label' }, 'timer'), h('div', { class: 'toggle', role: 'group', 'aria-label': 'Timer' }, timerOn, timerOff))),
    h('div', { class: 'shortcut-head' }, h('h2', { class: 'section-title', style: { margin: 0 } }, 'keyboard shortcuts'), reset),
    h('p', { class: 'hint' }, 'Select a key to reassign it, then press a key or combination. Esc cancels.'),
    list,
    status,
    alert.el,
    h('div', { class: 'actions' }, cancel, save)));
  draw();
  return () => { capture.send('dispose'); document.removeEventListener('keydown', onKey, true); };
}

// ------------------------------------------------------------------ guests

function guestProfile(root) {
  const info = store.session?.guestInfo;
  mount(root, h('div', { class: 'page narrow' }, card(
    h('div', { class: 'upsell' },
      avatar('guest', 'xl'),
      h('h1', null, info?.name || 'Guest'),
      h('p', { class: 'lede' }, 'You are playing as a guest.'),
      info ? h('div', { class: 'tiles', style: { textAlign: 'left' } },
        tile('Level', info.level.level, `${info.level.totalXp} XP`),
        tile('Matches', info.played, `${info.won} won`),
        tile('Practice', info.practiceSolved, 'puzzles solved')) : null,
      h('p', { style: { marginTop: '20px', fontWeight: 650, color: 'var(--ink)' } }, 'Create an account to unlock:'),
      h('ul', null,
        ['Ranked matches and a rating for each difficulty', 'A place on the leaderboard', 'Your own profile, avatar, and match history',
          'Achievements, board themes, and custom shortcuts', 'Everything you earned as a guest, carried over'].map((t) => h('li', null, icon('check'), t))),
      h('div', { class: 'stack' },
        h('a', { class: 'btn wide', href: '#/register' }, 'create account'),
        h('a', { class: 'link', href: '#/login' }, 'I already have an account'))))));
}

/** History label for a game mode; shared-board matches are a kind of ranked match. */
function modeName(mode) {
  return mode === 'shared' ? 'ranked · shared board' : mode;
}
