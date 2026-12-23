// buzz-web-invite.mjs — drive Buzz's own web invite page (block/buzz `web/`, served by the
// relay under BUZZ_WEB_DIR) in headless Chrome, the way a person redeems an invite link in
// a browser with a NIP-07 extension. buzz-ui.sh runs it with the desktop app's key, which is
// the step Amethyst's invite screen hands to the browser.
//
//   node buzz-web-invite.mjs <invite-url> <nsec-or-hex> <shot-dir> [open-url]
//
// Environment: BUZZ_PW_MODULES (a node_modules with playwright-core and nostr-tools),
// CHROME (the Chrome binary, default google-chrome).
//
// Prints one JSON line: {"claimed": bool, "error": string|null, "open_href": string|null}.
// Screenshots: invite.png (the page), joined.png (after the claim), open.png (the /open/ page).

import { createRequire } from "node:module";
import path from "node:path";

const [inviteUrl, secretHex, shotDir, openUrl] = process.argv.slice(2);
if (!inviteUrl || !secretHex || !shotDir) {
  console.error("usage: buzz-web-invite.mjs <invite-url> <nsec-or-hex> <shot-dir> [open-url]");
  process.exit(2);
}
const modules = process.env.BUZZ_PW_MODULES;
if (!modules) {
  console.error("BUZZ_PW_MODULES is not set");
  process.exit(2);
}
const require = createRequire(path.join(modules, "noop.js"));
const { chromium } = require("playwright-core");
const { finalizeEvent, getPublicKey } = require("nostr-tools/pure");
const { decode } = require("nostr-tools/nip19");

const secret = secretHex.startsWith("nsec1") ? decode(secretHex).data : Uint8Array.from(Buffer.from(secretHex, "hex"));
const pubkey = getPublicKey(secret);

const browser = await chromium.launch({
  executablePath: process.env.CHROME || "google-chrome",
  headless: true,
  args: ["--no-sandbox"],
});
const result = { claimed: false, error: null, open_href: null, pubkey };
try {
  const context = await browser.newContext({ viewport: { width: 1100, height: 800 } });
  // Nothing but the relay on loopback: any other host is refused.
  await context.route("**/*", (route) => {
    const host = new URL(route.request().url()).hostname;
    return host === "127.0.0.1" || host === "localhost" ? route.continue() : route.abort();
  });
  // A NIP-07 provider backed by the given key, as a signer extension would inject it.
  await context.exposeFunction("__buzzPubkey", () => pubkey);
  await context.exposeFunction("__buzzSign", (event) => finalizeEvent(event, secret));
  await context.addInitScript(() => {
    window.nostr = {
      getPublicKey: () => window.__buzzPubkey(),
      signEvent: (event) => window.__buzzSign(event),
    };
  });

  const page = await context.newPage();
  await page.goto(inviteUrl, { waitUntil: "networkidle" });
  await page.getByText("You're invited").waitFor({ timeout: 15000 });
  await page.screenshot({ path: path.join(shotDir, "invite.png") });

  const join = page.getByRole("button", { name: "Join in browser" });
  await join.waitFor({ timeout: 10000 });
  await page.waitForFunction(
    () => [...document.querySelectorAll("button")].some((b) => b.textContent?.includes("Join in browser") && !b.disabled),
    null,
    { timeout: 10000 },
  );
  const claim = page.waitForResponse((r) => r.url().includes("/api/invites/claim"), { timeout: 15000 });
  await join.click();
  const response = await claim;
  result.claimed = response.ok();
  if (!response.ok()) result.error = `HTTP ${response.status()}: ${await response.text()}`;
  await page.waitForTimeout(1500);
  await page.screenshot({ path: path.join(shotDir, "joined.png") });

  if (openUrl) {
    await page.goto(openUrl, { waitUntil: "networkidle" });
    await page.waitForTimeout(500);
    await page.screenshot({ path: path.join(shotDir, "open.png") });
    result.open_href = await page.evaluate(
      () => [...document.querySelectorAll("a")].map((a) => a.getAttribute("href")).find((h) => h?.startsWith("buzz://")) ?? null,
    );
  }
} catch (e) {
  result.error = String(e?.message ?? e);
} finally {
  await browser.close();
}
console.log(JSON.stringify(result));
