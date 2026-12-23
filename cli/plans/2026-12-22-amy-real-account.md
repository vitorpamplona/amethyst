# amy runs the real Account

Phase 2 of `commons/plans/2026-12-22-cross-platform-action-parity.md`: amy builds the same
`AppGraph` the apps build and gets a real `Account` from its `AccountCacheState`, so a verb runs
the apps' code instead of `Context`'s re-derivations (items 9-12 of that plan).

## What is in

- `AmyPlatformFactories` (`cli/…/AmyGraph.kt`) implements `PlatformFactories` over amy's own
  `NostrClient` (one pool: the verbs' drains and the account share sockets, AUTH and
  diagnostics) and files under `~/.amy/<account>/app/`: the graph's DataStores, the account's
  settings records and encrypted secrets under amy's own `secret.key` (never the desktop's), the
  per-account directories, `relay_health.json`, `amy.properties`. Nothing amy already had at rest
  moved or changed format: the key stays in `identity.json` / the secret store and the session
  store reads it through `AmyIdentityVault`; Cashu counters stay in `cashu.json`, the post-quantum
  seed in `marmot/pq-seed.json`.
- `ctx.account()` builds the graph and the account on first use, once per run. It files the
  account's own lists and settings from the store into `LocalCache` first, so the list states
  start from the user's lists. A verb that never calls it pays nothing.
- NIP-42 (item 11): once the account is loaded, the graph's `AuthCoordinator` answers relays
  through the account's `RelayAuthPermissionLedger` (policy, per-relay overrides, grants);
  `Context`'s own authenticator steps aside for the account and keeps answering Concord stream
  keys. The ledger's open questions (a custom policy's uncovered cases), which the apps ask in a
  dialog, are answered by `amy settings set relay-auth-ask allow|deny` (allow, the default, is how
  amy answered before).
- Blocked relays (item 11): `Context.dialable`, which every funnel goes through, drops the
  account's kind 10006 entries (the loaded account's list, or the stored one, private entries
  included for a local key), and `publish` reports them as `blocked:`.
- Index relays (item 9): `ctx.indexRelays()` reads kind 10086 as the apps do (public and private
  entries, empty kept), else `DefaultIndexerRelayList`; `PreferencesIndexRelays` is gone.
- Outbox (item 10): with the account loaded, `ctx.outboxRelays()` adds the apps' private-storage,
  local and broadcast relays to the NIP-65 write set.
- Client tag (item 12): events the account signs carry the NIP-89 tag by the account's setting
  (`amy settings set client-tag on|off`).
- `amy settings [get|set]`: synced keys read the newest NIP-78 blob from the outbox first, apply it,
  change one key and publish, as a toggle in the apps does.
- Relay lists: `relay <noun> add|remove|set|clear` builds the next version of a stored list with
  the account's list state (public entries stay public, private private); a first version is
  still dated after any stored one, which the apps' builder does not do.
- `amy logoff` signs a linked device out of its Marmot device group first, as
  `AccountSessionManager.logOff` does.

## Startup

Measured on the dev Mac under load from other builds (no AppCDS), against a loopback relay:
`whoami` and `notes feed` don't load the account and cost what they did. Loading it (the first
`ctx.account()`) adds the graph and `Account` construction plus the store read; see the
coordinator's report for the numbers of this change. An AppCDS archive
(`-XX:+AutoCreateSharedArchive`) cut the account's construction from ~0.6-0.8 s to ~0.2 s in the
prototype, so it is the lever if account verbs become the norm.

## Second round

- Client tag on every verb: `ctx.signer` is `NostrSignerWithClientTag` over `ctx.baseSigner`, on
  while the account's synced setting is (the loaded account's value, else the one the last run
  that loaded it saw, mirrored in `app/amy.properties`, else the app's default, on). Bunker and
  NIP-5F signing for others use `ctx.baseSigner`, as the app's `withoutClientTag()`.
