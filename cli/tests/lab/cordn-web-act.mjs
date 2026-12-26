#!/usr/bin/env node
/**
 * cordn-web-act.mjs <CW1|CW2> <action> [args…] [--group <name>] [--name <shot name>] [--wait <ms|text>]
 *
 * Does one thing in Cordn web's own UI as that lab account, prints JSON, saves screenshots to
 * logs/shots/cw-*.png. If `cordn-web-open.mjs <WHO>` is running, the action runs in that open
 * window (control port 127.0.0.1:7871 for CW1, 7872 for CW2); otherwise the profile is opened
 * headless for this one action and closed again (a profile can only be open in one browser).
 *
 * Smoke actions:
 *   signup <display name>                       new identity (only on an empty profile)
 *   create-group <name> [--members "Lab CW2,Lab AMY1"] [--about text]
 *   add-member <display name> [--group name]    group ⋮ → Invite member → Invite
 *   accept-invite [group name]                  Notifications → Refresh → Accept
 *   send <text…> [--group name]
 *   read [--group name] [--wait <text>]         prints the rendered timeline rows
 *   groups | whoami
 * Generic (for the UI walk):
 *   shot [name] | goto <path> | text [css] | controls | click <label> | fill <placeholder|css> <value>
 *   press <key> | wait <text…> | mouse <x> <y> [move|click|right] | menu | eval <js>
 */
import { ACCOUNTS, checkWho, openProfile } from "./cordn-web-lib.mjs";
import { ACTIONS, parseArgs } from "./cordn-web-actions.mjs";

const [who, action, ...rest] = process.argv.slice(2);
if (!who || !action) {
  console.error("usage: cordn-web-act.mjs <CW1|CW2> <action> [args…] [--community X] [--channel C] [--headed]");
  console.error(`actions: ${Object.keys(ACTIONS).join(", ")}`);
  process.exit(2);
}
checkWho(who);
if (!ACTIONS[action]) { console.error(`unknown action ${action}; one of ${Object.keys(ACTIONS).join(", ")}`); process.exit(2); }
const { args, opts } = parseArgs(rest);

let out;
try {
  const r = await fetch(`http://127.0.0.1:${ACCOUNTS[who]}/act`, {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify({ action, args, opts }),
  });
  out = await r.json();
} catch {
  // No open window: run it in a headless session of our own.
  const { context, page } = await openProfile(who, { headed: Boolean(opts.headed) });
  try {
    out = { ok: true, via: "headless", ...(await ACTIONS[action](page, args, { ...opts, who })) };
  } catch (e) {
    out = { ok: false, via: "headless", error: String(e?.message ?? e).split("\n")[0] };
  } finally {
    await context.close();
  }
}
console.log(JSON.stringify(out, null, 2));
process.exit(out.ok ? 0 : 1);
