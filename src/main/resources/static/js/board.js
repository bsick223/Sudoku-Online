// The Sudoku board, the opponent minimap, and small SVG previews.
import { h, svg } from './dom.js';
import { peersOf } from './game-state.js';

/**
 * Creates the 9x9 board. Cells are created once; update() only touches what changed.
 * onSelect(index) is called when the player taps or clicks a cell.
 */
export function createBoard(onSelect) {
  const el = h('div', { class: 'board', role: 'grid', 'aria-label': 'Sudoku board', 'aria-rowcount': 9, 'aria-colcount': 9 });
  const cells = [];
  for (let i = 0; i < 81; i++) {
    const row = Math.floor(i / 9);
    const col = i % 9;
    const classes = ['cell'];
    if (col === 2 || col === 5) classes.push('br');
    if (row === 2 || row === 5) classes.push('bb');
    const cell = h('button', {
      class: classes.join(' '), type: 'button', role: 'gridcell', tabindex: -1,
      'aria-rowindex': row + 1, 'aria-colindex': col + 1,
    });
    cell.addEventListener('pointerdown', (event) => {
      if (event.button !== 0) return;
      event.preventDefault();
      onSelect(i);
      cell.focus({ preventScroll: true });
    });
    cell.addEventListener('focus', () => onSelect(i, true));
    cells.push(cell);
    el.append(cell);
  }

  el.addEventListener('keydown', (event) => {
    if (event.key !== 'Tab' || event.ctrlKey || event.metaKey || event.altKey) return;
    const index = cells.indexOf(document.activeElement);
    if (index < 0) return;
    const next = index + (event.shiftKey ? -1 : 1);
    // Leave the grid at either end so the rest of the page stays keyboard-accessible.
    if (next < 0 || next >= cells.length) return;
    event.preventDefault();
    cells[next].focus({ preventScroll: true });
  });

  function update(game, selected, popIndex = -1) {
    const selectedValue = selected >= 0 ? game.board[selected] : 0;
    const peers = selected >= 0 ? peersOf(Math.floor(selected / 9), selected % 9) : new Set();
    for (let i = 0; i < 81; i++) {
      const cell = cells[i];
      const value = game.board[i];
      const given = game.givens[i] !== 0;
      const wrong = game.wrong.has(i);
      const owner = game.owners ? game.owners[i] : 0;
      cell.classList.toggle('mine', owner === 1);
      cell.classList.toggle('theirs', owner === 2 || (wrong && game.by && game.by[i] === 2));
      cell.classList.toggle('given', given);
      cell.classList.toggle('user', !given && value !== 0 && owner !== 2);
      cell.classList.toggle('wrong', wrong);
      cell.classList.toggle('selected', i === selected);
      cell.classList.toggle('peer', i !== selected && peers.has(i));
      cell.classList.toggle('same', i !== selected && selectedValue !== 0 && value === selectedValue);
      cell.tabIndex = i === selected || (selected < 0 && i === 0) ? 0 : -1;
      const notes = value === 0 ? game.notes[i] : 0;
      const key = value ? `v${value}` : notes ? `n${notes}` : '';
      if (cell.dataset.key !== key) {
        cell.dataset.key = key;
        cell.replaceChildren();
        if (value) {
          cell.textContent = String(value);
        } else if (notes) {
          const grid = h('span', { class: 'notes', 'aria-hidden': 'true' });
          for (let d = 1; d <= 9; d++) grid.append(h('span', null, notes & (1 << d) ? String(d) : ''));
          cell.append(grid);
        }
      }
      if (i === popIndex) {
        cell.classList.remove('pop');
        void cell.offsetWidth; // restart the animation
        cell.classList.add('pop');
      }
      const row = Math.floor(i / 9) + 1;
      const col = (i % 9) + 1;
      let label = `Row ${row}, column ${col}: `;
      if (value) label += `${value}${given ? ' (starting number)' : ''}${owner === 1 ? ' (claimed by you)' : ''}${owner === 2 ? ' (claimed by your opponent)' : ''}${wrong ? `, incorrect${game.by && game.by[i] === 2 ? ' (entered by your opponent)' : ''}` : ''}`;
      else label += notes ? `empty, notes ${[1, 2, 3, 4, 5, 6, 7, 8, 9].filter((d) => notes & (1 << d)).join(' ')}` : 'empty';
      cell.setAttribute('aria-label', label);
    }
  }

  return { el, cells, update };
}

/**
 * The opponent preview: a 3x3 outline where completed boxes are filled and completed rows and
 * columns are drawn as bands. It never shows the opponent's numbers.
 */
export function minimap(progress, label = 'Opponent progress') {
  const map = svg('svg', { viewBox: '0 0 90 90', class: 'minimap', role: 'img', 'aria-label': label });
  map.append(svg('rect', { x: 0, y: 0, width: 90, height: 90, class: 'box' }));
  const p = progress || { rows: 0, cols: 0, boxes: 0 };
  for (let b = 0; b < 9; b++) {
    if (p.boxes & (1 << b)) map.append(svg('rect', { x: (b % 3) * 30, y: Math.floor(b / 3) * 30, width: 30, height: 30, class: 'done' }));
  }
  for (let r = 0; r < 9; r++) {
    if (p.rows & (1 << r)) map.append(svg('rect', { x: 0, y: r * 10 + 2.5, width: 90, height: 5, class: 'done' }));
  }
  for (let c = 0; c < 9; c++) {
    if (p.cols & (1 << c)) map.append(svg('rect', { x: c * 10 + 2.5, y: 0, width: 5, height: 90, class: 'done' }));
  }
  map.append(svg('path', { d: 'M30 0V90M60 0V90M0 30H90M0 60H90', class: 'grid' }));
  map.append(svg('rect', { x: 0.7, y: 0.7, width: 88.6, height: 88.6, class: 'grid' }));
  return map;
}

