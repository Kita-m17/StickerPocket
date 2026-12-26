// Runs inside TikTok's page about once a second. Sets the page width, optionally shows only the
// open chat, and lists the stickers on screen. It reads media addresses only, never messages.
(function (o) {
  var messages = location.pathname.indexOf('/messages') === 0;
  if (o.width) {
    var want = 'width=' + o.width + ',initial-scale=' + o.scale + ',minimum-scale=' + o.scale + ',maximum-scale=4';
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
})
