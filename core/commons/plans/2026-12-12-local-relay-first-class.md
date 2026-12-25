# Local relays as a first-class copy of everything

_2026-12-12. Branch `agent/local-relay-first-class-sync`._

A local relay is one on this device or network (Citrine on Android, `amy serve`, a LAN relay) that
the user lists under Settings → Relays → Local Relays (`AccountSettings.localRelayServers`,
`Account.localRelayList`). Decided with the maintainer: the local relay gets **everything, always**,
and a sync from the user's own relays runs **on demand and periodically in the background**.

## Before

Local relays were mixed into the account's own relay sets (home, outbox, mine, DM inbox,
notifications, trusted, `defaultGlobalRelays`), so the account's own posts, lists, drafts and
notifications used them. Everything else skipped them:

- **Reads.** Every follows feed, profile, thread, reaction, chat, search and finder picks other
  people's relays (outboxes, hints, channel relays, indexers). The local relay was asked only as an
  `ifEmpty` fallback, or when a note had once been seen on it.
- **Own writes.** Gift wraps (DMs, including the self-copy) went only to the recipient's published
  kind 10050, never to local relays. NIP-29 group posts, Marmot group messages, Concord, public chat
  replies and private git events went only to their venue.
- **Received events.** Only kind 0, behind a "Forward profiles to local relay" switch
  (`ForwardKind0ToLocalRelayState`).
- **Sync.** Event Sync crawls every known relay into the NIP-65 outbox/inbox and the DM relays; it
  never targets local relays.

## After

### Reads: one more relay in the EOSE managers

The local relays are added where the subscriptions are built, not under them, so the local relay
is an ordinary relay to the cursor planner: its own `RelayCursors` entries, its own EOSEs, its own
windows. Asking it gets cheap after the first answer, and an offline phone that only reaches the
local relay moves only the local relay's cursor.