- Marmot on the account: `ctx.marmot` is `account.marmotManager` (loaded on first read, after its
  restore: `Account.marmotRestored`), on the apps' encrypted stores (`AmyMarmotStores`, under
  `app/accounts/<hex>/` with amy's `app/secret.key`). `AccountStores.marmotPublishesOnItsOwn =
  false` keeps the account from publishing a KeyPackage, announcing the device, running the
  device-group timers, refreshing leaves or keeping tree blobs on its own; the apps pass true and
  are unchanged. `MarmotStoreMigration` copies `marmot/` (groups, messages, KeyPackage bundle,
  obligations, ingest markers, device-group records) into those stores through their interfaces
  once, then moves the old files to `marmot/backup-<time>/`. The seed and the switches stay in
  `marmot/`. The account's own receive path (LocalCache → `GroupEventHandler`) now sees the
  kind:445 amy's verbs drain (the third round makes it the only one).
- Login: `LoginKeyParser` (commons) reads every form for the app and amy; amy keeps a bare hex as
  a pubkey (`--private` for a key). `bunker://` logs in through `BunkerLoginUseCase`.
- Bunker: `amy bunker` runs the account's `Nip46SignerState` (transport key, secret, Connected
  Apps ledger, inbox relays plus `--relay`), `SignerGateConsent` answering its dialogs;
  `--dev-transport-self` keeps the old driver. Every account load turns the signer off, so only
  `amy bunker` answers clients.
- One `FileCashuKeysetCounterStore` per file per process (`forFile`).

## Third round

- Home: `notes feed --following` is `HomeFeedLoader` over the account's `allFollows` (kind 3,
  follow sets, starter packs, interest hashtags, geohashes, communities) and `hiddenUsers` (mute
  and block lists, the words of subscribed mute sets, the synced `maxHashtagLimit`), after
  `AccountSync.refreshHomeLists` drains the own lists and the NIP-78 settings from the outbox.
  The anonymous feed is unchanged.
- DMs and public chats follow the account's synced settings: NIP-17 off refuses `dm send`
  (`nip17_off`), gift wraps and kind 42 / live-chat / NIP-29 messages are mined at the account's
  PoW difficulty for their category (`--pow 0` sends unmined). `amy settings` exposes `nip17`,
  `pow-difficulty`, `pow-categories` and `max-hashtags`. `--pow` now mines under the client tag
  (mined first, the tag added after had voided the work).
- `dm send-file` uploads through `FileUploader`; the JVM `UploadOrchestrator` shim is gone.
- Marmot: one path per kind:445. `Context.syncIncoming` opens a catch-up on the account's
  `GroupEventHandler` (`beginCatchUp`/`finishCatchUp`): while it is open the handler defers the
  445s LocalCache hands it; the policy's drain keeps the gift wraps, and the batch applies the
  drained and deferred 445s once each, oldest first, after the Welcomes, settles convergence,
  flushes, commits staged departures and returns the policy's cursors. The app never opens one.
- Routing: `NoteSupport.planner` and `ActionSupport.sendSigned` use the account's relay choices
  (`AccountBroadcastRelaySource`, which `EventBroadcaster` uses too): "everywhere" is the
  follows' relays (those whose kind 10002 the store holds) plus all of the account's own and the
  index ones; with no kind 10086 the index part stays amy's (`AMY_BOOTSTRAP_RELAYS`).
  `keyPackagePublishRelays` is the account's `keyPackageRelayChoice` with amy's defaults. The
  other `Context` relay sets keep their callers (anonymous reads, the fallbacks) and read the
  account when it is loaded.
- NIP-29: `relaygroup delete` records `RelayGroupDeletions` (saved before the run ends);
  `relaygroup messages` and `chat list` page past a relay's per-REQ cap (`drainAllPages`).
- `store stat` / `sweep-expired` report `by_kind` / `swept` on SQLite too.

Startup of a post verb, this round (same Mac, same LAN relay, 6 runs each): `notes post` went
from 1.18-1.22 s to 1.58-1.67 s, the account's load (~0.4 s) now that routing reads it.

## Not yet

- The keychain on `commons/keystorage` (an at-rest change for existing installs; the maintainer
  decides).
