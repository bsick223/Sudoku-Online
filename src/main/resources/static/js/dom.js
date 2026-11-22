// Small DOM helpers. All text is inserted as text nodes, never as HTML, so player-chosen names
// and messages can never inject markup.

export function h(tag, props, ...children) {
  const el = document.createElement(tag);
  setProps(el, props);
  append(el, children);
  return el;
}

export function setProps(el, props) {
  if (!props) return el;
  for (const [key, value] of Object.entries(props)) {
    if (value === undefined || value === null || value === false) continue;
    if (key === 'class') el.className = value;
    else if (key === 'style' && typeof value === 'object') Object.assign(el.style, value);
    else if (key === 'dataset') Object.assign(el.dataset, value);
    else if (key.startsWith('on') && typeof value === 'function') el.addEventListener(key.slice(2).toLowerCase(), value);
    else if (key === 'value' || key === 'checked' || key === 'disabled' || key === 'selected') el[key] = value;
    else el.setAttribute(key, value === true ? '' : String(value));
  }
  return el;
}

export function append(el, children) {
  for (const child of children.flat(Infinity)) {
    if (child === null || child === undefined || child === false) continue;
    el.append(child instanceof Node ? child : document.createTextNode(String(child)));
  }
  return el;
}

export function clear(el) {
  while (el.firstChild) el.removeChild(el.firstChild);
  return el;
}

export function mount(root, ...children) {
  clear(root);
  append(root, children);
  return root;
}

const SVG = 'http://www.w3.org/2000/svg';

export function svg(tag, attrs = {}, ...children) {
  const el = document.createElementNS(SVG, tag);
  for (const [key, value] of Object.entries(attrs)) {
    if (value !== undefined && value !== null && value !== false) el.setAttribute(key, String(value));
  }
  for (const child of children.flat(Infinity)) if (child) el.append(child);
  return el;
}

// ------------------------------------------------------------------- formatting

export function formatClock(ms) {
  const total = Math.max(0, Math.floor(ms / 1000));
  const h = Math.floor(total / 3600);
  const m = Math.floor((total % 3600) / 60);
  const s = total % 60;
  const mm = String(m).padStart(2, '0');
  const ss = String(s).padStart(2, '0');
  return h > 0 ? `${h}:${mm}:${ss}` : `${mm}:${ss}`;
}

export function formatDate(iso) {
  if (!iso) return '—';
  return new Date(iso).toLocaleDateString(undefined, { month: 'short', day: 'numeric', year: 'numeric' });
}

export function plural(n, word, many = word + 's') {
  return `${n} ${n === 1 ? word : many}`;
}

export function capitalize(text) {
  return text ? text.charAt(0).toUpperCase() + text.slice(1) : text;
}

export function signed(n) {
  return n > 0 ? `+${n}` : n < 0 ? `−${Math.abs(n)}` : '±0';
}

export function debounce(fn, wait) {
  let timer;
  return (...args) => {
    clearTimeout(timer);
    timer = setTimeout(() => fn(...args), wait);
  };
}

// ------------------------------------------------------------------- toasts + modals

export function toast(message, kind = 'info', timeout = 3600) {
  const root = document.getElementById('toast-root');
  const el = h('div', { class: `toast ${kind}` }, message);
  root.append(el);
  setTimeout(() => el.remove(), timeout);
}

let modalCleanup = null;

/** Shows a modal dialog. Returns a function that closes it. */
export function openModal(content, { onClose, dismissible = true, label = 'Dialog' } = {}) {
  closeModal();
  const root = document.getElementById('modal-root');
  const box = h('div', { class: 'modal', role: 'dialog', 'aria-modal': 'true', 'aria-label': label }, content);
  const backdrop = h('div', { class: 'modal-backdrop' }, box);
  const previouslyFocused = document.activeElement;
  const onKey = (event) => {
    if (event.key === 'Escape' && dismissible) closeModal();
  };
  if (dismissible) {
    backdrop.addEventListener('click', (event) => { if (event.target === backdrop) closeModal(); });
  }
  document.addEventListener('keydown', onKey, true);
  root.append(backdrop);
  const focusable = box.querySelector('button, [href], input, select');
  (focusable || box).focus?.();
  modalCleanup = () => {
    document.removeEventListener('keydown', onKey, true);
    backdrop.remove();
    modalCleanup = null;
    previouslyFocused?.focus?.();
    onClose?.();
  };
  return closeModal;
}

export function closeModal() {
  modalCleanup?.();
}

export function isModalOpen() {
  return modalCleanup !== null;
}
