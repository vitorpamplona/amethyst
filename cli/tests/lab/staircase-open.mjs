#!/usr/bin/env node
/**
 * staircase-open.mjs <SC1|SC2|...> [--headed]
 *
 * Opens a persistent Chromium profile (data/staircase/<WHO>) on the Staircase web build that
 * staircase.sh serves (http://127.0.0.1:7880, apps/staircase + patches/staircase.patch),
 * with the lab isolation rules of cordn-web-lib.mjs: Chromium resolves only relay.interop-lab.test
 * (LAN IP) and host.docker.internal (127.0.0.1), every other name NOTFOUND; every http(s) request
 * off the origin is aborted and logged; every socket is logged (OFF-LAB if not the lab relay).
 * Log: logs/staircase-<WHO>-net.log.  Control: POST http://127.0.0.1:<port>/act {action,args}
 * (ports: SC1 7881, SC2 7882).  Driven by staircase-act.sh.
 */
import { createServer } from "node:http";
import { createRequire } from "node:module";
import { appendFileSync, mkdirSync, readFileSync } from "node:fs";
import { homedir } from "node:os";
import { join } from "node:path";

const LAB = process.env.AMETHYST_LAB_DIR ?? process.env.LAB ?? join(homedir(), "amethyst-interop-lab");
process.env.PLAYWRIGHT_BROWSERS_PATH ??= join(LAB, "tools/ms-playwright");
const require = createRequire(join(LAB, "tools/package.json"));
const { chromium } = require("playwright");
const ORIGIN = process.env.STAIRCASE_ORIGIN ?? "http://127.0.0.1:7880";
const PORTS = { SC1: 7881, SC2: 7882, SC3: 7883 };
const who = process.argv[2];
if (!(who in PORTS)) { console.error("usage: staircase-open.mjs <SC1|SC2|SC3> [--headed]"); process.exit(2); }
const headed = process.argv.includes("--headed");
const hosts = readFileSync(join(LAB, "hosts"), "utf8");
const ip = hosts.split("\n").map((l) => l.trim().split(/\s+/)).find((p) => p.includes("relay.interop-lab.test"))[0];
const LAB_HOSTS = new Set(["relay.interop-lab.test:7777", "host.docker.internal:7777", "127.0.0.1:7777"]);
const netLog = join(LAB, `logs/staircase-${who}-net.log`);
const log = (m) => { try { appendFileSync(netLog, `[${new Date().toISOString()}] ${m}\n`); } catch {} };
const dir = join(LAB, "data/staircase", who);
mkdirSync(dir, { recursive: true });
const context = await chromium.launchPersistentContext(dir, {
  headless: !headed,
  viewport: { width: 1280, height: 900 },
  serviceWorkers: "block",
  args: [
    "--proxy-server=direct://",
    `--host-resolver-rules=MAP relay.interop-lab.test ${ip}, MAP host.docker.internal 127.0.0.1, MAP * ~NOTFOUND, EXCLUDE 127.0.0.1`,
    "--use-fake-ui-for-media-stream", "--use-fake-device-for-media-stream",
  ],
});
log(`open ${who} relay ip ${ip} origin ${ORIGIN}`);
await context.route(/^https?:\/\//, (route) => {
  const url = route.request().url();
  if (url.startsWith(ORIGIN) || LAB_HOSTS.has(new URL(url).host)) return route.fallback();
  log(`blocked ${url.slice(0, 200)}`);
  return route.abort();
});
const watch = (page) => {
  page.on("websocket", (ws) => {
    const host = new URL(ws.url().replace(/^ws/, "http")).host;
    log(`socket ${LAB_HOSTS.has(host) ? "" : "OFF-LAB "}${ws.url()}`);
  });
  page.on("requestfailed", (r) => log(`requestfailed ${r.url().slice(0, 160)} ${r.failure()?.errorText}`));
  page.on("pageerror", (e) => log(`pageerror ${String(e).slice(0, 300)}`));
  page.on("console", (m) => { if (m.type() === "error" || m.type() === "warning") log(`console.${m.type()} ${m.text().slice(0, 300)}`); });
};
context.on("page", watch);
const page = context.pages()[0] ?? (await context.newPage());
watch(page);
await page.goto(ORIGIN + "/", { waitUntil: "commit" });
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

