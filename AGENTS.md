# Amethyst

## Project Overview

Amethyst is a Nostr client for Android, iOS and Desktop, built with Kotlin Multiplatform. The main
modules are `commons`, `commonsUI`, `amethyst`, `desktopApp`, `iosApp`, `cli` and `nestsClient`.
The protocol code is **not** in this repo: Nostr, MLS, the two MLS bindings, QUIC and the crypto primitives are libraries in their own
repos, consumed via Magpie (see [Libraries](#libraries-their-own-repos)). Android now
also ships on laptops, so the direction is **one UI**: every screen and the navigation shell at every
window size move to `commonsUI`, `amethyst` shrinks to an Android shim, and `desktopApp` is a JVM
shim that renders the same UI (`desktopApp/…/desktop/app/`, see
`commons/plans/2026-09-27-one-ui-android-desktop.md`). `iosApp` is the iOS shim (`iosApp/README.md`),
`webApp` the browser one (Kotlin/Wasm, off without `-Pamethyst.web=true`: `webApp/README.md`). The legacy desktop app (its own screens,
deck and navigation) is gone: its desktop-only features were rebuilt in the shared UI or dropped
(`commons/plans/2026-10-09-legacy-desktop-retirement.md`). `cli` ships `amy`,
a non-interactive JVM command-line client that drives the same `quartz` + `commons` code — used by
humans, agents, and interop tests. `geode` is a standalone JVM Nostr relay (Ktor) built on quartz's
relay-server code; smaller modules are `benchmark` (Android macrobenchmarks) and
`relayBench` (geode vs strfry and other relays on one corpus: ingest, query, NIP-77 sync;
`relayBench/README.md`), plus `codingAgents`/`codingAgentsUI` (the desktop's coding-agent and device
features, JVM only, out of `commons*`) on `claudeCodeClient`, `codexClient` (clients for the user's
Claude Code and Codex CLIs; no Nostr deps; see READMEs), `agentCore` and `androidDeviceClient`. `nestsClient` runs
NIP-53 audio rooms on quic-kmp: listener and speaker speak **moq-lite Lite-03** (`moq/lite/`) to
interop with the nostrnests relay; IETF `draft-ietf-moq-transport-17` (`moq/`) stays as a
reference (`nestsClient/plans/2026-04-26-moq-lite-gap.md`).

## Libraries (their own repos)

Via Magpie (`gradle/magpie.lock`); `-P<name>Dir=../<repo>` builds a local checkout instead.

| Repo (`libs.*`) | Holds | `-P…Dir` |
|---|---|---|
| quartz (`quartz`) | Nostr: NIPs (`nipXX`), protocol families (`contextvm/`, `concord/`, …), signers, relay client + accessories, relay-server code, secp256k1, **Marmot's event classes** (`quartz.marmot`) | `quartzDir` |
| crypto-kmp (`crypto`) | SHA, HMAC, HKDF, AES, ChaCha20-Poly1305, X25519, Ed25519, random. No Nostr | `cryptoKmpDir` |
| mls-kmp (`mls.kmp`) | The RFC 9420 engine. No Nostr, no binding | `mlsKmpDir` |
| marmot-kmp (`marmot`) | Marmot logic needing MLS state, `MarmotManager`, store interfaces, MDK bench | `marmotKmpDir` |
| cordn-kmp (`cordn`) | cordn specs, `CordnGroupManager`, `CordnSyncLoop`, the registry, store interfaces | `cordnKmpDir` |
| quic-kmp (`quic`) | QUIC v1/v2 client and server, TLS 1.3, HTTP/3, QPACK, WebTransport (JVM, Android) | `quicKmpDir` |
| kiko-kmp (`kiko`) | The 128x128 fantasy-console cart runtime (Lua dialect, graphics, sound, `.p8.png`) behind the note cart player. No Nostr, stdlib only | `kikoKmpDir` |

The Linux desktop also runs a fork of JetBrains' Skiko (`BUILDING.md`, "Our Skiko on Linux"): a Compose bump may
need a new release of it, and the Linux build says so.

Dependencies: crypto-kmp ← quartz, mls-kmp, quic-kmp; quartz + mls-kmp ← marmot-kmp, cordn-kmp
(never each other); quic-kmp ← `nestsClient`; kiko-kmp ← `commons` (the cart player).
Quartz depends on no MLS.

**What goes where.** If another client of that protocol (`amy`, White Noise, a bot) would need the
code, it goes in a library. Signed Nostr kinds, tags, codecs → quartz. Primitives → crypto-kmp. RFC
9420 → mls-kmp. A binding's rules, MLS state or not → its repo: group operations, and the shape and
validation of the unsigned events members send inside a group (edits, polls, emoji, reports). QUIC →
quic-kmp; MoQ → `nestsClient`. Running a cart (Lua, graphics, sound, cart formats) → kiko-kmp; finding
carts in notes, the player screen and saves stay here. A test or vector of one library → that library. **Stays here:** at-rest
stores, account wiring (relays, signer, LocalCache; not protocol steps inside `AccountMarmotActions`
or `CordnRuntime`), chatrooms, feeds, UI, `amy` verbs, tests needing both bindings.

**Changing one:** edit its repo (own `AGENTS.md`), build here with its `-P…Dir`, release, then bump
`gradle/libs.versions.toml` (keep `cryptoKmp`/`mlsKmp` at what quartz and the bindings use). A
`-P…Dir` on or off changes every classpath: stop the daemons first (`./gradlew --stop; pkill -f
'[o]rg.jetbrains.kotlin.daemon.KotlinCompileDaemon'`), but only when nothing else builds, since it
stops every daemon on the machine. A `quartz/…` path in these docs names a file in that repo.

Canonical NIP specs live at <https://github.com/nostr-protocol/nips> — fetch
`<NN>.md` from there for a specific one (quartz's `nostr-expert` skill shows how to map
it to Quartz).

## Before you call it done

Each line holds for every change it applies to; the section it names has the details.

1. **Built and tested on Android, iOS and Desktop**, or your report says which platform you
   could not run and why ("One experience on Android, iOS and Desktop").
2. **Every change was run in the Desktop JVM app**, whatever it is: you launched it, used the
   feature or fix as a user would, and looked at the result. Unit tests and a clean compile do
   not count as this run ("Desktop: run it on every change").
3. **New or reworded strings** are in `commonsUI` and translated into every locale ("Strings").
4. **A new or changed icon** has its font regenerated (`compose-expert`,
   `references/icon-fonts.md`).
5. **A new third-party dependency** has its license checked ("Dependency Licensing").
6. **Kotlin changed**: `./gradlew spotlessApply`.
7. **Before a push**, the agent hooks run the source checks (formatting, translations, Compose
   escaping, raw Unicode, icon fonts, agent config); the git hook adds tests and lint ("Git
   Workflow"). No PR until the human asks for one.

## Verify, Don't Guess

Don't assert a diagnosis you haven't reproduced. This repo gives you cheap
verification tools: `./gradlew test`, per-module test suites, and the `amy`
CLI. Talk to relays only through the repo-built `amy`, never `nak` or a
script: it runs the app's relay client (`amy-expert`, "Relay checks"). If a
claim is checkable in under a minute, check it before stating it — write
the failing case first, watch it fail, then explain.
Interop testing against other apps lives in `cli/tests/` and stays local-only (`cli/tests/README.md`).

### One experience on Android, iOS and Desktop: build and test all three

**Goal:** Amethyst offers the same experience on Android, iOS and Desktop: the same features,
screens, navigation and look, from the shared UI. A platform differs only where its own
conventions require (system back, menu bar and right-click menus, share sheet, CallKit). A change
that leaves one platform behind, or lets its style or navigation drift, is not done.

**MANDATORY:** every feature or fix is built *and tested* on all three apps before you call it
done, even one for a single platform: shared code that compiles for the JVM can still break or
misbehave on Android or iOS. Build one at a time (two at once get OOM-killed in the cloud):

```bash
./gradlew :amethyst:compilePlayDebugKotlin         # Android
./gradlew :desktopApp:compileKotlin                # Desktop
./gradlew :iosApp:compileKotlinIosSimulatorArm64   # iOS (compiles on Linux too)
```

Then test on each with what you have, the unit tests and the app, using the feature as a user
would:

```bash
./gradlew test                     # JVM tests of every module (a KMP module's jvmTest)
./gradlew :commons:jvmTest --tests "com.vitorpamplona.amethyst.commons.model.*"
# Not in `test`: a KMP module's other targets (:commonsUI:testAndroidHostTest,
# :commons:iosSimulatorArm64Test, …): name the ones your change reaches.
```

- Android: an emulator or device (`./gradlew :amethyst:installPlayDebug`, `adb`; instrumented
  tests: `:amethyst:connectedPlayDebugAndroidTest`).
- iOS: the simulator or a device, on a Mac with Xcode (`iosApp/README.md`).
- Desktop: every change, the run below (headless, or `./gradlew :desktopApp:run` with a display).

Lower a platform's bar only for what the machine lacks (no Android SDK or emulator; no Mac for
the iOS link, simulator or Xcode). The desktop run is never lowered: every machine has a JVM.
Report, per platform, what you built, what you ran on what,
and what you could not and why. Never call a change working on a platform you did not run it on.

**Exception:** a feature that has no place on a platform (Android's NIP-55 signer apps, the
desktop's coding agents) skips that platform; every platform compiling a shared module it
touched is still built and tested. Say in your report which platforms it leaves out and why.

#### Desktop: run it on every change

**MANDATORY: before you call any work done, run it in the Desktop JVM app and use it.** The
desktop renders the **same shared UI** (`AmethystApp` from `commonsUI`) on the same `commons`
code, and it runs on every machine, so it is the floor no change skips: a fix, a feature, a
refactor, visible or not. Reproduce the bug or reach the feature there, the way a user would,
and check the result on screen and in the logs. Your report says what you did in the desktop run
and what you saw. The only exception is a change no desktop code path reaches (Android-only shim
code such as NIP-55 signers or the `:napplet` process); say so in your report. Headless:

```bash
tools/desktop-run/run-headless.sh start   # Xvfb + :desktopApp:run, waits for paint, screenshots
# open the screenshot it names, click/type/screenshot with tools/desktop-run/Drive.java
tools/desktop-run/run-headless.sh logs    # exceptions first
tools/desktop-run/run-headless.sh stop    # before any rebuild
```

Xvfb is enough (no xdotool, no window manager). Log in with a public `npub` for a
read-only session, and pick the screen size to see the phone (bottom bar) or wide (drawer) shell.
`tools/desktop-run/README.md` has the driver commands, accounts, expected
noise and traps; `desktop-expert` has the rest.

## Where code goes

Survey before you write: most logic already exists. Grep every module for the manager, cache,
filter, ViewModel or composable that does the job, and say in your plan, per component, whether
you reuse it, extract it from `amethyst/` (`kotlin-multiplatform`, `compose-expert`) or write it
new. Relay operations (fetch a set or one, page past the relay cap, publish-and-confirm, NIP-45
count, NIP-77 sync) already exist as `INostrClient` extension functions in
`quartz/…/nip01Core/relay/client/accessories/` (+ `…/reqs/`, catalogued in its `README.md`).
Extensions don't show up as members, so grep there before writing a subscribe/collect loop.

- **The libraries** (above): protocol, crypto, headless group clients. No UI, app state or storage.
- **`commons/`**: shared **headless** code for every front end and `cli`: models, state holders,
  **ViewModels** (never under a `ui.*` package), the relay client, services. Compose *runtime*
  only (`@Stable`, snapshot state); no Compose UI, Coil or `Res`, which the build enforces.
  Headless code tells the user something as a typed `UserNotice`, never a `Res` string.
- **`commonsUI/`**: shared **Compose UI**: every screen, the nav host and the bar / rail /
  drawer, components, theme, icons, `composeResources`. Same `…amethyst.commons.*` packages as
  `commons` (a module boundary, not a rename). A ViewModel lives here only when it can't compile
  headless. Adapt to the window with `ScreenLayoutSpec` / `LocalScreenLayout`, never with a
  per-platform screen.
- **`amethyst/`, `desktopApp/`, `iosApp/`, `webApp/`**: shims holding only the platform itself: entry points
  (`Activity`/`Service`, window, tray, menu bar), system integrations (notifications, file
  pickers, share sheets, camera, media3, WebView, keyring/Keystore) and the actuals of shared
  ports. A screen that still needs an Android-only helper may wait in `amethyst/`, its Android
  APIs behind a port or slot.
- **`nestsClient/`**: MoQ audio rooms on quic-kmp. **`cli/`**: thin assembly over quartz and
  `commons`, no new logic; may use `:geode`, `:agentCore` (its MCP server) and `:assistant` (the
  assistant's tool servers, for `amy mcp --app`), never `:commonsUI` or an app module.

**Actions live in `commons`, so amy tests the app.** An event is built, signed or broadcast only
in `commons` (or a library), by an action that takes a signer and an `EventCache` / `IAccount`
(the chess `*Template` and `GitProposals` shape). A commonsUI ViewModel collects input and calls
it; a composable never builds or signs; an `amy` verb calls the same action, never a copy of it.
A cli verb may call a quartz `*.build(` directly only for a kind no app screen writes.
`tools/agent-hooks/action_layer_check.py` holds every other file to its current count.

The package taxonomy, the ViewModel rules and the "where does my code go?" guide are in
`commons/ARCHITECTURE.md` and `commonsUI/ARCHITECTURE.md`: read them before adding a package or
a file to either module.

**Plans per module:** design docs for new subsystems live in the owning
module's `plans/YYYY-MM-DD-<slug>.md` (e.g. `cli/plans/`).
The global `docs/plans/` folder is frozen — don't add new plans there.

## Android Runtime Processes (IMPORTANT — the app runs in TWO processes)

The `Amethyst` Application runs in **main** (account, signer, `LocalCache`, relays) and in
**`:napplet`**, the sandboxed WebView host for napplets and nSites, where `Amethyst.instance` is
unset (touching it throws). Every `object` is a separate copy per process, code reachable from
`:napplet` guards on the process, and cross-process state goes over Messenger IPC. Read
`.claude/skills/android-expert/references/two-processes.md` before touching any of it.

## Tech Stack

Versions: only `gradle/libs.versions.toml`. Quartz (Nostr KMP), Compose Multiplatform,
kotlinx.coroutines + Flow, OkHttp (JVM), kotlinx.serialization (Nostr JSON: quartz's Kite,
no Jackson), manual DI / Koin, Gradle + KMP.

## Skills

If a skill you need isn't in your tool's list (Codex's is bounded: see "Agent
Configuration"), open `.agents/skills/<name>/SKILL.md` directly. Load the focused
skill for the area you are changing; skills hold repo-specific knowledge only
(where things live, traps):
`account-state`, `amy-expert`, `android-expert`, `auth-signers`, `compose-expert`,
`desktop-expert`, `find-missing-translations`,
`kotlin-coroutines`, `kotlin-multiplatform`, `ngit-pr`, `nip85-trusted-assertions`,
`relay-client`. Protocol skills (`nostr-expert`, `event-store-semantics`) live in the
quartz repo with the code they describe.

## Dependency Licensing

**MANDATORY whenever you introduce a new third-party dependency** — in *any*
module, whether you add it to `gradle/libs.versions.toml` or to a
module's `build.gradle.kts`: determine its license **before** wiring it in.
Amethyst ships under the **MIT** license, so a copyleft dependency linked into a
distributed artifact (APK, desktop binary) can force that artifact's
combined-work terms onto the whole project.

Verify against the dependency's actual `LICENSE`/`COPYING` file or its published
POM — **not from memory**. Then classify and act:

- **Permissive** (MIT, Apache-2.0, BSD, ISC, MPL-2.0, zlib, …) → **OK**,
  proceed.
- **LGPL, or GPL/EPL with a linking / Classpath exception** → **WARN.**
  Acceptable to link (the exception keeps our own code MIT), but call it out in
  your summary so the human knows. Confirm the exception actually exists in the
  LICENSE text — don't assume it does.
- **Stricter than LGPL** — GPL/AGPL **without** a linking exception, SSPL,
  proprietary/commercial-only, or anything where the linking-exception check is
  "no" → **STRONGLY WARN and STOP.** Do not add it silently. Surface it
  prominently and **require an explicit call-out in the PR description** so a
  maintainer makes the decision. Prefer a permissive alternative, a clean-room
  implementation, or dropping the feature.

(Example: TarsosDSP, GPLv3 with no exception, was removed from `amethyst` and
replaced with an in-house pitch shifter for exactly this reason.)

## Quartz

App modules declare the secp256k1 JNI variant they ship (`-jni-android`, `-jni-jvm`), at quartz's
version or ahead of it when a native-library fix can't wait for a quartz release. Quartz client
tests needing a socket relay (`KtorRelay`) live in `geode/src/test`.

## Strings

**MANDATORY: every new user-visible string goes in `commonsUI` Compose resources**,
`commonsUI/src/commonMain/composeResources/values/strings.xml` — **never** in
`amethyst/src/main/res/values/strings.xml`, even for an Android-only screen. A
screen cannot move to `commonsUI` (or be rendered by Desktop) while its labels
live in Android `res/`, and every key added there has to be migrated back out
later.

- Reference and read it as `compose-expert` says ("Strings come from `Res`"): `Res.string.x`
  with `stringRes(…)` in composition, `loadStringRes(…)` outside it, never `runBlocking`.
- A string with a count whose noun changes form (`%1$d wallet(s)`, a hardcoded
  `1 reply`) must be a `<plurals>`, never a `<string>` with an `(s)` hedge. No lint
  checks plurals in the commonsUI catalog, so this is on you. CLDR categories and
  anti-patterns: `amethyst/src/main/res/AGENTS.md` "Plural rules".
- **MANDATORY: translate every new or reworded English string into every existing
  locale** in the same change (each `values-*` of the catalog, each CLDR plural category):
  `find-missing-translations`, "New keys". Crowdin is retired; no one fills gaps later, and
  `tools/agent-hooks/missing_translations_check.py` fails a push or CI run that leaves one.
- Format arguments must be positional (`%1$s`, `%2$d`) — compose-resources does
  not format bare `%s`/`%d`.
- Escaping is not Android's: write `'` and `"` bare (no `\'`), and never wrap a
  value in quotes to keep its whitespace. `tools/agent-hooks/compose_escaping_check.py`
  checks this before a push.

The **only** strings that stay in Android `res/` are the ones a platform API
reads synchronously under a deadline, where a `suspend` read cannot run: a
foreground service's `startForeground` notification, a notification channel
created during service startup, PiP `RemoteAction`s, napplet capability labels
read in the sandbox process, and `AndroidManifest.xml` / `res/xml` references.
Most of those are *copies* of a key that also lives in `commonsUI`. See
`commons/plans/2026-09-22-strings-to-compose-resources.md` ("the
synchronous-platform tier"). If you think a new string belongs in that tier,
say why in the PR.

On iOS the permission prompts are the same case: English in `iosApp/xcode/project.yml`
(`NS…UsageDescription`), translations in `iosApp/xcode/Amethyst/<language>.lproj/InfoPlist.strings`.

To move keys that already landed in Android `res/`, use
`tools/strings-migrate/migrate.py <keys…>` (moves every locale byte-for-byte),
then repoint `R.string.x` → `Res.string.x`.

## Kotlin Style

- **Log through Quartz's `Log`** (`quartz/…/utils/Log.kt`), never `android.util.Log`.
  Interpolated messages use the lambda overload (`Log.d(TAG) { "…$x" }`) so they cost
  nothing below `Log.minLevel`; in a catch block pass the throwable
  (`Log.w(TAG, "…", e)`) instead of interpolating `${e.message}`.
- **Act on the `Boolean` from `File.delete()`, `mkdirs()`, `renameTo()` and
  `setExecutable()`/`setWritable()`**: they fail by returning `false`, not by throwing,
  and Sonar flags an ignored result (`kotlin:S899`). Throw if the step is required,
  else log: `if (!f.delete() && f.exists()) Log.w(TAG) { "could not delete $f" }`.
- **Never write fully-qualified class names inline in function bodies**: import the
  class and use its simple name (`Event`, not `com.vitorpamplona.quartz...Event`).
  The only exceptions are a genuine name collision (prefer `import ... as Alias`) or
  where the language requires it; comments, KDoc and string literals are exempt.
- **Hot paths keep raw arrays and the `fast*` operators.** In hot event/parse paths
  Quartz deliberately uses raw arrays (`TagArray = Array<Array<String>>`) and the
  inline `fast*` operators (`fastForEach`, `fastAny`, `fastFirstOrNull`, … in
  `nip01Core/core/TagArray.kt`), which allocate no iterator, list or lambda. Don't
  "modernize" them into stdlib calls; match the surrounding hot-path style.
- **No raw invisible or bidirectional Unicode characters in source files**: write them as
  `\uXXXX` escapes, test data included. `tools/agent-hooks/unicode_controls_check.py`
  enforces it before a push and says how to fix a hit.
- **Android platform calls** prefer the `androidx.core` KTX extension (`android-expert`).

## Git Workflow

- Commits: Conventional commits (`feat:`, `fix:`, etc.)
- Never use `--no-verify`
- The git pre-push hook (`.git-hooks/pre-push`) runs the tests, then Android lint
  (`:amethyst:lintPlayDebug`); compiler warnings fail it (`-PwarningsAsErrors=false`
  locally). With `PREPUSH_KMP_METADATA=1` it also compiles shared code like CI's
  `lint` job, catching JVM-only APIs in `commonMain`/`skikoMain`. It builds with two
  Gradle workers; `PREPUSH_MAX_WORKERS=5` is faster on a machine with memory to spare. Run
  `./gradlew installGitHook` once per clone: each worktree runs its own `.git-hooks/`. Before
  `ngit send` or any merge run `PREPUSH_KMP_METADATA=1 bash .git-hooks/pre-push` by
  hand. Merge only when the PR's CI is green. See the `ngit-pr` skill.
- Never open a PR (GitHub or nostr proposal) on your own. Open one only when
  the human you work for has reviewed the diff, tested the app by hand on a
  device, and asks you to. Until then, hand them the branch and a test plan.
  See `CONTRIBUTING-WITH-AI.md`. **Exception:** a translation-only PR (locale
  `strings.xml` / `InfoPlist.strings` files only) needs neither the review nor
  the device test: when your human asks for the translation fix, you may open
  it yourself ("Exception: translation-only PRs" there).
- Keep signers/key storage, release workflows/signing, and NIP interpretation
  changes within the maintainer-approved scope that `CONTRIBUTING-WITH-AI.md`
  describes.

### Remotes & pull requests

A PR can go out through GitHub (`gh`) or as a nostr proposal through the
git-over-nostr remote (`ngit`, reviewed on gitworkshop.dev). Remote names vary per
clone and a collaborator may have only one, so identify them by URL. Before
opening, revising or merging a PR by either path, use the **`ngit-pr`** skill: it
has the remote table, both command sets and the three-mains alignment gate the
nostr path depends on.

## Agent Configuration (Claude Code + Codex)

Both agents read the same rules, skills and checks. Keep it that way:

- **This file is the single source of rules.** Codex reads `AGENTS.md` directly;
  Claude Code reads `.claude/CLAUDE.md`, which imports it with `@../AGENTS.md` and
  adds only Claude-specific notes. A directory with its own guidance gets an
  `AGENTS.md`, plus a `CLAUDE.md` that is just `@AGENTS.md`. Never write a rule in a
  `CLAUDE.md`.
- **Skills are written once**, in `.claude/skills/<name>/`, and symlinked from
  `.agents/skills/<name>`. Never copy or fork a skill into `.agents/`.
- **A skill's `description` is how both agents decide to load it.** Keep the
  concrete class names, paths, commands and "NOT for …" scope it carries; a
  generic one-liner stops the skill from triggering. At most 300 characters (the
  check enforces it), strongest triggers (module, class or command names) first.
- **The skill list has a budget.** Codex shows the model at most 2% of the context
  window, or 8,000 characters when the window is unknown, of names, descriptions
  and paths, shared with the user's own skills; past that it shortens descriptions
  and then drops skills. So a skill must earn its place: repo-specific knowledge
  only, no textbook material, and a new topic goes into an existing skill's
  `references/` before it becomes a new skill.
- **Shared checks live in `tools/agent-hooks/`.** `.claude/settings.json` and
  `.codex/hooks.json` both run the same pre-push scripts there (spotless, orphaned
  translations, Compose escaping), and CI runs the same Python checks.
- `tools/agent-hooks/agent_config_check.py` enforces the above (symlinks, imports,
  descriptions, their combined size, and that every path a skill cites exists; a
  `quartz/…` path is checked against `../quartz` when that checkout exists).
  It runs before every push and in CI.
