// Keyboard shortcut identifiers, in the same format the server validates:
// optional "Ctrl+", "Alt+", "Shift+" (in that order) followed by a key name such as "N",
// "Backspace", "Delete" or "F2". Cmd on a Mac counts as Ctrl.

const MODIFIER_KEYS = new Set(['Control', 'Alt', 'Shift', 'Meta', 'AltGraph', 'CapsLock']);

export function keyName(event) {
  const key = event.key;
  if (/^[a-z]$/i.test(key)) return key.toUpperCase();
  if (/^[0-9]$/.test(key)) return key;
  if (/^Numpad[0-9]$/.test(event.code)) return event.code.slice(6);
  if (key === ' ' || key === 'Spacebar') return 'Space';
  return key;
}

/** The shortcut identifier for a key event, or null for a lone modifier key. */
export function keyId(event) {
  const name = keyName(event);
  if (MODIFIER_KEYS.has(name)) return null;
  const parts = [];
  if (event.ctrlKey || event.metaKey) parts.push('Ctrl');
  if (event.altKey) parts.push('Alt');
  if (event.shiftKey) parts.push('Shift');
  parts.push(name);
  return parts.join('+');
}

/** A digit 1-9 typed without Ctrl/Alt, or null. */
export function digitOf(event) {
  if (event.ctrlKey || event.metaKey || event.altKey) return null;
  const name = keyName(event);
  return /^[1-9]$/.test(name) ? Number(name) : null;
}

const PRESET_MOVES = {
  standard: {},
  wasd: { W: [-1, 0], S: [1, 0], A: [0, -1], D: [0, 1] },
  vim: { K: [-1, 0], J: [1, 0], H: [0, -1], L: [0, 1] },
};
const ARROWS = { ArrowUp: [-1, 0], ArrowDown: [1, 0], ArrowLeft: [0, -1], ArrowRight: [0, 1] };

/** [rowDelta, colDelta] if this event moves the selection under the given preset. */
export function moveOf(event, preset) {
  if (event.ctrlKey || event.metaKey || event.altKey) return null;
  const name = keyName(event);
  return ARROWS[name] || (!event.shiftKey && PRESET_MOVES[preset]?.[name]) || null;
}

export function movementLabel(preset) {
  return { standard: '↑ ↓ ← →', wasd: 'W A S D  or  ↑ ↓ ← →', vim: 'H J K L  or  ↑ ↓ ← →' }[preset] || '↑ ↓ ← →';
}

/** "Ctrl+Z" -> "Ctrl + Z" for display. */
export function displayKey(id) {
  return id ? id.split('+').join(' + ') : '—';
}

const SUPPORTED = /^(Ctrl\+)?(Alt\+)?(Shift\+)?([A-Z0]|F(?:[1-9]|1[0-2])|Backspace|Delete|Enter|Space|Insert|Home|End|PageUp|PageDown)$/;

export function isSupportedKey(id) {
  return SUPPORTED.test(id || '');
}

export function presetMoveKeys(preset) {
  return Object.keys(PRESET_MOVES[preset] || {});
}
