// What the frame of every app tells Amethyst's page, which can't see into it: a link the user clicked,
// and a wheel turn the app has no use for while it runs inside a feed. Amethyst's page takes them only
// from this frame's own window, and trusts neither: the app could send the same.
function amyFrame(options) {
  'use strict';
  var app = window.top;
  var post = app.postMessage.bind(app);
  function tell(message) { post(message, '*'); }

  // The browser itself says that the user is using this frame, where it can (SandboxFrame.kt).
  function leave(url) { post({ amyFrame: 'link', url: url }, { targetOrigin: '*', includeUserActivation: true }); }

  function linkOf(e) {
    var path = e.composedPath ? e.composedPath() : [];
    for (var i = 0; i < path.length; i++) {
      var n = path[i];
      if (n && (n.localName === 'a' || n.localName === 'area') && n.getAttribute) {
        var href = n.getAttribute('href');
        if (href === null) href = n.getAttribute('xlink:href');
        if (href !== null) return href;
      }
    }
    return null;
  }

  function onClick(e) {
    if (e.defaultPrevented || !e.isTrusted) return;
    var href = linkOf(e);
    if (href === null) return;
    e.preventDefault();
    if (href.charAt(0) === '#') {
      var id = decodeURIComponent(href.slice(1));
      var target = id ? document.getElementById(id) || document.getElementsByName(id)[0] : document.documentElement;
      if (target) target.scrollIntoView();
    } else if (options.links && /^(https?|nostr):/i.test(href.trim())) {
      leave(href.trim());
    }
  }

  function scrolls(node, dx, dy) {
    for (var n = node; n && n.nodeType === 1; n = n.parentElement) {
      var root = n === document.scrollingElement;
      if (dy && n.scrollHeight > n.clientHeight + 1) {
        var y = getComputedStyle(n).overflowY;
        if ((root && y !== 'hidden') || y === 'auto' || y === 'scroll') if (dy < 0 ? n.scrollTop > 0 : n.scrollTop + n.clientHeight < n.scrollHeight - 1) return true;
      }
      if (dx && n.scrollWidth > n.clientWidth + 1) {
        var x = getComputedStyle(n).overflowX;
        if ((root && x !== 'hidden') || x === 'auto' || x === 'scroll') return true;
      }
    }
    return false;
  }
  function onWheel(e) {
    if (e.defaultPrevented || e.ctrlKey || scrolls(e.target, e.deltaX, e.deltaY)) return;
    tell({ amyFrame: 'wheel', dx: e.deltaX, dy: e.deltaY, mode: e.deltaMode, x: e.clientX, y: e.clientY });
  }

  function listen() {
    if (!options.ownLinks) addEventListener('click', onClick);
    if (!options.ownLinks) addEventListener('auxclick', onClick);
    if (options.wheel) addEventListener('wheel', onWheel, { passive: true });
    addEventListener('dragover', function (e) { if (!e.defaultPrevented && e.dataTransfer) e.dataTransfer.dropEffect = 'none'; });
  }
  listen();
  return { tell: tell, leave: leave, listen: listen, app: app };
}
