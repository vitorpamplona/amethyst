// Runs first in the frame of an app that must have no network (a napplet, a webxdc app), before any of
// its own code. The frame's Content-Security-Policy already stops its requests; this closes what a
// policy doesn't cover:
// - WebRTC, which no policy names: gone from this window, and the app can make no frame to get another
//   window from (a frame of its own could run a script by `srcdoc` or a `javascript:` address);
// - links that make the browser open a connection by itself (prerender, preconnect, dns-prefetch).
//
// The app shares these prototypes and will change them if it wants out, so everything here is taken
// from the browser first and called through `apply` alone: no method is looked up later.
function amyGuard() {
  'use strict';
  var apply = Reflect.apply;
  var define = Object.defineProperty;
  var describe = Object.getOwnPropertyDescriptor;
  var str = String;
  var S = String.prototype;
  var lowerCase = S.toLowerCase, replaceAll = S.replace, indexOf = S.indexOf, lastIndexOf = S.lastIndexOf, sliceOf = S.slice, trimOf = S.trim, charAt = S.charAt;
  function lower(s) { return apply(lowerCase, s, []); }

  // A pattern that brings its own methods, which `replace` would otherwise look up on the prototype.
  var R = RegExp.prototype;
  function fixed(re) {
    [Symbol.replace, 'exec'].forEach(function (n) { define(re, n, { value: R[n] }); });
    ['flags', 'global', 'unicode', 'sticky', 'ignoreCase'].forEach(function (n) { define(re, n, { value: re[n] }); });
    return re;
  }
  function replace(s, re, to) { re.lastIndex = 0; return apply(replaceAll, s, [re, to]); }

  var RELS = { __proto__: null, stylesheet: 1, icon: 1, alternate: 1, canonical: 1, 'apple-touch-icon': 1, modulepreload: 1, preload: 1, manifest: 1 };
  var FRAMES = { __proto__: null, iframe: 1, frame: 1, frameset: 1, fencedframe: 1, portal: 1, controlledframe: 1, webview: 1, object: 1, embed: 1 };

  function gone(name, target) { try { define(target || window, name, { value: undefined, writable: false, configurable: false }); } catch (_) {} }
  // Replaceable: a webxdc game may carry a stand-in that sends its packets over webxdc's own channel.
  ['RTCPeerConnection', 'webkitRTCPeerConnection', 'mozRTCPeerConnection', 'RTCDataChannel', 'RTCRtpSender', 'RTCRtpReceiver', 'RTCRtpTransceiver', 'RTCCertificate'].forEach(function (n) {
    try { define(window, n, { value: undefined, writable: true, configurable: true }); } catch (_) {}
  });
  gone('XSLTProcessor');

  // Markup. HTML has one way to write a tag's name, so renaming the tags is enough: bgsound is an
  // element with no content that does nothing. Markup set on an element of an XML document is XML, where
  // a tag may have a prefix of any letters.
  var FRAME_TAGS = fixed(/<(\/?)(?:[^\s<>\/:]+:)?(?:iframe|frameset|fencedframe|portal|controlledframe|webview|object)(?![\w\-])/gi);
  var EMPTY_TAGS = fixed(/<(?:[^\s<>\/:]+:)?(?:link|meta|frame|embed)(?![\w\-])/gi);
  var SHADOW = fixed(/shadowrootmode/gi);
  var RULES = fixed(/speculationrules/gi);
  function clean(markup) {
    var s = str(markup);
    s = replace(s, FRAME_TAGS, '<$1no-frame');
    s = replace(s, EMPTY_TAGS, '<bgsound');
    s = replace(s, SHADOW, 'shadowr00tmode');
    return replace(s, RULES, 'speculati0nrules');
  }

  function cleanRel(value) {
    var s = lower(str(value)) + ' ', out = '', word = '';
    for (var i = 0; i < s.length; i++) {
      var c = apply(charAt, s, [i]);
      if (c === ' ' || c === '\t' || c === '\n' || c === '\r' || c === '\f') { if (word && word in RELS) out += (out ? ' ' : '') + word; word = ''; } else word += c;
    }
    return out;
  }
  function localPart(name) { return apply(sliceOf, name, [apply(lastIndexOf, name, [':']) + 1]); }
  // What an attribute may be set to: null drops it. [name] and [value] are strings already.
  function allowed(name, value) {
    var n = lower(localPart(name));
    if (n === 'srcdoc' || n === 'shadowrootmode' || n === 'http-equiv') return null;
    if (n === 'rel') return cleanRel(value);
    if (n === 'type' && lower(apply(trimOf, value, [])) === 'speculationrules') return 'text/plain';
    return value;
  }

  function wrap(proto, name, make) {
    var d = proto && describe(proto, name);
    if (!d || typeof d.value !== 'function') return;
    define(proto, name, { value: make(d.value), writable: false, configurable: false, enumerable: d.enumerable });
  }
  function wrapSetter(proto, name, change) {
    var d = proto && describe(proto, name);
    if (!d || !d.set) return;
    define(proto, name, {
      get: d.get,
      set: function (v) { var r = change(v, this); if (r !== null) apply(d.set, this, [r]); },
      configurable: false,
      enumerable: d.enumerable,
    });
  }
  function cleanArg(index) {
    return function (native) {
      return function () {
        if (index < arguments.length) arguments[index] = clean(arguments[index]);
        return apply(native, this, arguments);
      };
    };
  }

  // Every way to turn text into elements. One this doesn't know (a newer browser's) is taken away.
  var KNOWN = { __proto__: null, innerHTML: 1, outerHTML: 1, getHTML: 1, setHTML: 1, setHTMLUnsafe: 1, insertAdjacentHTML: 1, parseHTML: 1, parseHTMLUnsafe: 1 };
  [Element.prototype, window.ShadowRoot && ShadowRoot.prototype, HTMLTemplateElement.prototype, Document, Document.prototype].forEach(function (p) {
    if (!p) return;
    Object.getOwnPropertyNames(p).forEach(function (n) { if (/HTML/.test(n) && !(n in KNOWN)) gone(n, p); });
    wrapSetter(p, 'innerHTML', clean);
    wrapSetter(p, 'outerHTML', clean);
    wrap(p, 'setHTMLUnsafe', cleanArg(0));
    wrap(p, 'setHTML', cleanArg(0));
    wrap(p, 'parseHTMLUnsafe', cleanArg(0));
    wrap(p, 'parseHTML', cleanArg(0));
    wrap(p, 'insertAdjacentHTML', cleanArg(1));
  });
  wrap(Range.prototype, 'createContextualFragment', cleanArg(0));
  // A whole XML document can also write a tag as an entity, so it is cleaned once it is elements.
  var all = Document.prototype.querySelectorAll, allIn = DocumentFragment.prototype.querySelectorAll;
  var count = describe(NodeList.prototype, 'length').get;
  var localName = describe(Element.prototype, 'localName').get;
  var contentOf = describe(HTMLTemplateElement.prototype, 'content').get;
  var getAttribute = Element.prototype.getAttribute, removeElement = Element.prototype.remove;
  function cleanTree(root, find) {
    var list = apply(find, root, ['*']);
    var n = apply(count, list, []);
    for (var i = 0; i < n; i++) {
      var el = list[i];
      var name = lower(apply(localName, el, []));
      if (name === 'template') {
        var content = null;
        try { content = apply(contentOf, el, []); } catch (_) {}
        if (content) cleanTree(content, allIn);
      } else if (name in FRAMES || name === 'link' || name === 'meta' || (name === 'script' && allowed('type', str(apply(getAttribute, el, ['type']))) === 'text/plain')) {
        apply(removeElement, el, []);
      }
    }
  }
  wrap(DOMParser.prototype, 'parseFromString', function (native) {
    return function (markup, type) {
      var kind = str(type);
      var doc = apply(native, this, [clean(markup), kind]);
      if (kind !== 'text/html') cleanTree(doc, all);
      return doc;
    };
  });
  // An element with a frame's own class, under another name.
  wrap(window.CustomElementRegistry && CustomElementRegistry.prototype, 'define', function (native) {
    return function (name, type, options) {
      var base = options ? options.extends : undefined;
      if (base === undefined) return apply(native, this, [name, type]);
      return apply(native, this, [name, type, { __proto__: null, extends: elementName(str(base)) }]);
    };
  });
  wrap(Document.prototype, 'execCommand', cleanArg(2));
  // A request can parse its answer into a document as well.
  wrapSetter(XMLHttpRequest.prototype, 'responseType', function (v) { return str(v) === 'document' ? null : v; });
  define(XMLHttpRequest.prototype, 'responseXML', { get: function () { return null; }, configurable: false });

  // document.write may hand a tag over in pieces: an unfinished one waits for its end.
  var held = '';
  var nativeWrite = Document.prototype.write;
  function write(end) {
    return function () {
      var s = held;
      for (var i = 0; i < arguments.length; i++) s += str(arguments[i]);
      s += end;
      var open = apply(lastIndexOf, s, ['<']);
      held = open > apply(lastIndexOf, s, ['>']) ? apply(sliceOf, s, [open]) : '';
      apply(nativeWrite, this, [clean(apply(sliceOf, s, [0, s.length - held.length]))]);
    };
  }
  define(Document.prototype, 'write', { value: write(''), writable: false, configurable: false });
  define(Document.prototype, 'writeln', { value: write('\n'), writable: false, configurable: false });

  // Elements by name: a frame comes back as one that does nothing.
  function elementName(name) { return lower(localPart(name)) in FRAMES ? 'no-frame' : name; }
  wrap(Document.prototype, 'createElement', function (native) {
    return function (name, options) { return apply(native, this, options === undefined ? [elementName(str(name))] : [elementName(str(name)), options]); };
  });
  wrap(Document.prototype, 'createElementNS', function (native) {
    return function (ns, name, options) { return apply(native, this, options === undefined ? [ns, elementName(str(name))] : [ns, elementName(str(name)), options]); };
  });
  wrap(DOMImplementation.prototype, 'createDocument', function (native) {
    return function (ns, name, type) { return apply(native, this, [ns, name === null ? null : elementName(str(name)), type === undefined ? null : type]); };
  });

  wrap(Element.prototype, 'setAttribute', function (native) {
    return function (name, value) {
      var n = str(name), v = allowed(n, str(value));
      if (v !== null) apply(native, this, [n, v]);
    };
  });
  wrap(Element.prototype, 'setAttributeNS', function (native) {
    return function (ns, name, value) {
      var n = str(name), v = allowed(n, str(value));
      if (v !== null) apply(native, this, [ns, n, v]);
    };
  });
  wrap(Element.prototype, 'toggleAttribute', function (native) {
    return function (name, force) {
      var n = str(name);
      return allowed(n, '') === null ? false : apply(native, this, force === undefined ? [n] : [n, force]);
    };
  });
  // An attribute made apart from its element.
  var attrName = describe(Attr.prototype, 'localName').get;
  var attrValue = describe(Attr.prototype, 'value');
  function attributeSink(native) {
    return function (attr) {
      var value = apply(attrValue.get, attr, []);
      var v = allowed(apply(attrName, attr, []), value);
      if (v === null) return null;
      if (v !== value) apply(attrValue.set, attr, [v]);
      return apply(native, this, [attr]);
    };
  }
  wrap(Element.prototype, 'setAttributeNode', attributeSink);
  wrap(Element.prototype, 'setAttributeNodeNS', attributeSink);
  wrap(NamedNodeMap.prototype, 'setNamedItem', attributeSink);
  wrap(NamedNodeMap.prototype, 'setNamedItemNS', attributeSink);
  function nodeValue(v, node) {
    var name;
    try { name = apply(attrName, node, []); } catch (_) { return v; }
    return allowed(name, str(v));
  }
  // What null means to the browser's own setter (empty), without meaning "drop it" here.
  function nodeSetter(v, node) { return nodeValue(v === null ? '' : v, node); }
  wrapSetter(Attr.prototype, 'value', nodeSetter);
  wrapSetter(Node.prototype, 'nodeValue', nodeSetter);
  wrapSetter(Node.prototype, 'textContent', nodeSetter);

  wrapSetter(HTMLLinkElement.prototype, 'rel', cleanRel);
  wrapSetter(HTMLMetaElement.prototype, 'httpEquiv', function () { return null; });
  wrapSetter(HTMLScriptElement.prototype, 'type', function (v) { return allowed('type', str(v)); });
  var rel = describe(HTMLLinkElement.prototype, 'rel');
  define(HTMLLinkElement.prototype, 'relList', {
    get: function () {
      var link = this;
      function now() { return apply(rel.get, link, []); }
      function set(v) { apply(rel.set, link, [v]); }
      return {
        supports: function (t) { return lower(str(t)) in RELS; },
        contains: function (t) { return apply(indexOf, ' ' + now() + ' ', [' ' + str(t) + ' ']) >= 0; },
        add: function () { for (var i = 0; i < arguments.length; i++) set(now() + ' ' + str(arguments[i])); },
        remove: function () { for (var i = 0; i < arguments.length; i++) set(apply(replaceAll, ' ' + now() + ' ', [' ' + str(arguments[i]) + ' ', ' '])); },
        get value() { return now(); },
        set value(v) { set(v); },
        toString: now,
      };
    },
    set: function (v) { apply(rel.set, this, [v]); },
    configurable: false,
  });
}
