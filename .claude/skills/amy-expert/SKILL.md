---
name: amy-expert
description: amy CLI in cli/: adding an `amy <verb>` command, Main.kt dispatch, Output.emit/--json contract, exit codes 0/1/2/124, ~/.amy layout, cli/tests harnesses. Use when touching cli/ or querying/debugging a relay (not nak). Logic goes to commons/quartz.
---

# amy CLI

`cli/` is a non-interactive JVM client over `quartz` + `commons`. Its `--json` output and exit
codes are a public API that the interop harnesses depend on. The long-form contract is
`cli/DEVELOPMENT.md` ("Public contract", "How to add a command", "Output-shape conventions",
"Testing", "Full on-disk layout"); this skill is the short version plus the traps.

## Rules

1. **Thin assembly layer.** No protocol, filter assembly, state machines or encryption in `cli/`.
   Protocol goes to `quartz/`; business logic to `commons/`, extracted from `amethyst/` first in its
   own commit if needed (`references/extraction-recipe.md`). A `commands/*.kt` file over ~200 lines
   is a smell. `cli` may depend on `:geode` (for `amy serve`), `:agentCore` and `:assistant` (for
   `amy mcp --app`, `commands/AppToolServers.kt`), never on `:commonsUI`, `:amethyst` or `:desktopApp`.
2. **Output goes through `Output`** (`cli/src/main/kotlin/…/cli/Output.kt`).
   - `Output.emit(mapOf(...))`: the map **is** the `--json` shape (one line, one object, stable
     snake_case keys); the default text render comes from the same map and has no contract.
   - `return Output.error("code", "detail")`: the return value is the exit code (`bad_args` 2,
     `timeout` 124, anything else 1). Errors go to stderr (`error: code: detail`, or a JSON object
     under `--json`).
   - Exit codes `0` ok, `1` runtime, `2` bad args, `124` await timeout, `141` stdout closed. `runCli` in `Main.kt` also
     maps a thrown `IllegalArgumentException` to 2 and `AwaitTimeout` to 124.
   - Never `println` results; `System.err.println` is for progress logs only.
   - Adding a `--json` key is safe. Renaming or removing one is breaking: say so in the commit, and
     update `cli/README.md` and the fixtures under `cli/tests/`.
   - Publishes: `RawEventSupport.publishGuard(ack, id)` then `+ RawEventSupport.ackFields(ack)`
     (`published_to` + `rejected_by: [{relay, reason}]`). Don't hand-roll the projection.
   - Reuse an error code from the canonical list in `cli/DEVELOPMENT.md` before minting one.
3. **Non-interactive.** Everything is a flag; a network wait is an explicit `await` verb with
   `--timeout`. The only TTY fallback is `PassphraseProvider` (after `--passphrase-file` and
   `$AMY_PASSPHRASE`); don't add more.
4. **`~/.amy/` is the whole state**, reloaded on every run; no in-process caches across runs.
   `~/.amy/shared/events-store/` (one event store for all accounts), `~/.amy/<account>/`
   (`identity.json`, `state.json`, `aliases.json`, `marmot/`), `~/.amy/current` (written by
   `amy use NAME`). Account selection is the global `--account NAME`; `--name` stays free for
   subcommands. New persisted state goes through `Config.kt` / `stores/FileStores.kt` / a named
   helper like `Aliases.kt`.
5. **`$HOME`, not `user.home`.** `DataDir.DEFAULT_ROOT` (`Config.kt`) reads `$HOME`; JDK 21's
   `user.home` comes from `getpwuid` and ignores it, which would break harness isolation
   (`HOME=$(mktemp -d) amy --account alice init`). JVM tests use the `amy.home` system property
   seam instead.

## Adding a command

Copy the shape of a real one, e.g. `commands/FollowCommand.kt`: a `USAGE` constant, parse with
`Args` (read every flag and positional, then `args.rejectUnknown()`, then act: whatever was not
read is `bad_args`; accessors, lists, times, many inputs, `--jsonl` and the `ArgNames` registry are in
`cli/DEVELOPMENT.md`, "Reading arguments"),
`Context.open(dataDir).use { ctx -> ctx.prepare(); … }`, call into commons/quartz, publish with
`ctx.publish` or read with `ctx.drain`, emit one map. Commands are `suspend fun`; `main` already
runs `runBlocking`. Multi-verb groups dispatch through `route(...)` in `commands/Router.kt`.

