'use strict';
(() => { // keeps these names to this file
const { SIZE, canvas } = media;
const $ = id => document.getElementById(id);
const newId = () => crypto.randomUUID?.() || `${Date.now()}-${Math.random()}`; // older or non-https pages lack randomUUID
const clamp = (n, a, b) => Math.min(b, Math.max(a, n));
const stage = $('stage'), g = stage.getContext('2d');

// Set only inside the iPhone app, which shows this same editor (see EditorController.swift).
const phoneApp = globalThis.webkit?.messageHandlers?.pocket;
const base64 = blob => new Promise((yes, no) => {
  const r = new FileReader();
  r.onload = () => yes(r.result.slice(r.result.indexOf(',') + 1));
  r.onerror = () => no(r.error);
  r.readAsDataURL(blob);
});

// ---------- state ----------
const BLANK = { crop: { x: 0, y: 0, w: 1, h: 1 }, line: null, bg: 0, round: 0, border: 0, borderInk: '#ffffff',
  turn: 0, flip: false, from: 0, last: 3, texts: [] };
let src = null, edit = structuredClone(BLANK), past = [], future = [], chosen = 0, tab = 'crop';
let queue = [], example = true, dirty = true, drawing = null, fresh = false;
let packs = [], current = 0;

// ---------- pages ----------
const PAGES = { tiktok: 'get', edit: 'edit', pack: 'tray' };
let page = 'edit';
function go(name) {
  page = name;
  for (const n in PAGES) {
    $(PAGES[n]).hidden = n !== name;
    if (n === name) $('go-' + n).setAttribute('aria-current', 'page'); else $('go-' + n).removeAttribute('aria-current');
  }
  $('undo').hidden = $('redo').hidden = name !== 'edit' || !src;
  if (src?.kind === 'video' && name !== 'edit') src.video.pause();
  dirty = true;
}
for (const n in PAGES) $('go-' + n).onclick = () => go(n);

/** Call before a change. Dragging a slider makes one undo step, not hundreds. */
let lastMark = '';
function mark(kind = '') {
  if (kind && kind === lastMark) return;
  lastMark = kind;
  past.push(JSON.stringify(edit));
  if (past.length > 60) past.shift();
  future = [];
}
function step(from, to) {
  if (!from.length) return;
  to.push(JSON.stringify(edit));
  edit = JSON.parse(from.pop());
  lastMark = '';
  chosen = clamp(chosen, 0, Math.max(0, edit.texts.length - 1));
  show();
}

// ---------- drawing ----------
let accent = '#1f5fd6'; // the theme colour, for handles and guides
const FONTS = { bold: '800 {}px Inter, system-ui, sans-serif', comic: '700 {}px "Comic Sans MS", "Chalkboard SE", "Comic Neue", cursive',
  tall: '700 {}px Impact, "Arial Narrow", sans-serif', serif: '700 {}px Georgia, "Times New Roman", serif' };

function turned() {
  return edit.turn % 2 ? [src.h, src.w] : [src.w, src.h];
}

/** The part of the picture inside box (fractions of the turned picture), scaled to w x h. */
function piece(image, box, w, h) {
  const c = canvas(w, h), p = c.getContext('2d', { willReadFrequently: true }), [tw, th] = turned();
  p.scale(c.width / (box.w * tw), c.height / (box.h * th));
  p.translate(tw / 2 - box.x * tw, th / 2 - box.y * th);
  p.rotate(edit.turn * Math.PI / 2);
  if (edit.flip) p.scale(edit.turn % 2 ? 1 : -1, edit.turn % 2 ? -1 : 1);
  p.imageSmoothingQuality = 'high';
  p.drawImage(image, -src.w / 2, -src.h / 2, src.w, src.h);
  p.resetTransform(); // whoever draws on this next works in plain pixels
  return c;
}

/** Clears pixels joined to the edges that are close to the corner colours. */
function removeBackground(c, strength) {
  const p = c.getContext('2d', { willReadFrequently: true }), w = c.width, h = c.height, img = p.getImageData(0, 0, w, h);
  const d = img.data, seen = new Uint8Array(w * h), stack = [], limit = (strength * 2.4) ** 2;
  const keys = [0, w - 1, (h - 1) * w, h * w - 1].map(i => [d[i * 4], d[i * 4 + 1], d[i * 4 + 2]]);
  const visit = i => {
    if (seen[i]) return;
    const o = i * 4;
    if (d[o + 3] < 20 || keys.some(k => (d[o] - k[0]) ** 2 + (d[o + 1] - k[1]) ** 2 + (d[o + 2] - k[2]) ** 2 <= limit)) {
      seen[i] = 1;
      stack.push(i);
    }
  };
  for (let x = 0; x < w; x++) { visit(x); visit((h - 1) * w + x); }
  for (let y = 0; y < h; y++) { visit(y * w); visit(y * w + w - 1); }
  while (stack.length) {
    const i = stack.pop(), x = i % w;
    d[i * 4 + 3] = 0;
    if (x) visit(i - 1);
    if (x < w - 1) visit(i + 1);
    if (i >= w) visit(i - w);
    if (i < w * (h - 1)) visit(i + w);
  }
  p.putImageData(img, 0, 0);
}

/** The finished 512 x 512 sticker for one frame. */
function sticker(image) {
  const [tw, th] = turned(), b = edit.crop, room = SIZE - 2 * (16 + edit.border);
  const k = room / Math.max(b.w * tw, b.h * th), w = b.w * tw * k, h = b.h * th * k;
  const cut = piece(image, b, w, h), p = cut.getContext('2d');
  if (edit.bg) removeBackground(cut, edit.bg);
  p.globalCompositeOperation = 'destination-in';
  if (edit.line) {
    p.beginPath();
    for (const [x, y] of edit.line) p.lineTo((x - b.x) / b.w * cut.width, (y - b.y) / b.h * cut.height);
    p.fill();
  }
  if (edit.round) {
    p.beginPath();
    p.roundRect(0, 0, cut.width, cut.height, Math.min(cut.width, cut.height) / 2 * edit.round / 100);
    p.fill();
  }
  const out = canvas(SIZE, SIZE), o = out.getContext('2d', { willReadFrequently: true });
  const x = (SIZE - cut.width) / 2, y = (SIZE - cut.height) / 2;
  if (edit.border) {
    const flat = canvas(cut.width, cut.height), f = flat.getContext('2d');
    f.drawImage(cut, 0, 0);
    f.globalCompositeOperation = 'source-in';
    f.fillStyle = edit.borderInk;
    f.fillRect(0, 0, flat.width, flat.height);
    for (const r of [edit.border, edit.border / 2])
      for (let a = 0; a < 40; a++) o.drawImage(flat, x + r * Math.cos(a * Math.PI / 20), y + r * Math.sin(a * Math.PI / 20));
  }
  o.drawImage(cut, x, y);
  for (const t of edit.texts) word(o, t);
  return out;
}

function word(o, t) {
  if (!t.words) return;
  o.save();
  o.translate(t.x, t.y);
  o.rotate(t.tilt * Math.PI / 180);
  o.font = FONTS[t.font].replace('{}', t.size);
  const wide = o.measureText(t.words).width;
  if (wide > 490) o.scale(490 / wide, 490 / wide);
  o.textAlign = 'center';
  o.textBaseline = 'middle';
  o.lineJoin = 'round';
  o.lineWidth = t.size * 0.22;
  o.strokeStyle = t.edge;
  o.fillStyle = t.ink;
  o.strokeText(t.words, 0, 0);
  o.fillText(t.words, 0, 0);
  o.restore();
}
function wordSize(t) {
  g.save();
  g.font = FONTS[t.font].replace('{}', t.size);
  const w = Math.min(490, g.measureText(t.words || ' ').width);
  g.restore();
  return [w / 2 + 14, t.size * 0.62];
}

// Where the whole picture sits on the 1024 canvas in Crop and Cut out.
function frame() {
  const [w, h] = turned(), k = 940 / Math.max(w, h);
  return { x: 512 - w * k / 2, y: 512 - h * k / 2, w: w * k, h: h * k };
}
const range = () => src?.kind === 'video' ? [edit.from, Math.min(src.ms / 1000, edit.from + edit.last)] : [0, 0];

function frameNow(time) {
  if (src.kind === 'video') return src.video;
  if (src.kind === 'still') return src.frames[0].image;
  let t = time % src.ms;
  for (const f of src.frames) if ((t -= f.ms) < 0) return f.image;
  return src.frames[0].image;
}

let playing = true, lastImage = null;
function paint(time) {
  requestAnimationFrame(paint);
  if (!src || busy || page !== 'edit') return;
  if (src.kind === 'video' && !src.video.seeking) {
    const [a, b] = range(), v = src.video;
    if (v.currentTime >= b - 0.03 || v.currentTime < a - 0.2 || v.ended) v.currentTime = a;
    if (v.paused && playing) v.play().catch(() => { playing = false; });
  }
  const image = frameNow(time);
  if (!dirty && src.kind !== 'video' && image === lastImage) return;
  if (src.kind === 'video' && src.video.readyState < 2) return;
  dirty = false;
  lastImage = image;
  g.clearRect(0, 0, 1024, 1024);
  if (tab === 'crop' || tab === 'cut') flatView(image);
  else {
    g.drawImage(sticker(image), 0, 0, 1024, 1024);
    const t = edit.texts[chosen];
    if (tab === 'text' && t) {
      const [w, h] = wordSize(t);
      g.save();
      g.translate(t.x * 2, t.y * 2);
      g.rotate(t.tilt * Math.PI / 180);
      g.setLineDash([14, 10]);
      g.lineWidth = 4;
      g.strokeStyle = accent;
      g.strokeRect(-w * 2, -h * 2, w * 4, h * 4);
      g.restore();
    }
  }
}

function flatView(image) {
  const f = frame(), whole = { x: 0, y: 0, w: 1, h: 1 };
  g.drawImage(piece(image, whole, f.w, f.h), f.x, f.y);
  if (tab === 'crop') {
    const b = { x: f.x + edit.crop.x * f.w, y: f.y + edit.crop.y * f.h, w: edit.crop.w * f.w, h: edit.crop.h * f.h };
    g.fillStyle = '#16181da6';
    g.beginPath();
    g.rect(f.x, f.y, f.w, f.h);
    g.rect(b.x, b.y, b.w, b.h);
    g.fill('evenodd');
    g.strokeStyle = '#fff';
    g.lineWidth = 5;
    g.strokeRect(b.x, b.y, b.w, b.h);
    g.fillStyle = accent;
    for (const [x, y] of corners(b)) {
      g.beginPath();
      g.arc(x, y, 20, 0, 7);
      g.fill();
      g.stroke();
    }
    return;
  }
  const line = drawing || edit.line;
  if (!line?.length) return;
  g.beginPath();
  for (const [x, y] of line) g.lineTo(f.x + x * f.w, f.y + y * f.h);
  if (!drawing) {
    g.closePath();
    g.save();
    g.rect(f.x, f.y, f.w, f.h);
    g.fillStyle = '#16181da6';
    g.fill('evenodd');
    g.restore();
    g.beginPath();
    for (const [x, y] of line) g.lineTo(f.x + x * f.w, f.y + y * f.h);
    g.closePath();
  }
  g.lineJoin = 'round';
  g.lineWidth = 12;
  g.strokeStyle = '#fff';
  g.stroke();
  g.lineWidth = 6;
  g.strokeStyle = accent;
  g.stroke();
}
const corners = b => [[b.x, b.y], [b.x + b.w, b.y], [b.x, b.y + b.h], [b.x + b.w, b.y + b.h]];

// ---------- touching the stage ----------
let drag = null;
const at = e => {
  const r = stage.getBoundingClientRect();
  return [(e.clientX - r.left) / r.width * 1024, (e.clientY - r.top) / r.height * 1024];
};
const part = (x, y) => {
  const f = frame();
  return [clamp((x - f.x) / f.w, 0, 1), clamp((y - f.y) / f.h, 0, 1)];
};

stage.addEventListener('pointerdown', e => {
  if (!src || drag) return;
  const [x, y] = at(e);
  if (tab === 'crop') {
    const f = frame(), c = edit.crop, box = { x: f.x + c.x * f.w, y: f.y + c.y * f.h, w: c.w * f.w, h: c.h * f.h };
    const far = corners(box).map(p => Math.hypot(p[0] - x, p[1] - y)), near = Math.min(...far);
    const reach = 34 * 1024 / stage.clientWidth;
    if (near < reach) drag = { corner: far.indexOf(near) };
    else if (x > box.x && x < box.x + box.w && y > box.y && y < box.y + box.h) drag = { move: part(x, y), was: { ...c } };
    else return;
    mark();
  } else if (tab === 'cut') {
    drag = {};
    drawing = [part(x, y)];
  } else {
    const hit = edit.texts.findLastIndex(t => {
      const [w, h] = wordSize(t), a = -t.tilt * Math.PI / 180, dx = x / 2 - t.x, dy = y / 2 - t.y;
      return Math.abs(dx * Math.cos(a) - dy * Math.sin(a)) < w + 8 && Math.abs(dx * Math.sin(a) + dy * Math.cos(a)) < h + 8;
    });
    if (hit < 0) return;
    chosen = hit;
    if (tab !== 'text') choose('text'); else show();
    mark();
    drag = { word: true, dx: edit.texts[hit].x - x / 2, dy: edit.texts[hit].y - y / 2 };
  }
  stage.setPointerCapture(e.pointerId);
  dirty = true;
});
stage.addEventListener('pointermove', e => {
  if (!drag) return;
  const [x, y] = at(e), [px, py] = part(x, y), c = edit.crop;
  if (drag.word) {
    const t = edit.texts[chosen];
    t.x = clamp(Math.round(x / 2 + drag.dx), 0, SIZE);
    t.y = clamp(Math.round(y / 2 + drag.dy), 0, SIZE);
  } else if (tab === 'cut') {
    const [lx, ly] = drawing[drawing.length - 1];
    if (Math.hypot(px - lx, py - ly) > 0.004) drawing.push([px, py]);
  } else if (drag.move) {
    c.x = clamp(drag.was.x + px - drag.move[0], 0, 1 - c.w);
    c.y = clamp(drag.was.y + py - drag.move[1], 0, 1 - c.h);
  } else {
    let x0 = c.x, y0 = c.y, x1 = c.x + c.w, y1 = c.y + c.h;
    if (drag.corner % 2) x1 = Math.max(px, x0 + 0.05); else x0 = Math.min(px, x1 - 0.05);
    if (drag.corner > 1) y1 = Math.max(py, y0 + 0.05); else y0 = Math.min(py, y1 - 0.05);
    edit.crop = { x: x0, y: y0, w: x1 - x0, h: y1 - y0 };
  }
  dirty = true;
});
function drop() {
  if (!drag) return;
  drag = null;
  if (drawing) {
    const line = drawing, xs = line.map(p => p[0]), ys = line.map(p => p[1]);
    drawing = null;
    const box = { x: Math.min(...xs), y: Math.min(...ys), w: Math.max(...xs) - Math.min(...xs), h: Math.max(...ys) - Math.min(...ys) };
    if (line.length > 5 && box.w > 0.04 && box.h > 0.04) {
      mark();
      edit.line = line.map(p => p.map(n => +n.toFixed(4)));
      edit.crop = box; // zoom the sticker to what was kept
      if (!edit.border) edit.border = 10;
      hint('Cut out. Draw again to redo it, or open Border to change the edge.');
    }
  }
  show();
}
stage.addEventListener('pointerup', drop);
stage.addEventListener('pointercancel', drop);
stage.addEventListener('keydown', e => {
  const d = { ArrowLeft: [-1, 0], ArrowRight: [1, 0], ArrowUp: [0, -1], ArrowDown: [0, 1] }[e.key], t = edit.texts[chosen];
  if (!d || tab !== 'text' || !t) return;
  e.preventDefault();
  mark('nudge');
  const n = e.shiftKey ? 20 : 4;
  t.x = clamp(t.x + d[0] * n, 0, SIZE);
  t.y = clamp(t.y + d[1] * n, 0, SIZE);
  dirty = true;
});

// ---------- controls ----------
const TABS = ['crop', 'cut', 'text', 'look', 'trim'];
const HINTS = { crop: 'Drag the corners around what you want.', cut: 'Draw around the part to keep.', text: 'Drag the words to move them.',
  look: 'This is how your sticker will look.', trim: 'Choose which part of the video to use.' };
function hint(s) { $('hint').textContent = s; }
function choose(name) {
  tab = name;
  lastMark = '';
  if (!example) hint(HINTS[name]);
  show();
}
for (const name of TABS) $('t-' + name).onclick = () => choose(name);
document.querySelector('[role=tablist]').addEventListener('keydown', e => {
  const d = { ArrowRight: 1, ArrowLeft: -1 }[e.key];
  if (!d) return;
  const open = TABS.filter(n => !$('t-' + n).hidden), n = open[(open.indexOf(tab) + d + open.length) % open.length];
  choose(n);
  $('t-' + n).focus();
});

/** Makes every control match the current edit. */
function show() {
  dirty = true;
  $('tools').inert = !src;
  $('edit').classList.toggle('none', !src);
  $('undo').hidden = $('redo').hidden = page !== 'edit' || !src;
  $('stage').hidden = !src;
  $('empty').hidden = !!src;
  $('t-trim').hidden = src?.kind !== 'video';
  if (tab === 'trim' && src?.kind !== 'video') tab = 'look';
  for (const n of TABS) {
    $('t-' + n).setAttribute('aria-selected', n === tab);
    $('t-' + n).tabIndex = n === tab ? 0 : -1;
    $('p-' + n).hidden = n !== tab;
  }
  $('undo').disabled = !past.length;
  $('redo').disabled = !future.length;
  $('uncut').disabled = !edit.line;
  $('bg').value = edit.bg;
  $('border').value = edit.border;
  $('border-ink').value = edit.borderInk;
  $('round').value = edit.round;
  $('from').value = edit.from;
  $('last').value = edit.last;
  const t = edit.texts[chosen];
  if ($('words-in').value !== (t?.words ?? '')) $('words-in').value = t?.words ?? '';
  for (const id of ['size', 'tilt', 'font', 'ink', 'edge', 'del-text', 'add-text']) $(id).disabled = !t;
  if (t) for (const id of ['size', 'tilt', 'font', 'ink', 'edge']) $(id).value = t[id];
  $('words').replaceChildren(...(edit.texts.length > 1 ? edit.texts : []).map((w, i) => {
    const li = document.createElement('li'), b = document.createElement('button');
    b.textContent = w.words || 'Empty text';
    b.setAttribute('aria-pressed', i === chosen);
    b.onclick = () => { chosen = i; show(); };
    li.append(b);
    return li;
  }));
  $('bg-o').value = edit.bg ? edit.bg + '%' : 'Off';
  $('border-o').value = edit.border ? edit.border : 'None';
  $('round-o').value = edit.round ? edit.round + '%' : 'Off';
  $('size-o').value = t ? t.size : '';
  $('tilt-o').value = t ? t.tilt + '°' : '';
  $('from-o').value = edit.from.toFixed(1) + ' s';
  $('last-o').value = Math.min(edit.last, (src?.ms || 0) / 1000 - edit.from).toFixed(1) + ' s';
  $('skip').hidden = !queue.length;
  $('all').hidden = !queue.length;
  $('all').textContent = `Save all ${queue.length + 1} as they are`;
  $('keep').textContent = queue.length ? `Save and open the next (${queue.length} left)` : 'Save to pack';
}

const slide = (id, key, after) => $(id).addEventListener('input', () => {
  mark(id);
  edit[key] = $(id).type === 'range' ? +$(id).value : $(id).value;
  after?.();
  show();
});
slide('bg', 'bg');
slide('border', 'border');
slide('border-ink', 'borderInk');
slide('round', 'round');
slide('from', 'from', () => { if (src.video) src.video.currentTime = edit.from; });
slide('last', 'last');
for (const id of ['size', 'tilt', 'font', 'ink', 'edge']) $(id).addEventListener('input', () => {
  const t = edit.texts[chosen];
  if (!t) return;
  mark(id);
  t[id] = $(id).type === 'range' ? +$(id).value : $(id).value;
  show();
});
document.addEventListener('change', () => { lastMark = ''; });

function newText(words) {
  const n = edit.texts.length;
  edit.texts.push({ words, x: 256, y: n % 2 ? 80 : 432, size: 72, tilt: 0, font: 'bold', ink: '#ffffff', edge: '#16181d' });
  chosen = n;
}
$('words-in').addEventListener('input', () => {
  mark('words');
  const words = $('words-in').value;
  if (edit.texts[chosen]) edit.texts[chosen].words = words; else newText(words);
  show();
});
$('add-text').onclick = () => { mark(); newText(''); show(); $('words-in').focus(); };
$('del-text').onclick = () => { mark(); edit.texts.splice(chosen, 1); chosen = Math.max(0, chosen - 1); show(); };
$('uncut').onclick = () => { mark(); edit.line = null; edit.crop = { ...BLANK.crop }; show(); };
$('full').onclick = () => { mark(); edit.crop = { ...BLANK.crop }; edit.line = null; show(); };
$('square').onclick = () => {
  mark();
  const [w, h] = turned(), s = Math.min(w, h);
  edit.crop = { x: (1 - s / w) / 2, y: (1 - s / h) / 2, w: s / w, h: s / h };
  edit.line = null;
  show();
};
$('turn').onclick = () => {
  mark();
  const spin = ([x, y]) => [1 - y, x], c = edit.crop;
  edit.crop = { x: 1 - c.y - c.h, y: c.x, w: c.h, h: c.w };
  edit.line = edit.line?.map(spin) ?? null;
  edit.turn = (edit.turn + 1) % 4;
  show();
};
$('flip').onclick = () => {
  mark();
  edit.crop.x = 1 - edit.crop.x - edit.crop.w;
  edit.line = edit.line?.map(([x, y]) => [1 - x, y]) ?? null;
  edit.flip = !edit.flip;
  show();
};
$('undo').onclick = () => step(past, future);
$('redo').onclick = () => step(future, past);
addEventListener('keydown', e => {
  if (!(e.ctrlKey || e.metaKey) || /^(text)$/.test(e.target.type) || document.querySelector('dialog[open]')) return;
  const k = e.key.toLowerCase();
  if (k !== 'z' && k !== 'y') return;
  e.preventDefault();
  if (k === 'y' || e.shiftKey) step(future, past); else step(past, future);
});

// ---------- dialogs ----------
for (const d of document.querySelectorAll('dialog')) d.addEventListener('click', e => {
  if (e.target.closest('[data-close]') || e.target === d && d.id !== 'busy') d.close();
});
function say(title, words) {
  $('say-h').textContent = title;
  $('say-p').textContent = words;
  if (!$('say').open) $('say').showModal();
}
function sure(question, then) {
  $('sure-h').textContent = question;
  $('yes').onclick = () => { $('sure').close(); then(); };
  $('sure').showModal();
}

// ---------- opening files ----------
let opening = false;
async function take(files) {
  files = [...files].filter(Boolean);
  if (!files.length || busy) return;
  queue.push(...files);
  if (opening) return show();
  if (example || !fresh) await next();
  else { go('edit'); show(); }
}
/** quiet opens the file without switching to the Edit page. */
async function next(quiet) {
  opening = true;
  try {
    while (queue.length) {
      const file = queue.shift();
      hint('Opening ' + (file.name || 'your picture') + '…');
      try {
        const opened = await media.open(file);
        load(opened);
        example = false;
        fresh = true;
        choose(opened.kind === 'video' ? 'trim' : 'crop');
        if (!quiet) go('edit');
        return;
      } catch (e) {
        say("That file didn't open", e.message);
      }
    }
    fresh = false;
    hint('Open another photo, GIF or video when you like.');
    show();
  } finally {
    opening = false;
  }
}
/** whole keeps all of a video, up to 10 seconds, instead of starting with 3. */
function load(opened, whole) {
  if (src?.url) { src.video.pause(); src.video.removeAttribute('src'); URL.revokeObjectURL(src.url); }
  src = opened;
  edit = structuredClone(BLANK);
  past = [];
  future = [];
  chosen = 0;
  playing = true;
  if (src.kind === 'video') {
    const s = src.ms / 1000;
    $('from').max = Math.max(0, s - 0.5).toFixed(1);
    $('last').max = clamp(s, 0.5, 10).toFixed(1);
    edit.last = Math.min(whole ? 10 : 3, +$('last').max);
  }
}
$('open2').onclick = $('open').onclick = () => $('file').click();
$('file').onchange = e => { take(e.target.files); e.target.value = ''; };
addEventListener('paste', e => take([...e.clipboardData.files]));
let over = 0;
addEventListener('dragenter', e => { e.preventDefault(); over++; $('desk').classList.add('drop'); });
addEventListener('dragleave', () => { if (--over <= 0) { over = 0; $('desk').classList.remove('drop'); } });
addEventListener('dragover', e => e.preventDefault());
addEventListener('drop', e => { e.preventDefault(); over = 0; $('desk').classList.remove('drop'); take(e.dataTransfer.files); });

// ---------- saving a sticker ----------
let busy = false, cancelled = false;
const breathe = () => new Promise(r => setTimeout(r));
const pack = () => packs[current];

async function finished(progress) {
  if (src.kind === 'still') return media.stillSticker(sticker(src.frames[0].image));
  const frames = [], cancel = () => { if (cancelled) throw new Error('cancelled'); };
  if (src.kind === 'video') {
    const [a, b] = range(), n = clamp(Math.round((b - a) * 10), 2, media.MAX_FRAMES);
    src.video.pause();
    for (let i = 0; i < n; i++) {
      await media.seek(src.video, a + (b - a) * i / n);
      frames.push({ canvas: sticker(src.video), ms: Math.round((b - a) * 1000 / n) });
      progress(0.6 * (i + 1) / n);
      cancel();
    }
  } else {
    // At most 80 pictures: long GIFs keep their timing but show fewer of them.
    const every = Math.ceil(src.frames.length / media.MAX_FRAMES);
    for (let i = 0; i < src.frames.length; i += every) {
      const ms = src.frames.slice(i, i + every).reduce((n, f) => n + f.ms, 0);
      frames.push({ canvas: sticker(src.frames[i].image), ms });
      progress(0.6 * i / src.frames.length);
      await breathe();
      cancel();
    }
  }
  return media.movingSticker(frames, p => { progress(0.6 + 0.4 * p); cancel(); });
}

const full = () => {
  if (pack().stickers.length < 30) return false;
  say('This pack is full', 'WhatsApp packs hold 30 stickers. Start a new one from Pack options.');
  return true;
};
function begin(title) {
  busy = true;
  cancelled = false;
  $('bar').value = 0;
  $('busy-h').textContent = title;
}
async function add(progress) {
  await document.fonts.ready;
  const bytes = await finished(progress);
  pack().stickers.push({ id: newId(), moving: src.kind !== 'still', blob: new Blob([bytes], { type: 'image/webp' }) });
  fresh = false;
  remember();
  tray();
}
$('keep').onclick = async () => {
  if (busy || opening || full()) return;
  begin('Making your sticker');
  if (src.kind !== 'still') $('busy').showModal();
  try {
    await add(p => { $('bar').value = p; });
    hint('Saved to ' + pack().name + '.');
    $('busy').close();
    busy = false;
    if (queue.length) await next();
  } catch (e) {
    $('busy').close();
    if (e.message !== 'cancelled') say("That didn't save", e.message);
  } finally {
    busy = false;
    dirty = true;
  }
};
/** Saves the open sticker and everything waiting, with no more editing. */
$('all').onclick = async () => {
  if (busy || opening || full()) return;
  const total = queue.length + 1;
  let done = 0, failed = 0;
  begin(`Making ${total} stickers`);
  $('busy').showModal();
  const progress = p => { $('bar').value = (done + failed + p) / total; };
  try {
    for (let first = true; first || queue.length; first = false) {
      if (pack().stickers.length >= 30 || cancelled) break;
      try {
        if (!first) load(await media.open(queue.shift()), true);
        await add(progress);
        done++;
      } catch (e) {
        if (e.message === 'cancelled') break;
        failed++;
      }
    }
  } finally {
    $('busy').close();
    busy = false;
    show();
  }
  const left = queue.length;
  hint(`Saved ${done} to ${pack().name}.`);
  if (failed || left) say(`Saved ${done} of ${total}`, (failed ? `${failed} couldn't be read. ` : '')
    + (left ? `${left} are still waiting` + (pack().stickers.length >= 30 ? ' because this pack is full. Start a new pack, then carry on.' : '.') : ''));
  if (!left) go('pack');
  else if (!fresh) await next();
};
/** Stickers picked on TikTok are finished already, so they go straight into the pack. */
async function takeReady(files) {
  await loaded; // saved packs first, or they would be replaced
  if (fresh || busy || opening || pack().stickers.length >= 30) return take(files); // don't disturb unsaved work
  queue.push(...files);
  await next(true);
  if (!fresh) return;
  if (src.kind === 'video') edit.last = Math.min(10, +$('last').max);
  await $('all').onclick();
}
$('stop').onclick = () => { cancelled = true; };
$('busy').addEventListener('cancel', e => { e.preventDefault(); cancelled = true; });
$('skip').onclick = () => { if (!opening) next(); };

// ---------- packs ----------
const freshPack = name => ({ id: newId(), name, stickers: [] });
function store(mode, work) {
  return new Promise((yes, no) => {
    const o = indexedDB.open('sticker-pocket', 1);
    o.onupgradeneeded = () => o.result.createObjectStore('kv');
    o.onerror = () => no(o.error);
    o.onsuccess = () => {
      const t = o.result.transaction('kv', mode), r = work(t.objectStore('kv'));
      t.oncomplete = () => { o.result.close(); yes(r.result); };
      t.onabort = t.onerror = () => { o.result.close(); no(t.error); };
    };
  });
}
const bytesOf = new WeakMap(); // Safari can refuse to store Blobs, so packs are stored as plain bytes
async function plain(s) {
  if (!bytesOf.has(s.blob)) bytesOf.set(s.blob, await s.blob.arrayBuffer());
  return { id: s.id, moving: s.moving, bytes: bytesOf.get(s.blob) };
}
let warned = false, turn = 0;
async function remember() {
  const mine = ++turn;
  try {
    const all = [];
    for (const p of packs) all.push({ ...p, stickers: await Promise.all(p.stickers.map(plain)) });
    if (mine !== turn) return; // something newer is being saved
    await store('readwrite', s => s.put({ packs: all, current }, 'all'));
  } catch {
    if (!warned) say("This browser isn't keeping packs", 'Your stickers will be lost when you close the page, so download the pack before you go.');
    warned = true;
  }
}
const urls = new Map();
function url(s) {
  if (!urls.has(s.id)) urls.set(s.id, URL.createObjectURL(s.blob));
  return urls.get(s.id);
}
function forget(s) {
  if (urls.has(s.id)) URL.revokeObjectURL(urls.get(s.id));
  urls.delete(s.id);
}

function tray() {
  const p = pack(), n = p.stickers.length;
  $('pack-title').textContent = p.name;
  $('pack-title').hidden = packs.length > 1;
  $('packs').hidden = packs.length < 2;
  $('packs').replaceChildren(...packs.map((q, i) => new Option(q.name, i, false, i === current)));
  $('count').textContent = n < 3 ? `${n} saved, needs 3` : `${n} of 30`;
  $('export').disabled = !n;
  $('none').hidden = n > 0;
  $('badge').hidden = !n;
  $('badge').textContent = n;
  const items = p.stickers.map((s, i) => {
    const li = document.createElement('li'), b = document.createElement('button'), img = new Image();
    img.src = url(s);
    img.alt = '';
    b.setAttribute('aria-label', `${s.moving ? 'Moving sticker' : 'Sticker'} ${i + 1}`);
    b.append(img);
    b.onclick = () => look(s, i);
    li.append(b);
    return li;
  });
  for (let i = n; i < 3; i++) {
    const li = document.createElement('li');
    li.className = 'slot';
    li.setAttribute('aria-hidden', 'true');
    items.push(li);
  }
  $('grid').replaceChildren(...items);
  fitGrid();
}
/** Picks the biggest size at which the whole pack fits on the page. */
function fitGrid() {
  const { clientWidth: w, clientHeight: h, children: { length: n } } = $('grid');
  if (!w || !h) return;
  let size = 0, cols = 1;
  for (let c = 1; c <= Math.max(n, 3); c++) {
    const s = Math.min(150, (w - 8 * (c - 1)) / c, (h - 8 * (Math.ceil(n / c) - 1)) / Math.ceil(n / c));
    if (s >= size) { size = s; cols = c; }
  }
  if (size < 44) { size = 64; cols = Math.floor((w + 8) / 72); } // too small to tap, so let it scroll
  $('grid').style.gridTemplateColumns = `repeat(${cols},${Math.floor(size)}px)`;
}
new ResizeObserver(fitGrid).observe($('grid'));
$('more').onclick = () => go('edit');

const safe = s => s.normalize('NFC').replace(/[^\p{L}\p{N} _-]/gu, '').trim().slice(0, 60) || 'Stickers';
function look(s, i) {
  const file = `${safe(pack().name)} ${i + 1}.webp`;
  $('big').src = url(s);
  $('about').textContent = `${s.moving ? 'Moving' : 'Still'}, ${Math.ceil(s.blob.size / 1000)} KB, ready for WhatsApp`;
  $('one').onclick = () => save(file, s.blob);
  const f = new File([s.blob], file, { type: 'image/webp' });
  $('share').hidden = !!window.claude || !!phoneApp || !navigator.canShare?.({ files: [f] });
  $('share').onclick = () => navigator.share({ files: [f] }).catch(() => {});
  $('remove').onclick = () => {
    pack().stickers.splice(pack().stickers.indexOf(s), 1);
    forget(s);
    $('look').close();
    remember();
    tray();
  };
  $('look').showModal();
}

/** Saves a file. Resolves true if it was handed over. */
async function save(filename, blob) {
  if (phoneApp) {
    phoneApp.postMessage({ type: 'save', name: filename, data: await base64(blob) });
    return true;
  }
  if (window.claude?.use) {
    const downloads = await window.claude.use('downloads');
    if (!downloads) { say("Downloads aren't available here", 'Open this page in a browser on your computer or phone and try again.'); return false; }
    try {
      await downloads.save({ filename, data: blob });
      return true;
    } catch (e) {
      if (e.code === 'rate_limited') say('One moment', 'Another download is still waiting for an answer. Try again shortly.');
      else if (e.code !== 'declined') say("That didn't download", 'Open this page in a browser on your computer or phone and try again.');
      return false;
    }
  }
  const a = document.createElement('a');
  a.href = URL.createObjectURL(blob);
  a.download = filename;
  a.click();
  setTimeout(() => URL.revokeObjectURL(a.href), 60000);
  return true;
}

$('export').onclick = async () => {
  const p = pack(), moving = p.stickers.some(s => s.moving), name = safe(p.name);
  if (phoneApp && p.stickers.length < 3) return say('A pack needs 3 stickers', `Add ${3 - p.stickers.length} more, then try again.`);
  $('export').disabled = true;
  try {
    const files = [];
    for (const [i, s] of p.stickers.entries()) {
      const data = moving && !s.moving ? await media.stillToMoving(s.blob) : new Uint8Array(await s.blob.arrayBuffer());
      files.push({ name: `${name}/${String(i + 1).padStart(2, '0')}.webp`, data });
    }
    const icon = canvas(96, 96), img = await createImageBitmap(p.stickers[0].blob);
    icon.getContext('2d').drawImage(img, 0, 0, 96, 96);
    const png = await new Promise(r => icon.toBlob(r, 'image/png'));
    if (phoneApp) {
      const stickers = [];
      for (const f of files) stickers.push({ image_data: await base64(new Blob([f.data])) });
      phoneApp.postMessage({ type: 'whatsapp', pack: { identifier: p.id, name, publisher: 'Sticker Pocket',
        tray_image: await base64(png), animated_sticker_pack: moving, stickers } });
      return;
    }
    files.push({ name: `${name}/pack icon.png`, data: new Uint8Array(await png.arrayBuffer()) });
    const zip = async () => { if (await save(name + '.zip', new Blob([media.zip(files)], { type: 'application/zip' })) && device !== 'apple') $('next').showModal(); };
    if (device !== 'apple' || window.claude) { await zip(); return; }
    // iPhones: WhatsApp makes stickers from Photos, so hand the pictures over instead of a ZIP.
    const pictures = [];
    for (const [i, s] of p.stickers.entries()) {
      let blob = s.blob, end = 'webp';
      if (!s.moving) {
        const c = canvas(512, 512);
        c.getContext('2d').drawImage(await createImageBitmap(s.blob), 0, 0, 512, 512);
        blob = await new Promise(r => c.toBlob(r, 'image/png'));
        end = 'png';
      }
      pictures.push(new File([blob], `${name} ${i + 1}.${end}`, { type: 'image/' + end }));
    }
    if (!navigator.canShare?.({ files: pictures })) { await zip(); return; }
    $('photos-moving').hidden = !moving;
    $('photos-zip').onclick = zip;
    $('photos-save').onclick = () => navigator.share({ files: pictures }).catch(e => {
      if (e.name !== 'AbortError') say("They didn't open", 'Try Download ZIP instead, or open a sticker and tap Share.');
    });
    $('photos').showModal();
  } catch (e) {
    say(phoneApp ? "The pack couldn't be made" : "The pack didn't download", e.message);
  } finally {
    $('export').disabled = false;
  }
};

$('photos-moving').textContent = 'Moving stickers may turn into still ones, because WhatsApp makes these from pictures.';
$('packs').onchange = () => { current = +$('packs').value; remember(); tray(); };
$('pack-menu').onclick = () => { $('pack-name').value = pack().name; $('options').showModal(); };
$('pack-name').oninput = () => { pack().name = $('pack-name').value.trim() || 'My stickers'; tray(); };
$('options').addEventListener('close', remember);
$('new-pack').onclick = () => {
  packs.push(freshPack('Pack ' + (packs.length + 1)));
  current = packs.length - 1;
  $('pack-name').value = pack().name;
  $('pack-name').select();
  tray();
};
$('del-pack').onclick = () => {
  $('options').close();
  sure(`Delete ${pack().name} and its ${pack().stickers.length} stickers?`, () => {
    packs[current].stickers.forEach(forget);
    packs.splice(current, 1);
    if (!packs.length) packs.push(freshPack('My stickers'));
    current = clamp(current, 0, packs.length - 1);
    remember();
    tray();
  });
};

// ---------- start ----------
packs = [freshPack('My stickers')];
go('edit');
show();
tray();
requestAnimationFrame(paint);
document.fonts.load('800 60px Inter').then(() => { dirty = true; }).catch(() => {});
const loaded = store('readonly', s => s.get('all')).then(saved => {
  if (!saved?.packs?.length || pack().stickers.length) return;
  packs = saved.packs.map(p => ({ ...p, stickers: p.stickers.map(({ bytes, ...s }) =>
    bytes ? { ...s, blob: new Blob([bytes], { type: 'image/webp' }) } : s) })); // older packs hold Blobs
  current = clamp(saved.current | 0, 0, packs.length - 1);
  tray();
}).catch(() => {});
if ('serviceWorker' in navigator && !window.claude && location.protocol === 'https:') navigator.serviceWorker.register('sw.js').catch(() => {});

// ---------- theme ----------
function themed() {
  accent = getComputedStyle(document.documentElement).getPropertyValue('--a').trim() || accent;
  dirty = true;
  phoneApp?.postMessage({ type: 'theme', mode: Theme.now.mode });
}
for (const input of document.querySelectorAll('.pickers input')) {
  input.checked = Theme.now[input.name] === input.value;
  input.onchange = () => { Theme.set({ [input.name]: input.value }); themed(); };
}
$('theme').onclick = () => $('themes').showModal();
themed();

// ---------- the right app for this device ----------
const ua = navigator.userAgent;
const touch = navigator.maxTouchPoints > 1, small = Math.min(screen.width, screen.height) < 900;
const device = /Android/i.test(ua) || /Linux/.test(ua) && touch && small ? 'android' // "Desktop site" on a phone says Linux
  : /iPhone|iPad|iPod/.test(ua) || /Macintosh/.test(ua) && navigator.maxTouchPoints > 1 ? 'apple' : 'laptop'; // iPads call themselves Macs
const WHY = {
  android: "Websites aren't allowed to look inside your TikTok, so our Android app does this part. Sign in to TikTok in the app, pick your stickers and send them to WhatsApp.",
  apple: "Websites aren't allowed to look inside your TikTok, but a free Safari add-on can put a Save stickers button in your TikTok chats. You set it up once.",
};
if (WHY[device]) $('get-why').textContent = WHY[device];
if (device === 'apple' && !globalThis.webkit?.messageHandlers?.pocket) $('export').textContent = 'Save pack';
for (const part of document.querySelectorAll('[data-device]')) $(part.dataset.device === device ? 'yours' : 'others').append(part);
// Inside Claude's preview the page can't hand over these files itself.
if (window.claude) for (const a of document.querySelectorAll('a.button')) {
  a.replaceWith(Object.assign(document.createElement('p'), { className: 'note', textContent: 'The download works on the live website, not in this preview.' }));
}

// ---------- TikTok: only the browser extension can read it ----------
const inExtension = !!globalThis.chrome?.runtime?.id;
$('tiktok').onclick = () => {
  if (phoneApp) phoneApp.postMessage({ type: 'tiktok' }); else open('https://www.tiktok.com/messages', '_blank');
};
$('linked').hidden = !(inExtension || phoneApp);
$('get-why').hidden = $('yours').hidden = $('else').hidden = inExtension || !!phoneApp;

// ---------- the "Save stickers" bookmark (see bookmark.js) ----------
if (!inExtension && !phoneApp && !window.claude && /^http/.test(location.protocol)) {
  const s = document.createElement('script');
  s.src = 'bookmark.js';
  s.onload = () => {
    const code = `javascript:${encodeURIComponent(`(${globalThis.stickerBookmark})(${JSON.stringify(location.origin + location.pathname)})`)}`;
    $('bm-link').href = code;
    $('bm-link').onclick = e => { e.preventDefault(); say('Drag it instead', 'Drag this button up to your bookmarks bar. Press Ctrl+Shift+B, or Cmd+Shift+B on a Mac, if you can\'t see the bar.'); };
    $('bm-copy').onclick = async () => {
      let ok = false;
      try { await navigator.clipboard.writeText(code); ok = true; } catch {
        const box = document.createElement('textarea'); // for pages without https
        box.value = code;
        $('bm').append(box);
        box.select();
        box.setSelectionRange(0, code.length);
        ok = document.execCommand('copy');
        box.remove();
      }
      $('bm-copy').textContent = ok ? 'Copied' : "That didn't copy";
      setTimeout(() => { $('bm-copy').textContent = 'Copy the bookmark code'; }, 2500);
    };
    for (const p of document.querySelectorAll('[data-bm]')) p.hidden = !p.dataset.bm.split(' ').includes(device);
    $('bm').hidden = false;
  };
  document.head.append(s);
}
/** The bookmark opens this page in a new tab and hands the stickers over. */
if (location.hash.startsWith('#from-tiktok=')) {
  const TIKTOK = 'https://www.tiktok.com', sender = window.opener;
  let urls = [], done = false;
  try { urls = JSON.parse(decodeURIComponent(location.hash.slice(13))); } catch { /* none came along */ }
  history.replaceState(null, '', location.pathname + location.search);
  urls = (Array.isArray(urls) ? urls : []).slice(0, 30).filter(u => {
    try { const x = new URL(u); return x.protocol === 'https:' && /(^|\.)(tiktokcdn[a-z-]*\.com|tiktokv\.(com|us)|ibyteimg\.com|byteimg\.com|ibytedtos\.com|byteoversea\.com|muscdn\.com|tiktok\.com|giphy\.com)$/.test(x.hostname); } catch { return false; }
  });
  go('pack');
  $('count').textContent = 'Getting your stickers from TikTok…';
  const finish = async (blobs, failed) => {
    if (done) return;
    done = true;
    tray();
    if (!blobs.length) return say("The stickers didn't come across", 'If the TikTok tab has a Save files button, tap it, then use Add files here. If not, TikTok is stopping them from being copied.');
    await takeReady(blobs.map((b, i) => new File([b], `sticker ${i + 1}`, { type: b.type })));
    if (failed && !$('say').open) say('Some are missing', `${failed} couldn't be copied from TikTok.`);
  };
  addEventListener('message', e => {
    const mine = e.origin === location.origin && e.source === window; // left by sticker-pocket.user.js
    if (!mine && (e.origin !== TIKTOK || e.source !== sender) || e.data?.stickerPocket !== 'stickers' || !Array.isArray(e.data.files)) return;
    if (!e.data.files.length) return; // fetch them below instead
    finish(e.data.files.slice(0, 30).filter(f => f.data instanceof ArrayBuffer && f.data.byteLength < 2e7 && /^(image|video)\//.test(f.type))
      .map(f => new Blob([f.data], { type: f.type })), +e.data.failed || 0);
  });
  const ask = setInterval(() => { if (done) clearInterval(ask); else sender?.postMessage({ stickerPocket: 'ready' }, TIKTOK); }, 400);
  setTimeout(async () => {
    if (done) return;
    const got = await Promise.all(urls.map(u => fetch(u, { credentials: 'omit' }).then(r => r.ok ? r.blob() : null).catch(() => null)));
    const good = got.filter(b => b && /^(image|video)\//.test(b.type));
    clearInterval(ask);
    finish(good, got.length - good.length);
  }, 5000);
}
if (inExtension) import('./inbox.js').then(m => m.listen(takeReady));
if (phoneApp) {
  document.body.classList.add('in-app');
  $('go-tiktok').hidden = true; // the app has its own TikTok tab
  $('kept').textContent = 'Packs are kept in this app.';
  $('export').textContent = 'Add to WhatsApp';
  // The app calls this with stickers from its TikTok tab, as data: addresses.
  window.takeFromPhone = files => { takeReady(files.map(({ data }, i) => {
    const [head, body] = data.split(','), type = head.slice(5).split(';')[0];
    return new File([Uint8Array.from(atob(body), c => c.charCodeAt(0))], `sticker ${i + 1}`, { type });
  })); };
}
})();
