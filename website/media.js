'use strict';
const media = (() => {
// Reading pictures, GIFs and videos, and writing stickers WhatsApp accepts.
const SIZE = 512, MAX_STILL = 100000, MAX_MOVING = 500000, MAX_MS = 10000, MAX_FRAMES = 80;

function canvas(w, h) {
  const c = document.createElement('canvas');
  c.width = Math.max(1, Math.round(w));
  c.height = Math.max(1, Math.round(h));
  return c;
}
const context = c => c.getContext('2d', { willReadFrequently: true });

// ---------- WebP container: still files in, one animated file out ----------

const le = (n, bytes) => Array.from({ length: bytes }, (_, i) => (n >>> (8 * i)) & 255);
const tag = (b, o) => String.fromCharCode(b[o], b[o + 1], b[o + 2], b[o + 3]);
const u24 = (b, o) => b[o] | b[o + 1] << 8 | b[o + 2] << 16;
const u32 = (b, o) => (u24(b, o) | b[o + 3] << 24) >>> 0;

function join(parts) {
  const out = new Uint8Array(parts.reduce((n, p) => n + p.length, 0));
  let at = 0;
  for (const p of parts) { out.set(p, at); at += p.length; }
  return out;
}
const chunk = (id, data) => join([[...id].map(c => c.charCodeAt(0)), le(data.length, 4), data, data.length & 1 ? [0] : []]);
const riff = body => join([[82, 73, 70, 70], le(body.length + 4, 4), [87, 69, 66, 80], body]);

function* chunks(b, from, to) {
  for (let p = from; p + 8 <= to;) {
    const n = u32(b, p + 4);
    if (n > to - p - 8) return;
    yield { id: tag(b, p), start: p + 8, end: p + 8 + n };
    p += 8 + n + (n & 1);
  }
}
function pictureChunks(b, from, to) {
  const keep = [];
  for (const c of chunks(b, from, to))
    if (['ALPH', 'VP8 ', 'VP8L'].includes(c.id)) keep.push(chunk(c.id, b.subarray(c.start, c.end)));
  return join(keep);
}

const isMovingWebp = b => b.length > 30 && tag(b, 0) === 'RIFF' && tag(b, 8) === 'WEBP' && tag(b, 12) === 'VP8X' && !!(b[20] & 2);

/** frames: [{ webp, x, y, w, h, ms }] with even x and y. */
function mux(frames) {
  const body = [chunk('VP8X', [0x12, 0, 0, 0, ...le(SIZE - 1, 3), ...le(SIZE - 1, 3)]), chunk('ANIM', [0, 0, 0, 0, 0, 0])];
  for (const f of frames)
    body.push(chunk('ANMF', join([le(f.x / 2, 3), le(f.y / 2, 3), le(f.w - 1, 3), le(f.h - 1, 3), le(f.ms, 3), [2],
      pictureChunks(f.webp, 12, f.webp.length)])));
  return riff(join(body));
}

function parseWebp(b) {
  const out = { w: u24(b, 24) + 1, h: u24(b, 27) + 1, frames: [] };
  for (const c of chunks(b, 12, b.length)) {
    if (c.id !== 'ANMF') continue;
    const d = c.start, w = u24(b, d + 6) + 1, h = u24(b, d + 9) + 1, pic = pictureChunks(b, d + 16, c.end);
    const head = tag(pic, 0) === 'ALPH' ? chunk('VP8X', [0x10, 0, 0, 0, ...le(w - 1, 3), ...le(h - 1, 3)]) : [];
    out.frames.push({ x: u24(b, d) * 2, y: u24(b, d + 3) * 2, w, h, ms: u24(b, d + 12),
      blend: !(b[d + 15] & 2), clear: !!(b[d + 15] & 1), webp: riff(join([head, pic])) });
  }
  return out;
}

// ---------- reading files ----------

const sniff = b => tag(b, 0) === 'GIF8' ? 'gif'
  : isMovingWebp(b) ? 'webp'
  : b[0] === 0x1a && b[1] === 0x45 || tag(b, 4) === 'ftyp' && !/avif|avis|hei|mif1|msf1/.test(tag(b, 8)) ? 'video' : 'image';

/** Resolves to { kind, w, h, ms, frames } or, for videos, { kind, w, h, ms, video, url }. */
async function open(blob) {
  const head = new Uint8Array(await blob.slice(0, 64).arrayBuffer());
  const kind = sniff(head);
  if (kind === 'video' || blob.type.startsWith('video/')) return openVideo(blob);
  if (kind === 'image') return still(await picture(blob));
  if (blob.size > 40e6) throw new Error('That file is over 40 MB. Try a smaller one.');
  const bytes = new Uint8Array(await blob.arrayBuffer());
  const src = kind === 'gif' ? readGif(bytes) : await readWebp(bytes);
  if (!src.frames.length) throw new Error('That animation could not be read.');
  if (src.frames.length === 1) return still(src.frames[0].image);
  return { kind: 'moving', ms: src.frames.reduce((n, f) => n + f.ms, 0), ...src };
}

const still = image => ({ kind: 'still', w: image.width, h: image.height, ms: 0, frames: [{ image, ms: 0 }] });

async function picture(blob) {
  const url = URL.createObjectURL(blob);
  try {
    const img = new Image();
    img.src = url;
    await img.decode();
    // An SVG can have no size of its own.
    return shrink(img, img.naturalWidth || 512, img.naturalHeight || 512);
  } catch {
    throw new Error("This browser can't open that picture. Try a JPG or PNG.");
  } finally {
    URL.revokeObjectURL(url);
  }
}

function shrink(image, w, h, max = 1280) {
  const k = Math.min(1, max / Math.max(w, h)), c = canvas(w * k, h * k);
  context(c).drawImage(image, 0, 0, c.width, c.height);
  return c;
}

const once = (el, good, ms, message) => new Promise((yes, no) => {
  const end = setTimeout(() => finish(no, new Error(message)), ms);
  const ok = () => finish(yes), bad = () => finish(no, new Error(message));
  function finish(f, v) {
    clearTimeout(end);
    el.removeEventListener(good, ok);
    el.removeEventListener('error', bad);
    f(v);
  }
  el.addEventListener(good, ok);
  el.addEventListener('error', bad);
});

async function openVideo(blob) {
  const video = document.createElement('video'), url = URL.createObjectURL(blob);
  const why = "This browser can't play that video. An MP4 usually works.";
  try {
    video.muted = video.playsInline = true;
    video.preload = 'auto';
    const loaded = once(video, 'loadeddata', 20000, why);
    video.src = url;
    video.load();
    // iPhones often load nothing until a video plays, so give it a nudge.
    const nudge = setTimeout(() => video.play().then(() => video.pause()).catch(() => {}), 800);
    await loaded.finally(() => clearTimeout(nudge));
    if (!Number.isFinite(video.duration)) { // recordings made in a browser hide their length
      const known = once(video, 'durationchange', 5000, why);
      video.currentTime = 1e7;
      await known;
      await seek(video, 0);
    }
    if (!video.videoWidth) throw new Error(why);
    return { kind: 'video', w: video.videoWidth, h: video.videoHeight, ms: video.duration * 1000, video, url };
  } catch (e) {
    URL.revokeObjectURL(url);
    throw e;
  }
}

async function seek(video, seconds) {
  if (Math.abs(video.currentTime - seconds) < 0.001 && !video.seeking) return;
  const there = once(video, 'seeked', 8000, 'The video stopped responding. Try a shorter one.');
  video.currentTime = seconds;
  await there;
}

async function readWebp(bytes) {
  const file = parseWebp(bytes), board = canvas(file.w, file.h), g = context(board), frames = [];
  for (const f of file.frames) {
    const part = await createImageBitmap(new Blob([f.webp], { type: 'image/webp' }));
    if (!f.blend) g.clearRect(f.x, f.y, f.w, f.h);
    g.drawImage(part, f.x, f.y);
    frames.push({ image: shrink(board, file.w, file.h, 640), ms: Math.max(20, f.ms) });
    if (f.clear) g.clearRect(f.x, f.y, f.w, f.h);
    if (frames.length >= 400) break;
  }
  return { w: frames[0]?.image.width, h: frames[0]?.image.height, frames };
}

function readGif(b) {
  const u16 = o => b[o] | b[o + 1] << 8;
  const w = u16(6), h = u16(8), board = canvas(w, h), g = context(board), frames = [];
  let p = 13, shared = null, ms = 100, see = -1, dispose = 0;
  const palette = bits => { const n = 3 << bits, t = b.subarray(p, p + n); p += n; return t; };
  if (b[10] & 128) shared = palette((b[10] & 7) + 1);
  const blocks = () => {
    const parts = [];
    while (p < b.length && b[p]) { parts.push(b.subarray(p + 1, p + 1 + b[p])); p += b[p] + 1; }
    p++;
    return join(parts);
  };
  while (p < b.length && b[p] !== 0x3b && frames.length < 400) {
    const kind = b[p++];
    if (kind === 0x21) {
      if (b[p++] === 0xf9) {
        dispose = b[p + 1] >> 2 & 7;
        see = b[p + 1] & 1 ? b[p + 4] : -1;
        ms = u16(p + 2) * 10;
        if (ms < 20) ms = 100; // what browsers do with "as fast as possible"
      }
      blocks();
    } else if (kind === 0x2c) {
      const x = u16(p), y = u16(p + 2), fw = u16(p + 4), fh = u16(p + 6), flags = b[p + 8];
      p += 9;
      const colors = flags & 128 ? palette((flags & 7) + 1) : shared, min = b[p++];
      const dots = lzw(blocks(), min, fw * fh);
      const before = dispose === 3 ? g.getImageData(0, 0, w, h) : null;
      if (fw && fh && colors) {
        const part = canvas(fw, fh), pg = context(part), data = pg.createImageData(fw, fh);
        const rows = flags & 64 ? [[0, 8], [4, 8], [2, 4], [1, 2]].flatMap(([s, d]) => {
          const r = [];
          for (let i = s; i < fh; i += d) r.push(i);
          return r;
        }) : null;
        for (let i = 0; i < dots.length; i++) {
          const c = dots[i];
          if (c === see) continue;
          const row = (i / fw) | 0, o = ((rows ? rows[row] : row) * fw + i % fw) * 4;
          data.data[o] = colors[c * 3];
          data.data[o + 1] = colors[c * 3 + 1];
          data.data[o + 2] = colors[c * 3 + 2];
          data.data[o + 3] = 255;
        }
        pg.putImageData(data, 0, 0);
        g.drawImage(part, x, y);
        frames.push({ image: shrink(board, w, h, 640), ms });
      }
      if (dispose === 2) g.clearRect(x, y, fw, fh);
      if (before) g.putImageData(before, 0, 0);
      see = -1; dispose = 0; ms = 100;
    } else break;
  }
  return { w: frames[0]?.image.width, h: frames[0]?.image.height, frames };
}

function lzw(data, min, count) {
  const out = new Uint8Array(count), prefix = new Uint16Array(4096), last = new Uint8Array(4096), stack = new Uint8Array(4097);
  const clear = 1 << min, stop = clear + 1;
  let size = min + 1, next = stop + 1, old = -1, first = 0, bits = 0, have = 0, at = 0;
  for (let i = 0; i < clear; i++) last[i] = i;
  for (let i = 0; i < data.length && at < count;) {
    while (have < size && i < data.length) { bits |= data[i++] << have; have += 8; }
    while (have >= size && at < count) {
      let code = bits & (1 << size) - 1;
      bits >>>= size;
      have -= size;
      if (code === clear) { size = min + 1; next = stop + 1; old = -1; continue; }
      if (code === stop) return out;
      if (old < 0) { out[at++] = first = last[code]; old = code; continue; }
      const now = code;
      let n = 0;
      if (code >= next) { stack[n++] = first; code = old; }
      while (code >= clear) { stack[n++] = last[code]; code = prefix[code]; }
      stack[n++] = first = last[code];
      while (n && at < count) out[at++] = stack[--n];
      if (next < 4096) {
        prefix[next] = old;
        last[next++] = first;
        if (next === 1 << size && size < 12) size++;
      }
      old = now;
    }
  }
  return out;
}

// ---------- writing stickers ----------

let loading;
function loadEncoder() { // big, so only fetched by browsers that need it
  return loading ||= new Promise((yes, no) => {
    const s = document.createElement('script');
    s.src = 'webp-encoder.js';
    s.onload = () => yes(globalThis.webpEncoder);
    s.onerror = () => { loading = null; no(new Error('Part of the site did not load. Refresh the page and try again.')); };
    document.head.append(s);
  });
}

let native; // can this browser write WebP itself?
async function webp(c, quality) {
  if (native !== false && !globalThis.forceEncoder) {
    const blob = await new Promise(r => c.toBlob(r, 'image/webp', quality / 100));
    native = blob?.type === 'image/webp';
    if (native) return new Uint8Array(await blob.arrayBuffer());
  }
  const encoder = await loadEncoder();
  const m = await encoder(), d = context(c).getImageData(0, 0, c.width, c.height);
  const r = m.encode(d.data, c.width, c.height, { quality, target_size: 0, target_PSNR: 0, method: 3, sns_strength: 50,
    filter_strength: 60, filter_sharpness: 0, filter_type: 1, partitions: 0, segments: 4, pass: 1, show_compressed: 0,
    preprocessing: 0, autofilter: 0, partition_limit: 0, alpha_compression: 1, alpha_filtering: 1, alpha_quality: 100,
    lossless: quality >= 100 ? 1 : 0, exact: 0, image_hint: 0, emulate_jpeg_size: 0, thread_level: 0, low_memory: 0,
    near_lossless: 100, use_delta_palette: 0, use_sharp_yuv: 0 });
  if (!r) throw new Error('The sticker could not be compressed.');
  return new Uint8Array(r);
}

async function stillSticker(c) {
  for (let q = 92; q > 0; q -= 12) {
    const out = await webp(c, q);
    if (out.length <= MAX_STILL) return out;
  }
  throw new Error('That picture is too detailed for a sticker. Try cropping it.');
}

/** Smallest box that changed between two frames, or null. */
function changed(a, b) {
  let x0 = SIZE, y0 = SIZE, x1 = -1, y1 = -1;
  for (let i = 0; i < a.length; i++) {
    if (a[i] === b[i]) continue;
    const x = i % SIZE, y = (i / SIZE) | 0;
    if (x < x0) x0 = x;
    if (x > x1) x1 = x;
    if (y < y0) y0 = y;
    y1 = y;
  }
  if (x1 < 0) return null;
  x0 &= ~1;
  y0 &= ~1;
  return { x: x0, y: y0, w: x1 - x0 + 1, h: y1 - y0 + 1 };
}

// Sharpest and smoothest first: [quality, keep every n-th picture].
const PLANS = [[80, 1], [60, 1], [40, 1], [40, 2], [22, 2], [20, 3], [8, 3], [4, 5]];

/** frames: [{ canvas, ms }], all 512 x 512. step(0..1) reports progress and may throw to cancel. */
async function movingSticker(frames, step = () => {}) {
  let plan = 0;
  const n = frames.length, samples = [0, n >> 1, n - 1];
  for (; plan < PLANS.length - 1; plan++) {
    let sum = 0;
    for (const i of samples) sum += (await webp(frames[i].canvas, PLANS[plan][0])).length;
    if (sum / 3 * Math.ceil(n / PLANS[plan][1]) < MAX_MOVING * 0.95) break;
  }
  for (; plan < PLANS.length; plan++) {
    const out = await encode(frames, ...PLANS[plan], step);
    if (out.length <= MAX_MOVING) return out;
  }
  for (const side of [192, 96, 48]) { // very busy clips: soften them, which compresses far better
    const soft = frames.map(f => {
      const small = canvas(side, side), big = canvas(SIZE, SIZE);
      context(small).drawImage(f.canvas, 0, 0, side, side);
      context(big).drawImage(small, 0, 0, SIZE, SIZE);
      return { canvas: big, ms: f.ms };
    });
    const out = await encode(soft, 10, 3, step);
    if (out.length <= MAX_MOVING) return out;
  }
  throw new Error("That clip is too busy to fit WhatsApp's 500 KB. Try a shorter one.");
}

async function encode(frames, quality, every, step) {
  const out = [];
  let before = null, total = 0;
  for (let i = 0; i < frames.length && total <= MAX_MS - 8; i += every) {
    let ms = 0;
    for (const f of frames.slice(i, i + every)) ms += f.ms;
    ms = Math.min(Math.max(8, Math.round(ms)), MAX_MS - total);
    total += ms;
    const c = frames[i].canvas;
    const dots = new Uint32Array(context(c).getImageData(0, 0, SIZE, SIZE).data.buffer);
    const box = before ? changed(before, dots) : { x: 0, y: 0, w: SIZE, h: SIZE };
    before = dots;
    if (!box) { out[out.length - 1].ms += ms; continue; }
    out.push({ ...box, ms, webp: await webp(cut(c, box), quality) });
    step(i / frames.length);
  }
  if (out.length === 1) return twoFrames(out[0].webp, frames[0].canvas, out[0].ms);
  return mux(out);
}

function cut(c, b) {
  if (b.w === SIZE && b.h === SIZE) return c;
  const part = canvas(b.w, b.h);
  context(part).drawImage(c, -b.x, -b.y);
  return part;
}

/** WhatsApp packs are all still or all moving, so a still joins a moving pack as two equal frames. */
async function twoFrames(webpBytes, c, ms = 500) {
  const half = Math.max(8, ms >> 1);
  return mux([{ x: 0, y: 0, w: SIZE, h: SIZE, ms: half, webp: webpBytes },
    { x: 0, y: 0, w: 2, h: 2, ms: half, webp: await webp(cut(c, { x: 0, y: 0, w: 2, h: 2 }), 100) }]);
}
async function stillToMoving(blob) {
  const image = await createImageBitmap(blob), c = canvas(SIZE, SIZE);
  context(c).drawImage(image, 0, 0);
  return twoFrames(new Uint8Array(await blob.arrayBuffer()), c);
}

// ---------- zip, without compression because WebP is already compressed ----------

const TABLE = Uint32Array.from({ length: 256 }, (_, n) => {
  for (let k = 0; k < 8; k++) n = n & 1 ? 0xedb88320 ^ n >>> 1 : n >>> 1;
  return n;
});
function crc(b) {
  let c = -1;
  for (const x of b) c = TABLE[(c ^ x) & 255] ^ c >>> 8;
  return (c ^ -1) >>> 0;
}
function zip(files) {
  const parts = [], list = [], now = new Date();
  const time = le(now.getHours() << 11 | now.getMinutes() << 5, 2);
  const date = le(now.getFullYear() - 1980 << 9 | now.getMonth() + 1 << 5 | now.getDate(), 2);
  let at = 0;
  for (const { name, data } of files) {
    const title = new TextEncoder().encode(name);
    const info = join([[20, 0, 0, 8, 0, 0], time, date, le(crc(data), 4), le(data.length, 4), le(data.length, 4), le(title.length, 2), [0, 0]]);
    const head = join([[80, 75, 3, 4], info, title]);
    list.push(join([[80, 75, 1, 2, 20, 0], info, [0, 0, 0, 0, 0, 0, 0, 0, 0, 0], le(at, 4), title]));
    parts.push(head, data);
    at += head.length + data.length;
  }
  const index = join(list);
  return join([...parts, index, [80, 75, 5, 6, 0, 0, 0, 0], le(files.length, 2), le(files.length, 2), le(index.length, 4), le(at, 4), [0, 0]]);
}

return { canvas, mux, parseWebp, open, seek, webp, stillSticker, movingSticker, stillToMoving, zip, SIZE, MAX_STILL, MAX_MOVING, MAX_MS, MAX_FRAMES, isMovingWebp };
})();
