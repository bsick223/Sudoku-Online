// Line icons (24x24, stroke-based) drawn for Sudoku Online, plus the avatar catalog artwork.
import { svg } from './dom.js';

const ICONS = {
  undo: ['M9 14 4 9l5-5', 'M4 9h10.5a5.5 5.5 0 0 1 0 11H11'],
  redo: ['m15 14 5-5-5-5', 'M20 9H9.5a5.5 5.5 0 0 0 0 11H13'],
  eraser: ['m7 21-4.3-4.3a1 1 0 0 1 0-1.4l9.9-9.9a1 1 0 0 1 1.4 0l5.6 5.6a1 1 0 0 1 0 1.4L13 21', 'M22 21H7', 'm5 11 9 9'],
  pencil: ['M17 3a2.85 2.85 0 1 1 4 4L7.5 20.5 2 22l1.5-5.5Z', 'm15 5 4 4'],
  timer: ['M10 2h4', 'M12 14l3-3', { circle: [12, 14, 8] }],
  eye: ['M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7S2 12 2 12Z', { circle: [12, 12, 3] }],
  eyeOff: ['M2 12s3.5-7 10-7c1.6 0 3 .4 4.3 1', 'M20.5 9.2C21.5 10.6 22 12 22 12s-3.5 7-10 7c-1.7 0-3.2-.5-4.5-1.2',
    'M9.9 9.9a3 3 0 0 0 4.2 4.2', 'M3 3l18 18'],
  check: ['M20 6 9 17l-5-5'],
  checkCircle: [{ circle: [12, 12, 10] }, 'm8 12 3 3 5-6'],
  mail: [{ rect: [2, 4, 20, 16, 2] }, 'm22 7-10 6L2 7'],
  lock: [{ rect: [4, 11, 16, 10, 2] }, 'M8 11V7a4 4 0 0 1 8 0v4'],
  trophy: ['M6 4h12v4a6 6 0 0 1-12 0Z', 'M6 6H3v1a4 4 0 0 0 3.6 4', 'M18 6h3v1a4 4 0 0 1-3.6 4', 'M12 14v4', 'M8 21h8', 'M10 18h4v3h-4z'],
  flame: ['M12 2c1 3 5 5.5 5 10a5 5 0 0 1-10 0c0-2.5 1.5-4 2.5-5 .3 1.6 1.2 2.6 2.5 3 0-3-1-5.5 0-8Z'],
  brain: ['M12 5a3 3 0 1 0-5.9.8A3 3 0 0 0 4 9.5a3 3 0 0 0 .9 4.5A3 3 0 0 0 8 19a3 3 0 0 0 4 1V5Z',
    'M12 5a3 3 0 1 1 5.9.8A3 3 0 0 1 20 9.5a3 3 0 0 1-.9 4.5A3 3 0 0 1 16 19a3 3 0 0 1-4 1'],
  calendar: [{ rect: [3, 5, 18, 16, 2] }, 'M3 10h18', 'M8 3v4', 'M16 3v4', 'm9 15 2 2 4-4'],
  star: ['M12 2.5l2.9 6.2 6.6.8-4.9 4.6 1.3 6.6L12 17.4l-5.9 3.3 1.3-6.6-4.9-4.6 6.6-.8Z'],
  sparkle: ['M12 3l1.8 5.2L19 10l-5.2 1.8L12 17l-1.8-5.2L5 10l5.2-1.8Z', 'M19 15l.7 1.8 1.8.7-1.8.7L19 20l-.7-1.8-1.8-.7 1.8-.7Z'],
  medal: [{ circle: [12, 15, 6] }, 'M8.5 10.5 5 3h4l3 6 3-6h4l-3.5 7.5', 'M12 12.5v5'],
  bolt: ['M13 2 4 14h7l-1 8 9-12h-7Z'],
  mountain: ['m3 20 6-10 3.5 5 2-3L21 20Z', 'M8 13.5l1 1 1-1'],
  bird: ['M16 7h.01', 'M3.5 20 8 15.5', 'M18 7l4 1.5-4 1.5', 'M18 10v1a7 7 0 0 1-7 7H8l-4.5 2L6 15.5V11a7 7 0 0 1 7-7 5 5 0 0 1 5 5Z'],
  grid: [{ rect: [3, 3, 18, 18, 2] }, 'M3 9h18', 'M3 15h18', 'M9 3v18', 'M15 3v18'],
  logout: ['M9 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h4', 'm16 17 5-5-5-5', 'M21 12H9'],
  chevronDown: ['m6 9 6 6 6-6'],
  chevronLeft: ['m15 18-6-6 6-6'],
  chevronRight: ['m9 18 6-6-6-6'],
  close: ['M18 6 6 18', 'M6 6l12 12'],
  wifiOff: ['M12 20h.01', 'M8.5 16.4a5 5 0 0 1 7 0', 'M5 12.9a10 10 0 0 1 5.2-2.7', 'M19 12.9a10 10 0 0 0-2.4-1.7',
    'M2 8.8a15 15 0 0 1 4.3-2.6', 'M22 8.8a15 15 0 0 0-11.3-3.8', 'M2 2l20 20'],
  flag: ['M4 22V4', 'M4 4h13l-2 4 2 4H4'],
  user: [{ circle: [12, 8, 4] }, 'M4 21a8 8 0 0 1 16 0'],
  info: [{ circle: [12, 12, 10] }, 'M12 16v-4', 'M12 8h.01'],
  alert: ['M10.3 3.9 1.8 18a2 2 0 0 0 1.7 3h17a2 2 0 0 0 1.7-3L13.7 3.9a2 2 0 0 0-3.4 0Z', 'M12 9v4', 'M12 17h.01'],
  refresh: ['M21 12a9 9 0 1 1-3-6.7L21 8', 'M21 3v5h-5'],
  keyboard: [{ rect: [2, 6, 20, 12, 2] }, 'M6 10h.01', 'M10 10h.01', 'M14 10h.01', 'M18 10h.01', 'M7 14h10'],
  swords: ['M14.5 17.5 3 6V3h3l11.5 11.5', 'M13 19l6-6', 'M16 16l4 4', 'M19 21l2-2', 'M9.5 6.5 6 3', 'M3 6l3.5 3.5'],
  users: [{ circle: [9, 8, 4] }, 'M2 21a7 7 0 0 1 14 0', 'M16 4a4 4 0 0 1 0 8', 'M22 21a7 7 0 0 0-5-6.7'],
  target: [{ circle: [12, 12, 9] }, { circle: [12, 12, 5] }, { circle: [12, 12, 1] }],
};

