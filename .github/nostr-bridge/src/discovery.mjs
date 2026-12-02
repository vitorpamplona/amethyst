// Stateless target discovery.
//
// GitHub Actions runs are stateless, so to fill E/e tags on status and
// comment events the bridge re-discovers its own earlier events on the
// configured relays: query kinds [1618, 1621] authored by the bridge pubkey
// for this repo address, then match the event whose nonstandard
// ["source","github",<url>] tag equals this PR/issue URL.

import { withTimeout } from './publish.mjs';

export function sourceTagValue(event) {
  const t = event?.tags?.find((t) => t[0] === 'source' && t[1] === 'github');
  return t ? t[2] : undefined;
}

// Pure: pick the most recent event carrying ["source","github",url].
export function findMatchingEvent(events, url) {
  let best = null;
  for (const e of events ?? []) {
    if (sourceTagValue(e) !== url) continue;
    if (!best || (e.created_at ?? 0) > (best.created_at ?? 0)) best = e;
  }
  return best;
}

// Live discovery via a nostr-tools SimplePool (or a compatible fake in tests).
// Returns { id, pubkey, event } or null.
export async function discoverTargetEvent(
  url,
  { pool, relays, address, authors, kinds = [1618, 1621], timeoutMs = 10000 },
) {
  const filter = { kinds, authors, '#a': [address] };
  const events = await withTimeout(
    pool.querySync(relays, filter, { maxWait: timeoutMs }),
    timeoutMs + 5000,
    'relay discovery query',
  );
  const match = findMatchingEvent(events, url);
  return match ? { id: match.id, pubkey: match.pubkey, event: match } : null;
}
