// Stickers picked on TikTok wait here until the editor collects them. Nothing leaves this computer.
function store(work) {
  return new Promise((yes, no) => {
    const o = indexedDB.open('sticker-pocket-inbox', 1);
    o.onupgradeneeded = () => o.result.createObjectStore('files', { autoIncrement: true });
    o.onerror = () => no(o.error);
    o.onsuccess = () => {
      const t = o.result.transaction('files', 'readwrite'), r = work(t.objectStore('files'));
      t.oncomplete = () => { o.result.close(); yes(r.result); };
      t.onabort = t.onerror = () => { o.result.close(); no(t.error); };
    };
  });
}
export const put = blob => store(s => s.add(blob));

export function listen(take) {
  const collect = async () => {
    const blobs = await store(s => { const all = s.getAll(); s.clear(); return all; });
    if (blobs.length) take(blobs.map(b => new File([b], 'your TikTok sticker', { type: b.type })));
  };
  chrome.runtime.onMessage.addListener(m => { if (m.type === 'ready') collect(); });
  collect();
}
