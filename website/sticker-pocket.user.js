// ==UserScript==
// @name         Sticker Pocket: Save stickers
// @namespace    https://kita-m17.github.io/StickerPocket/
// @version      1.1.0
// @description  Adds a Save stickers button to your TikTok chats and opens the stickers in Sticker Pocket.
// @match        https://www.tiktok.com/*
// @match        https://kita-m17.github.io/StickerPocket/website/*
// @inject-into  content
// @run-at       document-end
// @noframes
// @grant        GM.xmlHttpRequest
// @grant        GM.setValue
// @grant        GM.getValue
// @grant        GM.deleteValue
// ==/UserScript==
//
// ***  YOU ARE IN THE RIGHT PLACE. There is nothing to copy.  ***
// ***  1. Tap the menu icon on the left of the address bar.   ***
// ***  2. Tap Userscripts.                                    ***
// ***  3. Tap Install.                                        ***
//
// For the free Userscripts app on iPhone and iPad. It finds the sticker pictures and videos in the chat you have
// open. It never reads your messages, name or sign-in, and sends nothing anywhere except your own Sticker Pocket page.
(() => {
'use strict';
const SITE = 'https://kita-m17.github.io/StickerPocket/website/';
const MEDIA = /(^|\.)(tiktokcdn[a-z-]*\.com|tiktokv\.(com|us)|ibyteimg\.com|byteimg\.com|ibytedtos\.com|byteoversea\.com|muscdn\.com|tiktok\.com|giphy\.com)$/;
const make = (tag, props, ...kids) => { const e = Object.assign(document.createElement(tag), props); e.append(...kids); return e; };

// ---------- on Sticker Pocket's own page: collect stickers left by the TikTok page ----------
if (location.hostname !== 'www.tiktok.com') {
  document.documentElement.dataset.stickerButton = '1.1.0'; // so the page can say the button is installed
  (async () => {
    const box = JSON.parse(await GM.getValue('box', 'null'));
    if (!box) return;
    await GM.deleteValue('box');
    const files = [];
    for (let i = 0; i < box.count; i++) {
      const f = JSON.parse(await GM.getValue('box' + i, 'null'));
      await GM.deleteValue('box' + i);
      if (f && Date.now() - box.time < 6e5) files.push({ type: f.type, data: Uint8Array.from(atob(f.data), c => c.charCodeAt(0)).buffer });
    }
    if (files.length) window.postMessage({ stickerPocket: 'stickers', files, failed: box.failed }, location.origin);
  })().catch(() => {});
  return;
}

// ---------- on TikTok ----------
const chooser = function (site, addon) {
  if (window.stickerPocket) return window.stickerPocket();
  if (!/(^|\.)tiktok\.com$/.test(location.hostname)) return alert('Open a TikTok chat that has your stickers, then try again there.');
  const ROW = '[data-e2e="dm-new-chat-item"],[data-e2e="chat-item"]', home = new URL(site).origin;
  const found = new Map(), picked = new Set();
  let every = false, ready = null, busy = false, pocket = null;
  const make = (tag, props, ...kids) => { const e = Object.assign(document.createElement(tag), props); e.append(...kids); return e; };
  const host = make('div', {}), root = host.attachShadow({ mode: 'closed' });
  root.append(make('style', { textContent: `*{box-sizing:border-box}[hidden]{display:none!important}
:host{all:initial;position:fixed;left:0;top:0;transform-origin:0 0;z-index:2147483647;color-scheme:light;font:16px/1.4 -apple-system,system-ui,sans-serif;color:#16181d;pointer-events:none}
section{position:absolute;right:0;bottom:0;width:100%;max-width:460px;height:min(78%,640px);display:flex;flex-direction:column;background:#fff;border-radius:14px 14px 0 0;box-shadow:0 0 30px #0006;pointer-events:auto}
section.small{height:auto}.small #grid,.small p,.small #saves{display:none}
header,footer{display:flex;gap:8px;align-items:center;padding:10px 14px}b{margin-right:auto}p{margin:0;padding:0 14px 8px;color:#5c636e;font-size:14px}
button{font:inherit;min-height:44px;padding:8px 14px;border:1px solid #dfe2e6;border-radius:8px;background:#fff;color:inherit}button:disabled{opacity:.4}
.go{flex:1;border-color:#1f5fd6;background:#1f5fd6;color:#fff}
#grid{flex:1;min-height:0;overflow-y:auto;display:grid;grid-template-columns:repeat(auto-fill,minmax(88px,1fr));gap:8px;padding:4px 14px;align-content:start}
#grid button{aspect-ratio:1;min-width:0;padding:6px;background:#f3f5f8}#grid [aria-pressed=true]{border-color:#1f5fd6;box-shadow:inset 0 0 0 2px #1f5fd6}
#grid img,#grid video{display:block;width:100%;height:100%;object-fit:contain;pointer-events:none}` }));
  const title = make('b', {}), note = make('p', {}), grid = make('div', { id: 'grid' });
  const fold = make('button', { textContent: 'Scroll chat' }), shut = make('button', { textContent: 'Close' });
  const all = make('button', {}), go = make('button', { className: 'go' }), save = make('button', { id: 'saves', textContent: 'Save files' });
  const panel = make('section', {}, make('header', {}, title, fold, shut), note, grid, make('footer', {}, all, save, go));
  root.append(panel);

  const size = e => { const r = e.getBoundingClientRect(); return Math.min(r.width, r.height); };
  function scan() {
    const add = (url, kind) => { if (/^(https:|blob:https:|data:image\/)/.test(url || '') && !found.has(url)) found.set(url, kind); };
    const films = new Set();
    for (const v of document.querySelectorAll('video')) {
      const row = v.closest(ROW);
      if (size(v) < 40 || !row && !every) continue;
      add(v.currentSrc || v.src || v.querySelector('source')?.src, 'video');
      if (row) films.add(row);
    }
    for (const i of document.querySelectorAll('img')) {
      const row = i.closest(ROW);
      if (size(i) >= 40 && !films.has(row) && (row || i.alt === 'sticker' || every)) add(i.currentSrc || i.src, 'image');
    }
  }
  function draw() {
    const shown = new Set([...grid.children].map(b => b.dataset.url));
    for (const [url, kind] of found) {
      if (shown.has(url)) continue;
      const b = make('button', { ariaLabel: kind === 'video' ? 'Moving sticker' : 'Sticker' }, kind === 'video'
        ? make('video', { src: url, muted: true, loop: true, autoplay: true, playsInline: true }) : make('img', { src: url, alt: '' }));
      b.dataset.url = url;
      b.onclick = () => {
        if (busy) return;
        if (!picked.delete(url) && picked.size < 30) picked.add(url);
        ready = null;
        draw();
      };
      grid.append(b);
    }
    for (const b of grid.children) b.setAttribute('aria-pressed', picked.has(b.dataset.url));
    title.textContent = found.size === 1 ? '1 sticker' : found.size + ' stickers';
    if (busy) return;
    note.textContent = ready ? (ready.failed ? `${ready.failed} couldn't be copied. ` : '') + `${ready.files.length} ready.`
      : found.size ? 'Tap the ones you want. Use Scroll chat to find more.'
      : 'None found yet. Open a chat with your stickers and scroll past them.';
    all.textContent = found.size ? picked.size ? 'Clear' : 'Select all' : 'Show all pictures';
    save.hidden = !ready?.files.length;
    go.disabled = !picked.size || ready && !ready.files.length && !ready.urls.length;
    go.textContent = ready ? 'Open Sticker Pocket' : picked.size ? `Get ${picked.size}` : 'Get stickers';
  }
  all.onclick = () => {
    if (busy) return;
    ready = null;
    if (!found.size) { every = true; scan(); }
    else if (picked.size) picked.clear();
    else for (const u of [...found.keys()].slice(0, 30)) picked.add(u);
    draw();
  };

  async function collect() {
    busy = go.disabled = true;
    const files = [], urls = [...picked].filter(u => /^https:/.test(u));
    let n = 0, failed = 0;
    for (const url of picked) {
      note.textContent = `Getting ${++n} of ${picked.size}…`;
      let blob = null;
      for (const credentials of ['omit', 'include']) {
        try {
          const r = await fetch(url, { credentials }), b = await r.blob();
          if (r.ok && b.size && b.size < 2e7 && /^(image|video)\//.test(b.type)) { blob = b; break; }
        } catch { /* try the next way */ }
      }
      if (!blob && addon) blob = await addon.get(url).catch(() => null);
      if (blob) files.push({ type: blob.type, data: await blob.arrayBuffer() }); else failed++;
    }
    ready = { files, urls, failed };
    if (addon && files.length) await addon.leave(ready);
    busy = false;
    draw();
  }
  go.onclick = () => {
    if (busy) return;
    if (!ready) return void collect();
    // The addresses go along too, in case the two tabs aren't allowed to talk to each other.
    let list = encodeURIComponent(JSON.stringify(ready.urls));
    if (list.length > 60000) list = '';
    pocket = window.open(site + '#from-tiktok=' + list, '_blank');
    if (!pocket) note.textContent = "Your browser blocked the new tab. Allow pop-ups for TikTok, or use Save files.";
  };
  addEventListener('message', e => {
    if (e.origin !== home || e.data?.stickerPocket !== 'ready' || !ready || pocket && e.source !== pocket) return;
    e.source.postMessage({ stickerPocket: 'stickers', files: ready.files, failed: ready.failed }, home);
  });
  save.onclick = async () => {
    const ends = { 'image/webp': 'webp', 'image/png': 'png', 'image/gif': 'gif', 'image/jpeg': 'jpg', 'video/mp4': 'mp4', 'video/webm': 'webm' };
    const files = ready.files.map((f, i) => new File([f.data], `sticker ${i + 1}.${ends[f.type] || 'bin'}`, { type: f.type }));
    if (navigator.maxTouchPoints > 1 && navigator.canShare?.({ files })) return void navigator.share({ files }).catch(() => {});
    for (const f of files) {
      const a = make('a', { href: URL.createObjectURL(f), download: f.name });
      a.click();
      setTimeout(() => URL.revokeObjectURL(a.href), 60000);
      await new Promise(r => setTimeout(r, 300));
    }
  };

  /** Drawn at a normal size even when a phone shows the page shrunk down. */
  function place() {
    const v = window.visualViewport, w = v?.width || innerWidth, h = v?.height || innerHeight;
    const k = w > screen.width ? w / screen.width : 1;
    Object.assign(host.style, { width: w / k + 'px', height: h / k + 'px', transform: `translate(${v?.offsetLeft || 0}px,${v?.offsetTop || 0}px) scale(${k})` });
  }
  fold.onclick = () => { panel.classList.toggle('small'); fold.textContent = panel.classList.contains('small') ? 'Choose' : 'Scroll chat'; };
  let timer;
  const open = () => {
    window.stickerPocketOpen = true;
    document.body.append(host);
    clearInterval(timer);
    timer = setInterval(() => { place(); scan(); draw(); }, 1000);
    place(); scan(); draw();
  };
  shut.onclick = () => { clearInterval(timer); host.remove(); window.stickerPocketOpen = false; };
  window.stickerPocket = open;
  open();
};
const fit = (function (o) {
  var messages = location.pathname.indexOf('/messages') === 0;
  if (o.width) {
    // TikTok's login form is narrow, so on a phone zoom in on it: its own page, or the box over another page.
    var screen = Math.round(o.width * o.scale), width = o.width, scale = o.scale;
    var form = Array.from(document.querySelectorAll('#loginContainer,#login-modal,[data-e2e="login-modal"]')).filter(function (e) {
      return e.getBoundingClientRect().width > 100;
    })[0];
    if (screen < 600 && (form || location.pathname.indexOf('/login') === 0)) {
      width = Math.max(screen, Math.round(width * 0.64), window.stickerPocketLogin || 0);
      var need = form ? Math.ceil(form.getBoundingClientRect().width) : 0; // never cut the form off
      if (innerWidth <= width + 2 && need > width) width = window.stickerPocketLogin = Math.min(need, o.width);
      scale = (screen / width).toFixed(3);
    }
    var want = 'width=' + width + ',initial-scale=' + scale + ',minimum-scale=' + scale + ',maximum-scale=4';
    var m = document.querySelector('meta[name=viewport]');
    if (!m) { m = document.createElement('meta'); m.name = 'viewport'; document.head.appendChild(m); }
    if (m.content !== want) m.content = want;
  }
  if (!document.getElementById('sp-css')) {
    var css = document.createElement('style');
    css.id = 'sp-css';
    css.textContent = '[data-sp-hide]{display:none!important}[data-sp-wide]{width:100%!important;'
      + 'max-width:100%!important;min-width:0!important;margin-left:0!important;padding-left:0!important;'
      + 'left:0!important;flex:1 1 auto!important}';
    document.head.appendChild(css);
  }
  var ITEM = '[data-e2e="dm-new-chat-item"],[data-e2e="chat-item"]';
  var item = messages ? document.querySelector(ITEM) : null;
  if (o.chatOnly && item) {
    // Walk up from a message; hide tall columns to its left (menu, chat list) and widen what is left.
    for (var n = item; n.parentElement && n !== document.body; n = n.parentElement) {
      var box = n.getBoundingClientRect(), hid = false;
      for (var i = 0; i < n.parentElement.children.length; i++) {
        var s = n.parentElement.children[i], r = s.getBoundingClientRect();
        if (s !== n && r.width >= 40 && r.height > innerHeight * 0.5 && r.right <= box.left + 8) {
          s.setAttribute('data-sp-hide', '');
          hid = true;
        }
      }
      if (hid) n.setAttribute('data-sp-wide', '');
    }
  } else if (!o.chatOnly) {
    document.querySelectorAll('[data-sp-hide]').forEach(function (e) { e.removeAttribute('data-sp-hide'); });
    document.querySelectorAll('[data-sp-wide]').forEach(function (e) { e.removeAttribute('data-sp-wide'); });
  }

  var images = [], videos = [], streams = 0;
  function add(list, url) { if (/^https:/.test(url) && list.indexOf(url) < 0) list.push(url); }
  function big(e) { var r = e.getBoundingClientRect(); return r.width >= 40 && r.height >= 40; }
  var root = messages ? ITEM.split(',') : [];
  var pick = function (tag) { return root.map(function (q) { return q + ' ' + tag; }).join(','); };
  var imgs = Array.from(document.querySelectorAll((messages ? pick('img') + ',' : '') + 'img[alt="sticker"]'));
  imgs.filter(big).forEach(function (e) { add(images, e.currentSrc || e.src || ''); });
  if (messages) document.querySelectorAll(pick('video')).forEach(function (v) {
    if (!big(v)) return;
    var src = v.querySelector('source');
    var url = v.currentSrc || v.src || (src && src.src) || '';
    if (/^blob:/.test(url)) streams++;
    add(videos, url);
  });
  return { images: images, videos: videos, streams: streams, chat: !!item };
});

/** What a file really is, from its first bytes. */
function kind(bytes) {
  const s = String.fromCharCode(...bytes.slice(0, 12));
  return s.startsWith('RIFF') && s.slice(8) === 'WEBP' ? 'image/webp' : s.startsWith('GIF8') ? 'image/gif' : s.startsWith('\x89PNG') ? 'image/png'
    : s.startsWith('\xff\xd8') ? 'image/jpeg' : s.slice(4, 8) === 'ftyp' ? 'video/mp4' : s.startsWith('\x1aE\xdf\xa3') ? 'video/webm' : '';
}
/** For addresses TikTok's page isn't allowed to copy itself. Only its media servers are asked. */
const get = url => new Promise(done => {
  if (!/^https:/.test(url) || !MEDIA.test(new URL(url).hostname)) return done(null);
  const stop = setTimeout(() => done(null), 25000), end = x => { clearTimeout(stop); done(x); };
  const failed = () => end(null);
  GM.xmlHttpRequest({ method: 'GET', url, responseType: 'arraybuffer', onerror: failed, ontimeout: failed, onabort: failed, onload: r => {
    const ok = r.status >= 200 && r.status < 300 && r.response instanceof ArrayBuffer, type = ok && kind(new Uint8Array(r.response));
    end(type ? new Blob([r.response], { type }) : null);
  } });
});
/** Leaves the stickers in the add-on's own storage, in case the two tabs aren't allowed to talk to each other. */
async function leave({ files, failed }) {
  try {
    await GM.deleteValue('box');
    for (const [i, f] of files.entries()) {
      const bytes = new Uint8Array(f.data);
      let text = '';
      for (let k = 0; k < bytes.length; k += 32768) text += String.fromCharCode(...bytes.subarray(k, k + 32768));
      await GM.setValue('box' + i, JSON.stringify({ type: f.type, data: btoa(text) }));
    }
    await GM.setValue('box', JSON.stringify({ count: files.length, failed, time: Date.now() }));
  } catch { /* the tabs can usually talk directly */ }
}

const host = make('div', {}), root = host.attachShadow({ mode: 'closed' });
root.append(make('style', { textContent: `[hidden]{display:none!important}
:host{all:initial;position:fixed;left:0;top:0;transform-origin:0 0;z-index:2147483646;pointer-events:none;font:16px/1.4 -apple-system,system-ui,sans-serif}
div{position:absolute;left:0;right:0;bottom:76px;display:flex;justify-content:center;gap:10px;padding:0 12px}
button,p{pointer-events:auto;font:inherit;margin:0;min-height:46px;box-sizing:border-box;padding:10px 18px;border:1px solid #dfe2e6;border-radius:10px;background:#fff;color:#16181d;box-shadow:0 2px 14px #0004}
.go{border-color:#1f5fd6;background:#1f5fd6;color:#fff}` }));
const save = make('button', { className: 'go', textContent: 'Save stickers' }), only = make('button', {});
const tip = make('p', { textContent: 'To see Messages, open Safari\'s page menu in the address bar and choose Request Desktop Website.' });
root.append(make('div', {}, only, save, tip));
let chatOnly = false;
save.onclick = () => chooser(SITE, { get, leave });
only.onclick = () => { chatOnly = !chatOnly; step(); };

function step() {
  const messages = location.pathname.startsWith('/messages');
  if (!messages) chatOnly = false;
  const wide = matchMedia('(orientation: landscape)').matches;
  const across = wide ? Math.max(screen.width, screen.height) : Math.min(screen.width, screen.height), small = across < 600;
  const phoneSite = /iPhone|iPod|Android/.test(navigator.userAgent);
  const chat = !!document.querySelector('[data-e2e="dm-new-chat-item"],[data-e2e="chat-item"]') && messages;
  if (!phoneSite && Math.min(screen.width, screen.height) < 600) {
    const width = Math.max(across, chatOnly ? 460 : 660);
    fit({ width, scale: (across / width).toFixed(3), chatOnly });
  }
  const open = !!window.stickerPocketOpen;
  save.hidden = !messages || phoneSite || open; // even if TikTok renames its chat parts
  only.hidden = !small || open || !(chat || chatOnly);
  only.textContent = chatOnly ? 'All chats' : 'Chat only';
  tip.hidden = !(phoneSite && messages);
  if (!host.isConnected) document.body.append(host);
  // Drawn at a normal size even when the phone shows the page shrunk down.
  const v = visualViewport, k = Math.max(1, v.width / across);
  Object.assign(host.style, { width: v.width / k + 'px', height: v.height / k + 'px', transform: `translate(${v.offsetLeft}px,${v.offsetTop}px) scale(${k})` });
}
const again = () => { try { step(); } catch { /* the page is changing */ } };
setInterval(again, 1000);
visualViewport.addEventListener('scroll', again);
visualViewport.addEventListener('resize', again);
again();
})();
