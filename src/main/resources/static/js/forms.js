// Form building blocks shared by the sign-in and profile screens.
import { h } from './dom.js';
import { icon } from './icons.js';
import { createMachine } from './state-machine.js';

let fieldCounter = 0;

/** A labelled input with a slot for its own error/hint message. */
export function field(labelText, inputProps = {}, { hint = '', after = null } = {}) {
  const id = inputProps.id || `f${++fieldCounter}`;
  const message = h('p', { class: 'hint', id: `${id}-hint`, hidden: !hint }, hint);
  const input = h('input', { class: 'input', id, 'aria-describedby': `${id}-hint`, ...inputProps });
  const wrap = h('div', { class: 'field' }, h('label', { for: id }, labelText), input, after, message);
  return {
    wrap, input, message,
    setHint(text, kind = '') {
      message.className = `hint ${kind}`.trim();
      message.replaceChildren();
      if (kind === 'ok') message.append(icon('checkCircle', 'inline-icon'));
      if (text) message.append(text);
      message.hidden = !text;
    },
    setError(text) {
      input.setAttribute('aria-invalid', text ? 'true' : 'false');
      if (text) this.setHint(text, 'err');
      else this.setHint(hint, '');
    },
  };
}

/** A password field with a show/hide button. */
export function passwordField(labelText, inputProps = {}, options = {}) {
  const f = field(labelText, { type: 'password', ...inputProps }, options);
  const toggle = h('button', { type: 'button', class: 'reveal', 'aria-label': 'Show password', 'aria-pressed': 'false' }, icon('eyeOff'));
  toggle.addEventListener('click', () => {
    const show = f.input.type === 'password';
    f.input.type = show ? 'text' : 'password';
    toggle.setAttribute('aria-pressed', String(show));
    toggle.setAttribute('aria-label', show ? 'Hide password' : 'Show password');
    toggle.replaceChildren(icon(show ? 'eye' : 'eyeOff'));
  });
  const holder = h('div', { class: 'input-wrap' });
  f.input.replaceWith(holder);
  holder.append(f.input, toggle);
  return f;
}

export function alertBox(kind = 'error') {
  const box = h('div', { class: `alert ${kind}`, role: kind === 'error' ? 'alert' : 'status', hidden: true });
  return {
    el: box,
    show(text, type = kind) {
      box.className = `alert ${type}`;
      box.replaceChildren(icon(type === 'success' ? 'checkCircle' : type === 'error' ? 'alert' : 'info'), h('span', null, text));
      box.hidden = false;
    },
    hide() { box.hidden = true; },
  };
}

const submissions = new WeakMap();

/** One in-flight submission per button; repeated submits share the same request. */
export function busy(button, busyLabel, task) {
  const previous = submissions.get(button);
  if (previous?.lifecycle.state === 'submitting') return previous.promise;
  const lifecycle = createMachine('submission', 'idle', {
    idle: { submit: 'submitting' },
    submitting: { succeed: 'succeeded', fail: 'failed' },
    succeeded: {}, failed: {},
  });
  lifecycle.send('submit');
  const label = button.textContent;
  const disabled = button.disabled;
  button.disabled = true;
  button.textContent = busyLabel;
  button.dataset.state = lifecycle.state;
  button.setAttribute('aria-busy', 'true');
  const promise = Promise.resolve().then(task).then((result) => {
    lifecycle.send('succeed');
    return result;
  }, (error) => {
    lifecycle.send('fail');
    throw error;
  }).finally(() => {
    button.disabled = disabled;
    button.textContent = label;
    button.dataset.state = lifecycle.state;
    button.removeAttribute('aria-busy');
  });
  submissions.set(button, { lifecycle, promise });
  return promise;
}

/** Length in characters as the server counts them (code points, not UTF-16 units). */
export function charCount(text) {
  return [...(text || '').normalize('NFC')].length;
}