const nodes = (p) => p.evaluate(() => Array.from(document.querySelectorAll("*")).map((e) => e.shadowRoot).filter(Boolean)
  .flatMap((r) => Array.from(r.querySelectorAll("*")).map((n) => {
    const b = n.getBoundingClientRect();
    return { role: n.getAttribute("role"), label: n.getAttribute("aria-label"),
      text: Array.from(n.childNodes).filter((c) => c.nodeType === 3).map((c) => c.textContent).join(""),
      x: Math.round(b.x + b.width / 2), y: Math.round(b.y + b.height / 2), w: Math.round(b.width), h: Math.round(b.height) };
  }).filter((n) => (n.text || n.label || n.role) && n.w > 0)));

async function find(p, q, nth = 0) {
  const all = await nodes(p);
  const exact = all.filter((n) => n.text === q || n.label === q);
  const loose = all.filter((n) => (n.text && n.text.includes(q)) || (n.label && n.label.includes(q)));
  const hit = (exact.length ? exact : loose)[nth];
  if (!hit) throw new Error(`no node "${q}"`);
  return hit;
}
const ACTIONS = {
  async shot(p, [name]) { const path = join(LAB, "logs/shots", `staircase-${name}.png`); await p.screenshot({ path }); return { path }; },
  async nodes(p, [filter]) { const all = await nodes(p); return { nodes: all.filter((n) => !filter || JSON.stringify(n).toLowerCase().includes(filter.toLowerCase())).map((n) => `${n.role ?? "-"}|${n.label ?? ""}|${(n.text ?? "").slice(0, 120)}|${n.x},${n.y}`) }; },
  async click(p, [q, nth]) { const n = await find(p, q, Number(nth ?? 0)); await p.mouse.click(n.x, n.y); await sleep(600); return { clicked: n }; },
  async rclick(p, [q, nth]) { const n = await find(p, q, Number(nth ?? 0)); await p.mouse.click(n.x, n.y, { button: "right" }); await sleep(600); return { clicked: n }; },
  async long(p, [q, nth]) { const n = await find(p, q, Number(nth ?? 0)); await p.mouse.move(n.x, n.y); await p.mouse.down(); await sleep(900); await p.mouse.up(); await sleep(600); return { pressed: n }; },
  async hover(p, [q, nth]) { const n = await find(p, q, Number(nth ?? 0)); await p.mouse.move(n.x, n.y); await sleep(600); return { hovered: n }; },
  async xy(p, [x, y, button]) { await p.mouse.click(Number(x), Number(y), { button: button ?? "left" }); await sleep(600); return {}; },
  async type(p, [text]) { await p.keyboard.insertText(text); await sleep(300); return {}; },
  async key(p, [k]) { await p.keyboard.press(k); await sleep(400); return {}; },
  async goto(p, [path]) { await p.goto(ORIGIN + (path ?? "/"), { waitUntil: "commit" }); return {}; },
  async wait(p, [ms]) { await sleep(Number(ms ?? 1000)); return {}; },
  async eval(p, [js]) { return { value: await p.evaluate(js) }; },
  async clip(p, [text]) { await p.evaluate((t) => navigator.clipboard.writeText(t), text).catch(() => {}); return {}; },
};
let busy = Promise.resolve();
const server = createServer(async (req, res) => {
  let body = ""; for await (const c of req) body += c;
  const reply = (code, obj) => { res.writeHead(code, { "content-type": "application/json" }); res.end(JSON.stringify(obj)); };
  const { action, args = [] } = JSON.parse(body || "{}");
  if (!ACTIONS[action]) return reply(404, { ok: false, error: `unknown action ${action}` });
  const run = busy.then(async () => {
    const p = context.pages().at(-1) ?? page;
    try { reply(200, { ok: true, ...(await ACTIONS[action](p, args)) }); }
    catch (e) { reply(500, { ok: false, error: String(e?.message ?? e).split("\n")[0] }); }
  });
  busy = run.catch(() => {});
});
server.listen(PORTS[who], "127.0.0.1");
console.log(`${who} open on ${ORIGIN}, control 127.0.0.1:${PORTS[who]}`);
const stop = async () => { server.close(); await context.close().catch(() => {}); process.exit(0); };
process.on("SIGINT", stop); process.on("SIGTERM", stop);
