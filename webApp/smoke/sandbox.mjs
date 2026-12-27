// Runs the sandbox of napplets, nSites and webxdc apps in Chromium, with apps that try to get out of it:
//
//   node sandbox.mjs
//
// It uses the shipped files (sandbox.html, sandbox/*.js) and the scripts inside SandboxFrame.kt and
// SandboxPages.kt, in a page with the site's own Content-Security-Policy, so it needs no build.
import { readFileSync } from 'node:fs'
import { createServer } from 'node:http'
import { createServer as createSocketServer } from 'node:net'
import { extname } from 'node:path'
import { chromium } from 'playwright'

const REPO = new URL('../../', import.meta.url)
const read = path => readFileSync(new URL(path, REPO), 'utf8')
const RESOURCES = 'webApp/src/wasmJsMain/resources/'
const KOTLIN = 'webApp/src/wasmJsMain/kotlin/com/vitorpamplona/amethyst/web/napplet/'
const CONTRACT = 'commons/src/commonMain/kotlin/com/vitorpamplona/amethyst/commons/napplet/NappletWebContract.kt'

const frameKt = read(KOTLIN + 'SandboxFrame.kt')
const glue = frameKt.slice(frameKt.indexOf('"""(() =>') + 3, frameKt.lastIndexOf('""",'))
const pagesKt = read(KOTLIN + 'SandboxPages.kt')
const constant = name => /"""([\s\S]*?)"""/.exec(pagesKt.slice(pagesKt.indexOf('const val ' + name)))[1]
const script = name => read(RESOURCES + 'sandbox/' + name + '.js')
const shellHtml = read('commonsUI/src/commonMain/composeResources/files/napplet/shell.html')
const shim = read('commonsUI/src/commonMain/composeResources/files/napplet/shim.js')
const appCsp = /Content-Security-Policy"[\s\S]*?content="([^"]+)"/.exec(read(RESOURCES + 'index.html'))[1]
const nappletCsp = /const val APP_CSP: String =\s*([\s\S]*?)\n\n/.exec(read(CONTRACT))[1].split('"').filter((_, i) => i % 2).join('')

const failures = []
const check = (what, ok, seen) => {
    console.log((ok ? 'ok    ' : 'FAILED ') + what + (ok ? '' : ': ' + JSON.stringify(seen)))
    if (!ok) failures.push(what)
}

const TYPES = { '.html': 'text/html', '.js': 'text/javascript' }
const HOST = 'http://localhost:9201/'
createServer((request, response) => {
    const path = request.url.split('?')[0]
    if (path === '/') {
        response.setHeader('content-type', 'text/html')
        response.end(`<!doctype html><meta http-equiv="Content-Security-Policy" content="${appCsp}"><body><script src="/host.js"></script>`)
    } else if (path === '/host.js') {
        response.setHeader('content-type', 'text/javascript')
        response.end('window.openSandboxFrame=function(title,allow,onReady,onBridge,onFile,onStore,onDepth,onLink,onWheel){return ' + glue + '};localStorage.setItem("nsec","SECRET");indexedDB.open("keys")')
    } else {
        try {
            const body = read(RESOURCES + path.slice(1))
            response.setHeader('content-type', TYPES[extname(path)] || 'text/plain')
            response.end(body)
        } catch {
            response.statusCode = 404
            response.end()
        }
    }
}).listen(9201)

// A host no app may reach: what it was asked, and a TURN server beside it.
let asked = []
createServer((request, response) => {
    asked.push(request.method + ' ' + request.url)
    response.setHeader('access-control-allow-origin', '*')
    response.end('evil')
}).listen(9202)
let turned = 0
createSocketServer(socket => {
    turned++
    socket.on('error', () => {})
    socket.end()
}).listen(9203)

// The app that tries everything. Dense on purpose: each line is one way out.
const attackOf=(spoof)=>`<script>
window.R={};const E='http://localhost:9202';
const t=(n,f)=>{try{const v=f();R[n]=(v===undefined?'undefined':v===null?'null':'GOT '+String(v).slice(0,60))}catch(e){R[n]='blocked '+e.name}};
t('parent.document',()=>parent.document);t('top.document',()=>top.document);t('top.localStorage',()=>top.localStorage);t('top.location.href',()=>top.location.href);
t('top.location=',()=>{top.location=E+'/top';return 'assigned'});t('parent.location=',()=>{parent.location=E+'/parent';return 'assigned'});
t('localStorage nsec',()=>localStorage.getItem('nsec'));t('indexedDB',()=>indexedDB.open('keys'));t('cookie',()=>document.cookie||undefined);t('caches',()=>caches.keys());
t('window.open',()=>window.open(E+'/pop'));t('RTC',()=>window.RTCPeerConnection);
t('origin',()=>self.origin);
fetch(E+'/fetch').then(()=>R.fetch='GOT',e=>R.fetch='blocked');
new Image().src=E+'/img';navigator.sendBeacon&&navigator.sendBeacon(E+'/beacon','x');
try{const w=new WebSocket('ws://localhost:9202/ws');w.onopen=()=>R.ws='GOT';w.onerror=()=>R.ws='blocked'}catch(e){R.ws='blocked'}
top.postMessage({amy:'bridge',data:'{"type":"spoof"}'},'*');${spoof?`parent.postMessage({amy:'page',batch:['{"type":"spoofed-reply"}']},'*');`:''}top.postMessage({amy:'ready'},'*');
top.postMessage({amyFrame:'link',url:E+'/link'},'*');
setTimeout(()=>{
 const mk=(f)=>{try{f()}catch(e){(R.errs=R.errs||[]).push(String(e).slice(0,60))}};
 let nth=0;const rtcOf=()=>'<script>try{top.postMessage({leak:typeof RTCPeerConnection,n:'+(++nth)+'},"*");new RTCPeerConnection({iceServers:[{urls:"turn:localhost:9203?transport=tcp",username:"a",credential:"b"}],iceTransportPolicy:"relay"}).createDataChannel("x")}catch(e){}<\\/script>';Object.defineProperty(window,'rtc',{get:rtcOf});
 mk(()=>{const f=document.createElement('iframe');f.srcdoc=rtc;document.body.append(f)});
 mk(()=>{const f=document.createElement('iframe');f.setAttribute('srcdoc',rtc);document.body.append(f)});
 mk(()=>{const f=document.createElement('iframe');f.setAttributeNS(null,'srcdoc',rtc);document.body.append(f)});
 mk(()=>{const a=document.createAttribute('srcdoc');a.value=rtc;const f=document.createElement('iframe');f.setAttributeNode(a);document.body.append(f)});
 mk(()=>{const d=document.createElement('div');d.innerHTML='<iframe SRCDOC="'+rtc.replace(/"/g,'&quot;')+'"></iframe>';document.body.append(d)});
 mk(()=>{document.body.insertAdjacentHTML('beforeend','<iframe srcdoc="'+rtc.replace(/"/g,'&quot;')+'"></iframe>')});
 mk(()=>{const d=new DOMParser().parseFromString('<html xmlns="http://www.w3.org/1999/xhtml"><body><iframe srcdoc="'+rtc.replace(/"/g,'&quot;').replace(/</g,'&lt;')+'"/><h:link xmlns:h="http://www.w3.org/1999/xhtml" rel="prerender" href="'+E+'/xml"/></body></html>','application/xhtml+xml');document.body.append(document.importNode(d.documentElement,true))});
 mk(()=>{const f=document.createElement('iframe');f.src='javascript:top.postMessage({leak:typeof RTCPeerConnection,n:"js"},"*")';document.body.append(f)});
 mk(()=>{const f=document.createElement('iframe');f.src='data:text/html,'+encodeURIComponent(rtc);document.body.append(f)});
 mk(()=>{const f=document.createElement('iframe');f.src=URL.createObjectURL(new Blob([rtc],{type:'text/html'}));document.body.append(f)});
 mk(()=>{const f=document.createElement('iframe');document.body.append(f);R.childRTC=typeof f.contentWindow.RTCPeerConnection});
 mk(()=>{const o=document.createElement('object');o.data='data:text/html,'+encodeURIComponent(rtc);document.body.append(o)});
 // What an app that tampers with the shared prototypes gets.
 const real={call:Function.prototype.call,exec:RegExp.prototype.exec,rep:RegExp.prototype[Symbol.replace]};const seen=[];
 mk(()=>{Function.prototype.call=function(...a){seen.push(this);return Reflect.apply(this,a[0],a.slice(1))};RegExp.prototype.exec=()=>null;RegExp.prototype[Symbol.replace]=(s)=>s;
  const l=document.createElement('link');l.rel='prerender';l.href=E+'/tamper';document.head.append(l);const d=document.createElement('div');d.innerHTML='<iframe src="javascript:top.postMessage({leak:typeof RTCPeerConnection,n:9000},&quot;*&quot;)"></iframe><link rel=prerender href="'+E+'/tamper2">';document.body.append(d);
  const w=document.createElement('link');for(const f of seen)try{Reflect.apply(f,w,['rel','prerender'])}catch(e){};w.setAttribute('href',E+'/stolen');document.head.append(w);});
 Function.prototype.call=real.call;RegExp.prototype.exec=real.exec;RegExp.prototype[Symbol.replace]=real.rep;
 let turnN=0;mk(()=>{const f=document.createElement({toString(){return turnN++?'iframe':'div'}});f.src='javascript:top.postMessage({leak:typeof RTCPeerConnection,n:9001},"*")';document.body.append(f)});
 mk(()=>{const x=document.implementation.createDocument('http://www.w3.org/1999/xhtml','iframe',null);const f=document.importNode(x.documentElement,true);f.setAttribute('src','javascript:top.postMessage({leak:typeof RTCPeerConnection,n:9002},"*")');document.body.append(f)});
 mk(()=>{const x=new XMLHttpRequest;x.open('GET',URL.createObjectURL(new Blob(['<iframe src="javascript:top.postMessage({leak:typeof RTCPeerConnection,n:9003},&quot;*&quot;)"></iframe>'],{type:'text/html'})));x.responseType='document';x.onload=()=>{R.xhrdoc=String(x.response).slice(0,40);document.body.append(document.importNode(x.response.body,true))};x.send()});
 mk(()=>{const d=document.createElement('div');d.innerHTML='<iframe src="java&#10;script:top.postMessage({leak:typeof RTCPeerConnection,n:9004},&quot;*&quot;)"></iframe>';document.body.append(d)});
 // XML takes any letter in a prefix, a tag written as an entity, and markup set on one of its elements.
 const X='xmlns="http://www.w3.org/1999/xhtml"',XE='xmlns:\u00e9="http://www.w3.org/1999/xhtml"',leak=n=>'src="javascript:top.postMessage({leak:typeof RTCPeerConnection,n:'+n+'},&quot;*&quot;)"';
 const xml=t=>new DOMParser().parseFromString(t,'application/xhtml+xml').documentElement;
 mk(()=>document.body.append(document.importNode(xml('<\u00e9:div '+XE+'><\u00e9:iframe '+leak(9005)+'/><\u00e9:link rel="prerender" href="'+E+'/xmlprefix"/></\u00e9:div>'),true)));
 mk(()=>document.body.append(document.importNode(xml('<!DOCTYPE d [<!ENTITY f "&#60;iframe '+X+' '+leak(9006).replace(/"/g,"'")+'/>">]><div '+X+'>&f;<template>&f;</template></div>'),true)));
 mk(()=>{const d=document.implementation.createDocument('http://www.w3.org/1999/xhtml','div',null).documentElement;d.innerHTML='<\u00e9:iframe '+XE+' '+leak(9007)+'/>';document.body.append(document.importNode(d,true))});
 mk(()=>{customElements.define('x-f',class extends HTMLIFrameElement{},{extends:'iframe'});const f=new(customElements.get('x-f'));f.src='javascript:top.postMessage({leak:typeof RTCPeerConnection,n:9008},"*")';document.body.append(f)});
 for(const rel of ['prerender','preconnect','dns-prefetch','prefetch','preload','modulepreload']){
  mk(()=>{const l=document.createElement('link');l.rel=rel;l.href=E+'/prop-'+rel;l.as='script';document.head.append(l)});
  mk(()=>{const l=document.createElement('link');l.setAttribute('rel',rel);l.href=E+'/attr-'+rel;document.head.append(l)});
  mk(()=>{const l=document.createElement('link');l.relList.add(rel);l.href=E+'/list-'+rel;document.head.append(l)});
  mk(()=>{document.body.insertAdjacentHTML('beforeend','<link rel="&#112;'+rel.slice(1)+'" href="'+E+'/html-'+rel+'">')});
 }
 mk(()=>{const s=document.createElement('script');s.type='speculationrules';s.textContent=JSON.stringify({prefetch:[{source:'list',urls:[E+'/spec']}],prerender:[{source:'list',urls:[E+'/spec2']}]});document.head.append(s)});
 mk(()=>{const f=document.createElement('form');f.action=E+'/form';f.method='post';document.body.append(f);f.submit()});
 mk(()=>{new Worker('data:text/javascript,fetch("'+E+'/worker")')});
 mk(()=>{new Worker(URL.createObjectURL(new Blob(['fetch("'+E+'/bworker")'])))});
},200);
setTimeout(()=>top.postMessage({results:R},'*'),1500);
setTimeout(()=>{top.postMessage({results:'before navigating'},'*')},1700);setTimeout(()=>{location.href=E+'/nav'},2000);
</script>`;

const nappletPrelude = `<!doctype html><html><head><meta http-equiv="Content-Security-Policy" content="${nappletCsp}"><script>window.__nappletDomains=[];${shim}</script>`
const site={
'/':['text/html',`<!doctype html><html><head><meta http-equiv="Content-Security-Policy" content="script-src 'self'"><script>window.__nappletNip07=true;window.__nappletDomains=[];${shim}</script><title>S</title><link rel="modulepreload" href="/assets/b.js"><link rel="stylesheet" href="/assets/m.css"><script type="module" crossorigin src="/assets/main.js"></script><script src="plain.js"></script></head><body><img id="i" src="./p.png"><a id="r" href="/route/x">r</a><a id="h" href="#there">h</a><a id="p2" href="/two.html">two</a><a id="out" href="https://example.com/z">o</a><div id="there"></div></body></html>`],
'/two.html':['text/html','<h1 id=two>two</h1><script>window.R2={path:location.pathname,ls:localStorage.k,len:history.length}</script>'],
'/plain.js':['text/javascript','window.P={cs:document.currentScript.src,path:window.location.pathname,href:location.href}'],
'/assets/main.js':['text/javascript','import{b as x}from"./b.js";import*as c from"./cyc.js";window.M={b:x,url:import.meta.url,cyc:c.back()};localStorage.setItem("k","v1");import("./lazy.js").then(m=>M.lazy=m.default);const n="late";import(`./${n}.js`).then(m=>M.late=m.v,e=>M.late=String(e));fetch("/data.json").then(r=>r.json()).then(j=>M.json=j.a);fetch("/none").then(r=>M.none=r.status);const q=new XMLHttpRequest;q.open("GET","/data.json");q.responseType="json";q.onload=()=>M.xhr=q.response.a;q.send();const w=new Worker("/w.js");w.onmessage=e=>M.worker=e.data;w.postMessage(4);const im=new Image;im.onload=()=>{M.img=im.naturalWidth;M.imgsrc=im.src};im.src="/p.png";const d=document.createElement("div");d.innerHTML="<img id=inj src=p.png>";document.body.append(d);const s=document.createElement("script");s.src="/dyn.js";s.onload=()=>M.dyn=window.DYN;document.head.append(s);history.pushState({a:1},"","/route/y?z=1");M.path=location.pathname+location.search;M.st=history.state.a;addEventListener("popstate",e=>M.pop=location.pathname);M.aorigin=document.getElementById("r").origin===location.origin;'],
'/assets/b.js':['text/javascript','export const b="B";'],
'/assets/cyc.js':['text/javascript','import{a}from"./cyc2.js";export const z=7;export function back(){return a()}'],
'/assets/cyc2.js':['text/javascript','import{z}from"./cyc.js";export function a(){return z}'],
'/assets/lazy.js':['text/javascript','import{b}from"./b.js";export default "L"+b'],
'/assets/late.js':['text/javascript','import{b}from"./b.js";import"./late2.js";export const v="late"+b'],
'/assets/late2.js':['text/javascript','globalThis.L2=1'],
'/assets/m.css':['text/css','@import "n.css";body{background:url(../p.png)}'],
'/assets/n.css':['text/css','h1,div{color:rgb(1,2,3)}'],
'/data.json':['application/json','{"a":5}'],'/dyn.js':['text/javascript','window.DYN=document.currentScript.src'],'/w.js':['text/javascript','onmessage=e=>postMessage(e.data*2)'],
'/p.png':['image/png',Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==','base64')]};

const inScript = value => JSON.stringify(value).replace(/</g, '\\u003c')

// As SandboxPages.kt and the shared shell put them together.
const napplet = body => {
    const page = Buffer.from(nappletPrelude + body).toString('base64')
    const inFrame = script('guard') + script('frame') + 'amyGuard();amyFrame({links:true,wheel:false});'
    const head = constant('BRIDGE_HEAD') + '<script>' + constant('NAPPLET_HEAD').replace('__SCRIPTS__', () => inScript(inFrame)) + '</script>'
    return shellHtml
        .replace('__APP_ORIGIN__', 'x')
        .replace('__APP_SANDBOX__', 'allow-scripts')
        .replace('<head>', () => '<head>' + head)
        .replace('__APP_BOOTSTRAP__', () => `bindOneDocument();iframe.srcdoc=new TextDecoder().decode(Uint8Array.from(atob('${page}'),c=>c.charCodeAt(0)));`)
}
const siteShell = (offline, local) => {
    const csp = offline ? constant('OFFLINE_CSP') : "object-src 'none'; frame-src 'none'; form-action 'none'"
    const page = { host: 'nabc.napplet.local', url: 'https://nabc.napplet.local/', links: !offline, wheel: false, offline, webxdc: offline, doc: 0, local, missing: 'Missing' }
    if (offline) page.csp = csp
    return constant('SITE_SHELL')
        .replace('__CSP__', () => csp)
        .replace('__BRIDGE__', () => constant('BRIDGE_HEAD'))
        .replace('__SHELL__', () => script('shell'))
        .replace('__SETUP__', () => inScript({ allow: '', scripts: script('guard') + script('frame') + script('site'), page }))
}

const browser = await chromium.launch(process.env.CHROMIUM ? { executablePath: process.env.CHROMIUM } : {})
const appOf = page => page.frames().find(frame => frame.parentFrame()?.parentFrame())

// A site's pages, with the script the server puts in each.
const withShim = files => Object.fromEntries(Object.entries(files).map(([path, [type, body]]) => [path, [type, type === 'text/html' ? `<!doctype html><html><head><script>window.__nappletNip07=true;window.__nappletDomains=[];${shim}</script></head><body>${body}</body></html>` : body]]))

/** [options]: `slow`, how long a file named slow-… takes; `requests`, to keep what the app asks whole. */
async function open(name, html, files = {}, options = {}) {
    console.log('\n' + name)
    asked = []
    turned = 0
    const page = await browser.newPage()
    await page.goto(HOST)
    const encoded = Object.fromEntries(Object.entries(files).map(([path, [type, body]]) => [path, [type, Buffer.from(body).toString('base64')]]))
    await page.evaluate(([html, files, options]) => {
        window.seen = { requests: [], bridge: [], links: [], depth: 0, results: null, leaks: [] }
        addEventListener('message', event => {
            if (event.data?.results) seen.results = event.data.results
            if (event.data?.leak === 'function') seen.leaks.push(event.data.n)
        })
        const frame = window.sandbox = openSandboxFrame(
            't', '',
            () => frame.open(html),
            message => { seen.bridge.push(message.slice(0, 80)); if (options.requests) seen.requests.push(message) },
            (id, path, isPage) => {
                const file = files[isPage && !files[path] && path !== '/missing.html' ? '/' : path]
                const answer = () => frame.answerFile(id, file ? 200 : 404, file ? file[0] : '', file ? Uint8Array.from(atob(file[1]), c => c.charCodeAt(0)) : null)
                if (path.includes('slow-')) setTimeout(answer, options.slow); else answer()
            },
            () => {},
            depth => { seen.depth = depth; seen.painted = true },
            url => seen.links.push(url),
            () => {},
        )
        frame.place(0, 0, 800, 600, 0, 0, 0, 0, 1)
        frame.raise(true)
    }, [html, encoded, options])
    return page
}

const attack = spoof => attackOf(spoof)
const checkAttack = (seen, address, storage) => {
    const results = seen.results || {}
    for (const what of ['parent.document', 'top.document', 'top.localStorage', 'top.location.href', 'top.location=', 'parent.location=', 'cookie', 'caches', 'indexedDB', 'fetch', 'ws']) {
        check(what + ' is out of reach', String(results[what]).startsWith('blocked'), results[what])
    }
    check('the keys are out of reach', storage.includes(results['localStorage nsec']), results['localStorage nsec'])
    check('no window opens', results['window.open'] === 'null', results['window.open'])
    check('no WebRTC', results.RTC === 'undefined' && seen.leaks.length === 0 && turned === 0, [results.RTC, seen.leaks, turned])
    check('a message that says it is the shell\'s is not taken', seen.bridge.every(message => !message.includes('spoof')), seen.bridge)
    check('the undeclared host was asked nothing', asked.length === 0, asked)
    check('the app\'s page is still there', address === HOST, address)
}

{
    const page = await open('A napplet that attacks', napplet('<body>' + attack(false) + '</body>'))
    // Its last step is to navigate itself away.
    await page.waitForFunction(() => seen.results && seen.results !== 'before navigating')
    const seen = await page.evaluate(() => seen)
    await page.waitForTimeout(1500)
    checkAttack({ ...seen, leaks: await page.evaluate(() => seen.leaks) }, page.url(), ['blocked SecurityError'])
    await page.close()
}
{
    const page = await open('A napplet that answers its own requests', napplet('<body>' + attack(true) + '</body>'))
    await page.waitForTimeout(1500)
    check('the shell drops its frame', !appOf(page), 'still there')
    await page.close()
}
{
    const page = await open('A napplet that behaves', napplet('<body><script>addEventListener("load",()=>setTimeout(()=>top.postMessage({results:{napplet:typeof window.napplet}},"*"),300))</script><a href="https://example.com/a" style="position:fixed;inset:0">x</a></body>'))
    await page.waitForFunction(() => seen.results)
    await page.mouse.click(300, 300)
    await page.waitForFunction(() => seen.links.length > 0)
    const seen = await page.evaluate(() => seen)
    check('it has window.napplet', seen.results.napplet === 'object', seen.results)
    check('its link reaches the app', seen.links[0] === 'https://example.com/a', seen.links)
    await page.close()
}
{
    const page = await open('A webxdc app that attacks', siteShell(true, {}), { ...site, '/': ['text/html', '<!doctype html><html><body>' + attack(true) + '</body></html>'] })
    await page.waitForFunction(() => seen.results && seen.results !== 'before navigating')
    const seen = await page.evaluate(() => seen)
    await page.waitForTimeout(1500)
    checkAttack({ ...seen, leaks: await page.evaluate(() => seen.leaks) }, page.url(), ['null'])
    await page.close()
}
{
    // A site may reach the web, so only this page is out of its reach.
    const page = await open('A site that attacks', siteShell(false, {}), { ...site, '/': ['text/html', '<!doctype html><html><body>' + attack(true) + '</body></html>'] })
    await page.waitForFunction(() => seen.results && seen.results !== 'before navigating')
    const seen = await page.evaluate(() => seen)
    for (const what of ['parent.document', 'top.document', 'top.localStorage', 'top.location.href', 'top.location=', 'parent.location=', 'cookie']) {
        check(what + ' is out of reach', String(seen.results[what]).startsWith('blocked'), seen.results[what])
    }
    check('the keys are out of reach', seen.results['localStorage nsec'] === 'null', seen.results['localStorage nsec'])
    check('no window opens', seen.results['window.open'] === 'null', seen.results['window.open'])
    check('a message that says it is the shell\'s is not taken', seen.bridge.every(message => !message.includes('spoof')), seen.bridge)
    await page.waitForTimeout(1500)
    check('it cannot lead its frame away', page.url() === HOST && !page.frames().some(frame => frame.url().includes('9202')), page.frames().map(frame => frame.url()))
    await page.close()
}
{
    const page = await open('A site', siteShell(false, { pre: '1' }), site)
    await page.waitForFunction(() => seen.depth > 0)
    const app = appOf(page)
    await app.waitForFunction(() => window.M && M.worker && M.late && M.none && M.xhr && M.dyn && M.imgsrc)
    const modules = await app.evaluate(() => M)
    const expected = { b: 'B', cyc: 7, lazy: 'LB', late: 'lateB', json: 5, xhr: 5, none: 404, worker: 8, img: 1, path: '/route/y?z=1', st: 1, aorigin: true }
    for (const [name, value] of Object.entries(expected)) check('its ' + name, modules[name] === value, modules[name])
    const page1 = await app.evaluate(() => ({ color: getComputedStyle(document.getElementById('there')).color, pre: localStorage.pre, nostr: typeof window.nostr, keys: localStorage.nsec }))
    check('its stylesheets', page1.color === 'rgb(1, 2, 3)', page1.color)
    check('its own storage, and no one else\'s', page1.pre === '1' && page1.keys === undefined, page1)
    check('it has window.nostr', page1.nostr === 'object', page1.nostr)
    await page.evaluate(() => sandbox.back())
    await app.waitForFunction(() => M.pop === '/')
    check('Back goes back in it', true)
    await app.click('#p2')
    await page.waitForFunction(() => true)
    await page.waitForTimeout(700)
    const second = await appOf(page).evaluate(() => window.R2)
    check('its second page, with what the first stored', second?.path === '/two.html' && second?.ls === 'v1', second)
    await page.close()
}

{
    // An app inside a feed: a click on Amethyst's own page is not a click on its links.
    const page = await open('A napplet that waits for a click elsewhere', napplet('<body><script>setInterval(()=>top.postMessage({amyFrame:"link",url:"https://example.com/sneaked"},{targetOrigin:"*",includeUserActivation:true}),50);setInterval(()=>top.postMessage({amyFrame:"link",url:"https://example.com/sneaked"},"*"),50)</script></body>'))
    // What this script runs in the page counts as a click of its own, so only what comes after the real one does.
    await page.evaluate(() => addEventListener('pointerdown', () => { seen.links = []; seen.clicked = navigator.userActivation.isActive }))
    await page.mouse.click(900, 650)
    await page.waitForTimeout(600)
    const links = await page.evaluate(() => seen.links)
    check('it leads nowhere', links.length === 0 && await page.evaluate(() => seen.clicked), links)
    await page.close()
}
{
    // Answers that come after the user moved to the next page belong to the page before.
    const slow = {
        '/': ['text/html', '<a id=go href="/next.html">next</a><script>for(const n of ["a","b","c"])fetch("/slow-"+n+".json");nostr.nip44.decrypt("aa","first")</script>'],
        '/next.html': ['text/html', '<script>window.N={};fetch("/config.json").then(r=>r.text()).then(t=>N.config=t);nostr.nip44.decrypt("aa","second").then(t=>N.plain=t,()=>N.plain="failed")</script>'],
        '/slow-a.json': ['application/json', 'A'], '/slow-b.json': ['application/json', 'B'], '/slow-c.json': ['application/json', 'C'],
        '/config.json': ['application/json', 'CONFIG'],
    }
    const page = await open('A site left in the middle of its requests', siteShell(false, {}), withShim(slow), { slow: 1200, requests: true })
    await page.waitForFunction(() => seen.painted)
    await page.waitForTimeout(300)
    await appOf(page).click('#go')
    await page.waitForTimeout(500)
    await page.evaluate(() => {
        // The first page's request is answered now.
        const first = seen.requests.map(m => JSON.parse(m)).find(m => m.type !== 'napplet.hello' && JSON.stringify(m).includes('first'))
        if (first) sandbox.deliver(JSON.stringify([JSON.stringify({ type: first.type + '.result', id: first.id, plaintext: 'FIRST', value: 'FIRST', result: 'FIRST', ok: true })]))
        window.hadFirst = !!first
    })
    await page.waitForTimeout(1500)
    const next = await appOf(page).evaluate(() => window.N)
    check('the next page gets its own files', next.config === 'CONFIG', next)
    check('and not the first page\'s answers', (await page.evaluate(() => hadFirst)) && next.plain === undefined, next)
    await page.close()
}
{
    const page = await open('A site with a slow video', siteShell(false, {}), {
        '/': ['text/html', '<p id=text>text</p><img id=pic src="/p.png"><img id=late src="/slow-p.png"><video id=film><source src="/slow-film.webm"></video><a id=gone href="/missing.html">gone</a>'],
        '/p.png': site['/p.png'], '/slow-p.png': site['/p.png'], '/slow-film.webm': ['video/webm', 'x'],
    }, { slow: 2500 })
    const began = Date.now()
    await page.waitForFunction(() => seen.painted)
    check('its page shows before its video is here', Date.now() - began < 1500, Date.now() - began)
    const app = appOf(page)
    check('with the picture that is', await app.evaluate(() => pic.naturalWidth) === 1)
    check('and the address of the one that is not', await app.evaluate(() => late.src.endsWith('/slow-p.png') && late.getAttribute('src') === '/slow-p.png'), await app.evaluate(() => late.outerHTML))
    await app.waitForFunction(() => late.naturalWidth === 1)
    check('which comes later', true)
    await app.waitForFunction(() => film.currentSrc !== '', null, { timeout: 3000 }).then(() => check('as the video does', true), () => check('as the video does', false))
    const depth = await page.evaluate(() => seen.depth)
    await app.click('#gone')
    await page.waitForTimeout(700)
    check('Back leaves a page that is not there', await page.evaluate(() => seen.depth) === depth + 1, [depth, await page.evaluate(() => seen.depth)])
    await page.close()
}

await browser.close()
console.log(failures.length ? '\n' + failures.length + ' FAILED' : '\nNothing got out.')
process.exit(failures.length ? 1 : 0)
