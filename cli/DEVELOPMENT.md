# Developing Amy

How to touch the `cli/` module without breaking its public contract.

- What Amy is + how to use it: [README.md](./README.md).
- What to build next and in what order: [ROADMAP.md](./ROADMAP.md).
- Plans for cross-cutting work: see this module's `plans/` folder
  and `commons/plans/` for shared-code work consumed by Amy.

The rule this doc defends: **`cli/` is a thin assembly layer**. If
you're writing Nostr protocol logic, filter building, state machines,
or encryption in here, stop — that code belongs in `quartz/` or
`commons/`.

---

## Public contract

What every caller — user, script, agent, CI — can rely on:

- **Default stdout is human-readable text.** A YAML-ish render of the
  underlying result map. Friendly at a terminal; no shape promises.
- **`--json` is the machine contract. One line. One object.** Stable
  snake_case keys. Pipe it into `jq`, parse it from Python, hand it to
  an agent. `--json` and the other global options may stand anywhere
  before a `--`. A verb that takes several inputs prints one object per
  input (see [Reading arguments](#reading-arguments)).
- **`--jsonl` prints bare events**, one per line on stdout, for the verbs
  whose result is events (`JSONL_COMMANDS` in `Main.kt`), so they can be
  piped into `amy publish` or `nak`. The rest of the result goes to stderr
  as one JSON object. Other verbs refuse it.
- **stderr is for humans.** Progress, warnings, per-relay ACK traces.
  Safe to discard. Errors land here too: `error: <code>: <detail>` by
  default, or JSON `{"error":"…","detail":"…"}` under `--json`, with
  `did_you_mean` when a name is a typo away from a known one.
- **Requested help is output**: `--help`, `-h` or `amy help CMD` prints the
  usage to stdout and exits 0 (`{"usage":"…"}` under `--json`). Usage shown
  because of a mistake goes to stderr with the error.
- **Nothing in argv is ignored.** An unknown flag, an argument no one
  reads, a value flag left bare or given twice, a number or time that does
  not parse: each is `bad_args`, before anything is signed or sent.
- **Exit codes are the real signal.** The exit code is *derived from the
  error-code string* — `Output.error(code, …)` returns the exit code, so
  `return Output.error(…)` always honours the contract with no per-site
  bookkeeping:
  - `0` — success
  - `2` — the code is `bad_args` (every bad argument, including unknown
    flags and malformed numeric/relay/`--author`/`--id` values)
  - `124` — the code is `timeout` (every timeout: `await` verbs,
    `pow mine`, offer/debit round-trips)
  - `1` — every other code (runtime errors, `rejected`, `not_member`, …),
    and a batch in which any input failed
  - `141` — nobody reads stdout any more (`amy subscribe | head -1`); no
    error is printed, as for any program SIGPIPE ends
- **No interactive prompts** — passwords, names, keys are all flags — with
  a few deliberate exceptions. A secret nobody gave falls back to a hidden
  prompt: the storage passphrase (`--passphrase-file`, `$AMY_PASSPHRASE`)
  and an ncryptsec's password (`--password-file`, `$AMY_KEY_PASSWORD`).
  And flags that ask for a prompt get one: `--prompt-sec`, `login --prompt`,
  `--confirm`, `bunker --interactive`. Without a terminal each is an error,
  so none can hang a correctly-configured script. Ask through
  `secrets/TerminalPrompt.kt`: it writes to stderr and reads `/dev/tty`
  when stdin or stdout is a pipe.
- **`~/.amy/` is the whole world.** Per-account dirs hold identity,
  cursors, MLS state, and aliases at `~/.amy/<account>/`; every observed
  Nostr event lands in the shared store under `~/.amy/shared/` (a SQLite
  `events.db` by default; the `events-store/` tree when `AMY_STORE=fs`).
  Delete to reset; copy to move. Shell tests isolate by overriding `$HOME`
  for the amy subprocess (`HOME=/tmp/run.123 amy --account alice …`) —
  same convention `git`, `gpg`, and `npm` use; the in-process JVM tests
  use the `amy.home` system-property seam instead.
- **An account is only required to _sign_.** Read-only verbs (relay
  queries, the shared `store`, `offer`/`debit info`, and the stateless
  primitives) run against an empty `~/.amy/` — `DataDir.resolveOptional`
  hands them an accountless dir (its `hasAccount = false`) pointing only at
  the shared event store, and `Context.openOrAnonymous` gives them an
  ephemeral key-less identity (they read fine, they just can't
  authenticate). Signing verbs go through `Context.open`, which re-asserts
  the account requirement — `init`/`create`/`login`/`logoff`/`whoami`
  resolve strictly, since they operate on the account dir itself.

Only the `--json` shape and the exit codes are public API. The default
text format is allowed to change between releases. The five design
principles below are how we keep that promise.

---

## Design principles

1. **Non-interactive.** One verb = one result on stdout = one exit
   code. No REPL, no daemon, no prompts. Any network wait is an
   explicit `await` verb with a `--timeout`.
2. **Thin command layer.** Each file in `commands/` parses args,
   calls into `commons/` or `quartz/`, and emits a result map via
   `Output.emit(...)`. A file longer than ~200 lines is a code smell
   — the logic is living in the wrong module.
3. **Everything persistent is on-disk.** No in-memory caches that
   survive between invocations. Every run reloads cursors, MLS state,
   identity, and relay config. This is what makes Amy safe to run
   from CI and from 100 parallel interop scenarios.
4. **Shared defaults.** When Amethyst picks a default relay, kind, or
   tag — Amy calls the same helper. No hand-rolled duplicates. If the
   helper doesn't exist yet, extract it to `commons/` first.
5. **The `--json` output shape is the public API.** Default stdout is
   human-readable text (a YAML-ish render of the result map by way of
   `Output.kt`'s default formatter) — that text shape can change
   freely without warning. The `--json` shape cannot: changes to
   keys, types, or nesting are breaking changes. Version them
   explicitly in commit messages; update interop fixtures.

---

## Architecture

```
cli/src/main/kotlin/com/vitorpamplona/amethyst/cli/
├── Main.kt                    # argv → subcommand dispatch (runCli is the
│                              #   testable seam; main() adds exitProcess)
├── Args.kt                    # tiny flag parser: --key value / --key=value,
│                              #   `--` ends flag parsing, rejectUnknown()
├── Output.kt                  # text/json emitter; error(code) → exit code
├── Aliases.kt                 # per-account aliases.json read/write
├── RelayListChecks.kt         # shared/relay-list-checks.json: whose stored kind:10002 is still trusted (3 days)
├── RelaySockets.kt            # --connect-timeout, --trace-relays: how every relay client dials
├── KindInput.kt               # --kind by number or name
├── RelayListMisses.kt         # per-account relay-list-misses.json (follows with no kind:10002, 24 h)
├── Config.kt                  # Identity, RunState, DataDir (~/.amy layout,
│                              #   `amy.home` system-property override)
├── Context.kt                 # per-run wiring: signer + NostrClient +
│                              #   MarmotManager + publish/drain helpers;
│                              #   syncIncoming: marmot-kmp's MarmotSyncPolicy
│                              #   for Welcomes, the account's GroupEventHandler
│                              #   catch-up for kind:445
├── SignerRunLock.kt           # no edits to `amy signer`'s clients while it runs
├── Env.kt                     # the variables that pick key, folder and store (test seam)
├── RunOptions.kt              # this run's --auth/--no-auth, --data-dir, --password-file
├── OneOffKey.kt               # --sec & co: a key for one run, over a temporary account folder
├── SignerClientKeys.kt        # the client key kept per remote signer for --sec bunker://
├── RelayAuthGate.kt           # whether a NIP-42 challenge is answered before the account loads
├── PreAuth.kt                 # --pre-auth
├── ForEachAhead.kt            # forEachInput for verbs that wait for relays: 4 at once, reported in order
├── QuietRelays.kt             # relays that did not answer this run: the next wait on them is short
├── RestingRelays.kt           # the same for a batch of publishes: left alone for a minute
├── WithoutKeys.kt             # cuts private keys out of argument errors (BadArgs does it by itself)
├── OneOffFolder.kt            # the temporary account folder of --sec & co, and what killed runs left
├── nip07/                     # --nip07: the page the browser extension signs through
├── StoreFactory.kt            # AMY_STORE backend pick: sqlite | fs | memory
├── NativeLibrary.kt           # which platforms secp256k1 and SQLite have a build for
├── AotTraining.kt             # not a command: records the release image's AOT cache
├── StoreStats.kt              # shared store-size reporting (status, store stat)
├── OperatorKeys.kt            # ~/.amy/operator/ GrapeRank operator keys
├── RelayDiagnostics.kt        # per-relay OK/REJECT stderr traces
├── SecureFileIO.kt            # 0600/0700 atomic writes, perm tighten
├── stores/                    # File-backed MLS/KP/message stores, ConcordStore,
│                              #   cashu keyset counters
├── secrets/                   # SecretStore backends (keychain / ncryptsec / plaintext)
└── commands/                  # ~70 command files + commands/cashu/ (8) — one
    ├── Router.kt              #   file per verb family, named <Verb>Command(s).kt.
    └── …                      # Router.kt's `route(name, tail, usage, routes,
                               #   help=USAGE)` is the shared sub-verb dispatcher;
                               #   most families expose a `val USAGE` that both
                               #   `--help` and the README are kept in sync with.
```

**Dependencies:** quartz (`libs.quartz`) + `:commons` (+ `:geode` for `amy serve`,
`:agentCore` for `amy mcp`) +
kotlinx-coroutines + kotlinx-serialization + OkHttp + SnakeYAML. **No Android, no Compose.** Amy
builds with JDK 25, to Java 21 bytecode: the jvm tarball and Homebrew's amy run on 21 or newer. Never add a Gradle dependency on `:amethyst`
or `:desktopApp`.

**The release builds** are `:cli:amyImage` (the tree in the tarballs and zips) and `:cli:jpackageDeb` /
`:cli:jpackageRpm`, made from that tree. The launchers' shell parts are files in `packaging/launcher/`,
shared by the image, the `installDist` script and the packages' `/usr/bin/amy`. On Linux the image holds
an AOT cache (`scripts/train-amy-aot-cache.sh`, which runs `AotTraining.kt`): the JVM skips it, without a
word, when a jar's size, time or place in the classpath changes, so anything that touches `lib/` runs
before the training. `scripts/amy-smoke-test.sh <launcher>` and `scripts/check-amy-aot-cache.sh
<launcher>` test a finished build; the release runs both on what it publishes.
The image holds only its own platform's native libraries (`gradle/host-natives.gradle.kts`), with secp256k1 and
SQLite also unpacked in `lib/native/`: the launchers name that folder in `-Damy.native.dir`, and `NativeLibrary.useUnpacked`
points the loaders at it, so a command doesn't write them to the temporary folder first. The jvm
tarball keeps every platform's, in the jars. Its start script (`packaging/launcher/class-archive.sh`) keeps a class-data
archive per user in `~/.cache/amy` instead of an AOT cache; `AMY_OPTS=-Xshare:auto` turns that off.

**`Context.kt` is the backbone.** Most commands follow this template:

```kotlin
Context.open(dataDir).use { ctx ->   // .use closes the Context on exit
    ctx.prepare()               // restore MLS state + connect relays
    ctx.syncIncoming()          // pull new gift-wraps + group events
    // ...call into commons/ or quartz/ to build an event...
    val ack = ctx.publish(event, targets)
    Output.emit(mapOf(...))
    return 0
}                               // close() flushes RunState + disconnects
```

`Context` is `AutoCloseable`, so wrap it in `use { }` rather than a
hand-rolled `try { } finally { ctx.close() }`.

---

## How to add a command

Rule of thumb: **no new logic in `cli/`**. Every command is an
assembly of things that already work elsewhere.

### 1. Audit (mandatory)

Before writing anything, answer three questions:

1. Is the Nostr-protocol piece (event kind, tags, encryption)
   already in `quartz/`? If not, add it there first.
2. Is the business logic (state, default values, ordering, filter
   assembly) already in `commons/`? If not, extract it from
   `amethyst/` into `commons/` in a preceding commit. See the
   [extraction recipe](#extract-from-android) below.
3. What is the smallest signed event or query this command has to
   produce? That shape is the JSON your command will echo.

### 2. Extract from Android

The single most important recurring task for Amy's growth. Most domain
logic already lives in `commons/` (`Account`, `LocalCache`, the feeds and
ViewModels), but some still sits in `amethyst/src/main/java/…/service/` or
`…/model/` with Android-only imports (`Context`, `SharedPreferences`,
`WorkManager`, `android.util.Log`, `Bitmap`). Amy cannot call those
directly — they have to move.

1. Identify the class in `amethyst/` (e.g. `ReactionPost.kt`).
2. List its Android dependencies.
3. For each dependency, choose:
   - **Inline-able** (one call, trivial): delete.
   - **Platform-abstractable**: add `expect`/`actual` in
     `commons/commonMain/…` + `commons/androidMain/…` +
     `commons/jvmMain/…`. (See `kotlin-multiplatform` skill.)
   - **Inversion-of-control**: take it as a constructor arg. Amy
     supplies a JVM flavour.
4. Move the file to `commons/commonMain/…`.
5. Update the Android caller to use the new location. Add a JVM test.
6. Only now, add the `cli/commands/…` file that calls it.

**What to keep in `amethyst/`:** Android-specific side-effects
(notifications, background services, camera, Intents) and the actuals of
shared ports. Screens and navigation are shared UI in `commonsUI/`, which
amy never depends on. Everything else is a candidate to move to `commons/`.

### 3. Command file template

```kotlin
package com.vitorpamplona.amethyst.cli.commands

import com.vitorpamplona.amethyst.cli.Args
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent

object NoteCommands {
    // The per-group usage text. `amy notes --help` prints it; keep it in
    // lock-step with printUsage() in Main.kt and the README table.
    val USAGE: String =
        """
        |Notes:
        |  note publish TEXT [--relay URL[,URL…]]   publish a kind:1 note
        """.trimMargin()

    suspend fun dispatch(dataDir: DataDir, tail: Array<String>): Int =
        route("note", tail, "note <publish|read|…>", help = USAGE, routes = mapOf(
            "publish" to { rest -> publish(dataDir, rest) },
        ))

    private suspend fun publish(dataDir: DataDir, rest: Array<String>): Int {
        val args = Args(rest)
        val text = args.positional(0, "text")
        val relays = RawEventSupport.relayFlag(args)   // malformed URL → bad_args
        args.rejectUnknown()                           // --typo → bad_args, exit 2
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val event = ctx.signer.sign(TextNoteEvent.build(text))
            val ack = ctx.publish(event, relays.ifEmpty { ctx.outboxRelays() })
            RawEventSupport.publishGuard(ack, event.id)?.let { return it }  // all-rejected → `rejected`, exit 1
            Output.emit(
                mapOf(
                    "event_id" to event.id,
                    "kind" to event.kind,
                ) + RawEventSupport.ackFields(ack),  // published_to + rejected_by[{relay, reason}]
            )
            return 0
        }
    }
}
```

The shared `route(name, tail, usage, routes, help)` helper (in `Router.kt`)
handles the empty-input and unknown-verb `bad_args` cases (an unknown verb
echoes the expected verb list) and answers `--help` / `-h` / `help` with the
group's `USAGE` text — so each `dispatch` is just the verb→handler map plus
a `USAGE` constant. This is the pattern for every new command group.

#### Reading arguments

`Args` refuses what the verb did not read, so the order inside a handler is
fixed: read every flag and positional, call the end check, then open a
`Context` and act.

| To read | Call | Notes |
|---|---|---|
| one value | `flag("d")`, `requireFlag("name")` | bare or given twice is `bad_args` |
| one flag with two spellings | `flagOf("d", "identifier")` | both at once is `bad_args` |
| a switch | `bool("force")` | `--force=true` / `=false` work too |
| a number | `intFlag("limit", 50, min = 0)`, `longFlagOrNull(…)`, `doubleFlagOrNull(…)`, `timeoutMs(8)` | never `flag("limit")?.toIntOrNull() ?: 50`: it hides a typo |
| a kind, or kinds | `kindFlag()`, `kindListFlag()` | 0 to 65535 |
| a time | `sinceFlag()`, `untilFlag()`, `futureFlag("expiration")`, `timeFlag("created-at")` | unix seconds, `2024-03-01`, `yesterday`, `2h`, `3 days ago`. A date alone is the start of that local day, and its end in `untilFlag` and `futureFlag`, where a span also points forward |
| a list | `listFlag("author")` | repeated or comma-separated; blank is `bad_args`. `listFlagOrNull` where an empty list clears something |
| a list of URLs | `urlListFlag("server")` | splits only before another `scheme://`, since a URL may hold commas |
| values kept whole | `flagAll("tag")` | repeats only |
| relays | `RawEventSupport.relayFlag(args)`, or `targetRelays(args, from = 1)` to also take them as arguments | `schemeRequired = true` when naming a relay publishes |
| filter flags | `RawEventSupport.filterArgs(rest)` then `buildFilter(args)` | with nak's `-k -a -e -p -t …` |
| positionals | `positional(0, "text")`, `positionalOrNull(1)`, `firstPositionals(2, USAGE)`, `allPositionals(1, USAGE)` | any past the highest one read is `bad_args` |
| the end | `args.rejectUnknown()`, or `RawEventSupport.rejectUnknown(args)` when `--relay` is read later | before any side effect |

Traps:

- The parser must know the switches before a verb runs: add a new one to
  `ArgNames.BOOLEANS`, and a new list flag to `ArgNames.LISTS`. A name that is
  a switch in one verb and takes a value in another goes in
  `ArgNames.DUAL_USE`, and the verb that reads it as a switch says
  `Args(rest, booleanFlags = setOf("root"))`. `ArgSourcesTest` fails until the
  sets match the sources.
- Never read `rest` itself, and never read a positional after the end check.
- `Args(rest, sensitive = true)` where a stray argument may be a key: errors
  then only count it.
- Throw `BadArgs(message)` (or `return Output.error("bad_args", …)`) for
  anything the accessors can't judge.

#### Many inputs, stdin and streams

A verb that works on one thing should take a list of them:

```kotlin
suspend fun run(rest: Array<String>): Int {
    val args = Args(rest)
    val inputs = InputReader.jsonValues(args, "event")   // or .lines(args, "entity")
    args.rejectUnknown()
    return forEachInput(inputs) { json -> verify(json) } // verify() emits its result and returns 0, or Output.error(…)
}
```

- **Where inputs come from:** the positionals; stdin when there are none; `-`
  puts stdin among them. A verb that has something else to do without input
  reads stdin only for a `-`, never because something is piped: an agent or a
  CI job may hold a pipe open forever. On a terminal a missing input is
  `bad_args`, not a wait for typing.
- `lines` takes one input per line; `jsonValues` takes NDJSON, pretty-printed
  JSON, or amy's own `{"event": …}` and `{"events": […]}` results.
- **The batch rule:** each input prints its own result; one that fails prints
  its error with `input_index` (from 0) and the rest still run; the exit code
  is 1 when any failed. A single input keeps its own exit code.
- For one JSON value or ciphertext, `RawEventSupport.readArgOrStdin(args, "patch")`
  (trimmed). For a text people write, `TextArg.at(args, index)` (argument, `--file`
  or `-`, kept exactly), read after `rejectUnknown`: `orStdin("note text")` when
  the verb can't work without it, `orNull()` when it is optional. Every other read of stdin goes through
  `Stdin`.
- **Events as the result:** `Output.event(event, rest)`,
  `Output.events(head, events, tail)` and, in a live stream,
  `Output.streamed(event)` print the `--json` envelope or, under `--jsonl`, the
  bare events. A verb that uses them joins `JSONL_COMMANDS` in `Main.kt`.
- **Bare results:** `Output.bare(text)` prints a line as it is in every mode,
  for a result that is no object: an event passed on unchanged, a websocket
  message, a list of ids. `--field` and `-q` work on every verb through
  `Output`; a warning goes through `Output.warn(…)`, never `System.err`, or
  `-q` can't silence it.
- **Costly per-input work** goes in the `prepare` of `forEachPrepared`: it runs
  on every core while the results still come one by one, in order.
- **Filters:** `FilterInputs.of(args, …)` gives `--filter`, piped filters and
  the merge with the flags. Don't call `buildFilter` alone in a new relay verb.
- **A loop that streams** runs inside `Output.whileOpen { … }`: null means
  stdout was closed, so return `Output.EXIT_CLOSED`.

After a publish, call **`RawEventSupport.publishGuard(ack, id)`** — it
returns the `rejected` (exit 1) error when *every* targeted relay refused
the event, and `null` otherwise.

Before replacing one of the user's own lists or addressable events, read the
base with **`ActionSupport.newestOwn`** (or `load` / `latestAddressable`): it
asks the relays even when the store has a copy, and fails with `no_relays`
when none answered, so an edit never wipes what it could not read.

Add a top-level branch in `Main.kt`'s `dispatch` and extend both
`printUsage()` and `printVerbList()`. Keep the command tour in
[README.md](./README.md) and the parity matrix in
[ROADMAP.md](./ROADMAP.md) in sync.

### 4. Output-shape conventions

The result map you pass to `Output.emit(...)` IS the `--json` shape —
treat its keys and types as the public API. The default text render
is derived from the same map by `Output.kt` and intentionally has no
contract.

- Top-level object always.
- Stable snake_case keys.
- Event IDs as hex strings (not npub-style).
- Pubkeys as hex (`"pubkey":…`) **and** bech32 when the pubkey is the
  primary subject (`"npub":…`).
- Relay URLs as strings, normalized. The one structured exception is
  `rejected_by`: a list of `{relay, reason}` objects, because the relay's
  NIP-01 OK reason (`blocked: …`, `rate-limited: …`, a connect error, or
  `no response within timeout`) is the answer to "why didn't it post".
  A `rate-limited:` refusal that stated its back-off adds `retry_after_ms`.
- Lists of events under a plural key (`"messages"`, `"members"`); each
  item converges on `event_id` / `author` / `created_at` / `content`
  (+ domain extras). `author` is reserved for the key that signed an
  event; `pubkey` for an identity being described.
- Byte counts under `*_bytes` keys — the text renderer only
  KiB/MiB-renders that suffix.
- Errors via `Output.error("code","detail")` — single lower_snake
  code, free-form detail. The return value **is** the exit code
  (`bad_args` → 2, `timeout` → 124, else 1), so handlers
  `return Output.error(…)`.
- Publish results use `RawEventSupport.ackFields(ack)` —
  `published_to` (accepting relay URLs) + `rejected_by`
  (`[{relay, reason}]`) everywhere — and freshly published/minted
  events report `event_id`. Don't invent `accepted_by`-style variants
  or hand-roll the projection.

**Error codes — the canonical set.** The code string is part of the
`--json` contract; reuse an existing code before minting a new one:

- **Contract-wide:** `bad_args` (exit 2), `timeout` (exit 124),
  `rejected` (every targeted relay refused a publish AND at least one
  actually answered `OK false`; payload carries `event_id` + `rejected_by` —
  when every failure is transport-level the code is `timeout`/124 instead), `runtime` (uncaught exception),
  `unsupported_platform` (no build of a native library for this OS and CPU),
  `native_load_failed` (there is one, but it did not load; both come from `NativeLibrary`),
  `secret_key_in_text` (the text or a tag holds an `nsec1…`, or the account's own key in hex: nothing is signed),
  `invalid_event` (event/template fails id or signature checks),
  `http_error`, `bad_response`, `not_found`, `exists`, `read_only`,
  `no_identity`, `no_account` (no account of that name; `did_you_mean` names the closest),
  `bad_account`, `signer_error`, `decrypt_failed`.
- **Relay routing:** `no_relays`, `no_dm_relays`, `nip17_off` (`dm send`: the
  account's synced NIP-17 switch is off), `no_inbox_relays`,
  `no_servers`, `servers_unreachable`, `relays_unreachable` (`bunker`, `login
  --nostrconnect`: none of the relays to be reached on could be connected), `relay_error`, `sync_error`,
  `no_relay_served` (`fetch`, `count`, `subscribe`, `search`, `outbox`, `profile show`: every queried relay CLOSED the REQ, refused it for
  auth, could not be reached, or stayed silent past `--timeout`, and
  nothing arrived; payload carries `relay_errors`), `incomplete` (`fetch`:
  a relay delivered events and then gave up; what arrived is still
  written, and the payload carries `count`, `out`, `incomplete_relays` and
  `relay_errors`).
- **Groups:** `not_member` (you aren't in the group / group unknown),
  `target_not_member` (the *other* user isn't), `needs_history_choice` (a Buzz
  DM add sent with `--history ask` would let the newcomer see the DM's history:
  send again with `--history include` or `--history exclude`),
  `unverified` (`relaygroup edit`: the group's metadata isn't proven to be the
  relay's, so it isn't merged into), `relay_key_mismatch` and
  `address_not_found` (a group's web address), `no_livekit`, `livekit_refused`,
  `livekit_unsupported`,
  `device_groups_off` (`marmot devices`: run `amy marmot devices enable`
  first), `link_ended` (a device link ended; the detail is the reason, such as
  `codes_differ` or `timed_out`).
- **Chess:** `not_your_turn` (a move by a player out of turn, by a
  spectator, or after the game ended), `illegal_move`, `not_a_player` (you
  hold no seat, and cannot take one, in that game), `no_draw_offer` (nothing
  to accept), `not_waiting` / `too_early` (no game to claim, or not yet).
- **Cashu:** `no_wallet`, `no_mint`, `insufficient_funds`,
  `mint_unreachable`, `mint_http_<status>`, `mint_proofs_spent`,
  `mint_quote_gone`, `nutzap_locked_to_wrong_key`, `invoice_failed`,
  `exists` (`wallet create` over a wallet), `already_paid` (`receive cancel` of
  a paid invoice), `nutzaps_unredeemed` (`rotate-key` with nutzaps it could not
  claim; it and `destroy` with ecash a mint issued not saved, until `maintenance restore`), `move_unfinished` (one mint paid, the other has not issued yet:
  finish with `receive complete`, do not move again).
  `send ln` tells a melt's outcome apart: `payment_failed` (not paid, safe to
  pay another way), `payment_unconfirmed` (may still pay: do not pay again; exit 124) and
  `paid_unrecorded` (paid; only the wallet's records failed).
- **CLINK / zaps:** `bad_pointer`, `offer_error`, `debit_error`,
  `no_lightning`, `needs_approval`, `wrong_amount`.
- **NWC (`amy nwc`, `zap --with nwc`):** `no_wallet`, `bad_wallet` (a stored
  wallet fails the add check: remove it and add it again), `wallet_error` (the
  wallet answered with an error; payload carries its `code`), `not_supported`
  (the wallet's info does not offer the method), `payment_unconfirmed` (no
  answer in time: it may still pay, do not pay again; exit 124 for every verb
  that spends), `would_drop` (`nwc backup publish` over a backup with wallets
  this machine lacks). `onchain send` and `onchain zap` reuse `payment_failed`,
  `payment_unconfirmed` (with the `txid` to look up) and `paid_unrecorded`
  (broadcast, receipt not published).
- **Blossom / nsite:** `upload_failed`, `hash_mismatch` (the bytes are not the
  ones their name promises; nothing was saved), `served_other_file` (an upload
  the server changed), `payment_required` (402),
  `invalid_manifest`, `unresolvable` (a file no server has intact),
  `write_failed` (the bytes came, `path` could not be written; not the
  server's fault), `hidden_files` (`nsite publish`: files like `.env` would become public).
- **HTTP (`amy curl`):** `curl_not_found`, `refused` (`AMY_LOCAL_ONLY` and a
  host it doesn't allow).
- **Agent keys / scheduled tasks:** `key_rejected` (the provider refused the
  key: 401/403, or a 400 that blames it), `provider_unreachable` (no answer
  from the key's URL), `no_quorum` (not more than half of the NIP-65 write
  relays answered a NIP-FA or NIP-FB read, or accepted a NIP-FB write).
- **DVMs (`amy dvm`):** `dvm_error` (the DVM reported a failure), `no_invoice`,
  `bad_invoice`, `over_limit` (its invoice is over `--pay`; nothing was paid),
  `payment_failed`.
- **Local signer:** `signer_running` (another run of this account's `amy signer`
  holds its clients: stop it, then edit them).
- **Relay reads (`relaygroup`, `podcast`, `software`):** `fetch_failed`
  (the relay refused, closed or could not be reached; `reason` says which),
  `timeout`, and `incomplete` (part of it came). None of them is an empty answer.
- **One name, several things:** `ambiguous_id`, `ambiguous_app`,
  `ambiguous_podcast`, `ambiguous_episode`; the payload lists the candidates.
- **Releases:** `listing_unreadable` (no relay could say what listing is
  published, so nothing replaces it; `--new-listing` for the first).
- **Players and editors:** `no_audio`, `no_player`, `player_failed`,
  `aborted` (`--edit` came back empty, unchanged or failed).
- **Misc:** `no_follows` (fof), `invalid_identifier` (namecoin),
  `no_tty` (`bunker`/`signer --interactive` without a terminal),
  `socket_in_use` (`signer`: another NIP-5F signer holds the socket),
  `already_running` / `not_running` (`bunker`: another process serves the
  account's bunker, or none does), `declined` (its operator said no).

**Verbs whose stdout isn't the result.** `amy curl` hands stdout, stderr and the
exit code to curl; only an error found before curl runs is amy's. `blossom
download --out -` writes the blob to stdout and its result object to stderr.
`blossom list` is the one Blossom verb that takes `--jsonl` (a descriptor a line).

Old spellings are gone — `bad_event`/`bad_template` collapsed into
`invalid_event`, `fetch_failed` into `http_error` (it remains for relays), `not_in_group` into
`target_not_member`, and `pow_timeout` into `timeout`.

**Command-family schemas:**

- **Cashu** (`amy cashu …`, NIP-60/61): the full per-verb `--json` key table
  and the `cashu.json` NUT-13 counter layout are pinned in
  [`plans/2026-05-28-cashu-cli.md`](./plans/2026-05-28-cashu-cli.md). Common
  keys: `wallet_event_id`, `mint_url`, `amount_sats` (Long), `proofs_count`,
  `token_event_id`, `history_event_id`, `quote_id`, `p2pk_pubkey`. Error codes
  include `no_wallet`, `no_mint`, `insufficient_funds`, `mint_unreachable`,
  `mint_http_<status>`, `mint_proofs_spent`, `mint_quote_gone`.
- **Admin** (`amy admin …`, NIP-86): `{relay, method, result}` where `result`
  is the relay's raw JSON-RPC result (list/boolean/null), plus `warning` when
  `edit-role` clears fields. Relay-side failures surface as `error: relay_error`,
  with the relay's `result` when it sent one too. Several relays follow the batch
  rule above, and their errors carry `relay`. `--dry-run`: `{relay, method,
  dry_run, request}`.
- **Serve** (`amy serve`): a single startup object `{listening, host, port,
  path, urls[], persistent, auth, git_root, max_message_length, events,
  admin_pubkeys[], buzz, members}`, then the process blocks (it embeds geode;
  teardown is on SIGINT). `auth` is `optional`, `required` or `off`; `events`
  is `{read, imported, rejected, invalid, failed}` with `--events`, and events
  that could not be stored fail the start with `store_error`. `admin_pubkeys`
  may be empty. Everything `--log` writes goes to stderr.
- **Relay probe** (`amy relay probe URL…`): the census numbers plus `relays[]`
  of `{relay, reachable, rtt_open_ms, error}`. With `--checks`: `{relay,
  reachable, rtt_open_ms, rtt_read_ms, rtt_write_ms, write_accepted, error,
  event}` per relay, a key left out when it was not measured; `unreachable` is
  the error of a relay that is down.

---

## Testing

Most of what Amy does is already exercised by tests in `quartz` and
`commons` — the protocol, the builders, the state machines. The thin
Amy-specific layer still needs its own coverage:

| Layer | Test approach |
|---|---|
| Argument parsing (`Args`, flag forms, `--` terminator, unknown-flag rejection) | `ArgsTest` in `cli/src/test/kotlin/` — plain JVM unit tests. |
| Error / exit-code contract (bad args → 2, timeout → 124, `rejected` → 1) | `ExitCodeContractTest` — table-driven tests invoking `runCli(argv)` with captured stdout/stderr. |
| JSON output shape (keys and types under `--json`) | `JsonContractTest` — runs commands under `--json` and asserts on the parsed object. The default text render has no shape contract and isn't asserted on. |
| File layout on disk (`identity.json`, `shared/events.db`, `marmot/groups/*.mls`, …) | Structural assertions after a command sequence. |
| Round-trip between two accounts on a local relay | End-to-end shell harnesses under `cli/tests/`: each spins up the embedded `amy serve` relay (geode) and a fresh `$HOME=$STATE_DIR` so amy sees a virgin `~/.amy/`, then bootstraps multiple accounts sharing one store and drives a scenario through them. Nine suites today — see [`cli/tests/README.md`](./tests/README.md). |

The JVM suite drives `runCli` **in-process** through the shared
`amy(vararg argv)` harness in `CliResult.kt`: it captures stdout/stderr,
resets the global `Output.mode` around every run, and isolates `~/.amy`
via the **`amy.home` system-property seam** in `DataDir` (a temp dir per
invocation, deleted afterwards) — no subprocess, no `$HOME` games, so the
contract tests run in milliseconds with plain `./gradlew :cli:test`.
`runCli` exists precisely for this: it is `main()` minus `exitProcess`.

**What not to test here:** event signing, filter assembly, MLS
correctness, NIP-44 encryption. Those belong in `quartz`/`commons`.
If an Amy bug can only be caught here, it's a contract violation
(wrong key name, wrong exit code), not a protocol bug.

**Interop-test script template:**

The canonical examples live under `cli/tests/` — read
[`cli/tests/README.md`](./tests/README.md) for the layout, then
crib from `cli/tests/dm/tests-dm.sh` or `cli/tests/marmot/tests-create.sh`.
At the byte-banging level, a minimal round-trip looks like:

```bash
set -euo pipefail
export HOME=$(mktemp -d)   # virgin ~/.amy/ for the duration of this script

amy --account alice create
amy --account bob   create

# ... the scenario under test ...

amy --account bob marmot await message "$GID" --match "hello" --timeout 60
```

If an Amethyst scenario cannot be scripted through Amy yet, that's
a gap — add it to [ROADMAP.md](./ROADMAP.md).

---

## Local event store — the source of truth

Every Nostr event amy observes is verified (NIP-01 id + signature
check) and persisted to a shared store under `~/.amy/shared/` (one
store per machine, shared across every account in `~/.amy/`). That
includes:

- events received from any relay subscription (`amy notes feed`,
  `amy dm list`, `amy marmot key-package publish`, group sync, …),
- events amy generates and publishes itself,
- inner events unwrapped from NIP-59 gift wraps.

Malformed events are dropped before reaching command code. Persistence
is best-effort — if the store fails (full disk, permissions), the relay
subscription still works, but the event is not cached.

The store is the authoritative cache of everything amy has seen:
profile metadata, relay lists (NIP-65 and NIP-02), gift wraps, group
events, follow lists, etc. Commands that need any of these read from
the store first and only fall back to a relay fetch on miss. Three
convenience helpers exist on `Context`:

```kotlin
ctx.profileOf(pubKey)            // latest kind:0    (NIP-01)
ctx.relaysOf(pubKey)             // latest kind:10002 (NIP-65)
ctx.contactsOf(pubKey)           // latest kind:3    (NIP-02)
ctx.dmInboxOf(pubKey)            // latest kind:10050 (NIP-17 DM inbox)
ctx.keyPackageRelaysOf(pubKey)   // latest kind:10051 (MIP-00 KP relays)
ctx.cachedRelayListsOf(pubKey)   // RecipientRelayFetcher.Lists from cache
```

**Two backends, one interface** (and `AMY_STORE=memory`, the SQLite one with
no file). `StoreFactory.kt` picks the backend from
the `AMY_STORE` environment variable; both implement quartz's
`IEventStore`, so every command works unchanged either way:

- **`sqlite` (the default)** — quartz's SQLite store
  (`quartz/.../store/sqlite/EventStore.kt`) in a single database file at
  `~/.amy/shared/events.db`. Index postings live in shared B-tree pages,
  so an event's kind/author/tag indexes cost a handful of rows — for
  crawl-scale corpora (hundreds of thousands of follow lists) this is
  several times smaller on disk than the FS tree.
- **`fs` (`AMY_STORE=fs`)** — the file tree at `~/.amy/shared/events-store/`
  (`quartz/.../store/fs/FsEventStore.kt`): one pretty-printed JSON file per
  event plus one file per index posting, under shard directories.
  Intentionally inspectable with `ls`, `cat`, `jq`, `grep`, `find`,
  `rsync`, and `git` — but every posting rounds up to a filesystem block,
  so a large corpus balloons. Deleting an event file is treated as a
  deliberate "I never saw this"; dangling indexes are skipped at query
  time and cleaned up with `amy store scrub` / `amy store compact`
  (on sqlite those verbs are a no-op / `VACUUM` respectively).

Where sqlite-bundled has no build (`NativeLibrary.SQLITE.isBundled`: macOS on Intel, Windows arm64), an
unset `AMY_STORE` means `fs`, unless an `events.db` is already there: then amy stops with
`unsupported_platform` rather than show an empty store. A library that has a build and fails to load is
always an error, never a reason to switch.

Both backends implement the full feature set — NIP-01 replaceable /
addressable uniqueness, NIP-09 deletion tombstones, NIP-40 expiration,
NIP-50 full-text search (`amy store reindex-fts` rebuilds the index),
NIP-62 right-to-vanish, NIP-91 multi-tag AND. See
[`cli/plans/2026-04-24-file-event-store-*.md`](./plans/) for the FS
design.

---

## Relay routing

amy follows the Marmot protocol's per-event routing rules so two users
with completely disjoint relay configurations can still marmot each
other. No event ever ships blindly to "our configured relays" — amy
looks up the right relay set per event per recipient.

| Event | Publish to | Fetch from |
|---|---|---|
| kind:30443 (our own KeyPackage) | `key_package` bucket → NIP-65 outbox → any configured | — |
| kind:30443 (someone else's KeyPackage) | — | Their kind:10051 → their kind:10002 write → our bootstrap pool |
| kind:10051 / 10050 / 10002 (our own lists) | All configured relays (broadcast) | — |
| kind:10051 / 10050 / 10002 (someone else's) | — | Our bootstrap pool = configured relays ∪ Amethyst defaults |
| kind:1059 Welcome gift wrap (kind:444 inside) | Recipient's kind:10050 → their kind:10002 read → `DefaultDMRelayList` → our outbox | — |
| kind:1059 gift wraps addressed to us | — | Our kind:10050 |
| kind:445 Group Event (Commit / Proposal / chat) | Group's MIP-01 `relays` field | Same |

**Bootstrap pool**: when amy needs to discover a user it's never talked
to, it queries `configured relays ∪ Amethyst's default NIP-65 set ∪
Amethyst's default DM-inbox set`. These defaults come from
`commons.defaults.AmethystDefaults` and match what the Android/Desktop
UI publishes to on first run, so any fresh Amethyst account is
reachable via the bootstrap pool even before amy has seen any of their
events.

---

## Full on-disk layout

```
~/.amy/                                  ← root, follows $HOME (or the amy.home property)
├── current                              # marker file written by `amy use NAME`
├── operator/                            # machine-level GrapeRank operator keys
│                                        #   (independent of any account; OperatorKeys.kt)
├── shared/
│   ├── events.db                        # SQLite event store — the DEFAULT backend
│   ├── dns-cache.bin                    # NIP-05 DNS lookup cache
│   ├── relay-list-checks.json           # until when each stored kind:10002 is used unasked
│   └── events-store/                    # FsEventStore — only when AMY_STORE=fs
│       ├── events/<aa>/<bb>/…           # canonical kind:0 / 3 / 10002 / 10050 / 10051 / 1 / 5 / 1059 / …
│       ├── replaceable/<k>/…            # one slot per (kind, pubkey) for kind:0/3/10000-19999
│       ├── addressable/…                # one slot per (kind, pubkey, d-tag) for kind:30000-39999
│       ├── idx/                         # hardlink indexes (kind / author / owner / tag / fts / expires_at)
│       └── tombstones/                  # NIP-09 / NIP-62 enforcement
├── alice/                               # one dir per account (`amy --account alice init`)
│   ├── identity.json                    # nsec/npub/hex — the account
│   ├── state.json                       # sync cursors (giftWrapSince, groupSince)
│   ├── bunker.lock, local-signer.lock   # held while `amy bunker` / `amy signer` runs (SignerRunLock)
│   ├── local-signer.json                # programs logged in over the `amy signer` socket
│   ├── aliases.json                     # local name → npub map (init writes a self-entry)
│   ├── relay-list-misses.json           # follows no relay held a kind:10002 for, skipped for 24 h
│   ├── opened-wraps                     # bunker accounts: opened gift wraps, encrypted (OpenedWraps); else memory only
│   ├── cashu.json                       # NIP-60 NUT-13 counters: {"keyset_counters":{"<id>":<long>}}
│   ├── cashu-unsaved.json               # ecash not known to be saved: {"claims":{"<id>":{mint,amount,kind}}}
│   ├── concord.json                     # Concord community secrets (ConcordStore)
│   ├── app/                             # the apps' AppGraph for this account (`ctx.account()`, AmyGraph.kt):
│   │   ├── datastore/                   #   settings records, roster, shared settings (DataStore)
│   │   ├── secret.key                   #   amy's own key for the encrypted settings secrets
│   │   ├── accounts/<hex>/              #   per-account stores (NIP-42 overrides, ...) and Marmot's, the
│   │   │                                #   apps' encrypted ones (mls_groups/, messages, KeyPackages,
│   │   │                                #   obligations, device group; AmyMarmotStores.kt)
│   │   ├── relay_health.json            #   relay latencies (RelayLatencyMonitor)
│   │   └── amy.properties               #   amy-only settings (`amy settings set relay-auth-ask`)
│   ├── wot/                             # `amy trust`: the NIP-85 network index, the apps' format
│   │   ├── network-v2.bin               #   the index (TrustNetworkStore)
│   │   ├── network-ids-v2.bin           #   event ids + tombstones, read only by syncs
│   │   ├── partial-network*-v2.bin      #   a cut-off first download, resumed by the next
│   │   └── observers/<hex>/             #   `--observer` networks, same layout, read-only
│   └── marmot/
│       ├── pq-seed.json                 # the post-quantum (ML-DSA-44) seed (AmyPqSeedStore)
│       ├── device-groups.enabled        # `amy marmot devices enable`; the pq-suite marker sits here too
│       └── backup-<time>/               # the old unencrypted state (groups/, keypackages.bundle, …),
│                                        #   moved here once by MarmotStoreMigration
└── bob/ ...                             # additional accounts sit alongside
```

Per-account files are plain JSON or framed binary — human-inspectable,
easy to diff across two accounts. Every account on the machine shares the
one store under `~/.amy/shared/`, so a public event observed once doesn't
get re-stored per account. `operator/` sits *beside* the account dirs and
is excluded from account auto-selection (it is not an account).

The local relay configuration (kind:10002 / 10050 / 10051) is **not** a
separate file — it lives in the shared `events-store/` as signed events
owned by the account that wrote them. `amy relay add` builds + signs +
ingests a new relay-list event; `amy relay list` reads URLs straight
out of the latest event for each kind; `amy relay publish-lists`
broadcasts those events to upstream relays. There is no `relays.json`.

---

## Housekeeping

- Run `./gradlew spotlessApply` before every commit.
- Keep four things in sync: `printUsage()` in `Main.kt`, the per-group
  `USAGE` constants (`amy <cmd> --help`), the command tour in
  [README.md](./README.md), and the parity matrix in
  [ROADMAP.md](./ROADMAP.md). They drift fast.
- Never add a Gradle dependency on `:amethyst` or `:desktopApp`. If
  you need something from there, move it to `commons/` first.
- Never introduce a blocking prompt (`readLine()`, interactive
  password input). Take it as a flag. The only sanctioned exceptions
  are the TTY paths listed under the public contract, all through
  `TerminalPrompt`.
- Keep each command file small. Past ~200 lines, split — the Marmot
  `group` verbs are already a cautionary tale.
