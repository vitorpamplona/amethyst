/**
 * The things cordn-web-act.mjs can do in an open Cordn web page, through Cordn's own UI.
 * Each action: async (page, args, opts) => printable result object.
 */
import { mkdirSync } from "node:fs";
import { join } from "node:path";
import { SHOTS, sleep } from "./cordn-web-lib.mjs";

/** NIP-19 npub of a hex pubkey (bech32, BIP-173). */
export function npubEncode(hex) {
  const CH = "qpzry9x8gf2tvdw0s3jn54khce6mua7l";
  const polymod = (v) => {
    let c = 1;
    for (const x of v) {
      const b = c >>> 25;
      c = ((c & 0x1ffffff) << 5) ^ x;
      [0x3b6a57b2, 0x26508e6d, 0x1ea119fa, 0x3d4233dd, 0x2a1462b3].forEach((g, i) => { if ((b >> i) & 1) c ^= g; });
    }
    return c;
  };
  const bytes = hex.match(/../g).map((h) => parseInt(h, 16));
  const data = [];
  let acc = 0, bits = 0;
  for (const b of bytes) { acc = (acc << 8) | b; bits += 8; while (bits >= 5) { bits -= 5; data.push((acc >> bits) & 31); } }
  if (bits > 0) data.push((acc << (5 - bits)) & 31);
  const hrp = "npub";
  const exp = [...[...hrp].map((c) => c.charCodeAt(0) >> 5), 0, ...[...hrp].map((c) => c.charCodeAt(0) & 31)];
  const pm = polymod([...exp, ...data, 0, 0, 0, 0, 0, 0]) ^ 1;
  const sum = [0, 1, 2, 3, 4, 5].map((i) => (pm >> (5 * (5 - i))) & 31);
  return hrp + "1" + [...data, ...sum].map((d) => CH[d]).join("");
}
const stamp = () => new Date().toISOString().replace(/[-:]/g, "").replace(/\..*/, "");
export async function shot(page, who, name) {
  mkdirSync(SHOTS, { recursive: true });
  const path = join(SHOTS, `cw-${stamp()}-${who}-${name}.png`);
  await page.screenshot({ path });
  return path;
}

async function visible(l, ms = 60_000) {
  await l.first().waitFor({ state: "visible", timeout: ms });
  return l.first();
}

/** Wait until body text holds every string in `all`. */
export async function waitText(page, all, ms = 60_000, css = "body") {
  const end = Date.now() + ms;
  let text = "";
  while (Date.now() < end) {
    text = await page.locator(css).innerText({ timeout: 10_000 }).catch(() => "");
    if (all.every((t) => text.includes(t))) return text;
    await sleep(1000);
  }
  throw new Error(`timed out waiting for ${JSON.stringify(all)}; page shows: ${text.slice(0, 600).replace(/\s+/g, " ")}`);
}

async function ensureLoaded(page, path = "/chat") {
  if (!page.url().startsWith("http://127.0.0.1")) await page.goto(path);
  await page.waitForLoadState("domcontentloaded");
}

/** The active account, from cordn-web's own storage (applesauce-accounts `accounts` + `active`). */
export async function me(page) {
  const r = await page.evaluate(() => {
    const active = localStorage.getItem("active");
    const accounts = JSON.parse(localStorage.getItem("accounts") || "[]");
    const a = accounts.find((x) => x.id === active);
    return a ? { pubkey: a.pubkey, type: a.type, name: a.metadata?.name } : null;
  });
  return r ? { ...r, npub: npubEncode(r.pubkey) } : null;
}

/** Click a button/link by its visible text or aria-label (exact first, then substring). */
async function clickLabel(page, label, ms = 30_000) {
  const cands = [
    page.getByRole("button", { name: label, exact: true }),
    page.getByRole("link", { name: label, exact: true }),
    page.getByRole("menuitem", { name: label, exact: true }),
    page.getByRole("tab", { name: label, exact: true }),
    page.getByRole("button", { name: label }),
    page.getByRole("link", { name: label }),
    page.getByText(label, { exact: true }),
  ];
  const end = Date.now() + ms;
  while (Date.now() < end) {
    for (const c of cands) {
      const v = c.filter({ visible: true });
      if ((await v.count()) > 0) { await v.first().click(); return; }
    }
    await sleep(500);
  }
  throw new Error(`nothing clickable labelled ${JSON.stringify(label)}`);
}

async function controls(page) {
  return page.locator("button, a[href], input, textarea, [role=menuitem], [role=tab], [contenteditable=true]").filter({ visible: true }).evaluateAll((els) =>
    els.map((e) => {
      const t = (e.innerText || "").trim().replace(/\s+/g, " ").slice(0, 50);
      const a = e.getAttribute("aria-label") || e.getAttribute("placeholder") || e.getAttribute("title") || "";
      return `${e.tagName.toLowerCase()}${e.getAttribute("href") ? `[${e.getAttribute("href")}]` : ""}${e.type && e.tagName === "INPUT" ? `(${e.type})` : ""}: ${t}${a && a !== t ? ` {${a}}` : ""}`;
    }),
  );
}