Wire-up: a branch in `Main.kt`'s `dispatch` (marmot sub-verbs go in `marmotDispatch`), lines in
`printUsage()` and `printVerbList()`, a row in `cli/README.md`, the status in `cli/ROADMAP.md`, and
a harness case under `cli/tests/` when wire behaviour changes.

Don't re-invent what exists: user identifiers via `ctx.requireUserHex` (or quartz
`nip05DnsIdentifiers/resolveUserHexOrNull`); rendering via commons `rendering/`
(`EventRendererRegistry`, `json/JsonEventFormatter`); event lookup and loading via commons
`relayClient/oneshot/` (`OneShotNoteCache`, `EventLocator`, `ThreadLoader`, `NotificationsLoader`,
over `OneShotRelayAccess`; amy's adapter is `NoteSupport.access(ctx)`); builders in commons
`actions/` and `model/`. Payments run the app's code, never a copy: zaps through
`service/zaps/ZapPlanner` over `ctx.zapContext()` (`PaymentSupport.kt`), NWC through
`service/nwc/NwcWalletService` over `CliNwcTransport` (`NwcSupport.kt`), CLINK through
`clink/ClinkOfferFlow`/`ClinkDebitFlow` over `ctx.clinkTransport()`, Cashu spends through
`cashu/CashuSpender`.

### The account: `ctx.account()`

`ctx.account()` (suspend, once per run) is the real `Account` the apps run, from the same
`AppGraph` (`cli/…/AmyGraph.kt`, files under `~/.amy/<account>/app/`): its settings, its signer
wrapped with the NIP-89 client tag, its list states over the store's events, its NIP-42 ledger.
New verbs read and build through it instead of re-deriving app logic in `Context`:
`account.outboxRelays.current()`, `account.<x>RelayList.saveRelayList(relays)` for the next
version of a list (keeps public entries public, private private; see `RelayCommands`'s `Flat`),
`account.settings` (see `SettingsCommand`). Store what you sign with `ctx.verifyAndStore` (it also
files it into the account's cache) and publish with `ctx.publish`, which waits for the OKs the
account's own fire-and-forget `send*` methods do not. Loading it costs ~0.2–0.8 s, so a verb that
does not need it never calls it; `ctx.loadedAccount` is null until one does. `ctx.marmot` is the
account's `marmotManager` (loaded on first use, after its restore), on the apps' encrypted stores
(`AmyMarmotStores`, `app/accounts/<hex>/`); amy's account publishes nothing on its own
(`AccountStores.marmotPublishesOnItsOwn = false`), so a verb publishes KeyPackages and the rest.
`ctx.signer` signs as the app does (the client tag, by `amy settings set client-tag`); sign someone
else's template (a bunker client's) with `ctx.baseSigner`. A state that maps on IO, samples or
decrypts settles before a one-shot read: `flow.settled()` and `AccountSync` (`refreshHomeLists`,
`awaitRoutingLists`) in `commands/AccountSync.kt`. Group events (kind 445) are applied only by the
account's `GroupEventHandler`, in the catch-up `ctx.syncIncoming()` opens; never ingest one in a verb.

A content verb builds its event with the commons `*Templates` object the app's screen uses
(`nip34Git/actions/GitTemplates`, `articles/actions/ArticleTemplates`, `nests/actions/NestTemplates`,
`badges/actions/BadgeTemplates`, …: pure, returning an `EventTemplate`), signs it with `ctx.signer`
and sends it with `RawEventSupport.publishAndEmit` (or `NoteSupport.planner` for the app's broadcast
routing, over the loaded account's `AccountBroadcastRelaySource`; it loads the account). Naming and loading an addressable target goes through `commands/ActionSupport.kt`. If the
app builds the event inside a composable or ViewModel, move the builder into such an object first
and point both at it; never rebuild the tags in `cli/`. `ActionSupport.broadcastLikeTheApp` sends where the app's
broadcast planner would, `sendToOutbox`/`sendSigned` where list and status edits go; NIP-51 list
edits (`bookmark`, `pin`, `list`, `pack`) go through `lists/actions/ListTemplates` and quartz's
list builders, as `PinListState` and `FollowSetsState` do.

## Relay checks

Every relay query, publish or relay debugging step goes through the repo-built `amy`
(`./gradlew :cli:installDist`, then `cli/build/install/amy/bin/amy`), never `nak`, `websocat`, a
WebSocket script or the Homebrew `amy` (stale, ignores `AMY_BOOTSTRAP_RELAYS`). `amy` runs the
app's relay client, so its answer is the app's: nostr.wine refuses `nak` (Go's `Go-http-client`
user agent gets HTTP 403) but serves Amethyst, and that once got a healthy relay called dead.

- **Read-only: run it anonymous**, with no account: `HOME=<scratch dir> amy --json fetch --kind K
  --author HEX --tag d=X --relay wss://…`. With an account (the default one included) a relay's
  NIP-42 challenge makes `amy` sign, which can prompt the reader's real bunker and time out
  (`User didn't accept or reject in time`).
- One `--relay` per run tells you which relay holds what; `queried_relays` and `count` are in the
  `--json` output.
- Signing or publishing uses a throwaway key against a local relay (`amy serve`) unless the human
  approves a real one.
- If `amy` has no verb for the check, say so and add one (below) instead of switching tools.
- An agent can load the same as MCP tools: `amy mcp` (nak's five reads), `amy mcp --app` (the
  in-app assistant's tools on the account; `--allow-private`, `--allow-publish` widen it).

## Where things live

- `cli/src/main/kotlin/com/vitorpamplona/amethyst/cli/`: `Main.kt` (dispatch, global flags,
  usage), `Args.kt`, `Output.kt`, `Config.kt` (`DataDir`, identity, state), `Context.kt` (per-run
  wiring), `stores/`, `secrets/`, and `commands/` (~110 files, one per verb or group, plus
  `cashu/`, `graperank/`, `trust/`). Run `ls` on `commands/` rather than trusting a list.
- Chat verbs (`chat`, `relaygroup message|messages`, `geochat send`) compose through
  `commands/ChatSupport.kt`: the app's `tagChannelMessage` + `channelMessageTemplate`, its channel
  filters and `Channel` model over a `OneShotNoteCache`, and `customEmojiTagsIn`. A new public-chat
  verb reuses it rather than building a kind 9/42/1311/20000 itself.
- `dm` verbs run the app's NIP-17 path: `dmMessageTemplate` / `dmFileTemplate`
  (`commons/…/chats/privateDM/send/`), `Nip17DmSender` over a `Nip17SendPort` (amy's publishes
  and reports acks), routing via `BroadcastRelayPlanner.computeGiftWrapRelays` → `Nip17WrapRelays`
  (`--strict` = kind:10050 only), `visibleDmRumors` for `dm list`. Change the policy there, not in
  `DmCommands.kt`.
- `cli/README.md` (user tour), `cli/DEVELOPMENT.md` (contract), `cli/ROADMAP.md`, `cli/plans/`.
- Build: `./gradlew :cli:installDist` → `cli/build/install/amy/bin/amy`. JVM contract tests:
  `./gradlew :cli:test` (`ArgsTest`, `ExitCodeContractTest`, `JsonContractTest`, harness in
  `CliResult.kt`).
- `cli/tests/`: shell harnesses (`lib.sh`, `headless/helpers.sh`, one directory per suite: `dm/`,
  `marmot/`, `notes/`, `cache/`, `git/`, …), most against an embedded `amy serve` relay with a fresh
  `$HOME`. See `cli/tests/README.md`. Record every scenario with `record_result` (it also writes the
  JSON lines CI reads); the counterparty suites run nightly from `tools/interop-ci/suites.json`
  (`.github/workflows/interop-nightly.yml`), so a new one is a driver plus a registry entry there.
- **Interop runs stay local** (`cli/tests/README.md` "Interop runs stay local"): amy with
  `AMY_LOCAL_ONLY=1` (`lib.sh` sets it; extra local names in `AMY_ALLOW_HOSTS`), desktops only
  with `--local-only`, never a public `npub` or a `--signup` without it; extra local relays in
  `AMETHYST_REACHABLE_RELAYS`. `cli/tests/lab/` runs a multi-app lab (`lab.sh`, `offscreen.sh`).
- NIP-29 routing checks live in `relaygroup/relaygroup-headless.sh` (`route-*`, `mention-p`,
  `list-*`) and Buzz section 33.
