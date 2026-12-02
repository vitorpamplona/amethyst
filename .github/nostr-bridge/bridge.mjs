#!/usr/bin/env node
// github-nostr-bridge — translate a GitHub webhook event into a signed
// NIP-34 (nostr git) event and publish it to relays.
//
// Exit codes: 0 = published / skipped gracefully / dry-run; 1 = config or
// payload error, or ALL relays rejected the event.

import { readFile } from 'node:fs/promises';
// Use the 'ws' package instead of Node's native (undici) WebSocket: with the
// native implementation, nostr-tools' pool ws.onerror -> close() -> error
// recursion ("RangeError: Maximum call stack size exceeded") crashes the
// process when a relay connection fails on GitHub Actions runners.
import WebSocket from 'ws';
import { SimplePool, useWebSocketImplementation } from 'nostr-tools/pool';
useWebSocketImplementation(WebSocket);
import { parseArgs, loadConfig, ConfigError, USAGE } from './src/config.mjs';
import { mapGitHubEvent, repoAddress } from './src/mapping.mjs';
import { discoverTargetEvent } from './src/discovery.mjs';
import { pubkeyFromSecret, signEvent, publishToRelays } from './src/publish.mjs';

const HARD_TIMEOUT_MS = Number(process.env.NOSTR_BRIDGE_TIMEOUT_MS ?? 60000);
const log = (...a) => console.error('[bridge]', ...a);

async function main() {
  const args = parseArgs(process.argv.slice(2));
  if (args.help) {
    console.log(USAGE);
    return 0;
  }

  const cfg = loadConfig(args);

  // Graceful no-op so the workflow can be installed before secrets exist.
  if (!cfg.secretKeyHex) {
    console.log('no signer configured, skipping');
    return 0;
  }

  const ourPubkey = pubkeyFromSecret(cfg.secretKeyHex);

  if (!cfg.ownerHex || !cfg.repoId) {
    console.error('[bridge] error: NOSTR_REPO_OWNER_HEX and NOSTR_REPO_ID are required');
    return 1;
  }

  let payload;
  try {
    payload = JSON.parse(await readFile(cfg.payloadPath, 'utf8'));
  } catch (err) {
    console.error(`[bridge] error: cannot read payload ${cfg.payloadPath}: ${err.message}`);
    return 1;
  }

  const ctx = {
    ownerHex: cfg.ownerHex,
    repoId: cfg.repoId,
    euc: cfg.euc,
    address: repoAddress(cfg.ownerHex, cfg.repoId),
    relays: cfg.relays,
    relayHint: cfg.relayHint,
    userMap: cfg.userMap,
  };

  const mapped = mapGitHubEvent(cfg.eventName, payload, ctx);
  if (!mapped) {
    log(`ignoring unsupported event/action: ${cfg.eventName}/${payload.action ?? '(none)'}`);
    return 0;
  }

  // Resolve the target (the bridge's earlier 1618/1621 event) when needed.
  const resolveTarget = (raw) =>
    raw ? { id: raw.id, pubkey: raw.pubkey ?? ourPubkey } : null;

  if (cfg.dryRun) {
    // No network in dry-run: skip dedupe + discovery; --target supplies ids.
    const target = resolveTarget(cfg.targetOverride);
    if (mapped.needsTarget && !target && mapped.skipIfNoTarget) {
      log('target event unknown (no --target in dry-run); would skip publishing');
      return 0;
    }
    if (mapped.needsTarget && !target) {
      log('note: no --target given; emitting with e-tag omitted (no-target path)');
    }
    const event = signEvent(mapped.build(target), cfg.secretKeyHex);
    process.stdout.write(JSON.stringify([event], null, 2) + '\n');
    return 0;
  }

  // Live path.
  if (cfg.relays.length === 0) {
    console.error('[bridge] error: NOSTR_RELAYS is empty; nothing to publish to');
    return 1;
  }
  if (typeof globalThis.WebSocket === 'undefined') {
    console.error('[bridge] error: no global WebSocket; live publishing needs Node >= 22');
    return 1;
  }

  const pool = new SimplePool();
  try {
    // Dedupe: never publish a second 1618/1621 for the same GitHub object.
    if (mapped.dedupe) {
      const existing = await safeDiscover(mapped.sourceUrl, pool, cfg, ourPubkey, [mapped.kind]);
      if (existing) {
        log(`kind ${mapped.kind} for ${mapped.sourceUrl} already bridged as ${existing.id}; skipping`);
        return 0;
      }
    }

    let target = resolveTarget(cfg.targetOverride);
    if (mapped.needsTarget && !target) {
      target = await safeDiscover(mapped.sourceUrl, pool, cfg, ourPubkey, mapped.targetKinds);
      if (!target && mapped.skipIfNoTarget) {
        log(`no bridged target found for ${mapped.sourceUrl}; skipping comment`);
        return 0;
      }
      if (!target) {
        log(`warning: no bridged target found for ${mapped.sourceUrl}; emitting with e-tag omitted`);
      }
    }

    const event = signEvent(mapped.build(target), cfg.secretKeyHex);
    const results = await publishToRelays(event, { pool, relays: cfg.relays });
    let okCount = 0;
    for (const r of results) {
      if (r.ok) {
        okCount++;
        log(`published kind ${event.kind} ${event.id} -> ${r.relay}: accepted`);
      } else {
        log(`published kind ${event.kind} ${event.id} -> ${r.relay}: FAILED (${r.error})`);
      }
    }
    if (okCount === 0) {
      log('error: all relays rejected the event');
      return 1;
    }
    return 0;
  } finally {
    pool.destroy();
  }
}

async function safeDiscover(url, pool, cfg, ourPubkey, kinds) {
  try {
    return await discoverTargetEvent(url, {
      pool,
      relays: cfg.relays,
      address: repoAddress(cfg.ownerHex, cfg.repoId),
      authors: [ourPubkey],
      kinds: kinds ?? [1618, 1621],
    });
  } catch (err) {
    log(`warning: discovery query failed (${err.message}); continuing without target`);
    return null;
  }
}

// Overall guard so CI never hangs.
const guard = setTimeout(() => {
  console.error(`[bridge] error: exceeded hard timeout of ${HARD_TIMEOUT_MS}ms; aborting`);
  process.exit(1);
}, HARD_TIMEOUT_MS);

main()
  .then((code) => {
    clearTimeout(guard);
    process.exit(code);
  })
  .catch((err) => {
    clearTimeout(guard);
    if (err instanceof ConfigError) {
      console.error(`[bridge] error: ${err.message}`);
    } else {
      console.error(`[bridge] error: ${err?.stack ?? err}`);
    }
    process.exit(1);
  });
