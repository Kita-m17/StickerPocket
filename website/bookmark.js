'use strict';
// The "Save stickers" bookmark. app.js turns this whole function into a bookmark address, so it must not use
// anything from outside itself. sticker-pocket.user.js uses it too, with extra help from its app (addon). It runs on TikTok's page only when tapped, and reads sticker addresses, not messages.
globalThis.stickerBookmark = function (site, addon) {
  if (window.stickerPocket) return window.stickerPocket();
  if (!/(^|\.)tiktok\.com$/.test(location.hostname)) return alert('Open a TikTok chat that has your stickers, then use this bookmark there.');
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
