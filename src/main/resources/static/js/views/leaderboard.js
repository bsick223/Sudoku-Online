// Leaderboards by difficulty, with the signed-in player's own standing pinned on top.
import { api } from '../api.js';
import { h, mount, toast } from '../dom.js';
import { avatar } from '../icons.js';
import { on, isGuest, isSignedIn, cache, currentUser } from '../store.js';

import { createRequestState } from '../state-machine.js';

const PAGE_SIZE = 20;

export function leaderboardView(root, params) {
  let difficulty = ['easy', 'medium', 'hard'].includes(params.get('d')) ? params.get('d') : (cache.lobby().difficulty || 'easy');
  let page = 0;
  let data = null;
  const request = createRequestState();

  const pills = ['easy', 'medium', 'hard'].map((d) => {
    const button = h('button', { class: 'pill', type: 'button', 'aria-pressed': 'false' }, d);
    button.addEventListener('click', () => { difficulty = d; page = 0; load(); });
    return { d, button };
  });
  const pinned = h('div');
  const list = h('ol', { class: 'lb-list', 'aria-label': 'Leaderboard' });
  const pager = h('div', { class: 'pager' });
  const notice = h('div');

  async function load(jumpToMe = false) {
    const ticket = request.begin();
    if (ticket === null) return;
    list.setAttribute('aria-busy', 'true');
    pager.querySelectorAll('button').forEach((button) => { button.disabled = true; });
    pills.forEach(({ d, button }) => {
      button.classList.toggle('on', d === difficulty);
      button.setAttribute('aria-pressed', String(d === difficulty));
    });
    try {
      if (jumpToMe && data?.myPage !== null && data?.myPage !== undefined) page = data.myPage;
      const response = await api.get(`/api/leaderboard?difficulty=${difficulty}&page=${page}&size=${PAGE_SIZE}`);
      if (!request.settle(ticket)) return;
      data = response;
      render(jumpToMe);
    } catch (error) {
      if (request.settle(ticket, 'fail')) {
        toast(error.message, 'error');
        if (data) render(false);
      }
    } finally {
      if (request.state !== 'loading' && request.state !== 'disposed') list.setAttribute('aria-busy', 'false');
    }
  }

  function row(entry, extraClass = '') {
    const me = data.me && entry.userId === data.me.userId;
    const name = me ? (entry.displayName && entry.displayName !== entry.username ? `${entry.username} (you)` : 'you') : entry.username;
    return h('li', { class: `lb-row ${me ? 'me' : ''} ${extraClass}`.trim(), 'data-user': entry.userId },
      h('span', { class: 'pos' }, String(entry.position)),
      avatar(entry.avatar, 'sm'),
      h('span', { class: 'who' }, h('span', { class: 'uname' }, name),
        entry.displayName && entry.displayName !== entry.username && !me ? h('small', null, entry.displayName) : null),
      h('span', { class: 'rating' }, String(entry.rating)));
  }

  function render(scrollToMe) {
    if (data.me) {
      mount(pinned, h('section', { class: 'lb-pinned', 'aria-label': 'Your standing' },
        h('h2', { class: 'lb-section-label' }, 'Your standing'),
        h('ol', { class: 'lb-list' }, row(data.me))));
    } else {
      pinned.replaceChildren();
    }
    if (!data.entries.length) {
      mount(list, h('li', { class: 'lb-empty' }, 'No players yet. Be the first!'));
    } else {
      mount(list, data.entries.map((entry) => row(entry)));
    }
    const pages = Math.max(1, Math.ceil(data.total / data.size));
    const prev = h('button', { type: 'button', disabled: page === 0 || request.state === 'loading' }, '← previous');
    const next = h('button', { type: 'button', disabled: page >= pages - 1 || request.state === 'loading' }, 'next →');
    prev.addEventListener('click', () => { page -= 1; load(); });
    next.addEventListener('click', () => { page += 1; load(); });
    const from = data.total ? page * data.size + 1 : 0;
    const to = Math.min(data.total, (page + 1) * data.size);
    const jump = data.me && data.myPage !== page ? h('button', { type: 'button' }, 'jump to my position') : null;
    jump?.addEventListener('click', () => load(true));
    mount(pager,
      h('span', null, `Showing ${from}–${to} of ${data.total} ${data.total === 1 ? 'player' : 'players'}`),
      h('span', { class: 'controls' }, jump, prev, h('b', null, `${page + 1} / ${pages}`), next));
    if (scrollToMe) {
      const mine = list.querySelector('.lb-row.me');
      mine?.scrollIntoView({ block: 'center', behavior: 'smooth' });
      mine?.classList.add('flash');
    }
  }

  if (isGuest()) {
    mount(notice, h('div', { class: 'guest-banner', style: { marginTop: 0, marginBottom: '22px' } },
      h('span', null, 'Create an account to get a rating and appear on the leaderboard.'),
      h('a', { class: 'btn small', href: '#/register' }, 'create account')));
  } else if (!isSignedIn()) {
    mount(notice, h('div', { class: 'guest-banner', style: { marginTop: 0, marginBottom: '22px' } },
      h('span', null, 'Log in to see where you stand.'),
      h('a', { class: 'btn small', href: '#/login' }, 'log in')));
  }

  mount(root, h('div', { class: 'page medium' },
    h('div', { class: 'pills', role: 'group', 'aria-label': 'Difficulty' }, pills.map((p) => p.button)),
    notice,
    pinned,
    list,
    pager));
  load();

  // Ranked results change standings: refresh live without a manual reload.
  const off = on('leaderboard.updated', (changed) => {
    if (changed === difficulty && request.state !== 'loading') load();
  });
  const offPlayer = on('session.updated', () => { if (currentUser()) load(); });
  return () => { request.dispose(); off(); offPlayer(); };
}
