/**
 * Armada's REAL web UI, driven with Playwright, for apps/cli/tests/concord/armada-ui.sh.
 *
 * Armada is AGPL-3.0 and never vendored: armada-ui.sh serves a scratch checkout with its own Vite
 * dev server, and this script only opens that page in Chromium and clicks through it as a person
 * would. Each Armada identity is its own browser context (its own storage), logged in the way
 * Armada's own release gate does it (scripts/release-gate.mjs `login`: the nsec login in
 * localStorage), with its relay settings pointing at the harness relay only.
 *
 * Nothing leaves the machine:
 *   - Chromium resolves only the relay's name (--host-resolver-rules maps it to $RELAY_IP and every
 *     other name to NOTFOUND) and uses no proxy;
 *   - every http(s) request outside the dev server's origin and the relay's NIP-11 is aborted;
 *   - every WebSocket to a name other than the relay's fails to resolve (Armada's stock relays,
 *     indexers, voice servers); each socket the page opens is logged.
 * One seam: the page's Content-Security-Policy is bypassed, since it admits only wss:// relays.
 *
 * Control: JSON over HTTP on $UI_HOST:$UI_PORT, one command per POST (see COMMANDS):
 *   POST /<command> {who, ...args} → 200 {ok:true, ...} | 500 {ok:false, error}
 */
import { createServer } from "node:http";
import { createRequire } from "node:module";
import { appendFileSync, mkdirSync } from "node:fs";
import { dirname } from "node:path";

const require = createRequire(import.meta.url);
const { chromium } = require(process.env.PLAYWRIGHT_MODULE ?? "playwright");

const ORIGIN = process.env.ARMADA_ORIGIN ?? "http://127.0.0.1:7845";
const RELAY = process.env.RELAY ?? "ws://relay.concord-interop.test:7840"; // as everyone names it
const RELAY_IP = process.env.RELAY_IP ?? "192.0.2.2";
const HOST = process.env.UI_HOST ?? "127.0.0.1";
const PORT = Number(process.env.UI_PORT ?? 7846);
const LOG = process.env.UI_LOG ?? "/dev/stderr";
const VIEWPORT = { width: Number(process.env.UI_WIDTH ?? 1280), height: Number(process.env.UI_HEIGHT ?? 800) };

const log = (m) => {
  try {
    appendFileSync(LOG, `[${new Date().toISOString()}] ${m}\n`);
  } catch {
    /* ignore */
  }
};
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const relayHost = new URL(RELAY.replace(/^ws/, "http")).host; // name:port
const relayName = new URL(RELAY.replace(/^ws/, "http")).hostname;

const browser = await chromium.launch({
  args: [
    // Direct connections only: in some sandboxes Chromium otherwise sends sockets to a proxy.
    "--proxy-server=direct://",
    `--host-resolver-rules=MAP ${relayName} ${RELAY_IP}, MAP * ~NOTFOUND, EXCLUDE 127.0.0.1`,
    "--use-fake-ui-for-media-stream",
    "--use-fake-device-for-media-stream",
  ],
});

/** who → { context, page, pubkey } */
const sessions = new Map();