/** Groups in the sidebar: [{ name, href }]. */
async function groups(page) {
  await ensureLoaded(page);
  await sleep(1500);
  // The onboarding "Join the Cordn group" card links the hosted public group (?m=…): never listed, never opened.
  return page.locator('a[href^="/chat/cordn1"]:not([href*="?m="])').filter({ visible: true }).evaluateAll((els) =>
    // First link per href wins: the open chat's Chat/Calendar tabs share its href and must not rename it.
    [...els.reduce((m, e) => (m.has(e.getAttribute("href")) ? m : m.set(e.getAttribute("href"), { name: (e.innerText || "").trim().split("\n").map((l) => l.trim()).filter((l) => l && !/^(.|\d+|\+\d+)$/.test(l))[0], href: e.getAttribute("href") })), new Map()).values()],
  );
}

/** Open the group named `name` (or the only/first one) and return its href. */
async function openGroup(page, name) {
  const all = await groups(page);
  const g = name ? all.find((x) => x.name === name) ?? all.find((x) => x.name.includes(name)) : all[0];
  if (!g) throw new Error(`no group ${JSON.stringify(name ?? "(any)")}; sidebar has ${JSON.stringify(all.map((x) => x.name))}`);
  if (!page.url().endsWith(g.href)) { await page.goto(g.href); }
  await visible(page.getByPlaceholder("Message"), 60_000);
  return g;
}

/** Rendered message rows of the open chat: [{ id, text }]. */
async function messages(page) {
  return page.locator("[data-message-id]").evaluateAll((els) => {
    const seen = new Map();
    for (const e of els) {
      const id = e.getAttribute("data-message-id");
      const t = (e.innerText || "").trim().replace(/\s+/g, " ");
      if (!seen.has(id) || t.length > seen.get(id).length) seen.set(id, t);
    }
    return [...seen].map(([id, text]) => ({ id, text }));
  });
}

