#!/usr/bin/env node
/**
 * staircase-driver.mjs — one headless Chromium on a local Staircase web build, answering
 * JSON actions on a loopback port. Used by staircase-interop.sh; written for this repo
 * (MIT), it holds no Staircase code: Staircase is a separate program it only drives.
 *
 *   node staircase-driver.mjs --who SC1 --control 7891 --origin http://127.0.0.1:7880 \
 *        --profile DIR --log FILE --shots DIR
 *
 * Local only. Chromium resolves no host name at all (`MAP * ~NOTFOUND`, loopback excepted),
 * every http(s) request off the origin is aborted, and every WebSocket that is not to a
 * loopback address is closed before it opens. All three are logged ("blocked …"), so a run
 * can fail on any attempt to leave the machine.
 *
 * Actions (POST /act {"action": NAME, "args": [...]}, one at a time):
 *   nodes [filter]         visible accessibility nodes: role|label|text|x,y
 *   texts                  every visible text, for assertions
 *   waitfor TEXT [ms]      until a node with TEXT shows (default 30 s), else 500
 *   click TEXT [nth]       click the node with TEXT (exact match first, then substring; waits 5 s)
 *   long / rclick / hover  the same, as a long press / right click / hover
 *   chat NAME              open the chat NAME from the chat list
 *   menu TEXT [nth]        right click the bottom-right corner of a message: its own menu
 *   xy / rxy / lxy X Y     click / right click / long press at a point
 *   field N                click the Nth text box from the top (-1: the last); they carry no labels
 *   type TEXT / key KEY    keyboard
 *   clipread / clip TEXT   read / write the clipboard
 *   goto PATH / wait MS / eval JS / shot NAME
 */
import { createServer } from "node:http";
import { createRequire } from "node:module";
import { appendFileSync, mkdirSync } from "node:fs";
import { join } from "node:path";

const argv = process.argv.slice(2);
const opt = (name, dflt) => {
  const i = argv.indexOf(`--${name}`);
  return i >= 0 ? argv[i + 1] : dflt;
};
const who = opt("who");
const control = Number(opt("control"));
const ORIGIN = opt("origin");
const profile = opt("profile");
const netLog = opt("log");
const shots = opt("shots");
const pwDir = opt("playwright", process.env.PLAYWRIGHT_DIR);
if (!who || !control || !ORIGIN || !profile || !netLog || !shots || !pwDir) {
  console.error("usage: staircase-driver.mjs --who NAME --control PORT --origin URL --profile DIR --log FILE --shots DIR --playwright DIR");
  process.exit(2);
}
const { chromium } = createRequire(join(pwDir, "package.json"))("playwright");

const isLoopback = (host) => /^(127\.\d+\.\d+\.\d+|localhost|\[::1\])(:\d+)?$/.test(host);
const log = (m) => {
  try {
    appendFileSync(netLog, `[${new Date().toISOString()}] ${who} ${m}\n`);
  } catch {}
};
mkdirSync(profile, { recursive: true });
mkdirSync(shots, { recursive: true });

const context = await chromium.launchPersistentContext(profile, {
  headless: true,
  viewport: { width: 1280, height: 900 },
  serviceWorkers: "block",
  args: ["--proxy-server=direct://", "--host-resolver-rules=MAP * ~NOTFOUND, EXCLUDE 127.0.0.1, EXCLUDE localhost"],
});
await context.grantPermissions(["clipboard-read", "clipboard-write"], { origin: ORIGIN });
await context.route(/^https?:\/\//, (route) => {
  const url = route.request().url();
  if (url.startsWith(ORIGIN) || isLoopback(new URL(url).host)) return route.fallback();
  log(`blocked ${url.slice(0, 200)}`);
  return route.abort();
});
await context.routeWebSocket(/.*/, (ws) => {
  const host = new URL(ws.url().replace(/^ws/, "http")).host;
  if (!isLoopback(host)) {
    log(`blocked socket ${ws.url()}`);
    return ws.close();
  }
  log(`socket ${ws.url()}`);
  ws.connectToServer();
});
const watch = (page) => {
  page.on("pageerror", (e) => log(`pageerror ${String(e).slice(0, 300)}`));
  page.on("console", (m) => {
    if (m.type() === "error") log(`console.error ${m.text().slice(0, 300)}`);
  });
};
context.on("page", watch);
const page = context.pages()[0] ?? (await context.newPage());
watch(page);
await page.goto(ORIGIN + "/", { waitUntil: "commit" });
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