async function login({ who, nsec, pubkey }) {
  if (sessions.has(who)) return { pubkey: sessions.get(who).pubkey };
  // bypassCSP: Armada's Content-Security-Policy allows only `wss:` sockets and `https:` fetches,
  // and the harness relay is plain ws:// (and its NIP-11 plain http://) on a private address.
  const context = await browser.newContext({ viewport: VIEWPORT, baseURL: ORIGIN, serviceWorkers: "block", bypassCSP: true });
  await context.route(/^https?:\/\//, (route) => {
    const url = route.request().url();
    if (url.startsWith(ORIGIN) || new URL(url).host === relayHost) return route.fallback();
    log(`${who}: blocked ${url.slice(0, 120)}`);
    return route.abort();
  });
  // Sockets are not routed (a routed socket is dialled from Node, which can't resolve the relay's
  // name, and the handshake fails): the resolver rules above are what keep them home. Each one
  // that opens is logged.
  // Before Armada's own scripts, on every load: the nsec login (release-gate.mjs `login`) and, the
  // first time only, an account config whose every relay list is the harness relay.
  const config = {
    appRelays: [RELAY],
    broadcastRelays: [],
    communityRelays: [RELAY],
    searchRelays: [],
    dmRelays: [RELAY],
    relayMetadata: { relays: [{ url: RELAY, read: true, write: true }], updatedAt: Math.floor(Date.now() / 1000), pubkey },
  };
  await context.addInitScript(
    ({ nsec, pubkey, config }) => {
      const login = [{ id: `nsec:${pubkey}`, type: "nsec", pubkey, createdAt: new Date().toISOString(), data: { nsec } }];
      if (!localStorage.getItem("armada:login") || localStorage.getItem("armada:login") === "[]") localStorage.setItem("armada:login", JSON.stringify(login));
      localStorage.setItem("armada:active-pubkey", pubkey);
      localStorage.setItem(`armada:relay-prompt-shown:${pubkey}`, "1");
      const key = `armada:app-config:${pubkey}`;
      if (!localStorage.getItem(key)) localStorage.setItem(key, JSON.stringify(config));
    },
    { nsec, pubkey, config },
  );
  const page = await context.newPage();
  page.on("websocket", (ws) => log(`${who}: socket ${ws.url()}`));
  page.on("pageerror", (e) => log(`${who} pageerror: ${String(e).slice(0, 300)}`));
  page.on("console", (m) => {
    if (m.type() === "error") log(`${who} console.error: ${m.text().slice(0, 300)}`);
  });
  sessions.set(who, { context, page, pubkey });
  await page.goto("/");
  return { pubkey };
}

const S = (who) => {
  const s = sessions.get(who);
  if (!s) throw new Error(`no session ${who}: login first`);
  return s;
};

/** A locator from {role,name} | {text} | {label} | {placeholder} | {css} | {testid}, the nth match (default first). */
function loc(page, a) {
  let l;
  if (a.role) l = page.getByRole(a.role, a.name !== undefined ? { name: a.re ? new RegExp(a.name, "i") : a.name, exact: a.exact ?? false } : {});
  else if (a.label) l = page.getByLabel(a.label, { exact: a.exact ?? false });
  else if (a.placeholder) l = page.getByPlaceholder(a.placeholder, { exact: a.exact ?? false });
  else if (a.text) l = page.getByText(a.re ? new RegExp(a.text, "i") : a.text, { exact: a.exact ?? false });
  else if (a.testid) l = page.getByTestId(a.testid);
  else if (a.css) l = page.locator(a.css);
  else throw new Error("no locator given");
  if (a.within) l = page.locator(a.within).locator(l);
  return a.nth === -1 ? l.last() : l.nth(a.nth ?? 0);
}

