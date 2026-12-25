/**
 * Shared by cordn-web-open.mjs and cordn-web-act.mjs: opens one lab Cordn web account's
 * persistent Chromium profile (data/cordn-web/<WHO>) with the lab's isolation rules (the same
 * as armada-lib.mjs):
 *   - Chromium resolves only the relay's names (MAP relay.interop-lab.test <LAN IP>,
 *     host.docker.internal 127.0.0.1, every other name NOTFOUND, 127.0.0.1 left alone) and uses
 *     no proxy;
 *   - every http(s) request off the Vite origin and the relay's NIP-11 is aborted and logged;
 *     every socket to anything but the relay is closed by the resolver (and logged as OFF-LAB);
 *   - every WebSocket the page opens is logged (sockets are not routed: the resolver rules are
 *     what keep them home);
 *   - the page's CSP is bypassed (it admits only wss:// relays; the lab relay is ws://).
 * Logs: logs/cordn-web-<WHO>-net.log (blocked requests, sockets, page errors).
 */
import { createRequire } from "node:module";
import { appendFileSync, mkdirSync, readFileSync } from "node:fs";
import { homedir } from "node:os";
import { join } from "node:path";

export const LAB = process.env.AMETHYST_LAB_DIR ?? process.env.LAB ?? join(homedir(), "amethyst-interop-lab");
process.env.PLAYWRIGHT_BROWSERS_PATH ??= join(LAB, "tools/ms-playwright");
const require = createRequire(join(LAB, "tools/package.json"));
const { chromium } = require("playwright");

export const ORIGIN = process.env.CORDN_WEB_ORIGIN ?? "http://127.0.0.1:7860";
export const RELAY = process.env.RELAY ?? "ws://relay.interop-lab.test:7777";
const relayName = new URL(RELAY.replace(/^ws/, "http")).hostname;
const relayHost = new URL(RELAY.replace(/^ws/, "http")).host;
/**
 * The coordinator's relay as it announces it (CORDN_RELAY_URLS of the lab-cordn container,
 * kind 10002): ws://host.docker.internal:7777 is the SAME lab relay, so Chromium maps that one
 * name to 127.0.0.1 too. Without it cordn-web adopts the announced URL and its 21059 publishes fail.
 */
const ALIAS_NAME = "host.docker.internal";
const LAB_HOSTS = new Set([relayHost, `${ALIAS_NAME}:7777`, "127.0.0.1:7777"]);
export const ACCOUNTS = { CW1: 7871, CW2: 7872 }; // control port of a running cordn-web-open
export const SHOTS = join(LAB, "logs/shots");

/** The relay's LAN IP from the lab hosts file (regenerated at lab start). */
export function relayIp() {
  if (process.env.RELAY_IP) return process.env.RELAY_IP;
  const hosts = readFileSync(join(LAB, "hosts"), "utf8");
  for (const line of hosts.split("\n")) {
    const [ip, ...names] = line.trim().split(/\s+/);
    if (names.includes(relayName)) return ip;
  }
  throw new Error(`${relayName} not in ${join(LAB, "hosts")}`);
}

export function checkWho(who) {
  if (!(who in ACCOUNTS)) throw new Error(`unknown account ${who}; one of ${Object.keys(ACCOUNTS).join(", ")}`);
  return who;
}

export const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

/** Opens WHO's persistent profile. Returns { context, page, log }. */
export async function openProfile(who, { headed = false } = {}) {
  checkWho(who);
  const ip = relayIp();
  const netLog = join(LAB, `logs/cordn-web-${who}-net.log`);
  const log = (m) => {
    try {
      appendFileSync(netLog, `[${new Date().toISOString()}] ${m}\n`);
    } catch {
      /* ignore */
    }
  };
  const userDataDir = join(LAB, "data/cordn-web", who);
  mkdirSync(userDataDir, { recursive: true });
  const context = await chromium.launchPersistentContext(userDataDir, {
    headless: !headed,
    viewport: headed ? null : { width: 1280, height: 800 },
    baseURL: ORIGIN,
    serviceWorkers: "block",
    bypassCSP: true,
    args: [
      "--proxy-server=direct://",
      `--host-resolver-rules=MAP ${relayName} ${ip}, MAP ${ALIAS_NAME} 127.0.0.1, MAP * ~NOTFOUND, EXCLUDE 127.0.0.1`,
      "--use-fake-ui-for-media-stream",
      "--use-fake-device-for-media-stream",
      ...(headed ? ["--window-size=1280,860"] : []),
    ],
  });
  log(`open ${who} (${headed ? "headed" : "headless"}) relay ${RELAY} -> ${ip}, origin ${ORIGIN}`);
  await context.route(/^https?:\/\//, (route) => {
    const url = route.request().url();
    if (url.startsWith(ORIGIN) || LAB_HOSTS.has(new URL(url).host)) return route.fallback();
    log(`blocked ${url.slice(0, 200)}`);
    return route.abort();
  });
  const watch = (page) => {
    page.on("websocket", (ws) => {
      const host = new URL(ws.url().replace(/^ws/, "http")).host;
      const lab = LAB_HOSTS.has(host) || ws.url().startsWith(ORIGIN.replace(/^http/, "ws"));
      log(`socket ${lab ? "" : "OFF-LAB "}${ws.url()}`);
    });
    page.on("pageerror", (e) => log(`pageerror ${String(e).slice(0, 300)}`));
    page.on("console", (m) => {
      if (m.type() === "error") log(`console.error ${m.text().slice(0, 300)}`);
    });
  };
  context.on("page", watch);
  const page = context.pages()[0] ?? (await context.newPage());
  watch(page);
  return { context, page, log };
}

/** The account the page is signed in as: { pubkey } or null. */
export async function whoami(page) {
  return page.evaluate(() => {
    const id = localStorage.getItem("active");
    const a = JSON.parse(localStorage.getItem("accounts") || "[]").find((x) => x.id === id);
    return a ? { pubkey: a.pubkey } : null;
  });
}