- **`withLocalRelays`** (`core/commons/.../relayClient/eoseManagers/LocalRelayFilters.kt`): a builder's
  filters plus, for each local relay they do not target, the other relays' filters merged. Filters
  that differ only in `authors`, `ids` and `since` merge into one (union of authors and ids, oldest
  `since` or none, summed `limit` capped at 5000). A `since` map that names the local relay sets its
  `since`. A builder that already targets a local relay (the account's own relay sets include them)
  keeps its own plan.
- **The base managers** apply it before cursor planning: `BaseEoseManager.filtersFor` (the
  per-user, per-id and per-follow-list managers), `SingleSubEoseManager` (all three builds of its
  per-entity windows) and `SingleSubNoEoseCacheEoseManager`.
- **Managers that pick relays per member** add the local relays to their relay set instead, so the
  local relay is windowed per member like the others: profiles (`filterUserMetadataForKey`, every
  user also on the local relays, reachable or not: this is what loads profiles offline), relay-list
  finding (`UserOutboxFinderSubAssembler`, users the local relay has not answered for; only remote
  relays count toward its fallback, so a local relay that is down never holds a user back) and
  account metadata (`AccountMetadataEoseManager.relaysToQuery`, each account's own local relays).
  Notifications already ask each account's local relays through `notificationRelays`.
- **NIP-50 searches go too**, one merged filter per term: the local relay holds everything the app
  has seen. A local relay without NIP-50 ignores the term and answers the rest of the filter; the
  search screens filter what arrives, but the download is the relay's whole match for the kinds.
- **Not sent to the local relay**: the purposes `NWC` and `SIGNER` (ephemeral request/reply with
  one relay), `RELAY_GROUPS` (the NIP-29 host is the authority) and `RELAY_INFO` (a relay's own
  feed).
- **Not through a manager, so not to the local relay**: REQs sent straight to the client (one-shot
  fetches, napplets, wallet and signer, devtools) and COUNTs go only where their callers send them.

The managers find the local relays through `LocalRelaySource`, which the app's client implements.

### Writes: `LocalRelayCopyClient`

`core/commons/.../relayClient/LocalRelayCopyClient.kt` wraps the app's pool on Android, Desktop and iOS,
outside `BlockedRelayFilteringClient` (a blocked local relay stays blocked). It reads the active
account's local relays per call.

- **`publish` / `publishRaw`**: add the local relays, except for ephemeral kinds (20000-29999).
- **`forwardReceived`**: `CacheClientConnector` hands over every event `LocalCache.justConsume`
  accepted as new (verified, not a duplicate). It goes to the *connected* local relays only (an
  absent local relay would keep every received event in the outbox), never back to the local relay
  it came from, and never when ephemeral. It publishes through the inner client so it does not loop
  back into `publish`.
- **User info waits for the local relay** (`LocalRelayUserInfoKinds`: kinds 0, 10002, 10050,
  10133, 10058, 10019, 10051, what the app needs to load a user and build a follow list's relays).
  Replaceable, so bounded, these are held for a local relay that is not connected
  (`PendingUserInfo`: the newest version per user and kind, at most 10,000) and sent when it
  connects. At app start that is everything the cache fills with before the local relay is up.
- **A new local relay gets the users the app already knows**: `saveLocalRelayList` copies the
  cache's current version of those kinds (`cachedUserInfo`) along with starting the sync.

The kind-0 forwarder and its switch are gone; `sendKind0EventsToLocalRelay` stays in the synced
settings only so older versions keep reading the value.

### The sync: `LocalRelaySync`

`core/commons/.../model/localRelays/LocalRelaySync.kt`, one per `Account` (`account.localRelaySync`), on
a side client (`sideClientBuilder`, formerly `trustNetworkClientBuilder`) so history never enters
`LocalCache`, answering NIP-42 as the account (`authenticateSideClient`).

| Source relays | Filter |
|---|---|
| NIP-65 write (no defaults) + private storage | `authors = [me]` |
| NIP-65 read (no defaults) | `#p = [me]` |
| kind 10050 DM inbox | `kinds = [1059, 4], #p = [me]` |

Local and blocked relays are never sources. Per local relay: page its copy of each filter
(`fetchAllPages`, cheap on localhost) into `IdAndTime`s, then `negentropySyncOrFetch` each source
against them (up to 4 at a time) and publish what arrives to the local relay. A source without NIP-77
is paged over REQ; `wantId` makes an id that one source already delivered skip the others. A run that
cannot read any local relay fails with `LOCAL_RELAY_UNREACHABLE`.

When it runs:
- **Sync now** on the new screen (Local Relays section → "Sync to Local Relays" → Open; `Route.LocalRelaySync`).
- When a local relay is added (`Account.saveLocalRelayList`).
- **Android**: `LocalRelaySyncWorker`, every 6 h on any network with battery not low, for every
  loaded account (`syncIfStale`, 6 h staleness).
- **Desktop and iOS**: `keepLocalRelaysSynced` checks the active account hourly while the app is
  open. It waits for the account's local relay list first: at login it is often still loading, and
  an early check found no local relay and slept for the hour.

## Tests

- `core/commons/src/jvmTest/.../relayClient/eoseManagers/LocalRelayFiltersTest.kt`: merge rules,
  exclusions, a builder's own plan for the local relay, and a single-sub and a per-key manager
  keeping the local relay's cursor apart from the other relays'.
- `core/commons/src/jvmTest/.../model/localRelays/LocalRelaySyncTest.kt`: in-process `NostrServer`s for
  outbox, inbox, DM and local relays: the sync copies mine + mentions + DMs and skips unrelated
  events, a second run downloads nothing (NIP-77), publishes reach the local relay except ephemeral
  ones, and forwarding skips events from the local relay and a disconnected local relay.
- `core/commons/src/jvmTest/.../model/localRelays/KeepLocalRelaysSyncedTest.kt`: the periodic loop waits
  for the local relay list, rechecks each interval, restarts per account and stops without one.

## Open / next

- **A popular account's first sync is huge.** On the desktop, jack's inbox passed 124k events
  before cancelling. Sources without NIP-77 page the whole history again on every run: what the
  local relay already has is dropped on arrival (not rewritten or counted), but still downloaded. A persisted per-source cursor (`since` the last
  finished run) or a window for the inbox filter would bound both.
- `lastFinishedAt` lives in memory, so every app start counts as stale and syncs once.
- A source that answers NEG-OPEN with a NOTICE (not NEG-ERR or CLOSED) costs the NIP-77 idle
  timeout (`SOURCE_TIMEOUT_MS`, 30 s) before it is paged, on every run. A quartz change: fall back
  on that NOTICE.
- With two local relays each is synced on its own, so every source is downloaded twice. Downloading
  once and publishing to both would halve it.

- `amy` does not use `LocalRelayCopyClient` (its own `Context`); a `--local` story there is separate.
- The sync is download-only. Uploading what only the local relay has (`onHaveIds`) back to the
  outbox would make it a backup restore; not asked for.
- Merged filters can still be many (one per distinct shape); `maxFilters` of the local relay is not
  consulted.
