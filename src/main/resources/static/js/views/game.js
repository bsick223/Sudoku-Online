// The game screen: board, clock, tools, number pad, opponent preview and the result dialog.
import { h, mount, formatClock, openModal, closeModal, isModalOpen, signed, plural } from '../dom.js';
import { icon, avatar } from '../icons.js';
import { createBoard, minimap, previewGrid } from '../board.js';
import { on, emit, activePrefs, isGuest } from '../store.js';
import { digitOf, keyId, moveOf } from '../keys.js';
import { isOpen as socketOpen, reconnectNow } from '../socket.js';
import {
  state, inputDigit, eraseCell, undo, redo, toggleNotes, forfeit, dismissGame, digitCounts,
  joinQueue, startPractice, votePreviews, requestPreview, expirePreview,
} from '../game-state.js';
import { modeLabel } from './play.js';

export function gameView(root) {
  if (!state.game) {
    // After a reload the server re-sends the game a moment after the socket reconnects.
    mount(root, h('div', { class: 'boot' }, 'Rejoining your game…'));
    const stopWaiting = () => { off(); clearTimeout(giveUp); };
    const off = on('game.changed', () => {
      if (state.game) { stopWaiting(); emit('navigate', '#/game'); }
    });
    const giveUp = setTimeout(() => { stopWaiting(); location.hash = '#/play'; }, 2500);
    return stopWaiting;
  }
  const prefs = activePrefs();
  let game = state.game;
  let selected = firstEditable(game);
  let shownResultFor = null;

  // ---------------------------------------------------------------- building blocks
  const board = createBoard((index, fromFocus) => {
    if (selected === index && fromFocus) return;
    selected = index;
    refresh();
  });
  const cover = h('div', { class: 'board-cover', hidden: true });
  board.el.append(cover);

  const clockText = h('span', null, '00:00');
  const clock = h('div', { class: 'clock', 'aria-label': 'Time elapsed' }, icon('timer'), clockText);
  const myBar = h('i');
  const myProgress = h('div', { class: 'bar', role: 'progressbar', 'aria-label': 'Your progress', 'aria-valuemin': 0, 'aria-valuemax': 100 }, myBar);
  const meta = h('div', { class: 'game-meta' });
  const banner = h('div', { class: 'banner', hidden: true, role: 'status' });

  const oppCard = h('div', { class: 'opp-card' });
  const previewClock = h('span', { class: 'preview-tag', role: 'timer' });

  // "Allow previews?" shown over the board before the countdown. Built once so the buttons stay
  // clickable while the seconds tick.
  const allowBtn = h('button', { class: 'btn small', type: 'button', 'aria-keyshortcuts': 'Y' },
    'allow previews', h('kbd', { class: 'key-hint', 'aria-hidden': 'true' }, 'Y'));
  const declineBtn = h('button', { class: 'btn small secondary', type: 'button', 'aria-keyshortcuts': 'N' },
    'no thanks', h('kbd', { class: 'key-hint', 'aria-hidden': 'true' }, 'N'));
  allowBtn.addEventListener('click', () => votePreviews(true));
  declineBtn.addEventListener('click', () => votePreviews(false));
  const voteText = h('p');
  const voteActions = h('div', { class: 'actions' }, declineBtn, allowBtn);
  const voteStatus = h('div', { class: 'status', 'aria-live': 'polite' });
  const votePrompt = h('div', { class: 'vote-prompt', role: 'dialog', 'aria-label': 'Allow previews?' },
    h('h2', null, 'allow previews?'), voteText, voteActions, voteStatus);

  const toolUndo = toolButton('undo', 'Undo', prefs.keybinds.undo, () => undo());
  const toolErase = toolButton('eraser', 'Erase', prefs.keybinds.erase, () => eraseCell(selected));
  const toolNotes = toolButton('pencil', 'Notes', prefs.keybinds.notes, () => toggleNotes());
  const numButtons = [];
  for (let d = 1; d <= 9; d++) {
    const button = h('button', { class: 'num', type: 'button', 'aria-label': `Enter ${d}` }, String(d));
    button.addEventListener('click', () => inputDigit(selected, d));
    numButtons.push(button);
  }
  const numpad = h('div', { class: 'numpad' }, numButtons);
  const right = h('div', { class: 'side-right' }, h('div', { class: 'tools' }, toolUndo, toolErase, toolNotes), numpad);

  const leave = h('button', { class: 'link', type: 'button' });
  leave.addEventListener('click', confirmLeave);
  const links = h('div', { class: 'game-links' }, leave);

  const center = h('div', { class: 'center' },
    h('div', { class: 'clock-row' }, clock, myProgress),
    banner,
    board.el,
    meta,
    links);

  mount(root, h('div', { class: 'game' }, h('div', { class: 'side-left' }, oppCard), center, right));

  // ---------------------------------------------------------------- rendering

  function refresh(change) {
    game = state.game;
    if (!game) {
      closeModal();
      location.hash = '#/play';
      return;
    }
    const pop = change && typeof change === 'object' && change.correct ? change.cell : -1;
    board.update(game, selected, pop);
    // On a shared board the bar shows how much of the board is claimed (by either player).
    const done = game.shared ? game.filled : game.correctCells;
    const pct = game.total ? Math.round((done / game.total) * 100) : 0;
    myBar.style.width = `${pct}%`;
    myProgress.setAttribute('aria-label', game.shared ? 'Board filled' : 'Your progress');
    myProgress.setAttribute('aria-valuenow', String(pct));
    toolNotes.classList.toggle('on', state.notesMode);
    toolNotes.setAttribute('aria-pressed', String(state.notesMode));
    right.classList.toggle('notes-on', state.notesMode);
    const counts = digitCounts(game);
    numButtons.forEach((button, i) => button.classList.toggle('done', counts[i + 1] >= 9));
    renderMeta();
    renderOpponent();
    leave.textContent = game.status === 'over' ? 'back to lobby' : game.mode === 'practice' ? 'leave puzzle' : 'forfeit match';
    if (game.status === 'over' && game.resultDelivery.state === 'final' && shownResultFor !== game.id) {
      shownResultFor = game.id;
      setTimeout(showResult, 450);
    }
    tick();
  }

  function renderMeta() {
    const badge = h('span', null, h('span', { class: 'badge' }, `${modeLabel(game.mode)} · ${game.difficulty}`));
    const counts = game.shared
      ? h('span', null, h('b', null, plural(game.score.points, 'point')), ` · ${game.score.entries} claimed · `,
        h('b', null, String(game.score.mistakes)), game.score.mistakes === 1 ? ' mistake' : ' mistakes')
      : h('span', null, h('b', null, `${game.correctCells}/${game.total}`), ' correct · ',
        h('b', null, String(game.mistakes)), game.mistakes === 1 ? ' mistake' : ' mistakes');
    mount(meta,
      badge,
      counts,
      state.notesMode ? h('span', { class: 'badge' }, icon('pencil'), 'notes on') : null);
  }

  function renderOpponent() {
    if (game.mode === 'practice') {
      oppCard.className = 'opp-card practice';
      mount(oppCard,
        h('div', { class: 'big' }, `${Math.round((game.correctCells / game.total) * 100) || 0}%`),
        h('div', { class: 'grow' },
          h('div', { class: 'sub' }, `solved · ${game.total - game.correctCells} of ${game.total} cells left`),
          h('div', { class: 'sub' }, isGuest() ? 'Practice earns XP, even as a guest.' : 'Practice earns XP toward your next level.')));
      return;
    }
    const opponent = game.opponent || { name: 'opponent', avatar: 'guest' };
    if (game.shared) {
      renderScoreboard(opponent);
      return;
    }
    const progress = game.opponentProgress || { correct: 0, total: game.total };
    const pct = progress.total ? Math.round((progress.correct / progress.total) * 100) : 0;
    oppCard.className = `opp-card${game.opponentConnected ? '' : ' away'}`;
    const bar = h('div', { class: 'bar', role: 'progressbar', 'aria-valuenow': pct, 'aria-valuemin': 0, 'aria-valuemax': 100, 'aria-label': `${opponent.name}'s progress` },
      h('i', { style: { width: `${pct}%` } }));
    const normal = [
      minimap(progress, `${opponent.name} has completed ${plural(bitCount(progress.rows), 'row')}, ${plural(bitCount(progress.cols), 'column')} and ${plural(bitCount(progress.boxes), 'box', 'boxes')}`),
      previewControl(),
      h('div', { class: 'grow' },
        h('div', { class: 'who' }, avatar(opponent.avatar, 'xs'), h('span', { class: 'uname' }, opponent.name)),
        bar,
        h('div', { class: 'sub' }, opponent.rating ? `rating ${opponent.rating} · ${pct}% solved` : `${pct}% solved`),
        game.opponentConnected ? null : h('div', { class: 'sub', style: { color: 'var(--danger)' } }, 'disconnected')),
    ];
    if (!(game.preview && game.preview.until > Date.now())) {
      mount(oppCard, ...normal);
      return;
    }
    // While a preview is showing, the card shows only the preview and the opponent's progress at
    // that moment. The usual contents stay in place, invisible, so the card keeps its size and the
    // board below doesn't jump; the preview is laid over them.
    const seen = game.preview.progress || progress;
    const seenPct = seen.total ? Math.round((seen.correct / seen.total) * 100) : 0;
    oppCard.classList.add('previewing');
    mount(oppCard,
      h('div', { class: 'opp-normal', 'aria-hidden': 'true' }, normal),
      h('div', { class: 'preview-box' },
        previewGrid(game.preview.cells, game.givens, `Preview of ${opponent.name}'s board: shaded cells are filled, red cells are wrong`),
        h('div', { class: 'preview-info' },
          h('div', { class: 'preview-who' }, `${opponent.name}'s board`),
          h('div', { class: 'preview-pct', 'aria-label': `${seenPct}% solved` }, `${seenPct}%`),
          h('div', { class: 'sub' }, 'solved'),
          previewClock)));
  }

  /** The preview button (when both players allowed previews), or a note that previews are off. */
  function previewControl() {
    const p = game.previews;
    if (!p.offered || game.status === 'over' || p.voting) return null;
    if (!p.enabled) return h('div', { class: 'sub' }, 'previews off');
    const button = h('button', {
      class: 'btn small secondary preview-btn', type: 'button',
      disabled: game.status !== 'playing' || p.usesLeft <= 0 || game.peek.state === 'requesting',
      title: `See which cells ${game.opponent?.name || 'your opponent'} has filled for ${Math.round(p.durationMs / 1000)} seconds`,
    }, icon('eye'), ` preview (${p.usesLeft} left)`);
    button.addEventListener('click', () => requestPreview());
    return button;
  }

  /** Shared board: both scores side by side (score = cells claimed - mistakes). */
  function renderScoreboard(opponent) {
    const me = game.score;
    const them = game.opponentScore;
    const lead = me.points === them.points ? (me.mistakes === them.mistakes ? 0 : me.mistakes < them.mistakes ? 1 : -1)
      : me.points > them.points ? 1 : -1;
    const side = (who, name, s, leading) => h('div', { class: `side ${who}${leading ? ' leading' : ''}` },
      h('div', { class: 'name' }, name),
      h('div', { class: 'pts', 'aria-label': `${name}: ${plural(s.points, 'point')}` }, String(s.points)),
      h('div', { class: 'detail' }, `${s.entries} claimed · ${s.mistakes} ✗`));
    oppCard.className = `opp-card${game.opponentConnected ? '' : ' away'}`;
    mount(oppCard,
      h('div', { class: 'who' }, avatar(opponent.avatar, 'xs'), h('span', { class: 'uname' }, opponent.name)),
      opponent.rating ? h('div', { class: 'sub' }, `rating ${opponent.rating}`) : null,
      h('div', { class: 'scoreboard', role: 'group', 'aria-label': 'Scores' },
        side('me', 'you', me, lead > 0),
        side('them', opponent.name, them, lead < 0)),
      h('div', { class: 'sub' }, `${game.filled} of ${game.total} cells claimed`),
      h('div', { class: 'sub' }, 'Correct entry +1 · mistake −1'),
      game.opponentConnected ? null : h('div', { class: 'sub', style: { color: 'var(--danger)' } }, 'disconnected'));
  }

  /** Clock, countdown overlay, and connection banners (runs 4x per second). */
  function tick() {
    if (!game) return;
    const now = Date.now();
    if (prefs.timerEnabled) {
      const elapsed = game.status === 'countdown' || !game.startedAt ? 0
        : (game.status === 'over' ? (game.result?.durationMs ?? (game.endedAt - game.startedAt)) : now - game.startedAt);
      clockText.textContent = formatClock(elapsed);
      clock.hidden = false;
    } else {
      clock.hidden = true;
    }
    if (game.preview) {
      if (expirePreview(now)) renderOpponent();
      else previewClock.textContent = `preview · ${Math.max(1, Math.ceil((game.preview.until - now) / 1000))}s`;
    }
    if (game.status === 'countdown' && game.previews.voting) {
      renderVote(now);
    } else if (game.status === 'countdown') {
      const left = Math.max(0, Math.ceil((game.countdownEnds - now) / 1000));
      cover.hidden = false;
      cover.replaceChildren(h('div', null,
        h('div', { class: 'count' }, left > 0 ? String(left) : 'go!'),
        game.opponent ? h('div', { class: 'vs' }, `vs ${game.opponent.name}`) : null,
        h('div', { class: 'small' }, `${modeLabel(game.mode)} · ${game.difficulty}`)));
    } else {
      cover.hidden = true;
    }
    let message = null;
    if (!socketOpen()) {
      message = [icon('wifiOff'), ' Reconnecting to the game server…'];
    } else if (game.status !== 'over' && game.mode !== 'practice' && !game.opponentConnected) {
      const left = game.opponentGraceUntil ? Math.max(0, Math.ceil((game.opponentGraceUntil - now) / 1000)) : 0;
      message = [icon('wifiOff'), ` ${game.opponent?.name || 'Your opponent'} disconnected. They have ${left}s to come back.`];
    }
    banner.hidden = !message;
    if (message) banner.replaceChildren(...message);
  }

  function renderVote(now) {
    const p = game.previews;
    cover.hidden = false;
    if (cover.firstChild !== votePrompt) cover.replaceChildren(votePrompt);
    const name = game.opponent?.name || 'your opponent';
    voteText.textContent = `If you both agree, each of you can peek at the other's board ${p.uses} times, `
      + `${Math.round(p.durationMs / 1000)} seconds each. You see which cells they've filled, never their numbers.`;
    const secs = Math.max(0, Math.ceil((p.voteEnds - now) / 1000));
    voteActions.hidden = p.yourVote !== null;
    voteStatus.textContent = p.yourVote === null
      ? `${secs}s to answer · no answer counts as no`
      : `You said ${p.yourVote ? 'yes' : 'no'}. Waiting for ${name}… ${secs}s`;
  }

  // ---------------------------------------------------------------- input

  function onKeyDown(event) {
    if (isModalOpen() || !state.game) return;
    if (event.target instanceof HTMLInputElement || event.target instanceof HTMLTextAreaElement) return;
    // "Allow previews?": Y answers yes, N no. While it's showing the board can't be edited, so these
    // take priority over any game shortcut on the same key (N is Notes by default).
    const p = state.game.previews;
    if (state.game.status === 'countdown' && p.voting && p.yourVote === null
        && !event.ctrlKey && !event.metaKey && !event.altKey) {
      const key = event.key.toLowerCase();
      if (key === 'y' || key === 'n') {
        event.preventDefault();
        votePreviews(key === 'y');
        return;
      }
    }
    const id = keyId(event);
    const binds = prefs.keybinds;
    let handled = true;
    const digit = digitOf(event);
    const move = moveOf(event, prefs.keybindPreset);
    if (id && id === binds.undo) undo();
    else if (id && id === binds.redo) redo();
    else if (id && id === binds.erase) eraseCell(selected);
    else if (id && id === binds.notes) toggleNotes();
    else if (digit) inputDigit(selected, digit);
    else if (move) moveSelection(move[0], move[1]);
    else handled = false;
    if (handled) event.preventDefault();
  }

  function moveSelection(dRow, dCol) {
    const row = selected < 0 ? 0 : Math.floor(selected / 9);
    const col = selected < 0 ? 0 : selected % 9;
    selected = ((row + dRow + 9) % 9) * 9 + ((col + dCol + 9) % 9);
    board.cells[selected].focus({ preventScroll: true });
    refresh();
  }

  function confirmLeave() {
    if (!state.game) return;
    if (state.game.status === 'over') {
      dismissGame();
      return;
    }
    const practice = state.game.mode === 'practice';
    const yes = h('button', { class: 'btn danger', type: 'button' }, practice ? 'leave puzzle' : 'forfeit');
    const no = h('button', { class: 'btn secondary', type: 'button' }, 'keep playing');
    yes.addEventListener('click', () => { closeModal(); forfeit(); });
    no.addEventListener('click', () => closeModal());
    openModal([
      h('div', { class: 'outcome-icon loss' }, icon('flag')),
      h('h2', null, practice ? 'leave this puzzle?' : 'forfeit the match?'),
      h('p', { class: 'reason' }, practice
        ? 'Unsolved practice puzzles are not saved.'
        : `${state.game.opponent?.name || 'Your opponent'} will win${state.game.mode === 'ranked' || state.game.mode === 'shared' ? ' and your rating will drop' : ''}.`),
      h('div', { class: 'actions center' }, no, yes),
    ], { label: 'Confirm' });
  }

  // ---------------------------------------------------------------- result dialog

  function showResult() {
    const current = state.game;
    if (!current || current.status !== 'over' || !location.hash.startsWith('#/game')) return;
    const r = current.result || {};
    const practice = current.mode === 'practice';
    const result = practice ? 'solved' : r.result;
    const titles = { win: 'You won!', loss: 'So close!', draw: "It's a draw", no_contest: 'Match cancelled', solved: 'Puzzle solved!' };
    const iconName = { win: 'trophy', loss: 'flag', draw: 'users', no_contest: 'info', solved: 'checkCircle' }[result] || 'info';
    const opponentName = current.opponent?.name || 'Your opponent';
    const time = formatClock(r.durationMs || 0);
    let reason = '';
    if (practice) reason = `Solved in ${time}.`;
    else if (r.reason === 'solved') reason = result === 'win' ? `You solved it first in ${time}.` : `${r.winner} solved it first, in ${time}.`;
    else if (r.reason === 'forfeit') reason = result === 'win' ? `${opponentName} forfeited.` : 'You forfeited the match.';
    else if (r.reason === 'abandoned') reason = result === 'win' ? `${opponentName} left the match.` : result === 'no_contest' ? 'Both players left the match.' : 'You were disconnected for too long.';
    else if (r.reason === 'board_full' || (current.shared && r.reason === 'time_limit')) {
      const start = r.reason === 'board_full' ? 'The board is full.' : "Time's up.";
      const mine = r.score || current.score;
      const theirs = r.opponentScore || current.opponentScore;
      const tieBreak = mine.points === theirs.points;
      reason = result === 'draw' ? `${start} Equal scores and equal mistakes.`
        : `${start} ${result === 'win' ? 'You' : r.winner} won ${Math.max(mine.points, theirs.points)}–${Math.min(mine.points, theirs.points)}${tieBreak ? ' on fewer mistakes' : ''}.`;
    } else if (r.reason === 'time_limit') reason = result === 'draw' ? "Time's up, with equal progress." : `Time's up. ${r.winner} had more correct cells.`;

    const tiles = [tile('Time', time), tile('Mistakes', String(r.mistakes ?? current.mistakes))];
    if (current.shared && r.score) tiles.unshift(tile('Score', `${r.score.points} – ${r.opponentScore.points}`));
    if (r.ratingChange !== null && r.ratingChange !== undefined) {
      tiles.push(tile('Rating', String(r.ratingAfter), h('span', { class: `delta ${r.ratingChange >= 0 ? 'up' : 'down'}` }, signed(r.ratingChange))));
    }
    if (r.xpGained !== undefined) tiles.push(tile('XP', `+${r.xpGained}`));

    const level = r.level;
    const levelBlock = level ? h('div', { class: 'level-card' },
      h('div', { class: 'level-badge' }, String(level.level)),
      h('div', { class: 'grow' },
        h('div', { class: 'row' }, h('b', null, `Level ${level.level}`), h('span', null, `${level.xpIntoLevel} / ${level.xpForNextLevel} XP`)),
        h('div', { class: 'bar accent' }, h('i', { style: { width: `${Math.round((level.xpIntoLevel / level.xpForNextLevel) * 100)}%` } })))) : null;

    const unlocked = (r.achievements || []).length ? h('div', { class: 'unlocked' },
      h('h3', null, 'Achievement unlocked'),
      r.achievements.map((a) => h('div', { class: 'item' },
        h('div', { class: 'ach-icon' }, icon(a.icon)),
        h('div', null, h('b', null, a.title), h('span', null, a.description))))) : null;

    const again = h('button', { class: 'btn', type: 'button' }, practice ? 'new puzzle' : 'play again');
    again.addEventListener('click', () => {
      const { mode, difficulty } = current;
      closeModal();
      dismissGame();
      if (mode === 'practice') startPractice(difficulty);
      else if (joinQueue(mode, difficulty)) location.hash = '#/play';
    });
    const lobby = h('button', { class: 'btn secondary', type: 'button' }, 'back to lobby');
    lobby.addEventListener('click', () => { closeModal(); dismissGame(); });
    const look = h('button', { class: 'link', type: 'button' }, 'look at the board');
    look.addEventListener('click', () => closeModal());

    openModal([
      h('div', { class: `outcome-icon ${result === 'win' || result === 'solved' ? 'win' : result === 'loss' ? 'loss' : ''}` }, icon(iconName)),
      h('h2', null, titles[result] || 'Match over'),
      h('p', { class: 'reason' }, reason),
      h('div', { class: 'result-tiles' }, tiles),
      levelBlock,
      unlocked,
      h('div', { class: 'actions center' }, lobby, again),
      h('div', { class: 'center', style: { marginTop: '10px' } }, look),
      isGuest() ? h('p', { class: 'footnote' }, 'Create an account to keep this progress and play ranked matches.') : null,
    ], {
      label: titles[result] || 'Match over',
      dismissible: false,
      keyboardDismissConfirmation: 'Leave the game results? Choose OK to continue, or Cancel to keep viewing your results.',
    });
  }

  // ---------------------------------------------------------------- lifecycle

  document.addEventListener('keydown', onKeyDown);
  const offGame = on('game.changed', (change) => refresh(change));
  const offSocket = on('socket.status', (status) => {
    if (status === 'replaced') {
      const use = h('button', { class: 'btn', type: 'button' }, 'use this tab');
      use.addEventListener('click', () => { closeModal(); reconnectNow(); });
      openModal([h('h2', null, 'open in another tab'), h('p', { class: 'reason' }, 'Sudoku Online is open in another tab or window, so this one was disconnected.'), h('div', { class: 'actions center' }, use)], { dismissible: false });
    }
    tick();
  });
  const timer = setInterval(tick, 250);
  refresh();
  if (!isModalOpen()) board.cells[Math.max(0, selected)]?.focus({ preventScroll: true });

  return () => {
    document.removeEventListener('keydown', onKeyDown);
    offGame();
    offSocket();
    clearInterval(timer);
    closeModal();
  };
}

function toolButton(iconName, label, key, onClick) {
  const button = h('button', { class: 'tool', type: 'button', 'aria-label': `${label} (${key})`, title: `${label} (${key})` },
    icon(iconName), h('span', { class: 'tag' }, label));
  button.addEventListener('click', onClick);
  return button;
}

function tile(label, value, extra = null) {
  return h('div', { class: 'tile' }, h('div', { class: 'k' }, label), h('div', { class: 'v' }, value, extra ? ' ' : null, extra));
}

function firstEditable(game) {
  const index = game.board.findIndex((value, i) => value === 0 && game.givens[i] === 0);
  return index < 0 ? 0 : index;
}

function bitCount(mask) {
  let count = 0;
  for (let m = mask || 0; m; m &= m - 1) count++;
  return count;
}
