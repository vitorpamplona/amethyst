#!/usr/bin/env node
/**
 * cordn-web-open.mjs <CW1|CW2> [--headed] [--path /some/route]
 *
 * Opens that lab account's persistent Cordn web profile (data/cordn-web/<WHO>) with the isolation
 * rules (cordn-web-lib.mjs) and LEAVES IT OPEN: headed, for using it by hand; headless, as a
 * long-lived session. While it runs, cordn-web-act.mjs drives this same window through a control
 * port on 127.0.0.1 (CW1 7871, CW2 7872). Closing the window (or Ctrl-C) ends it.
 */
import { createServer } from "node:http";
import { ACCOUNTS, checkWho, openProfile } from "./cordn-web-lib.mjs";
import { ACTIONS, parseArgs } from "./cordn-web-actions.mjs";

const [who, ...rest] = process.argv.slice(2);
if (!who) { console.error("usage: cordn-web-open.mjs <CW1|CW2> [--headed] [--path /route]"); process.exit(2); }
checkWho(who);
const { opts } = parseArgs(rest);
const { context, page } = await openProfile(who, { headed: Boolean(opts.headed) });
await page.goto(opts.path ?? "/chat");
const id = await ACTIONS.whoami(page, [], { who });
console.log(`${who} open (${opts.headed ? "headed" : "headless"}): ${JSON.stringify(id.me)}  control 127.0.0.1:${ACCOUNTS[who]}`);

let busy = Promise.resolve();
const server = createServer(async (req, res) => {
  let body = "";
  for await (const c of req) body += c;
  const reply = (code, obj) => { res.writeHead(code, { "content-type": "application/json" }); res.end(JSON.stringify(obj)); };
  if (req.url !== "/act") return reply(404, { ok: false, error: "POST /act" });
  const { action, args = [], opts: o = {} } = JSON.parse(body || "{}");
  if (!ACTIONS[action]) return reply(404, { ok: false, error: `unknown action ${action}` });
  const run = busy.then(async () => {
    const p = context.pages().at(-1) ?? page;
    try { reply(200, { ok: true, via: "open-window", ...(await ACTIONS[action](p, args, { ...o, who })) }); }
    catch (e) { reply(500, { ok: false, via: "open-window", error: String(e?.message ?? e).split("\n")[0] }); }
  });
  busy = run.catch(() => {});
});
server.listen(ACCOUNTS[who], "127.0.0.1");
const stop = async () => { server.close(); await context.close().catch(() => {}); process.exit(0); };
context.on("close", () => { server.close(); process.exit(0); });
process.on("SIGINT", stop);
process.on("SIGTERM", stop);