export const ACTIONS = {
  groups: async (page) => ({ groups: await groups(page) }),
  /** create-group <name> [--members "Lab CW2,Lab AMY1"] [--about text]: the create-group page. */
  "create-group": async (page, name, o) => {
    await page.goto("/chat/create-group");
    await (await visible(page.getByPlaceholder("Group name"))).fill(name.join(" "));
    if (o.about) await page.getByPlaceholder("Describe the group").fill(String(o.about));
    for (const m of String(o.members ?? "").split(",").map((x) => x.trim()).filter(Boolean)) {
      await clickLabel(page, m);
      await sleep(500);
    }
    const before = await shot(page, o.who, "create-group-1-form");
    await clickLabel(page, "Create group");
    await page.waitForURL(/\/chat\/cordn1/, { timeout: 90_000 });
    await sleep(3000);
    return { url: page.url(), ref: page.url().split("/").pop(), shots: [before, await shot(page, o.who, "create-group-2-created")] };
  },
  /** add-member <display name|hex prefix> [--group name]: group ⋮ → Invite member → Invite. */
  "add-member": async (page, [who], o) => {
    await openGroup(page, o.group);
    const menus = page.locator('button[aria-label="Group actions"]').filter({ visible: true });
    await menus.last().click();
    await clickLabel(page, "Invite member");
    const dlg = await visible(page.getByRole("dialog"));
    await waitText(page, [who], 60_000, '[role="dialog"]');
    const shots = [await shot(page, o.who, "add-member-1-dialog")];
    const clicked = await dlg.evaluate((d, who) => {
      for (const b of [...d.querySelectorAll("button")].filter((b) => b.innerText.trim() === "Invite")) {
        // Climb to the smallest box that names `who`; it must hold only this one Invite button.
        let n = b;
        while (n && n !== d && !n.innerText.includes(who)) n = n.parentElement;
        const invites = n ? [...n.querySelectorAll("button")].filter((x) => x.innerText.trim() === "Invite") : [];
        if (n && n !== d && invites.length === 1) { b.click(); return true; }
      }
      return false;
    }, who);
    if (!clicked) throw new Error(`no Invite button for ${who} in the dialog`);
    await waitText(page, [`added ${who} to the group`], 90_000);
    shots.push(await shot(page, o.who, "add-member-2-added"));
    return { url: page.url(), added: who, shots };
  },
  /** accept-invite [group name]: Notifications → Accept (the first, or the one naming the group). */
  "accept-invite": async (page, [name], o) => {
    await ensureLoaded(page);
    await clickLabel(page, "Notifications");
    const dlg = await visible(page.getByRole("dialog"));
    // New welcomes are not pushed into an open session: the dialog shows them after Refresh.
    await sleep(1500);
    await dlg.getByRole("button", { name: "Refresh" }).click().catch(() => {});
    await waitText(page, ["Accept", ...(name ? [name] : [])], 60_000, '[role="dialog"]');
    const shots = [await shot(page, o.who, "accept-1-notifications")];
    const card = name ? dlg.locator("div").filter({ hasText: name }).filter({ has: page.getByRole("button", { name: "Accept" }) }).last() : dlg;
    await card.getByRole("button", { name: "Accept" }).first().click();
    await page.waitForURL(/\/chat\/cordn1/, { timeout: 90_000 });
    await sleep(3000);
    shots.push(await shot(page, o.who, "accept-2-joined"));
    return { url: page.url(), shots };
  },
  /** send <text…> [--group name] */
  send: async (page, text, o) => {
    const g = await openGroup(page, o.group);
    const body = text.join(" ");
    const box = page.getByPlaceholder("Message", { exact: true }).filter({ visible: true }).first();
    await box.fill(body);
    await box.press("Enter");
    await waitText(page, [body], 30_000, "[data-message-id]").catch(() => waitText(page, [body], 30_000));
    await sleep(2000);
    return { group: g.name, sent: body, shot: await shot(page, o.who, "sent") };
  },
  /** read [--group name] [--wait text] [--timeout ms] */
  read: async (page, _a, o) => {
    const g = await openGroup(page, o.group);
    if (o.wait) await waitText(page, [String(o.wait)], Number(o.timeout ?? 90_000), "body");
    await sleep(1500);
    return { group: g.name, messages: await messages(page), shot: await shot(page, o.who, "read") };
  },
  /** signup <display name>: Login → Create a new identity → name → Continue (only on an empty profile). */
  signup: async (page, name, o) => {
    await ensureLoaded(page);
    await sleep(3000);
    if (await me(page)) throw new Error(`profile already holds ${JSON.stringify(await me(page))}`);
    await clickLabel(page, "Login");
    await clickLabel(page, "Create a new identity");
    const shots = [await shot(page, o.who, "signup-1-created")];
    await (await visible(page.getByPlaceholder("Your name"))).fill(name.join(" "));
    await clickLabel(page, "Continue");
    await sleep(4000);
    shots.push(await shot(page, o.who, "signup-2-done"));
    return { me: await me(page), shots };
  },
  whoami: async (page) => { await ensureLoaded(page); return { me: await me(page) }; },
  goto: async (page, [path = "/chat"], o) => { await page.goto(path); await sleep(Number(o.wait ?? 3000)); return { url: page.url(), shot: await shot(page, o.who, o.name ?? "goto") }; },
  shot: async (page, [name = "shot"], o) => ({ url: page.url(), shot: await shot(page, o.who, name) }),
  text: async (page, [css = "body"]) => ({ url: page.url(), text: (await page.locator(css).first().innerText()).slice(0, 8000) }),
  controls: async (page) => ({ url: page.url(), controls: await controls(page) }),
  click: async (page, [label], o) => { await clickLabel(page, label); await sleep(Number(o.wait ?? 1500)); return { url: page.url(), shot: await shot(page, o.who, o.name ?? "click") }; },
  /** fill <css|placeholder|label> <value> */
  fill: async (page, [target, ...value], o) => {
    let l = page.getByPlaceholder(target).or(page.getByLabel(target)).filter({ visible: true });
    if ((await l.count()) === 0) l = page.locator(target).filter({ visible: true });
    await visible(l, 15_000);
    await l.first().fill(value.join(" "));
    return { url: page.url(), filled: target };
  },
  /** mouse <x> <y> [move|click|right]: pointer at page coordinates (hover menus, context menus). */
  mouse: async (page, [x, y, how = "move"], o) => {
    if (how === "move") await page.mouse.move(Number(x), Number(y));
    else {
      // A click that opens a modal can make CDP reject the mouse-up ("Invalid parameters"); the click landed.
      await page.mouse.click(Number(x), Number(y), { button: how === "right" ? "right" : "left" }).catch((e) => ({ warn: String(e).split("\n")[0] }));
    }
    await sleep(1200);
    return { url: page.url(), shot: await shot(page, o.who, o.name ?? `mouse-${how}`) };
  },
  /** menu: the open menu's items (after a click on a ⋮ / + / context menu). */
  menu: async (page) => ({ items: await page.locator('[role="menuitem"], [role="menuitemcheckbox"]').filter({ visible: true }).allInnerTexts() }),
  press: async (page, [key = "Enter"]) => { await page.keyboard.press(key); return { url: page.url(), key }; },
  wait: async (page, texts, o) => { await waitText(page, texts, Number(o.timeout ?? 60_000)); return { url: page.url(), found: texts }; },
  eval: async (page, [js]) => ({ result: await page.evaluate(js) }),
};

export function parseArgs(argv) {
  const args = [], opts = {};
  for (let i = 0; i < argv.length; i++) {
    const a = argv[i];
    if (a.startsWith("--")) {
      const k = a.slice(2);
      if (i + 1 < argv.length && !argv[i + 1].startsWith("--")) opts[k] = argv[++i];
      else opts[k] = true;
    } else args.push(a);
  }
  return { args, opts };
}
