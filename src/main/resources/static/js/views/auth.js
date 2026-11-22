// Log in, create account, guest play, forgot / reset password.
import { api, ApiError } from '../api.js';
import { h, mount, debounce } from '../dom.js';
import { icon } from '../icons.js';
import { field, passwordField, alertBox, busy, charCount } from '../forms.js';
import { store, emit, cache, isGuest } from '../store.js';

function rules() {
  return store.catalog?.rules || { usernameMin: 3, usernameMax: 30, passwordMin: 15, passwordMax: 128 };
}

function showFieldError(error, fields, alert) {
  const target = error instanceof ApiError && error.field && fields[error.field];
  if (target) target.setError(error.message);
  else alert.show(error.message);
}

export async function playAsGuest(button) {
  const run = async () => {
    const session = await api.post('/api/auth/guest', { token: cache.guestToken() });
    if (session.guestToken) cache.saveGuestToken(session.guestToken);
    emit('session.changed', { session, next: '#/play' });
  };
  try {
    if (button) await busy(button, 'starting…', run); else await run();
  } catch (error) {
    emit('toast', { message: error.message, kind: 'error' });
  }
}

// ------------------------------------------------------------------ log in

export function loginView(root) {
  const alert = alertBox();
  const login = field('email or username', {
    name: 'username', autocomplete: 'username', placeholder: 'name@example.com', autocapitalize: 'none',
    spellcheck: 'false', required: true,
  });
  const password = passwordField('password', { name: 'password', autocomplete: 'current-password', placeholder: '••••••••', required: true });
  const remember = h('input', { type: 'checkbox', name: 'remember' });
  const submit = h('button', { class: 'btn wide', type: 'submit' }, 'log in');
  const guestButton = h('button', { class: 'btn secondary wide', type: 'button' }, 'play as guest');
  guestButton.addEventListener('click', () => playAsGuest(guestButton));

  const form = h('form', { class: 'card raised auth-card', novalidate: true, 'aria-labelledby': 'login-title' },
    h('h1', { id: 'login-title' }, 'log in'),
    h('p', { class: 'lede' }, 'Continue to your profile, saved puzzles, and leaderboard.'),
    alert.el,
    login.wrap,
    password.wrap,
    h('label', { class: 'check' }, remember, 'Keep me signed in on this device'),
    h('div', { class: 'stack', style: { marginTop: '14px' } },
      submit,
      h('a', { class: 'link', href: '#/forgot' }, 'forgot password?')),
    h('div', { class: 'divider' }, 'or'),
    h('div', { class: 'stack' }, guestButton,
      h('p', { class: 'hint center' }, 'Guests can practise and play casual matches. Your progress moves to your account when you sign up.')),
    h('div', { class: 'auth-foot' },
      h('p', null, 'New here? ', h('a', { class: 'link strong', href: '#/register' }, 'create account')),
      h('p', { class: 'small' }, 'Set up your username, avatar, and preferences to start competing.')));

  form.addEventListener('submit', async (event) => {
    event.preventDefault();
    alert.hide();
    login.setError('');
    password.setError('');
    if (!login.input.value.trim() || !password.input.value) {
      if (!login.input.value.trim()) login.setError('Enter your username or email.');
      if (!password.input.value) password.setError('Enter your password.');
      return;
    }
    try {
      await busy(submit, 'logging in…', async () => {
        const session = await api.post('/api/auth/login', {
          login: login.input.value.trim(), password: password.input.value, rememberMe: remember.checked,
        });
        cache.clearGuestToken();
        emit('session.changed', { session, next: '#/play' });
      });
    } catch (error) {
      if (error.status === 401) alert.show(error.message);
      else showFieldError(error, { login, password }, alert);
    }
  });

  mount(root, h('div', { class: 'page' }, form));
  login.input.focus();
}

// ------------------------------------------------------------------ create account