// Compose for web draws on a canvas; its accessibility tree lives in shadow roots.
const nodes = (p) =>
  p.evaluate(() =>
    Array.from(document.querySelectorAll("*"))
      .map((e) => e.shadowRoot)
      .filter(Boolean)
      .flatMap((r) =>
        Array.from(r.querySelectorAll("*")).map((n) => {
          const b = n.getBoundingClientRect();
          return {
            role: n.getAttribute("role"),
            label: n.getAttribute("aria-label"),
            text: Array.from(n.childNodes)
              .filter((c) => c.nodeType === 3)
              .map((c) => c.textContent)
              .join(""),
            x: Math.round(b.x + b.width / 2),
            y: Math.round(b.y + b.height / 2),
            w: Math.round(b.width),
            h: Math.round(b.height),
          };
        }),
      )
      .filter((n) => (n.text || n.label || n.role) && n.w > 0),
  );

// The node with text or label Q, exact matches first; waits up to [ms] for it to show.
async function find(p, q, nth = 0, ms = 5000) {
  for (const until = Date.now() + ms; ; ) {
    const all = await nodes(p);
    const exact = all.filter((n) => n.text === q || n.label === q);
    const loose = all.filter((n) => (n.text && n.text.includes(q)) || (n.label && n.label.includes(q)));
    const hit = (exact.length ? exact : loose)[nth];
    if (hit) return hit;
    if (Date.now() >= until) throw new Error(`no node "${q}"`);
    await sleep(500);
  }
}

