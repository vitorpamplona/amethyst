// Signing helpers + tolerant multi-relay publishing.

import { finalizeEvent, getPublicKey } from 'nostr-tools/pure';
import { hexToBytes } from 'nostr-tools/utils';

export function pubkeyFromSecret(secretKeyHex) {
  return getPublicKey(hexToBytes(secretKeyHex));
}

export function signEvent(template, secretKeyHex) {
  const full = { created_at: Math.floor(Date.now() / 1000), ...template };
  return finalizeEvent(full, hexToBytes(secretKeyHex));
}

export function withTimeout(promise, ms, label = 'operation') {
  let timer;
  const timeout = new Promise((_, reject) => {
    timer = setTimeout(() => reject(new Error(`${label} timed out after ${ms}ms`)), ms);
  });
  return Promise.race([promise, timeout]).finally(() => clearTimeout(timer));
}

// Publishes to every relay, tolerating individual failures.
// Returns [{ relay, ok, error? }] — one entry per relay.
export async function publishToRelays(event, { pool, relays, timeoutMs = 15000 }) {
  const promises = pool.publish(relays, event, { maxWait: timeoutMs });
  const settled = await Promise.allSettled(
    relays.map(async (relay, i) => {
      const p = promises[i] ?? Promise.reject(new Error('relay not attempted'));
      try {
        await withTimeout(Promise.resolve(p), timeoutMs + 5000, `publish to ${relay}`);
        return { relay, ok: true };
      } catch (err) {
        return { relay, ok: false, error: String(err?.message ?? err) };
      }
    }),
  );
  return settled.map((r, i) =>
    r.status === 'fulfilled'
      ? r.value
      : { relay: relays[i], ok: false, error: String(r.reason?.message ?? r.reason) },
  );
}