export function registerView(root) {
  const r = rules();
  const alert = alertBox();
  const email = field('email (optional, for password resets)', {
    type: 'email', name: 'email', autocomplete: 'email', placeholder: 'name@example.com', autocapitalize: 'none',
  });
  const username = field('unique username', {
    name: 'username', autocomplete: 'username', placeholder: 'alex_rivera', autocapitalize: 'none', spellcheck: 'false',
    maxlength: r.usernameMax, required: true,
  }, { hint: `${r.usernameMin}–${r.usernameMax} characters. Letters, numbers, and underscores only.` });
  const usernameStatus = h('p', { class: 'hint', hidden: true, 'aria-live': 'polite' });
  username.wrap.append(usernameStatus);

  const password = passwordField('password', { name: 'new-password', autocomplete: 'new-password', required: true });
  const checks = {
    length: h('li', null, icon('check'), `${r.passwordMin}+ characters`),
    name: h('li', null, icon('check'), 'Not your username'),
    variety: h('li', null, icon('check'), 'Not one repeated character'),
  };
  password.wrap.append(
    h('p', { class: 'hint', style: { fontWeight: 650, color: 'var(--ink)' } }, 'Your password needs:'),
    h('ul', { class: 'checklist' }, Object.values(checks)),
    h('p', { class: 'hint' }, 'No symbols or capitals required. A short phrase like “cedar river moon” works well.'));
  const confirm = passwordField('confirm password', { name: 'confirm-password', autocomplete: 'new-password', required: true });
  const remember = h('input', { type: 'checkbox', name: 'remember' });
  const submit = h('button', { class: 'btn wide', type: 'submit' }, 'create account');

  const guestNote = isGuest()
    ? h('div', { class: 'alert info' }, icon('info'),
      h('span', null, `You're playing as ${store.session.guestInfo?.name || 'a guest'}. Your XP and games will move to your new account.`))
    : null;

  const updateChecks = () => {
    const value = password.input.value;
    const length = charCount(value);
    checks.length.classList.toggle('met', length >= r.passwordMin && length <= r.passwordMax);
    checks.name.classList.toggle('met', value.length > 0 && value.toLowerCase() !== username.input.value.trim().toLowerCase());
    checks.variety.classList.toggle('met', new Set([...value]).size > 1);
    if (confirm.input.value) {
      confirm.setHint(confirm.input.value === value ? 'Passwords match.' : "Passwords don't match yet.",
        confirm.input.value === value ? 'ok' : 'err');
    }
  };
  password.input.addEventListener('input', updateChecks);
  confirm.input.addEventListener('input', updateChecks);

  const checkUsername = debounce(async () => {
    const value = username.input.value.trim();
    if (!value) { usernameStatus.hidden = true; return; }
    try {
      const result = await api.get(`/api/auth/username-available?username=${encodeURIComponent(value)}`);
      if (username.input.value.trim() !== value) return;
      usernameStatus.className = `hint ${result.available ? 'ok' : 'err'}`;
      usernameStatus.replaceChildren(result.available ? icon('checkCircle', 'inline-icon') : '',
        result.available ? `${value} is available` : result.reason);
      usernameStatus.hidden = false;
    } catch { usernameStatus.hidden = true; }
  }, 350);
  username.input.addEventListener('input', () => { username.setError(''); checkUsername(); updateChecks(); });

  const form = h('form', { class: 'card raised auth-card', novalidate: true, 'aria-labelledby': 'register-title' },
    h('h1', { id: 'register-title' }, 'create account'),
    h('p', { class: 'lede' }, 'A place for your progress, your style, and your next win.'),
    guestNote,
    alert.el,
    email.wrap, username.wrap, password.wrap, confirm.wrap,
    h('label', { class: 'check' }, remember, 'Keep me signed in on this device'),
    h('div', { class: 'stack', style: { marginTop: '14px' } }, submit),
    h('div', { class: 'auth-foot' },
      h('p', null, 'Already have an account? ', h('a', { class: 'link strong', href: '#/login' }, 'sign in')),
      h('p', { class: 'small' }, 'Next, make it yours with an avatar, board theme, and gameplay preferences.')));

  form.addEventListener('submit', async (event) => {
    event.preventDefault();
    alert.hide();
    [email, username, password, confirm].forEach((f) => f.setError(''));
    if (password.input.value !== confirm.input.value) {
      confirm.setError("Passwords don't match.");
      return;
    }
    try {
      await busy(submit, 'creating account…', async () => {
        const session = await api.post('/api/auth/register', {
          email: email.input.value.trim() || null,
          username: username.input.value.trim(),
          password: password.input.value,
          confirmPassword: confirm.input.value,
          rememberMe: remember.checked,
        });
        cache.clearGuestToken();
        emit('session.changed', { session, next: '#/profile/edit', welcome: true });
      });
    } catch (error) {
      showFieldError(error, { email, username, password, confirmPassword: confirm }, alert);
    }
  });

  mount(root, h('div', { class: 'page' }, form));
  (isGuest() ? username : email).input.focus();
}

