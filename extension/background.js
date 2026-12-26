import { put } from './inbox.js';
const EDITOR = chrome.runtime.getURL('index.html');
const HOSTS = /(^|\.)(tiktok|tiktokcdn|tiktokcdn-us|tiktokcdn-eu|tiktokv|ibyteimg|byteimg|ibytedtos|byteoversea|muscdn)\.(com|us)$/;

async function openEditor() {
  const [tab] = await chrome.tabs.query({ url: EDITOR + '*' }).catch(() => []);
  if (!tab) return chrome.tabs.create({ url: EDITOR });
  await chrome.tabs.update(tab.id, { active: true });
  await chrome.windows.update(tab.windowId, { focused: true });
  chrome.runtime.sendMessage({ type: 'ready' }).catch(() => {});
}
chrome.action.onClicked.addListener(openEditor);

/** The page usually fetches the file itself; this is the second try when TikTok's server refuses that. */
async function load({ data, url }) {
  if (!data) {
    const u = new URL(url);
    if (u.protocol !== 'https:' || !HOSTS.test(u.hostname)) throw new Error('Not a TikTok address');
  }
  const r = await fetch(data || url);
  if (!r.ok) throw new Error('Status ' + r.status);
  const blob = await r.blob();
  if (!blob.size || !/^(image|video)\//.test(blob.type)) throw new Error('Not a picture or video');
  return blob;
}
chrome.runtime.onMessage.addListener((m, sender, reply) => {
  if (sender.id !== chrome.runtime.id || !sender.tab) return;
  if (m.type === 'sticker') {
    load(m).then(put).then(() => reply({ ok: true }), e => reply({ ok: false, why: String(e.message) }));
    return true;
  }
  if (m.type === 'open') openEditor();
});