const COMMANDS = {
  login,
  goto: async ({ who, path }) => {
    await S(who).page.goto(path);
    return { url: S(who).page.url() };
  },
  url: async ({ who }) => ({ url: S(who).page.url() }),
  reload: async ({ who }) => {
    await S(who).page.reload();
    return {};
  },
  shot: async ({ who, path, full }) => {
    mkdirSync(dirname(path), { recursive: true });
    await S(who).page.screenshot({ path, fullPage: Boolean(full) });
    return { path };
  },
  /** Wait for a locator to be visible (default 60 s); `gone` waits for it to disappear instead. */
  wait: async ({ who, ms, gone, ...a }) => {
    await loc(S(who).page, a).waitFor({ state: gone ? "hidden" : "visible", timeout: ms ?? 60_000 });
    return {};
  },
  /** Whether a locator is visible now. */
  visible: async ({ who, ...a }) => ({ visible: await loc(S(who).page, a).isVisible().catch(() => false) }),
  count: async ({ who, ...a }) => {
    const { nth: _nth, ...rest } = a;
    const page = S(who).page;
    let l;
    if (rest.role) l = page.getByRole(rest.role, rest.name !== undefined ? { name: rest.re ? new RegExp(rest.name, "i") : rest.name } : {});
    else if (rest.text) l = page.getByText(rest.re ? new RegExp(rest.text, "i") : rest.text);
    else l = page.locator(rest.css);
    return { count: await l.count() };
  },
  click: async ({ who, ms, force, ...a }) => {
    const l = loc(S(who).page, a);
    await l.waitFor({ state: "visible", timeout: ms ?? 60_000 });
    await l.click({ force: Boolean(force), timeout: ms ?? 60_000 });
    return {};
  },
  hover: async ({ who, ms, ...a }) => {
    const l = loc(S(who).page, a);
    await l.waitFor({ state: "visible", timeout: ms ?? 60_000 });
    await l.hover();
    return {};
  },
  fill: async ({ who, value, ms, ...a }) => {
    const l = loc(S(who).page, a);
    await l.waitFor({ state: "visible", timeout: ms ?? 60_000 });
    await l.fill(value);
    return {};
  },
  /** Type into the focused element / a locator key by key (composers that listen to input events). */
  type: async ({ who, value, ms, delay, ...a }) => {
    const page = S(who).page;
    if (a.role || a.css || a.label || a.placeholder || a.text || a.testid) {
      const l = loc(page, a);
      await l.waitFor({ state: "visible", timeout: ms ?? 60_000 });
      await l.click();
    }
    await page.keyboard.type(value, { delay: delay ?? 10 });
    return {};
  },
  press: async ({ who, key }) => {
    await S(who).page.keyboard.press(key);
    return {};
  },
  /** The visible text of `css` (default: the page), for checks and evidence. */
  text: async ({ who, css }) => ({ text: await S(who).page.locator(css ?? "body").innerText({ timeout: 10_000 }) }),
  /** Wait until the page's text holds every string of `all` (and none of `none`), re-reading. */
  "wait-text": async ({ who, all = [], none = [], css, ms }) => {
    const page = S(who).page;
    const end = Date.now() + (ms ?? 90_000);
    let text = "";
    while (Date.now() < end) {
      text = await page.locator(css ?? "body").innerText({ timeout: 10_000 }).catch(() => "");
      if (all.every((t) => text.includes(t)) && none.every((t) => !text.includes(t))) return { ok: true };
      await sleep(1000);
    }
    throw new Error(`timed out: wanted ${JSON.stringify(all)} without ${JSON.stringify(none)}; page shows: ${text.slice(0, 600).replace(/\s+/g, " ")}`);
  },
  /** Run a page function (string body) and return its JSON result: reading state the screen shows. */
  eval: async ({ who, fn, arg }) => ({ value: await S(who).page.evaluate(new Function("arg", fn), arg) }),
  /** Text on the clipboard after a Copy button: read from the page's own clipboard. */
  clipboard: async ({ who }) => {
    const { context, page } = S(who);
    await context.grantPermissions(["clipboard-read", "clipboard-write"], { origin: ORIGIN });
    return { text: await page.evaluate(() => navigator.clipboard.readText()) };
  },
  grant: async ({ who }) => {
    await S(who).context.grantPermissions(["clipboard-read", "clipboard-write"], { origin: ORIGIN });
    return {};
  },
};

let quit;
const done = new Promise((r) => (quit = r));
const server = createServer(async (req, res) => {
  const name = (req.url ?? "/").replace(/^\//, "").split("?")[0];
  let body = "";
  for await (const chunk of req) body += chunk;
  const args = body ? JSON.parse(body) : {};
  const reply = (code, obj) => {
    res.writeHead(code, { "content-type": "application/json" });
    res.end(JSON.stringify(obj));
  };
  if (name === "quit") {
    reply(200, { ok: true });
    quit();
    return;
  }
  const fn = COMMANDS[name];
  if (!fn) return reply(404, { ok: false, error: `unknown command ${name}` });
  const t0 = Date.now();
  log(`> ${name} ${body.slice(0, 300)}`);
  try {
    const out = await fn(args);
    log(`< ${name} ok ${Date.now() - t0}ms`);
    reply(200, { ok: true, ...out });
  } catch (e) {
    const msg = e instanceof Error ? e.message : String(e);
    log(`< ${name} FAILED ${msg.slice(0, 1000)}`);
    reply(500, { ok: false, error: msg.split("\n")[0].slice(0, 600) });
  }
});
await new Promise((r) => server.listen(PORT, HOST, r));
log(`armada ui driver on ${HOST}:${PORT}, app ${ORIGIN}, relay ${RELAY} at ${RELAY_IP}`);
if (process.env.UI_READY) appendFileSync(process.env.UI_READY, "ready\n");
await done;
server.close();
await browser.close();