// ------------------------------------------------------------------ forgot / reset password

export function forgotView(root) {
  const alert = alertBox();
  const email = field('email', { type: 'email', name: 'email', autocomplete: 'email', placeholder: 'name@example.com', required: true });
  const submit = h('button', { class: 'btn wide', type: 'submit' }, 'send reset link');
  const form = h('form', { class: 'card raised auth-card', novalidate: true },
    h('div', { class: 'panel' },
      h('h1', null, 'forgot password'),
      h('p', { class: 'lede', style: { marginBottom: 0 } }, 'Enter the email connected to your account and we’ll send a reset link.')),
    alert.el,
    h('div', { class: 'panel', style: { marginTop: '14px' } }, email.wrap),
    h('div', { class: 'panel stack', style: { marginTop: '14px' } }, submit, h('a', { class: 'link', href: '#/login' }, 'back to log in')));
  form.addEventListener('submit', async (event) => {
    event.preventDefault();
    alert.hide();
    email.setError('');
    try {
      await busy(submit, 'sending…', () => api.post('/api/auth/forgot-password', { email: email.input.value.trim() }));
      location.hash = `#/forgot/sent?email=${encodeURIComponent(email.input.value.trim())}`;
    } catch (error) {
      showFieldError(error, { email }, alert);
    }
  });
  mount(root, h('div', { class: 'page' }, form));
  email.input.focus();
}

export function sentView(root, params) {
  const address = params.get('email') || 'your email';
  const resend = h('button', { class: 'link', type: 'button' }, 'resend email');
  resend.addEventListener('click', async () => {
    try {
      await api.post('/api/auth/forgot-password', { email: params.get('email') || '' });
      emit('toast', { message: 'Sent again. Check your inbox.', kind: 'success' });
    } catch (error) {
      emit('toast', { message: error.message, kind: 'error' });
    }
  });
  mount(root, h('div', { class: 'page' },
    h('div', { class: 'card raised auth-card' },
      h('h1', null, 'check your email'),
      h('p', { class: 'lede' }, `If an account uses ${address}, we sent it a password reset link. Open it to create a new password.`),
      h('div', { class: 'mail-badge' }, h('div', { class: 'circle' }, icon('mail')), 'link sent'),
      h('div', { class: 'stack' },
        h('a', { class: 'btn wide', href: '#/login' }, 'back to log in'),
        resend),
      h('p', { class: 'footnote' }, 'Running locally without an email server? The link is printed in the server window.'))));
}

export function resetView(root, params) {
  const token = params.get('token') || '';
  const alert = alertBox();
  const password = passwordField('new password', { autocomplete: 'new-password', required: true },
    { hint: `At least ${rules().passwordMin} characters. A short phrase works well.` });
  const confirm = passwordField('confirm new password', { autocomplete: 'new-password', required: true });
  const submit = h('button', { class: 'btn wide', type: 'submit' }, 'save new password');
  const form = h('form', { class: 'card raised auth-card', novalidate: true },
    h('h1', null, 'new password'),
    h('p', { class: 'lede' }, 'Choose a new password for your account.'),
    alert.el, password.wrap, confirm.wrap,
    h('div', { class: 'stack' }, submit, h('a', { class: 'link', href: '#/login' }, 'back to log in')));
  form.addEventListener('submit', async (event) => {
    event.preventDefault();
    alert.hide();
    password.setError('');
    confirm.setError('');
    if (password.input.value !== confirm.input.value) {
      confirm.setError("Passwords don't match.");
      return;
    }
    try {
      await busy(submit, 'saving…', () => api.post('/api/auth/reset-password',
        { token, password: password.input.value, confirmPassword: confirm.input.value }));
      form.replaceChildren(
        h('h1', null, 'password updated'),
        h('div', { class: 'alert success' }, icon('checkCircle'), h('span', null, 'Your new password is saved. Log in with it now.')),
        h('div', { class: 'stack' }, h('a', { class: 'btn wide', href: '#/login' }, 'log in')));
    } catch (error) {
      showFieldError(error, { password }, alert);
    }
  });
  if (!token) alert.show('This page needs the link from your reset email.');
  mount(root, h('div', { class: 'page' }, form));
}
