#!/usr/bin/env node
/**
 * slow-ok-relay.mjs: a websocket relay front that answers OK late, for armada-interop.sh (k).
 *
 * Every frame passes through to UPSTREAM unchanged, both ways, except the relay's OK to an EVENT
 * of one of KINDS: that one is held DELAY_MS before it reaches the client. It stands in for a
 * recipient's inbox relay that stores a DM wrap but answers past the sender's send window (a
 * socket opening on a phone link, a slow NIP-42 signer), which is what Armada 6a62142c listens
 * past. Test infrastructure only: it decides nothing and stores nothing.
 *
 *   node slow-ok-relay.mjs --listen HOST:PORT --upstream ws://HOST:PORT [--delay-ms 12000] [--kinds 1059]
 *
 * The websocket implementation is `ws` (MIT), resolved from WS_FROM (a package.json path, e.g. the
 * Armada checkout's, whose node_modules already hold it), so nothing is installed for this.
 */
import { createRequire } from "node:module";

const arg = (name, dflt) => {
  const i = process.argv.indexOf(`--${name}`);
  return i > 0 ? process.argv[i + 1] : dflt;
};
const listen = arg("listen");
const upstream = arg("upstream");
const delayMs = Number(arg("delay-ms", "12000"));
const kinds = new Set(arg("kinds", "1059").split(",").map(Number));
if (!listen || !upstream) {
  console.error("usage: slow-ok-relay.mjs --listen HOST:PORT --upstream ws://HOST:PORT [--delay-ms N] [--kinds K,K]");
  process.exit(2);
}
const require = createRequire(process.env.WS_FROM ?? import.meta.url);
const { WebSocketServer, WebSocket } = require("ws");
const log = (m) => console.error(`[${new Date().toISOString()}] ${m}`);

const [host, port] = [listen.slice(0, listen.lastIndexOf(":")), Number(listen.slice(listen.lastIndexOf(":") + 1))];
const server = new WebSocketServer({ host, port });
server.on("connection", (client) => {
  const up = new WebSocket(upstream);
  const queue = [];
  const held = new Set();
  client.on("message", (data) => {
    const text = data.toString();
    try {
      const msg = JSON.parse(text);
      if (msg[0] === "EVENT" && msg[1] && kinds.has(msg[1].kind)) held.add(msg[1].id);
    } catch {
      /* not JSON: pass it on as it is */
    }
    if (up.readyState === WebSocket.OPEN) up.send(text);
    else queue.push(text);
  });
  up.on("open", () => {
    for (const text of queue.splice(0)) up.send(text);
  });
  up.on("message", (data) => {
    const text = data.toString();
    let id;
    try {
      const msg = JSON.parse(text);
      if (msg[0] === "OK" && held.has(msg[1])) id = msg[1];
    } catch {
      /* pass it on */
    }
    if (id === undefined) {
      if (client.readyState === WebSocket.OPEN) client.send(text);
      return;
    }
    held.delete(id);
    log(`holding OK for ${id.slice(0, 12)} ${delayMs} ms`);
    setTimeout(() => {
      if (client.readyState === WebSocket.OPEN) client.send(text);
      log(`sent OK for ${id.slice(0, 12)}`);
    }, delayMs);
  });
  const closeBoth = () => {
    client.close();
    up.close();
  };
  client.on("close", closeBoth);
  up.on("close", closeBoth);
  client.on("error", closeBoth);
  up.on("error", closeBoth);
});
server.on("listening", () => log(`slow-ok relay on ${listen} -> ${upstream}, OK to kinds ${[...kinds]} held ${delayMs} ms`));