const ACTIONS = {
  async shot(p, [name]) {
    const path = join(shots, `${who}-${name}.png`);
    await p.screenshot({ path });
    return { path };
  },
  async nodes(p, [filter]) {
    const all = await nodes(p);
    return {
      nodes: all
        .filter((n) => !filter || JSON.stringify(n).toLowerCase().includes(filter.toLowerCase()))
        .map((n) => `${n.role ?? "-"}|${n.label ?? ""}|${(n.text ?? "").slice(0, 160)}|${n.x},${n.y}`),
    };
  },
  async texts(p) {
    const all = await nodes(p);
    return { texts: [...new Set(all.flatMap((n) => [n.text, n.label]).filter(Boolean))] };
  },
  async waitfor(p, [q, ms]) {
    const until = Date.now() + Number(ms ?? 30000);
    while (Date.now() < until) {
      try {
        return { found: await find(p, q, 0, 0) };
      } catch {
        await sleep(500);
      }
    }
    throw new Error(`"${q}" never showed`);
  },
  async click(p, [q, nth]) {
    const n = await find(p, q, Number(nth ?? 0));
    await p.mouse.click(n.x, n.y);
    await sleep(600);
    return { clicked: n };
  },
  async rclick(p, [q, nth]) {
    const n = await find(p, q, Number(nth ?? 0));
    await p.mouse.click(n.x, n.y, { button: "right" });
    await sleep(600);
    return { clicked: n };
  },
  // A message's own menu: a right click on its bottom-right corner (the time), since a right
  // click on its text opens the browser's text-selection menu instead.
  async menu(p, [q, nth]) {
    const n = await find(p, q, Number(nth ?? 0));
    await p.mouse.click(n.x + n.w / 2 - 6, n.y + n.h / 2 - 4, { button: "right" });
    await sleep(600);
    return { clicked: n };
  },
  // Open a chat from the chat list (the left column), never a title elsewhere with the same name.
  async chat(p, [name]) {
    let n;
    for (const until = Date.now() + 30000; !n && Date.now() < until; ) {
      n = (await nodes(p)).find((b) => b.role === "button" && b.x < 460 && b.text && b.text.includes(name));
      if (!n) await sleep(500);
    }
    if (!n) throw new Error(`no chat "${name}" in the list`);
    await p.mouse.click(n.x, n.y);
    await sleep(800);
    return { clicked: n };
  },
  async long(p, [q, nth]) {
    const n = await find(p, q, Number(nth ?? 0));
    await p.mouse.move(n.x, n.y);
    await p.mouse.down();
    await sleep(900);
    await p.mouse.up();
    await sleep(600);
    return { pressed: n };
  },
  async hover(p, [q, nth]) {
    const n = await find(p, q, Number(nth ?? 0));
    await p.mouse.move(n.x, n.y);
    await sleep(600);
    return { hovered: n };
  },
  async xy(p, [x, y]) {
    await p.mouse.click(Number(x), Number(y));
    await sleep(600);
    return {};
  },
  async rxy(p, [x, y]) {
    await p.mouse.click(Number(x), Number(y), { button: "right" });
    await sleep(600);
    return {};
  },
  async lxy(p, [x, y]) {
    await p.mouse.move(Number(x), Number(y));
    await p.mouse.down();
    await sleep(900);
    await p.mouse.up();
    await sleep(600);
    return {};
  },
  // The Nth (0-based) text box on the screen, top to bottom: Staircase's fields carry no labels.
  async field(p, [nth]) {
    // A screen that just opened may not have drawn its fields yet: wait up to 10 s.
    let n;
    for (const until = Date.now() + 10000; !n && Date.now() < until; ) {
      const boxes = (await nodes(p)).filter((b) => b.role === "textbox").sort((a, b) => a.y - b.y || a.x - b.x);
      n = boxes.at(Number(nth ?? 0));
      if (!n) await sleep(500);
    }
    if (!n) throw new Error(`no text box ${nth}`);
    await p.mouse.click(n.x, n.y);
    await sleep(400);
    return { field: n };
  },
  async type(p, [text]) {
    await p.keyboard.insertText(text);
    await sleep(300);
    return {};
  },
  async key(p, [k]) {
    await p.keyboard.press(k);
    await sleep(400);
    return {};
  },
  async goto(p, [path]) {
    await p.goto(ORIGIN + (path ?? "/"), { waitUntil: "commit" });
    return {};
  },
  async wait(p, [ms]) {
    await sleep(Number(ms ?? 1000));
    return {};
  },
  async eval(p, [js]) {
    return { value: await p.evaluate(js) };
  },
  async clipread(p) {
    return { value: await p.evaluate(() => navigator.clipboard.readText()) };
  },
  async clip(p, [text]) {
    await p.evaluate((t) => navigator.clipboard.writeText(t), text);
    return {};
  },
};

let busy = Promise.resolve();
const server = createServer(async (req, res) => {
  let body = "";
  for await (const c of req) body += c;
  const reply = (code, obj) => {
    res.writeHead(code, { "content-type": "application/json" });
    res.end(JSON.stringify(obj));
  };
  let parsed;
  try {
    parsed = JSON.parse(body || "{}");
  } catch {
    return reply(400, { ok: false, error: "bad json" });
  }
  const { action, args = [] } = parsed;
  if (!ACTIONS[action]) return reply(404, { ok: false, error: `unknown action ${action}` });
  const run = busy.then(async () => {
    const p = context.pages().at(-1) ?? page;
    try {
      reply(200, { ok: true, ...(await ACTIONS[action](p, args)) });
    } catch (e) {
      reply(500, { ok: false, error: String(e?.message ?? e).split("\n")[0] });
    }
  });
  busy = run.catch(() => {});
});
server.listen(control, "127.0.0.1");
console.log(`${who} on ${ORIGIN}, control 127.0.0.1:${control}`);
const stop = async () => {
  server.close();
  await context.close().catch(() => {});
  process.exit(0);
};
process.on("SIGINT", stop);
process.on("SIGTERM", stop);