/** Returns an SVG icon element. */
export function icon(name, extraClass = '') {
  const parts = ICONS[name] || ICONS.info;
  const el = svg('svg', {
    viewBox: '0 0 24 24', fill: 'none', stroke: 'currentColor', 'stroke-width': 2,
    'stroke-linecap': 'round', 'stroke-linejoin': 'round', 'aria-hidden': 'true', focusable: 'false',
    class: extraClass || null,
  });
  for (const part of parts) {
    if (typeof part === 'string') el.append(svg('path', { d: part }));
    else if (part.circle) el.append(svg('circle', { cx: part.circle[0], cy: part.circle[1], r: part.circle[2] }));
    else if (part.rect) el.append(svg('rect', { x: part.rect[0], y: part.rect[1], width: part.rect[2], height: part.rect[3], rx: part.rect[4] }));
  }
  return el;
}

// ------------------------------------------------------------------- avatars

const AVATAR_ART = {
  fox: { bg: '#f6cfae', paths: ['M5 4l3.5 5h7L19 4l1 7c0 4.6-3.6 9-8 9s-8-4.4-8-9Z', 'M9.5 15.5 12 18l2.5-2.5', 'M9 12h.01', 'M15 12h.01'] },
  owl: { bg: '#dcd0ec', paths: ['M6 8a6 6 0 0 1 12 0v7a6 6 0 0 1-12 0Z', 'M6.5 6 5 3l3.5 2', 'M17.5 6 19 3l-3.5 2', 'M11 13.5l1 1.5 1-1.5'], circles: [[9.2, 10.2, 2], [14.8, 10.2, 2]] },
  cat: { bg: '#cfe5d8', paths: ['M4.5 10 5 3l4 3h6l4-3 .5 7v2a7.5 7.5 0 0 1-15 0Z', 'M9 12.5h.01', 'M15 12.5h.01', 'M11 15.5h2l-1 1Z', 'M3 14.5l4 .5', 'M21 14.5l-4 .5'] },
  bear: { bg: '#e8d6c5', paths: ['M9 15.5a3 2.4 0 1 0 6 0a3 2.4 0 1 0-6 0', 'M12 15v1.5', 'M9.5 11.5h.01', 'M14.5 11.5h.01'], circles: [[12, 13, 7.5], [6.2, 6.4, 2.6], [17.8, 6.4, 2.6]] },
  early_bird: { bg: '#d3e4f6', icon: 'bird' },
  grid_master: { bg: '#d9dbf5', icon: 'grid' },
  quick_thinker: { bg: '#f6e9be', icon: 'bolt' },
  trailblazer: { bg: '#cfe9e3', icon: 'mountain' },
  guest: { bg: '#e6e6ea', icon: 'user' },
};

export function avatarColor(id) {
  return (AVATAR_ART[id] || AVATAR_ART.guest).bg;
}

/** A round avatar; size is '', 'xs', 'sm', 'lg' or 'xl'. */
export function avatar(id, size = '', label = '') {
  const art = AVATAR_ART[id] || AVATAR_ART.guest;
  let graphic;
  if (art.icon) {
    graphic = icon(art.icon);
  } else {
    graphic = svg('svg', {
      viewBox: '0 0 24 24', fill: 'none', stroke: 'currentColor', 'stroke-width': 1.8,
      'stroke-linecap': 'round', 'stroke-linejoin': 'round', 'aria-hidden': 'true',
    });
    for (const d of art.paths || []) graphic.append(svg('path', { d }));
    for (const [cx, cy, r] of art.circles || []) graphic.append(svg('circle', { cx, cy, r }));
  }
  const el = document.createElement('span');
  el.className = `avatar ${size}`.trim();
  el.style.setProperty('--avatar-bg', art.bg);
  if (label) {
    el.setAttribute('role', 'img');
    el.setAttribute('aria-label', label);
  }
  el.append(graphic);
  return el;
}
