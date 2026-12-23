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

## Not yet

- Marmot: the account declines Marmot's stores (an `Account` with them publishes a KeyPackage and
  starts device-group timers when it is built); amy's `marmot` verbs keep `ctx.marmot` over
  `marmot/`. Moving them means migrating those files into `EncryptedFileAccountStores` (read old,
  write new, keep a backup) and moving the verbs in one change.
- `ctx.signer` (every verb not migrated) still signs without the client tag.
- Login through `AccountSessionManager.login` (amy reads a bare 64-hex key as a pubkey, the apps
  as a private key: a public contract change), the bunker on `Nip46SignerState`, and the keychain
  on `commons/keystorage` (an at-rest change for existing installs).