/**
 * A preview of the opponent's board: starting numbers, and which cells they have filled (shaded) or
 * got wrong (red). cells is 81 characters: 'g' starting number, '1' correct, '2' wrong, '0' empty.
 * Their own numbers are never shown.
 */
export function previewGrid(cells, givens, label = "Preview of your opponent's board") {
  const map = svg('svg', { viewBox: '0 0 90 90', class: 'preview-grid', role: 'img', 'aria-label': label });
  map.append(svg('rect', { x: 0, y: 0, width: 90, height: 90, class: 'bg' }));
  for (let i = 0; i < 81; i++) {
    const x = (i % 9) * 10;
    const y = Math.floor(i / 9) * 10;
    const kind = cells[i];
    if (kind === '1' || kind === '2') {
      map.append(svg('rect', { x: x + 1, y: y + 1, width: 8, height: 8, rx: 1.5, class: kind === '1' ? 'filled' : 'wrong' }));
    } else if (kind === 'g') {
      const t = svg('text', { x: x + 5, y: y + 7.6, 'text-anchor': 'middle', class: 'given' });
      t.textContent = String(givens[i]);
      map.append(t);
    }
  }
  let lines = '';
  for (let k = 1; k < 9; k++) if (k % 3) lines += `M${k * 10} 0V90M0 ${k * 10}H90`;
  map.append(svg('path', { d: lines, class: 'thin' }));
  map.append(svg('path', { d: 'M30 0V90M60 0V90M0 30H90M0 60H90', class: 'grid' }));
  map.append(svg('rect', { x: 0.7, y: 0.7, width: 88.6, height: 88.6, class: 'grid' }));
  return map;
}

/** Difficulty icon: a 3x3 grid with 3 (easy), 6 (medium) or 9 (hard) shaded squares. */
export function difficultyIcon(level) {
  const shaded = { easy: 3, medium: 6, hard: 9 }[level] || 3;
  const order = [0, 1, 3, 2, 4, 6, 5, 7, 8];
  const icon = svg('svg', { viewBox: '0 0 62 62', class: 'mini', 'aria-hidden': 'true' });
  for (let i = 0; i < 9; i++) {
    const filled = order.indexOf(i) < shaded;
    icon.append(svg('rect', { x: 1 + (i % 3) * 20, y: 1 + Math.floor(i / 3) * 20, width: 20, height: 20, class: filled ? 'cell fill' : 'cell' }));
  }
  return icon;
}

const SAMPLE = '530070000600195000098000060800060003400803001700020006060000280000419005000080079';
const THEME_COLORS = {
  light: { bg: '#ffffff', thin: '#c4c5d0', thick: '#36385f', text: '#36385f' },
  paper: { bg: '#f6f0e6', thin: '#d8ccb8', thick: '#4a3c2c', text: '#3b3024' },
  dark: { bg: '#282a43', thin: '#484a66', thick: '#9da1c9', text: '#eceef9' },
};

/** A small picture of a board in a theme, with the center cell selected in the accent color. */
export function themePreview(theme, accent) {
  const c = THEME_COLORS[theme] || THEME_COLORS.light;
  const pic = svg('svg', { viewBox: '0 0 182 182', class: 'preview', role: 'img', 'aria-label': `${theme} board preview` });
  pic.append(svg('rect', { x: 1, y: 1, width: 180, height: 180, fill: c.bg }));
  pic.append(svg('rect', { x: 81, y: 81, width: 20, height: 20, fill: accent }));
  let lines = '';
  for (let i = 1; i < 9; i++) if (i % 3) lines += `M${1 + i * 20} 1V181M1 ${1 + i * 20}H181`;
  pic.append(svg('path', { d: lines, stroke: c.thin, 'stroke-width': 1, fill: 'none' }));
  pic.append(svg('path', { d: 'M61 1V181M121 1V181M1 61H181M1 121H181', stroke: c.thick, 'stroke-width': 2, fill: 'none' }));
  pic.append(svg('rect', { x: 1, y: 1, width: 180, height: 180, stroke: c.thick, 'stroke-width': 2, fill: 'none' }));
  for (let i = 0; i < 81; i++) {
    const digit = SAMPLE[i];
    if (digit === '0') continue;
    const center = i === 40;
    const t = svg('text', {
      x: 11 + (i % 9) * 20, y: 16 + Math.floor(i / 9) * 20, 'text-anchor': 'middle',
      'font-size': 12, 'font-family': 'Figtree, sans-serif', 'font-weight': center ? 700 : 500,
      fill: center ? '#ffffff' : c.text,
    });
    t.textContent = digit;
    pic.append(t);
  }
  return pic;
}
