// Runs on tiktok.com. Notes the stickers on screen and lets you pick which to save.
// It reads media addresses only, never message text or sign-in details.
(() => {
  const ITEM = ['[data-e2e="dm-new-chat-item"]', '[data-e2e="chat-item"]'];
  const found = new Map(), picked = new Set(); // address -> 'image' or 'video'
  const make = (tag, props = {}, ...kids) => { const e = Object.assign(document.createElement(tag), props); e.append(...kids); return e; };

  const host = make('div'), root = host.attachShadow({ mode: 'closed' }), css = new CSSStyleSheet();
  css.replaceSync(`
    *{box-sizing:border-box}[hidden]{display:none!important}
    :host{all:initial;position:fixed;inset-inline-end:20px;bottom:20px;z-index:2147483000;font:15px/1.45 Inter,system-ui,sans-serif;color:#16181d}
    button{font:inherit;font-weight:500;min-height:44px;padding:8px 14px;border:1px solid #dfe2e6;border-radius:8px;background:#fff;color:#16181d;cursor:pointer}
    button:hover{background:#f1f2f4}button.go{border-color:transparent;background:#1f5fd6;color:#fff}button.go:hover{background:#1a52ba}
    button:disabled{opacity:.4;cursor:default}:focus-visible{outline:2px solid #1f5fd6;outline-offset:2px}
    #start{box-shadow:0 4px 16px #0003}
    section{width:min(420px,calc(100vw - 40px));max-height:min(600px,calc(100vh - 40px));display:flex;flex-direction:column;border:1px solid #dfe2e6;border-radius:12px;overflow:hidden;background:#fff;box-shadow:0 12px 40px #0003}
    header{display:flex;align-items:center;gap:8px;padding:12px 12px 12px 18px;border-bottom:1px solid #dfe2e6}
    h2{margin:0;margin-inline-end:auto;font-size:16px;font-weight:600}
    p{margin:0;padding:12px 18px;font-size:14px;color:#5c636e}
    #grid{flex:1;overflow-y:auto;display:grid;grid-template-columns:repeat(auto-fill,minmax(100px,1fr));gap:10px;padding:4px 18px 14px;align-content:start}
    #grid button{position:relative;aspect-ratio:1;padding:8px;background:#f6f7f8}
    #grid button[aria-pressed=true]{border-color:#1f5fd6;box-shadow:inset 0 0 0 1px #1f5fd6;background:#eef4ff}
    #grid img,#grid video{display:block;width:100%;height:100%;object-fit:contain;pointer-events:none}
    #grid span{position:absolute;inset-inline-end:6px;bottom:6px;padding:0 6px;border-radius:4px;background:#16181dcc;color:#fff;font-size:12px}
    footer{display:flex;gap:8px;padding:12px 18px 16px;border-top:1px solid #dfe2e6}footer .go{flex:1}`);
  root.adoptedStyleSheets = [css];

  const start = make('button', { id: 'start', className: 'go' });
  const note = make('p'), grid = make('div', { id: 'grid' });
  const again = make('button', { textContent: 'Refresh' }), shut = make('button', { textContent: 'Close' });
  const every = make('button'), send = make('button', { className: 'go' });
  const panel = make('section', { hidden: true }, make('header', {}, make('h2', { textContent: 'Choose stickers' }), again, shut),
    note, grid, make('footer', {}, every, send));
  root.append(start, panel);
  let sending = false;

  function scan() {
    const big = e => { const r = e.getBoundingClientRect(); return r.width >= 40 && r.height >= 40; };
    const add = (url, kind) => { if (/^(https:|blob:https:|data:image\/)/.test(url || '')) found.has(url) || found.set(url, kind); };
    const withVideo = new Set();
    for (const v of document.querySelectorAll(ITEM.map(q => q + ' video').join())) {
      if (!big(v)) continue;
      add(v.currentSrc || v.src || v.querySelector('source')?.src, 'video');
      withVideo.add(v.closest(ITEM.join()));
    }
    for (const i of document.querySelectorAll(ITEM.map(q => q + ' img').join() + ',img[alt="sticker"]'))
      if (big(i) && !withVideo.has(i.closest(ITEM.join()))) add(i.currentSrc || i.src, 'image'); // else it is the video's cover
  }

  function draw() {
    const urls = [...found.keys()];
    const shown = new Set([...grid.children].map(b => b.dataset.url));
    for (const b of [...grid.children]) if (!found.has(b.dataset.url)) b.remove();
    for (const url of urls) {
      if (shown.has(url)) continue;
      const moving = found.get(url) === 'video';
      const b = make('button', { ariaLabel: moving ? 'Video sticker' : 'Sticker' },
        moving ? make('video', { src: url, muted: true, loop: true, autoplay: true, playsInline: true }) : make('img', { src: url, alt: '' }));
      if (moving) b.append(make('span', { textContent: 'video' }));
      b.dataset.url = url;
      b.onclick = () => { picked.delete(url) || picked.add(url); draw(); };
      grid.append(b);
    }
    for (const b of grid.children) b.setAttribute('aria-pressed', picked.has(b.dataset.url));
    start.textContent = found.size ? `Save stickers (${found.size})` : 'Save stickers';
    if (sending) return;
    note.textContent = found.size ? `${found.size} found. Scroll the chat to find more.`
      : 'No stickers found yet. Open a chat that has some and scroll past them.';
    every.textContent = picked.size ? 'Clear' : 'Select all';
    every.disabled = !found.size;
    send.disabled = !picked.size;
    send.textContent = picked.size ? `Send ${picked.size} to Sticker Pocket` : 'Send to Sticker Pocket';
  }

  start.onclick = () => { panel.hidden = false; start.hidden = true; scan(); draw(); shut.focus(); };
  shut.onclick = () => { panel.hidden = true; start.hidden = false; start.focus(); };
  again.onclick = () => { if (sending) return; found.clear(); picked.clear(); scan(); draw(); };
  every.onclick = () => { if (picked.size) picked.clear(); else for (const u of found.keys()) picked.add(u); draw(); };

  const asData = blob => new Promise((yes, no) => {
    const r = new FileReader();
    r.onload = () => yes(r.result);
    r.onerror = () => no(r.error);
    r.readAsDataURL(blob);
  });
  async function pack(url) {
    for (const credentials of ['omit', 'include']) {
      try {
        const r = await fetch(url, { credentials }), blob = await r.blob();
        if (r.ok && blob.size && blob.size < 20e6 && /^(image|video)\//.test(blob.type)) return { data: await asData(blob) };
      } catch { /* the server may refuse the page; the background script tries next */ }
    }
    return { url };
  }
  send.onclick = async () => {
    if (sending) return;
    sending = true;
    send.disabled = every.disabled = again.disabled = true;
    const urls = [...picked];
    let ok = 0;
    try {
      for (const [i, url] of urls.entries()) {
        note.textContent = `Getting ${i + 1} of ${urls.length}…`;
        const r = await chrome.runtime.sendMessage({ type: 'sticker', ...await pack(url) });
        if (r?.ok) { ok++; picked.delete(url); }
      }
      if (ok) await chrome.runtime.sendMessage({ type: 'open' });
    } catch {
      sending = again.disabled = false;
      draw();
      note.textContent = 'The extension was updated. Reload this page and try again.';
      return;
    }
    sending = again.disabled = false;
    draw();
    note.textContent = ok === urls.length ? `Sent ${ok} to Sticker Pocket.`
      : `Sent ${ok}. ${urls.length - ok} couldn't be read. Play them in the chat, tap Refresh and try again.`;
  };

  let page = '';
  function tick() {
    if (!host.isConnected && document.body) document.body.append(host);
    const messages = location.pathname.startsWith('/messages');
    const now = messages ? 'messages' : location.pathname;
    if (now !== page) { page = now; if (!sending) { found.clear(); picked.clear(); } }
    scan();
    host.hidden = !messages && !found.size;
    host.style.display = host.hidden ? 'none' : '';
    if (!sending) { const n = note.textContent; draw(); if (n.startsWith('Sent')) note.textContent = n; }
  }
  tick();
  setInterval(tick, 1200);
})();
