// The shell of a site or a webxdc app in the browser version: between the app's frame and Amethyst's
// page, as files/napplet/shell.html is elsewhere. There an app has an origin of its own whose files the
// browser asks for; here its frame's origin is opaque, so each page starts as an empty one that fetches
// and assembles the app's files itself (site.js), and moving to another page starts another frame.
(function () {
  'use strict';
  var setup = window.__amyShell;
  delete window.__amyShell;
  var bridge = window.__nappletBridge;
  var iframe = null;
  var port = null;
  var helloAllowed = false;

  function json(value) { return JSON.stringify(value).replace(/</g, '\\u003c').replace(/\u2028/g, '\\u2028').replace(/\u2029/g, '\\u2029'); }

  function unbind() {
    var p = port;
    port = null;
    if (p) { p.onmessage = null; try { p.close(); } catch (_) {} }
  }

  function load(page) {
    unbind();
    if (iframe) iframe.remove();
    iframe = document.createElement('iframe');
    iframe.id = 'app';
    iframe.setAttribute('sandbox', 'allow-scripts allow-forms');
    iframe.setAttribute('referrerpolicy', 'no-referrer');
    if (setup.allow) iframe.setAttribute('allow', setup.allow);
    helloAllowed = true;
    iframe.srcdoc = '<!doctype html><html><head><meta charset="utf-8"><script>window.__amySite=' + json(page) + '</' + 'script><script>' + setup.scripts + '</' + 'script></head><body></body></html>';
    document.body.appendChild(iframe);
    iframe.focus();
  }

  function forward(data) {
    if (typeof data !== 'string') { try { data = JSON.stringify(data); } catch (_) { return; } }
    bridge.postMessage(data);
  }
  function fromApp(data) {
    var bytes = data && data.type === 'upload.upload' && data.request && data.request.data;
    if (!(bytes instanceof Blob || bytes instanceof ArrayBuffer)) return forward(data);
    var from = port;
    var reader = new FileReader();
    reader.onload = function () {
      if (from !== port) return;
      data.request.dataBase64 = String(reader.result).split(',')[1] || '';
      delete data.request.data;
      forward(data);
    };
    reader.readAsDataURL(bytes instanceof Blob ? bytes : new Blob([bytes]));
  }

  window.addEventListener('message', function (e) {
    if (!iframe || e.source !== iframe.contentWindow || !e.data) return;
    // One hello per page: the frame's own runtime sends it before any of the app's code runs.
    if (e.data.type === 'napplet.hello' && e.ports && e.ports.length === 1) {
      if (!helloAllowed) return;
      helloAllowed = false;
      port = e.ports[0];
      var p = port;
      p.onmessage = function (m) { if (port === p) fromApp(m.data); };
      return;
    }
    if (e.data.amyShell === 'go' && e.data.page && typeof e.data.page.url === 'string') {
      // The app's own state, for its own next page; what the host decided comes from the host's setup.
      var next = e.data.page;
      load(Object.assign({}, setup.page, { url: next.url, local: next.local, session: next.session, history: next.history, index: next.index, doc: next.doc }));
    }
  });
  bridge.onmessage = function (e) {
    if (!port) return;
    var msg;
    try { msg = JSON.parse(e.data); } catch (_) { return; }
    port.postMessage(msg);
  };

  load(setup.page);
})();
