// Applies the saved theme before the page draws, so it never flashes the wrong colours.
const Theme = (() => {
  const root = document.documentElement, key = 'sticker-pocket-theme';
  const now = { mode: 'auto', colour: 'blue' };
  try { Object.assign(now, JSON.parse(localStorage.getItem(key))); } catch { /* storage is blocked: use the default */ }
  const apply = () => { root.dataset.mode = now.mode; root.dataset.colour = now.colour; };
  apply();
  return {
    now,
    set(change) {
      Object.assign(now, change);
      apply();
      try { localStorage.setItem(key, JSON.stringify(now)); } catch { /* lasts until the page closes */ }
    },
  };
})();
