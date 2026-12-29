// Runs beside TikTok's page inside the iPhone app. Fits the page to the screen, notes the stickers on it and
// lets you pick which to save. It reads media addresses only, never message text or sign-in details.
var pocket = (() => {
  const ITEM = ['[data-e2e="dm-new-chat-item"]', '[data-e2e="chat-item"]'], ROW = ITEM.join();
  const app = m => webkit.messageHandlers.pocket.postMessage(m);
  const found = new Map(), picked = new Set(); // address -> 'image' or 'video'
  const make = (tag, props = {}, ...kids) => { const e = Object.assign(document.createElement(tag), props); e.append(...kids); return e; };
  let options = { screen: 0, width: 0, chatOnly: false }, sending = false, page = '', loginWidth = 0;

  // ---------- fitting the page ----------
  function fit() {
    const { screen, chatOnly } = options;
    let { width } = options;
    if (width) {
      // TikTok's login form is narrow, so on a phone zoom in on it: its own page, or the box over another page.
      const form = [...document.querySelectorAll('#loginContainer,#login-modal,[data-e2e="login-modal"]')].find(e => e.getBoundingClientRect().width > 100);
      if (screen < 600 && (form || location.pathname.startsWith('/login'))) {
        const full = width, need = form ? Math.ceil(form.getBoundingClientRect().width) : 0; // never cut the form off
        width = Math.max(screen, Math.round(full * 0.64), loginWidth);
        if (innerWidth <= width + 2 && need > width) width = loginWidth = Math.min(need, full);
      }
      const scale = (screen / width).toFixed(3);
      const want = `width=${width},initial-scale=${scale},minimum-scale=${scale},maximum-scale=4`;
      const metas = [...document.querySelectorAll('meta[name=viewport]')];
      const m = metas.pop() || document.head.appendChild(make('meta', { name: 'viewport' }));
      if (m.content !== want) m.content = want;
    }
    if (!document.getElementById('sp-css')) document.head.append(make('style', { id: 'sp-css', textContent:
      '[data-sp-hide]{display:none!important}[data-sp-wide]{width:100%!important;max-width:100%!important;min-width:0!important;'
      + 'margin-left:0!important;padding-left:0!important;left:0!important;flex:1 1 auto!important}' }));
    const item = document.querySelector(ROW);
    if (chatOnly && item) {
      // Walk up from a message; hide tall columns to its left (menu, chat list) and widen what is left.
      for (let n = item; n.parentElement && n !== document.body; n = n.parentElement) {
        const left = n.getBoundingClientRect().left;
        let hid = false;
        for (const s of n.parentElement.children) {
          const r = s.getBoundingClientRect();
          if (s !== n && s !== host && r.width >= 40 && r.height > innerHeight * 0.5 && r.right <= left + 8) {
            s.setAttribute('data-sp-hide', '');
            hid = true;
          }
        }
        if (hid) n.setAttribute('data-sp-wide', '');
      }
    } else if (!chatOnly) {
      for (const e of document.querySelectorAll('[data-sp-hide],[data-sp-wide]')) {
        e.removeAttribute('data-sp-hide');
        e.removeAttribute('data-sp-wide');
      }
    }
    return !!item;
  }

  // ---------- the chooser ----------
  const host = make('div'), root = host.attachShadow({ mode: 'closed' });
  const css = `
    *{box-sizing:border-box}[hidden]{display:none!important}
    :host{all:initial;position:fixed;left:0;top:0;transform-origin:0 0;z-index:2147483000;color-scheme:light dark;
      --a:light-dark(#1f5fd6,#8fb4f5);--go:#1f5fd6;--bg:light-dark(#fff,#16181c);--ink:light-dark(#16181d,#eceef1);
      --soft:light-dark(#5c636e,#a0a7b2);--line:light-dark(#dfe2e6,#343840);--fill:light-dark(#f3f5f8,#24272d);
      font:16px/1.45 -apple-system,system-ui,sans-serif;color:var(--ink)}
    button{font:inherit;font-weight:500;min-height:46px;padding:8px 14px;border:1px solid var(--line);border-radius:8px;background:var(--bg);color:var(--ink)}
    button.go{border-color:transparent;background:var(--go);color:#fff}button:disabled{opacity:.4}
    section{width:100%;height:100%;display:flex;flex-direction:column;background:var(--bg)}
    header{display:flex;align-items:center;gap:8px;padding:10px 14px;border-bottom:1px solid var(--line)}
    h2{margin:0;margin-inline-end:auto;font-size:17px;font-weight:600}
    p{margin:0;padding:12px 14px;font-size:15px;color:var(--soft)}
    #grid{flex:1;min-height:0;overflow-y:auto;display:grid;grid-template-columns:repeat(auto-fill,minmax(100px,1fr));gap:10px;padding:4px 14px 14px;align-content:start}
    #grid button{position:relative;aspect-ratio:1;min-width:0;padding:8px;background:var(--fill)}
    #grid button[aria-pressed=true]{border-color:var(--a);box-shadow:inset 0 0 0 2px var(--a)}
    #grid img,#grid video{display:block;width:100%;height:100%;object-fit:contain;pointer-events:none}
    #grid span{position:absolute;inset-inline-end:6px;bottom:6px;padding:0 6px;border-radius:4px;background:#16181dcc;color:#fff;font-size:12px}
    footer{display:flex;gap:10px;padding:12px 14px;border-top:1px solid var(--line)}footer .go{flex:1}`;
  root.append(make('style', { textContent: css }));
  const note = make('p'), grid = make('div', { id: 'grid' });
  const again = make('button', { textContent: 'Refresh' }), shut = make('button', { textContent: 'Close' });
  const every = make('button'), send = make('button', { className: 'go' });
  root.append(make('section', {}, make('header', {}, make('h2', { textContent: 'Choose stickers' }), again, shut),
    note, grid, make('footer', {}, every, send)));
  host.style.display = 'none';
  const isOpen = () => host.style.display !== 'none';

  /** The page may be shrunk to fit a phone; the chooser is drawn at normal size on top. */
  function place() {
    const k = options.screen ? innerWidth / options.screen : 1;
    Object.assign(host.style, { width: innerWidth / k + 'px', height: innerHeight / k + 'px', transform: `scale(${k})` });
  }

  function scan() {
    const big = e => { const r = e.getBoundingClientRect(); return r.width >= 40 && r.height >= 40; };
    const add = (url, kind) => { if (/^(https:|blob:https:|data:image\/)/.test(url || '')) found.has(url) || found.set(url, kind); };
    const withVideo = new Set();
    for (const v of document.querySelectorAll(ITEM.map(q => q + ' video').join())) {
      if (!big(v)) continue;
      add(v.currentSrc || v.src || v.querySelector('source')?.src, 'video');
      withVideo.add(v.closest(ROW));
    }
    for (const i of document.querySelectorAll(ITEM.map(q => q + ' img').join() + ',img[alt="sticker"]'))
      if (big(i) && !withVideo.has(i.closest(ROW))) add(i.currentSrc || i.src, 'image'); // else it is the video's cover
  }

  function draw() {
    const shown = new Set([...grid.children].map(b => b.dataset.url));
    for (const b of [...grid.children]) if (!found.has(b.dataset.url)) b.remove();
    for (const [url, kind] of found) {
      if (shown.has(url)) continue;
      const moving = kind === 'video';
      const b = make('button', { ariaLabel: moving ? 'Video sticker' : 'Sticker' },
        moving ? make('video', { src: url, muted: true, loop: true, autoplay: true, playsInline: true }) : make('img', { src: url, alt: '' }));
      if (moving) b.append(make('span', { textContent: 'video' }));
      b.dataset.url = url;
      b.onclick = () => {
        if (!picked.delete(url)) {
          if (picked.size >= 30) { note.textContent = 'WhatsApp packs hold 30, so choose up to 30 at a time.'; return; }
          picked.add(url);
        }
        draw();
      };
      grid.append(b);
    }
    for (const b of grid.children) b.setAttribute('aria-pressed', picked.has(b.dataset.url));
    if (sending) return;
    note.textContent = found.size ? `${found.size} found. Close this and scroll the chat to find more.`
      : 'No stickers found yet. Open a chat that has some and scroll past them.';
    every.textContent = picked.size ? 'Clear' : 'Select all';
    every.disabled = !found.size;
    send.disabled = !picked.size;
    send.textContent = picked.size ? `Save ${picked.size}` : 'Save';
  }

  function open() { scan(); place(); host.style.display = 'block'; draw(); }
  function close() { host.style.display = 'none'; grid.replaceChildren(); }
  shut.onclick = close;
  again.onclick = () => { if (sending) return; found.clear(); picked.clear(); scan(); draw(); };
  every.onclick = () => { if (picked.size) picked.clear(); else for (const u of [...found.keys()].slice(0, 30)) picked.add(u); draw(); };

  // ---------- saving ----------
  const asData = blob => new Promise((yes, no) => {
    const r = new FileReader();
    r.onload = () => yes(r.result);
    r.onerror = () => no(r.error);
    r.readAsDataURL(blob);
  });
  async function get(url) {
    if (/^https:/.test(url) && await app({ type: 'sticker', url })) return true;
    for (const credentials of ['omit', 'include']) { // addresses that only the page itself can open
      try {
        const r = await fetch(url, { credentials }), blob = await r.blob();
        if (r.ok && blob.size && blob.size < 20e6 && /^(image|video)\//.test(blob.type))
          return await app({ type: 'sticker', data: await asData(blob) });
      } catch { /* try the next way */ }
    }
    return false;
  }
  send.onclick = async () => {
    if (sending) return;
    sending = true;
    send.disabled = every.disabled = again.disabled = true;
    const urls = [...picked];
    let ok = 0, words = '';
    try {
      await app({ type: 'start' });
      for (const [i, url] of urls.entries()) {
        note.textContent = `Getting ${i + 1} of ${urls.length}…`;
        if (await get(url)) { ok++; picked.delete(url); }
      }
      if (ok) await app({ type: 'done' });
    } catch (e) {
      words = 'Something went wrong. Tap Refresh and try again.';
    }
    sending = again.disabled = false;
    draw();
    if (words) note.textContent = words;
    else if (ok === urls.length) close();
    else note.textContent = `Saved ${ok}. ${urls.length - ok} couldn't be read. Play them in the chat, tap Refresh and try again.`;
  };

  // ---------- keeping up with the page ----------
  async function tick() {
    if (!host.isConnected && document.body) document.body.append(host);
    const now = location.pathname.startsWith('/messages') ? 'messages' : location.pathname;
    if (now !== page) { page = now; if (!sending) { found.clear(); picked.clear(); } }
    const chat = fit();
    if (!isOpen()) scan();
    options = await app({ type: 'state', count: found.size, chat, messages: now === 'messages' });
    fit();
    place();
  }
  /** Media types and server names only: no messages, names or sign-in details. */
  function report() {
    const n = { page: location.pathname.split('/')[1], rows: document.querySelectorAll(ROW).length, found: found.size, wide: innerWidth };
    for (const e of document.querySelectorAll('img,video,source')) {
      let k = e.tagName + ' ';
      try {
        const u = new URL(e.currentSrc || e.src, location.href);
        k += u.protocol === 'https:' ? `${u.hostname} ${(u.pathname.match(/\.[a-z0-9]{2,5}$/i) || [''])[0]}` : u.protocol;
      } catch { k += 'none'; }
      n[k] = (n[k] || 0) + 1;
    }
    return JSON.stringify(n);
  }
  const step = () => tick().catch(() => {}).then(() => setTimeout(step, 1200));
  step();
  return { open, tick, report };
})();
