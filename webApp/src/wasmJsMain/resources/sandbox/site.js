// Runs a site's or a webxdc app's files in a frame that has no origin to serve them from. Every page of
// the app starts here, before any of its code: this asks Amethyst's page for the app's files (it checked
// their hashes), gives each one a blob: address, writes the page with those, and answers what the app
// asks for later (fetch, images, modules, workers) the same way. `location` and `history` can't be
// changed in such a frame, so the app gets stand-ins, and its scripts are rewritten to use them.
(function () {
  'use strict';
  var cfg = window.__amySite;
  delete window.__amySite;
  var frame = amyFrame({ links: cfg.links, wheel: cfg.wheel, ownLinks: true });
  var app = frame.app;
  var shell = window.parent;
  var tell = frame.tell;
  // Natives are only ever called through this: an app that changes Function.prototype.call never sees one.
  var apply = Reflect.apply;
  var define = Object.defineProperty;
  var describe = Object.getOwnPropertyDescriptor;
  // The browser's own, before the guard or the app changes them.
  var nativeSetAttribute = Element.prototype.setAttribute;
  var nativeGetAttribute = Element.prototype.getAttribute;
  var nativeRemoveAttribute = Element.prototype.removeAttribute;
  var nativeWrite = Document.prototype.write;
  var nativeLoad = HTMLMediaElement.prototype.load;
  var nativeFetch = window.fetch.bind(window);
  var parser = new DOMParser();
  var parse = DOMParser.prototype.parseFromString.bind(parser);
  var importModule = function (url) { return import(url); };

  var ORIGIN = 'https://' + cfg.host;
  var page = new URL(cfg.url, ORIGIN + '/');
  var base = page.href;

  // ---- which addresses are the app's own ----

  function own(value, from) {
    if (value === null || value === undefined) return null;
    var s = String(value).trim();
    if (!s || /^(blob|data|javascript|mailto|about):/i.test(s)) return null;
    var u;
    try { u = new URL(s.replace(/^napplet:/i, 'https:'), from || base); } catch (_) { return null; }
    return u.hostname === cfg.host && /^https?:$/.test(u.protocol) ? u : null;
  }

  // ---- files ----

  var asked = new Map();
  // Not from 1: an answer to the page before may still come, and must match nothing here.
  var next = 1 + Math.floor(Math.random() * 1e9);
  var files = new Map();
  function file(path, isPage) {
    var key = (isPage ? 'page ' : '') + path;
    var known = files.get(key);
    if (known) return known;
    var answer = new Promise(function (resolve) {
      var id = next++;
      asked.set(id, resolve);
      tell({ amyFrame: 'file', id: id, path: path, page: !!isPage });
    });
    files.set(key, answer);
    return answer;
  }
  function onHost(e) {
    if (e.source !== app || !e.data || !e.data.amyTop) return;
    e.stopImmediatePropagation();
    if (e.data.amyTop === 'file') {
      var done = asked.get(e.data.id);
      asked.delete(e.data.id);
      if (done) done(e.data.status === 200 ? { type: e.data.type, bytes: e.data.bytes } : null);
    } else if (e.data.amyTop === 'back') {
      move(-1);
    }
  }
  addEventListener('message', onHost);

  function text(f) { return new TextDecoder().decode(f.bytes); }

  // Each blob: address and the app's address it stands for.
  var standsFor = new Map();
  function blobUrl(href, parts, type) {
    var url = URL.createObjectURL(new Blob(parts, { type: type }));
    standsFor.set(url, href);
    return url;
  }
  var made = new Map();
  function once(kind, href, make) {
    var key = kind + ' ' + href;
    if (!made.has(key)) made.set(key, make());
    return made.get(key);
  }
  function raw(u) {
    return once('raw', ORIGIN + u.pathname, async function () {
      var f = await file(u.pathname);
      return f && blobUrl(u.href, [f.bytes], f.type);
    });
  }

  // ---- stylesheets ----

  var CSS_URL = /url\(\s*(?:"([^"]*)"|'([^']*)'|([^'")\s][^)]*?))\s*\)|@import\s+(?:"([^"]*)"|'([^']*)')/gi;
  async function css(source, href, inside) {
    var jobs = [];
    source.replace(CSS_URL, function (all, a, b, c, d, e, at) {
      var imported = d !== undefined || e !== undefined || /@import\s*$/i.test(source.slice(Math.max(0, at - 12), at));
      var ref = [a, b, c, d, e].find(function (x) { return x !== undefined; });
      var u = ref && ref.charAt(0) !== '#' ? own(ref, href) : null;
      jobs.push(!u ? null : imported ? (inside.indexOf(u.pathname) >= 0 ? null : sheet(u, inside)) : raw(u));
      return all;
    });
    var urls = await Promise.all(jobs);
    var i = 0;
    return source.replace(CSS_URL, function (all) {
      var url = urls[i++];
      if (!url) return all;
      return /^@import/i.test(all) ? '@import "' + url + '"' : 'url("' + url + '")';
    });
  }
  function sheet(u, inside) {
    return once('css', ORIGIN + u.pathname, async function () {
      var f = await file(u.pathname);
      return f && blobUrl(u.href, [await css(text(f), u.href, (inside || []).concat(u.pathname))], 'text/css');
    });
  }

  // ---- scripts ----

  var WINDOW_LOCATION = /(?<![\w$.])(window|self|document|globalThis)\s*\.\s*location\b(\s*=(?![=>]))?/g;
  var BARE_LOCATION = /(?<![\w$.\-'"`])location(?=\s*(?:\?\.|\.)\s*(?:href|pathname|search|hash|origin|host|hostname|protocol|port|assign|replace|reload)\b)/g;
  var DYNAMIC_IMPORT = /(?<![\w$.])import\s*\((?!\s*\))/g;
  var STATIC_IMPORT = /(\bfrom|(?<![\w$.])import)(\s*)(["'])([^"'\n\\]+)\3/g;
  var LITERAL_IMPORT = /(?<![\w$.])import\s*\(\s*(?:\/\*[^*]*\*\/\s*)*(["'`])([^"'`\n\\$]+)\1/g;

  function script(source, href) {
    return source
      .replace(WINDOW_LOCATION, function (_, holder, assigned) { return assigned ? '__amyHolder(' + holder + ').location=' : '__amyLocation(' + holder + '.location)'; })
      .replace(BARE_LOCATION, '__amyLocation(location)')
      .replace(DYNAMIC_IMPORT, function () { return '__amyImport(' + JSON.stringify(href) + ','; });
  }
  function classic(u) {
    return once('js', ORIGIN + u.pathname, async function () {
      var f = await file(u.pathname);
      return f && blobUrl(u.href, [script(text(f), u.href)], 'text/javascript');
    });
  }

  // The page's own import map, by whole name or by the folder it names.
  var authored = {};
  function named(spec) {
    if (Object.prototype.hasOwnProperty.call(authored, spec)) return authored[spec];
    var best = '';
    for (var k in authored) if (k.slice(-1) === '/' && spec.indexOf(k) === 0 && k.length > best.length) best = k;
    return best ? authored[best] + spec.slice(best.length) : null;
  }
  function moduleOf(spec, href) {
    var address = named(spec);
    if (address === null) address = /^(\.{0,2}\/|https?:|napplet:)/i.test(spec) ? spec : null;
    return address === null ? null : own(address, address === spec ? href : base);
  }
  function keyOf(u) { return ORIGIN + u.pathname + u.search; }

  // Every module reachable from what the page names, so one import map can name them all, cycles too.
  var modules = new Map();
  function specifiers(source) {
    var found = [];
    source.replace(STATIC_IMPORT, function (_, k, s, q, spec) { found.push(spec); return ''; });
    source.replace(LITERAL_IMPORT, function (_, q, spec) { found.push(spec); return ''; });
    return found;
  }
  function gather(u) {
    var key = keyOf(u);
    if (modules.has(key)) return modules.get(key).ready;
    var m = { key: key, href: u.href, source: null, url: null, ready: null };
    modules.set(key, m);
    m.ready = (async function () {
      var f = await file(u.pathname);
      if (!f) return;
      m.source = text(f);
      if (/\bjson\b/.test(f.type)) return;
      await gatherFrom(m.source, u.href);
    })();
    // A cycle would wait for itself, so nobody waits for what is already on its way: see settled().
    pending.push(m.ready);
    return m.ready;
  }
  var pending = [];
  function gatherFrom(source, href) {
    specifiers(source).forEach(function (spec) { var u = moduleOf(spec, href); if (u) gather(u); });
  }
  async function settled() {
    for (var i = 0; i < pending.length; i++) await pending[i];
    pending = [];
  }
  function moduleText(source, href, address) {
    return script(source, href)
      .replace(/\bimport\s*\.\s*meta\s*\.\s*url\b/g, JSON.stringify(href))
      .replace(STATIC_IMPORT, function (all, keyword, space, quote, spec) {
        var u = moduleOf(spec, href);
        var to = u && address(keyOf(u));
        return to ? keyword + space + JSON.stringify(to) : all;
      });
  }
  // The first page's modules name each other by address, through the import map.
  var mapped = {};
  function mapModules() {
    modules.forEach(function (m) {
      if (m.source === null || m.url) return;
      m.url = blobUrl(m.href, [moduleText(m.source, m.href, function (key) { var o = modules.get(key); return o && o.source !== null ? key : null; })], 'text/javascript');
      mapped[m.key] = m.url;
    });
  }
  // One the page never named (a computed import): its blob names those of its own imports, made first.
  function lateModule(key, inside) {
    var m = modules.get(key);
    if (!m || m.source === null) return null;
    if (m.url) return m.url;
    if (inside.indexOf(key) >= 0) return null;
    m.url = blobUrl(m.href, [moduleText(m.source, m.href, function (k) { return lateModule(k, inside.concat(key)); })], 'text/javascript');
    return m.url;
  }
  async function moduleUrl(u) {
    gather(u);
    await settled();
    return lateModule(keyOf(u), []);
  }
  define(window, '__amyImport', {
    value: async function (from, spec) {
      var s = String(spec);
      var u = standsFor.has(s) ? new URL(standsFor.get(s)) : moduleOf(s, from);
      if (!u) return importModule(s);
      var url = await moduleUrl(u);
      if (!url) throw new TypeError('Failed to fetch dynamically imported module: ' + u.href);
      return importModule(url);
    },
  });

  // ---- location and history ----

  function sameDocument(u) { return u.pathname === page.pathname && u.search === page.search; }
  function go(u, replace) {
    entries = entries.slice(0, index + (replace ? 0 : 1));
    entries.push({ url: u.href, state: null, doc: cfg.doc + 1 });
    index = entries.length - 1;
    leave(u.href, cfg.doc + 1);
  }
  function leave(url, doc) {
    onHide();
    shell.postMessage({ amyShell: 'go', page: { url: url, local: local.all(), session: session.all(), history: entries, index: index, doc: doc } }, '*');
  }
  function navigate(value, replace) {
    var u = own(value);
    if (!u) {
      var out;
      try { out = new URL(String(value), base); } catch (_) { throw new DOMException('Invalid URL', 'SyntaxError'); }
      if (cfg.links && /^(https?|nostr):$/.test(out.protocol)) frame.leave(out.href);
      return;
    }
    if (sameDocument(u) && u.hash !== page.hash) return toHash(u, replace);
    go(u, replace);
  }
  function toHash(u, replace) {
    var old = page.href;
    if (replace) entries[index] = { url: u.href, state: null, doc: cfg.doc };
    else { entries = entries.slice(0, index + 1); entries.push({ url: u.href, state: null, doc: cfg.doc }); index++; }
    page = u;
    moved();
    showHash();
    setTimeout(function () {
      dispatchEvent(new PopStateEvent('popstate', { state: null }));
      dispatchEvent(new HashChangeEvent('hashchange', { oldURL: old, newURL: u.href }));
    });
  }
  function showHash() {
    var id = decodeURIComponent(page.hash.slice(1));
    var target = id && (document.getElementById(id) || document.getElementsByName(id)[0]);
    if (target) target.scrollIntoView();
  }

  var entries = cfg.history || [{ url: page.href, state: null, doc: cfg.doc }];
  var index = cfg.index || 0;
  function moved() { tell({ amyFrame: 'depth', depth: index }); }
  function move(by) {
    var to = index + by;
    if (!entries[to]) return;
    index = to;
    var entry = entries[to];
    if (entry.doc !== cfg.doc) return leave(entry.url, entry.doc);
    var old = page;
    page = new URL(entry.url);
    moved();
    dispatchEvent(new PopStateEvent('popstate', { state: entry.state }));
    if (old.hash !== page.hash) dispatchEvent(new HashChangeEvent('hashchange', { oldURL: old.href, newURL: page.href }));
  }

  var location = {};
  function part(name, get, set) { define(location, name, { get: get, set: set || function () {}, enumerable: true }); }
  part('href', function () { return page.href; }, function (v) { navigate(v); });
  ['protocol', 'host', 'hostname', 'port'].forEach(function (n) { part(n, function () { return page[n]; }); });
  ['pathname', 'search', 'hash'].forEach(function (n) {
    part(n, function () { return page[n]; }, function (v) { var u = new URL(page.href); u[n] = v; if (u.href !== page.href) navigate(u.href); });
  });
  part('origin', function () { return ORIGIN; });
  part('ancestorOrigins', function () { return { length: 0 }; });
  define(location, 'assign', { value: function (v) { navigate(v); } });
  define(location, 'replace', { value: function (v) { navigate(v, true); } });
  define(location, 'reload', { value: function () { leave(page.href, cfg.doc); } });
  define(location, 'toString', { value: function () { return page.href; } });
  var realLocation = window.location;
  define(window, '__amyLocation', { value: function (l) { return l === realLocation ? location : l; } });
  define(window, '__amyHolder', {
    value: function (o) { return o === window || o === document ? { set location(v) { navigate(v); } } : o; },
  });

  function record(replace) {
    return function (state, _, url) {
      var u = url === undefined || url === null ? new URL(page.href) : own(url);
      if (!u) throw new DOMException('That address is not this app\'s', 'SecurityError');
      var entry = { url: u.href, state: structuredClone(state === undefined ? null : state), doc: cfg.doc };
      if (replace) entries[index] = entry;
      else { entries = entries.slice(0, index + 1); entries.push(entry); index++; }
      page = u;
      moved();
    };
  }
  define(History.prototype, 'pushState', { value: record(false), writable: true, configurable: true });
  define(History.prototype, 'replaceState', { value: record(true), writable: true, configurable: true });
  define(History.prototype, 'state', { get: function () { return entries[index].state; }, configurable: true });
  define(History.prototype, 'length', { get: function () { return entries.length; }, configurable: true });
  define(History.prototype, 'go', { value: function (n) { if (n) setTimeout(move, 0, n); else location.reload(); }, writable: true, configurable: true });
  define(History.prototype, 'back', { value: function () { setTimeout(move, 0, -1); }, writable: true, configurable: true });
  define(History.prototype, 'forward', { value: function () { setTimeout(move, 0, 1); }, writable: true, configurable: true });
  // The Navigation API would show the frame's real address.
  try { define(window, 'navigation', { value: undefined, writable: true, configurable: true }); } catch (_) {}

  ['URL', 'documentURI'].forEach(function (n) { define(document, n, { get: function () { return page.href; }, configurable: true }); });
  define(document, 'baseURI', { get: function () { return base; }, configurable: true });
  define(document, 'referrer', { get: function () { return ''; }, configurable: true });
  define(document, 'domain', { get: function () { return cfg.host; }, set: function () {}, configurable: true });
  define(Node.prototype, 'baseURI', { get: function () { return base; }, configurable: true });
  try { define(window, 'origin', { value: ORIGIN, writable: true, configurable: true }); } catch (_) {}

  // ---- storage: Amethyst's page keeps it, for this account and this app ----

  var MAX_STORED = 5 * 1024 * 1024;
  function storage(initial, save) {
    var items = new Map(Object.entries(initial || {}));
    var size = 0;
    items.forEach(function (v, k) { size += k.length + v.length; });
    var api = {
      getItem: function (k) { var v = items.get(String(k)); return v === undefined ? null : v; },
      setItem: function (k, v) {
        k = String(k); v = String(v);
        var old = items.get(k);
        var grown = size + v.length - (old === undefined ? -k.length : old.length);
        if (grown > MAX_STORED) throw new DOMException('The storage is full', 'QuotaExceededError');
        size = grown;
        items.set(k, v);
        if (save) save(k, v);
      },
      removeItem: function (k) {
        k = String(k);
        var old = items.get(k);
        if (old === undefined) return;
        size -= k.length + old.length;
        items.delete(k);
        if (save) save(k, null);
      },
      clear: function () { items.clear(); size = 0; if (save) save(null, null); },
      key: function (i) { var k = Array.from(items.keys())[i]; return k === undefined ? null : k; },
    };
    Object.setPrototypeOf(api, Storage.prototype);
    return {
      all: function () { return Object.fromEntries(items); },
      proxy: new Proxy(api, {
        get: function (t, k) { if (k === 'length') return items.size; if (Object.prototype.hasOwnProperty.call(t, k) || typeof k === 'symbol') return t[k]; return items.has(k) ? items.get(k) : undefined; },
        set: function (t, k, v) { api.setItem(k, v); return true; },
        has: function (t, k) { return items.has(k) || k in t; },
        deleteProperty: function (t, k) { api.removeItem(k); return true; },
        ownKeys: function () { return Array.from(items.keys()); },
        getOwnPropertyDescriptor: function (t, k) { return items.has(k) ? { value: items.get(k), writable: true, enumerable: true, configurable: true } : undefined; },
      }),
    };
  }
  var changes = {};
  var saving = false;
  function flush() { saving = false; var c = changes; changes = {}; tell({ amyFrame: 'store', changes: c }); }
  function save(k, v) {
    if (k === null) changes = { '': null }; else changes['k' + k] = v;
    if (!saving) { saving = true; setTimeout(flush, 50); }
  }
  function onHide() { if (saving) flush(); }
  var local = storage(cfg.local, save);
  var session = storage(cfg.session, null);
  define(window, 'localStorage', { value: local.proxy, configurable: true });
  define(window, 'sessionStorage', { value: session.proxy, configurable: true });
  // The frame has none of these, and says so by throwing: an app that checks finds them missing instead.
  ['indexedDB', 'caches'].forEach(function (n) {
    try { delete Window.prototype[n]; delete window[n]; } catch (_) {}
    if (n in window) try { define(window, n, { value: undefined, writable: true, configurable: true }); } catch (_) {}
  });
  try { delete Navigator.prototype.serviceWorker; } catch (_) {}
  if (cfg.webxdc) {
    var LOG = '\u0000webxdc ';
    define(window, '__webxdcStore', {
      value: {
        load: function () { var all = local.all(); return Object.keys(all).filter(function (k) { return k.indexOf(LOG) === 0; }).map(function (k) { return JSON.parse(all[k]); }); },
        save: function (u) { local.proxy.setItem(LOG + u.serial, JSON.stringify(u)); },
      },
    });
  }

  // ---- what the app asks for as it runs ----

  function missing() { return new Response('', { status: 404, statusText: 'Not Found' }); }
  define(window, 'fetch', {
    value: async function (input, init) {
      var request = typeof input === 'object' && input !== null && 'url' in input ? input : null;
      var address = request ? request.url : String(input);
      var u = own(address);
      if (!u) return nativeFetch(input, init);
      var method = ((init && init.method) || (request && request.method) || 'GET').toUpperCase();
      if (method !== 'GET' && method !== 'HEAD') return new Response('', { status: 405 });
      var f = await file(u.pathname);
      if (!f) return missing();
      var r = new Response(method === 'HEAD' ? null : f.bytes, { status: 200, headers: { 'Content-Type': f.type, 'Content-Length': String(f.bytes.byteLength) } });
      define(r, 'url', { value: u.href });
      return r;
    },
    writable: true,
    configurable: true,
  });

  var xhr = XMLHttpRequest.prototype;
  var nativeOpen = xhr.open;
  var nativeSend = xhr.send;
  var nativeAbort = xhr.abort;
  var local_ = new WeakMap();
  xhr.open = function (method, url, async) {
    var u = own(url);
    local_.delete(this);
    if (!u) return apply(nativeOpen, this, arguments);
    if (async === false) throw new DOMException('Synchronous requests for the app\'s own files are not available here', 'NetworkError');
    local_.set(this, u);
    return apply(nativeOpen, this, ['GET', 'data:,']);
  };
  xhr.send = function (body) {
    var u = local_.get(this);
    if (!u) return apply(nativeSend, this, [body]);
    var x = this;
    raw(u).then(function (url) {
      if (local_.get(x) !== u) return;
      var type = x.responseType;
      var timeout = x.timeout;
      apply(nativeOpen, x, ['GET', url || 'blob:null/missing']);
      x.responseType = type;
      x.timeout = timeout;
      apply(nativeSend, x, []);
    });
  };
  xhr.abort = function () { local_.delete(this); return apply(nativeAbort, this, []); };

  // A worker's own file comes later than the worker: a stub starts, and takes the file as its first message.
  ['Worker'].forEach(function (name) {
    var Native = window[name];
    if (!Native) return;
    var STUB = 'self.__amyLocation=function(l){return l};self.__amyHolder=function(o){return o};' +
      'self.addEventListener("message",function first(e){self.removeEventListener("message",first);e.stopImmediatePropagation();' +
      'var u=e.data;if(u.module)import(u.url);else importScripts(u.url)});';
    var Wrapped = function (url, options) {
      var u = own(url);
      if (!u) return new Native(url, options);
      var asModule = !!options && options.type === 'module';
      var worker = new Native(URL.createObjectURL(new Blob([STUB], { type: 'text/javascript' })), { name: options && options.name });
      var waiting = [];
      var post = worker.postMessage;
      worker.postMessage = function () { waiting.push(arguments); };
      (asModule ? moduleUrl(u) : classic(u)).then(function (src) {
        if (!src) return worker.dispatchEvent(new ErrorEvent('error', { message: 'No such file: ' + u.pathname }));
        delete worker.postMessage;
        apply(post, worker, [{ url: src, module: asModule }]);
        // A module worker listens once its imports ran.
        setTimeout(function () { waiting.forEach(function (a) { apply(post, worker, a); }); }, asModule ? 300 : 0);
      });
      return worker;
    };
    Wrapped.prototype = Native.prototype;
    window[name] = Wrapped;
  });
  try { define(window, 'SharedWorker', { value: undefined, writable: true, configurable: true }); } catch (_) {}

  window.open = function (url) {
    if (url) { var u = own(url); if (u) navigate(u.href); else navigate(url); }
    return null;
  };

  // ---- elements ----

  var XLINK = 'http://www.w3.org/1999/xlink';
  function kindOf(el, name) {
    switch (el.localName) {
      case 'script': return name === 'src' ? 'script' : null;
      case 'link': return name === 'href' ? 'link' : null;
      case 'img': return name === 'src' ? 'raw' : name === 'srcset' ? 'srcset' : null;
      case 'source': return name === 'src' ? 'raw' : name === 'srcset' ? 'srcset' : null;
      case 'video': return name === 'src' || name === 'poster' ? 'raw' : null;
      case 'audio': case 'track': case 'input': return name === 'src' ? 'raw' : null;
      case 'image': case 'use': case 'feImage': return name === 'href' || name === 'xlink:href' ? 'raw' : null;
      default: return null;
    }
  }
  function resolve(el, kind, value, from) {
    if (kind === 'srcset') return srcset(value, from);
    var u = own(value, from);
    if (!u) return null;
    if (kind === 'script') return (el.getAttribute('type') || '').trim().toLowerCase() === 'module' ? moduleUrl(u) : classic(u);
    if (kind === 'link') {
      var rel = ' ' + (el.getAttribute('rel') || '').toLowerCase() + ' ';
      if (rel.indexOf(' stylesheet ') >= 0) return sheet(u);
      return rel.indexOf('preload ') >= 0 ? Promise.resolve('data:,') : raw(u);
    }
    return raw(u).then(function (url) { return url && u.hash ? url + u.hash : url; });
  }
  function srcset(value, from) {
    var any = false;
    var jobs = String(value).split(/,\s+|,(?=\S+\s)/).map(function (candidate) {
      var bits = candidate.trim().split(/\s+/);
      var u = own(bits[0], from);
      if (!u) return candidate;
      any = true;
      return raw(u).then(function (url) { return url ? [url].concat(bits.slice(1)).join(' ') : ''; });
    });
    return any ? Promise.all(jobs).then(function (all) { return all.filter(Boolean).join(', '); }) : null;
  }

  // The address the app gave an element, which it reads back; the browser has the blob's.
  var given = new WeakMap();
  function give(el, name, value) {
    var kind = kindOf(el, name);
    var job = kind && resolve(el, kind, value);
    var names = given.get(el);
    if (names) delete names[name];
    if (!job) return false;
    if (!names) given.set(el, (names = {}));
    names[name] = String(value);
    apply(nativeRemoveAttribute, el, [name]);
    job.then(function (url) {
      if (given.get(el)[name] !== String(value)) return;
      apply(nativeSetAttribute, el, [name, url || 'data:,']);
      // A film looks at its sources only as they are added.
      var film = el.localName === 'source' && name === 'src' ? el.parentElement : null;
      if (film instanceof HTMLMediaElement && (film.networkState === 0 || film.networkState === 3) && !film.hasAttribute('src')) apply(nativeLoad, film, []);
    });
    return true;
  }
  function guarded(proto, name, make) {
    var d = describe(proto, name);
    define(proto, name, { value: make(d.value), writable: true, configurable: true, enumerable: d.enumerable });
  }
  function patchElements() {
    // The browser's own would lead the frame away, to a refusal in the app's place.
    HTMLFormElement.prototype.submit = function () { submit(this, null); };
    guarded(Element.prototype, 'setAttribute', function (native) {
      return function (name, value) { if (!give(this, String(name).toLowerCase(), value)) apply(native, this, [name, value]); };
    });
    guarded(Element.prototype, 'setAttributeNS', function (native) {
      return function (ns, name, value) {
        if ((ns === XLINK || ns === null) && give(this, String(name).toLowerCase(), value)) return;
        apply(native, this, [ns, name, value]);
      };
    });
    guarded(Element.prototype, 'getAttribute', function (native) {
      return function (name) {
        var names = given.get(this);
        var v = names && names[String(name).toLowerCase()];
        return v !== undefined && v !== false ? v : apply(native, this, [name]);
      };
    });
    [['HTMLScriptElement', 'src'], ['HTMLLinkElement', 'href'], ['HTMLImageElement', 'src'], ['HTMLImageElement', 'srcset'], ['HTMLMediaElement', 'src'],
      ['HTMLSourceElement', 'src'], ['HTMLSourceElement', 'srcset'], ['HTMLVideoElement', 'poster'], ['HTMLTrackElement', 'src'], ['HTMLInputElement', 'src']].forEach(function (p) {
      var proto = window[p[0]] && window[p[0]].prototype;
      var d = proto && describe(proto, p[1]);
      if (!d) return;
      define(proto, p[1], {
        get: function () {
          var names = given.get(this);
          if (names && names[p[1]] !== undefined) { var u = own(names[p[1]]); return u ? u.href : names[p[1]]; }
          var v = apply(d.get, this, []);
          return standsFor.get(v) || String(v).replace(/^napplet:/, 'https:');
        },
        set: function (v) { if (!give(this, p[1], v)) apply(d.set, this, [v]); },
        configurable: true,
        enumerable: true,
      });
    });
    define(HTMLMediaElement.prototype, 'currentSrc', (function (d) {
      return { get: function () { var v = apply(d.get, this, []); return standsFor.get(v) || v; }, configurable: true, enumerable: true };
    })(describe(HTMLMediaElement.prototype, 'currentSrc')));
    window.Audio = function (src) {
      var a = document.createElement('audio');
      a.preload = 'auto';
      if (src !== undefined) a.src = src;
      return a;
    };
    window.Audio.prototype = HTMLAudioElement.prototype;
    // A link's parts read as the app's address, whichever way it was written.
    ['href', 'origin', 'protocol', 'host', 'hostname', 'port', 'pathname', 'search', 'hash'].forEach(function (n) {
      var d = describe(HTMLAnchorElement.prototype, n);
      if (!d) return;
      define(HTMLAnchorElement.prototype, n, {
        get: function () {
          var href = apply(nativeGetAttribute, this, ['href']);
          var u = href === null ? null : own(href);
          return u ? (n === 'origin' ? ORIGIN : u[n]) : apply(d.get, this, []);
        },
        set: d.set,
        configurable: true,
        enumerable: true,
      });
    });
    var attach = Element.prototype.attachShadow;
    define(Element.prototype, 'attachShadow', {
      value: function (init) { var root = apply(attach, this, [init]); watcher.observe(root, WATCHED); return root; },
      writable: true,
      configurable: true,
    });
  }

  // Elements the app made from markup, which no setter saw.
  var REFS = ['src', 'href', 'srcset', 'poster', 'xlink:href'];
  // What an element of the page's own markup still waits for: { attribute: address }.
  var LATER = 'data-amy-later';
  var MEDIA_WAIT_MS = 250;
  function adopt(el) {
    if (el.nodeType !== 1) return;
    if (el.localName === 'style') return styled(el);
    var waiting = apply(nativeGetAttribute, el, [LATER]);
    if (waiting !== null) {
      apply(nativeRemoveAttribute, el, [LATER]);
      var refs = JSON.parse(waiting);
      for (var name in refs) give(el, name, refs[name]);
    }
    for (var i = 0; i < REFS.length; i++) {
      var v = apply(nativeGetAttribute, el, [REFS[i]]);
      if (v !== null && !standsFor.has(v)) give(el, REFS[i], v);
    }
    inlineStyle(el);
  }
  function inlineStyle(el) {
    var s = apply(nativeGetAttribute, el, ['style']);
    if (!s || !/url\(/i.test(s) || !hasOwnUrl(s)) return;
    css(s, base, []).then(function (to) { if (to !== s && apply(nativeGetAttribute, el, ['style']) === s) apply(nativeSetAttribute, el, ['style', to]); });
  }
  function hasOwnUrl(s) {
    var found = false;
    s.replace(CSS_URL, function (all, a, b, c, d, e) { if (own(a || b || c || d || e || '')) found = true; return all; });
    return found;
  }
  function styled(el) {
    var s = el.textContent;
    if (!hasOwnUrl(s)) return;
    css(s, base, []).then(function (to) { if (el.textContent === s && to !== s) el.textContent = to; });
  }
  var WATCHED = { childList: true, subtree: true, attributes: true, attributeFilter: ['style'] };
  var watcher = new MutationObserver(function (records) {
    records.forEach(function (r) {
      if (r.type === 'attributes') return inlineStyle(r.target);
      if (r.target.localName === 'style') styled(r.target);
      r.addedNodes.forEach(function (n) {
        if (n.nodeType !== 1) return;
        adopt(n);
        n.querySelectorAll('[src],[href],[srcset],[poster],[style],[' + LATER + '],style').forEach(adopt);
      });
    });
  });

  // ---- links and forms ----

  function onClick(e) {
    if (e.defaultPrevented) return;
    var path = e.composedPath();
    for (var i = 0; i < path.length; i++) {
      var n = path[i];
      if (!n || (n.localName !== 'a' && n.localName !== 'area') || !n.getAttribute) continue;
      var href = n.getAttribute('href');
      if (href === null) continue;
      if (/^javascript:/i.test(href.trim())) return;
      e.preventDefault();
      if (own(href)) { if (!n.hasAttribute('download')) navigate(href); } else if (e.isTrusted && !/^(blob|data):/i.test(href)) navigate(href);
      return;
    }
  }
  function onSubmit(e) {
    if (e.defaultPrevented) return;
    e.preventDefault();
    submit(e.target, e.submitter);
  }
  function submit(form, submitter) {
    var action = (submitter && submitter.getAttribute('formaction')) || form.getAttribute('action') || page.href;
    var u = own(action);
    if (!u || (form.getAttribute('method') || 'get').toLowerCase() !== 'get') return;
    u.search = new URLSearchParams(new FormData(form)).toString();
    navigate(u.href);
  }

  // ---- the page itself ----

  function failed(message) {
    document.body.textContent = message;
    moved();
  }

  async function start() {
    var f = await file(page.pathname, true);
    if (!f) return failed(cfg.missing);
    if (!/html/.test(f.type)) return showFile(f);
    var doc = parse(text(f), 'text/html');
    var authoredBase = doc.querySelector('base[href]');
    if (authoredBase) {
      var b = own(authoredBase.getAttribute('href'));
      if (b) base = b.href;
    }
    doc.querySelectorAll('base').forEach(function (n) { n.remove(); });
    // Its own policy names an origin it doesn't have here; the host's stands.
    doc.querySelectorAll('meta[http-equiv]').forEach(function (n) {
      n.remove();
    });
    doc.querySelectorAll('[integrity]').forEach(function (n) { if (own(n.getAttribute('src') || n.getAttribute('href'))) n.removeAttribute('integrity'); });
    if (cfg.offline) tidy(doc);

    doc.querySelectorAll('script[type="importmap" i]').forEach(function (n) {
      try { Object.assign(authored, JSON.parse(n.textContent).imports || {}); } catch (_) {}
      n.remove();
    });

    var jobs = [];
    // Pictures and films don't hold the page up: one that isn't here soon is given to its element later.
    var media = [];
    var later = async function (n, name, value, job) {
      n.removeAttribute(name);
      var refs = JSON.parse(n.getAttribute(LATER) || '{}');
      refs[name] = value;
      n.setAttribute(LATER, JSON.stringify(refs));
      var url = await job;
      refs = JSON.parse(n.getAttribute(LATER) || '{}');
      delete refs[name];
      if (Object.keys(refs).length) n.setAttribute(LATER, JSON.stringify(refs)); else n.removeAttribute(LATER);
      n.setAttribute(name, url || 'data:,');
    };
    var each = function (list, run) { list.forEach(function (n) { jobs.push(run(n)); }); };
    each(doc.querySelectorAll('script'), async function (n) {
      var type = (n.getAttribute('type') || '').trim().toLowerCase();
      var src = n.getAttribute('src');
      if (type === 'module') {
        if (src === null) return gatherFrom(n.textContent, base);
        var u = moduleOf(src, base) || own(src);
        if (u) gather(u);
      } else if (!type || /(java|ecma)script/.test(type)) {
        var s = src === null ? null : own(src);
        if (src === null) n.textContent = script(n.textContent, base);
        else if (s) apply(nativeSetAttribute, n, ['src', (await classic(s)) || 'data:,']);
      }
    });
    each(doc.querySelectorAll('link[href]'), async function (n) {
      var rel = ' ' + (n.getAttribute('rel') || '').toLowerCase() + ' ';
      if (!own(n.getAttribute('href'))) return;
      if (rel.indexOf(' stylesheet ') < 0) return n.remove();
      apply(nativeSetAttribute, n, ['href', (await sheet(own(n.getAttribute('href')))) || 'data:,']);
    });
    each(doc.querySelectorAll('style'), async function (n) { n.textContent = await css(n.textContent, base, []); });
    each(doc.querySelectorAll('[style*="url(" i]'), async function (n) { n.setAttribute('style', await css(n.getAttribute('style'), base, [])); });
    each(doc.querySelectorAll('[src],[srcset],[poster],image,use'), async function (n) {
      for (var i = 0; i < REFS.length; i++) {
        var v = n.getAttribute(REFS[i]);
        var kind = kindOf(n, REFS[i]);
        if (v === null || !kind || kind === 'script' || kind === 'link') continue;
        var job = resolve(n, kind, v, base);
        if (job) media.push(later(n, REFS[i], v, job));
      }
    });
    // Handlers written in the markup use location too.
    doc.querySelectorAll('*').forEach(function (n) {
      for (var i = 0; i < n.attributes.length; i++) {
        var a = n.attributes[i];
        if (/^on/i.test(a.name) && /location/.test(a.value)) a.value = script(a.value, base);
      }
    });
    await Promise.all(jobs);
    await settled();
    await Promise.race([Promise.all(media), new Promise(function (done) { setTimeout(done, MEDIA_WAIT_MS); })]);
    mapModules();
    doc.querySelectorAll('script[type="module" i]').forEach(function (n) {
      var src = n.getAttribute('src');
      if (src === null) { n.textContent = moduleText(n.textContent, base, function (key) { return mapped[key] ? key : null; }); return; }
      var u = moduleOf(src, base) || own(src);
      if (u) apply(nativeSetAttribute, n, ['src', mapped[keyOf(u)] || 'data:,']);
    });
    doc.querySelectorAll('noscript').forEach(function (n) { n.remove(); });

    var imports = Object.assign({}, mapped);
    for (var name in authored) {
      var to = own(authored[name], base);
      if (!to) imports[name] = authored[name];
      else if (mapped[keyOf(to)]) imports[name] = mapped[keyOf(to)];
    }
    var first = [];
    if (cfg.csp) first.push(meta(doc, cfg.csp));
    var ours = doc.createElement('base');
    ours.setAttribute('href', base.replace(/^https?:/, 'napplet:'));
    first.push(ours);
    if (Object.keys(imports).length) {
      var map = doc.createElement('script');
      map.setAttribute('type', 'importmap');
      map.textContent = JSON.stringify({ imports: imports }).replace(/</g, '\\u003c');
      first.push(map);
    }
    doc.head.prepend.apply(doc.head, first);
    var html = '<!doctype html>' + doc.documentElement.outerHTML;

    // The guard goes over ours: what it refuses never reaches them.
    patchElements();
    if (cfg.offline) amyGuard();
    // Opening the document again drops every listener, so ours come back first.
    document.open();
    addEventListener('message', onHost);
    addEventListener('pagehide', onHide);
    frame.listen();
    addEventListener('click', onClick);
    addEventListener('auxclick', onClick);
    addEventListener('submit', onSubmit);
    watcher.observe(document, WATCHED);
    moved();
    apply(nativeWrite, document, [html]);
    document.close();
    if (page.hash) addEventListener('load', showHash);
  }
  function meta(doc, policy) {
    var m = doc.createElement('meta');
    m.setAttribute('http-equiv', 'Content-Security-Policy');
    m.setAttribute('content', policy);
    return m;
  }
  // An offline app's markup, without what the guard also keeps its scripts from adding.
  function tidy(root) {
    root.querySelectorAll('link').forEach(function (n) { if (!/\bstylesheet\b/i.test(n.getAttribute('rel') || '')) n.remove(); });
    root.querySelectorAll('script[type="speculationrules" i]').forEach(function (n) { n.remove(); });
    root.querySelectorAll('iframe,frame,frameset,object,embed,fencedframe,portal').forEach(function (n) { n.remove(); });
    root.querySelectorAll('template').forEach(function (n) { n.removeAttribute('shadowrootmode'); tidy(n.content); });
  }
  function showFile(f) {
    if (/^image\//.test(f.type)) { var img = new Image(); img.src = URL.createObjectURL(new Blob([f.bytes], { type: f.type })); img.style.maxWidth = '100%'; document.body.appendChild(img); } else {
      var pre = document.createElement('pre');
      pre.textContent = text(f);
      document.body.appendChild(pre);
    }
    moved();
  }

  start().catch(function (e) { console.error(e); failed(cfg.missing); });
})();
