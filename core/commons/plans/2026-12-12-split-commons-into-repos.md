# Split `commons` and `commonsUI` into repos

Status: modules first, repos later. The first cut is in (see "First cut: results"): the
feature extension points, `:commonsBase`, and chess as `:features:chess` + `:features:chessUI`.
The second cut moved five more features into module pairs (see "Second cut: five features in
parallel"): git, workouts, marketplace, calendars, geocaches.
The third cut moved six more and a leaf (see "Third cut: six features and the avatars leaf"):
music, podcasts, communities, nests UI, buzz, drss, and `:commonsBase` / `:avatarsUI` below the core.
Written 2026-12-12. The numbers in the sections after the results were measured before the cut,
with the scripts in "How the numbers were taken".

## Goal

`commons` (337k lines of main code, 160k of tests) and `commonsUI` (462k main, 28k tests) become
a set of repos, each with its own `AGENTS.md`, CI and Magpie releases, like quartz and the MLS
bindings did. Each repo builds and tests on its own. The app repo keeps only the shims
(`amethyst`, `desktopApp`, `iosApp`), `cli` and the app-level wiring, consuming everything else
through `gradle/magpie.lock` and a `-P<name>Dir` switch for local checkouts.

What "done" means:

1. No repo depends on the app repo, and the repos form a DAG: no cycles between them.
2. Every repo builds and tests for Android, JVM and iOS in its own CI.
3. The app repo builds with no `-P…Dir`, from released artifacts only.
4. The string catalog, the icon font and the agent checks work in every repo that has strings
   or icons.

## First cut: results

Modules before repos: each step below is an in-repo Gradle module with the same packages, so no
import changed. What went in:

- **Extension points**, so the core never imports a feature: `AmethystFeature`
  (`core/commons/features/`: relay data sources, feeds), `AmethystUiFeature` (`core/commonsUI/ui/features/`:
  nav destinations, bottom-bar preloaders, note cards through `NoteKindRenderers.noteCard<T>`), and
  `:features:all`, which each app depends on and installs at start-up (`AllFeatures.install()`).
- **`:features:chess`** (engine, lobby filters, assemblers, 75 tests) and **`:features:chessUI`**
  (lobby and game screens, the seven chess note cards, 71 strings in every locale they had, its
  own `Res`). `kchesslib` left `commons`. What stays in the core: `Route.Chess`/`ChessGame`,
  `NavBarItem.CHESS`, `Account.liveChessFollowLists`, `JesterEnding`, `AbandonedChessGames`
  (core routes and filters read them).
- **`:commonsBase`**: `util` (all expect/actuals), `notices` (sealed, so whole), `defaults`,
  `domain`, `storage`, `emojicoder`, 140 files and 115 tests. `commons` depends on it with `api`.
- **Guardrails**: `package_cycle_check.py` (pre-push, CI), the string checks and the
  translation skill now see `features/*` catalogs.

Builds: Android (`:amethyst:compilePlayDebugKotlin`), Desktop and iOS
(`:iosApp:compileKotlinIosSimulatorArm64`) compile. Tests pass: `commonsBase` 115, `feature:chess`
75, `commons` 6,596 (together the 6,786 `commons` had before), `commonsUI`, `desktopApp`, `cli`.
The desktop app, run headless, opens the chess lobby, loads open games from relays with their
cards and opens a game, with no exception in the log.

**Incremental desktop compile** (`:desktopApp:compileKotlin`, one probe function appended to one
file, from a settled build, same container, 1 worker):

| Change | Before | After | Compile tasks that ran after |
|---|---|---|---|
| chess logic, ABI (`ChessEngine.kt`) | 134 s | 6 s | chess, chessUI, all, desktopApp |
| chess UI, body only (`ChessBoard.kt`) | 292 s | 8 s | chessUI, all, desktopApp |
| chess UI, ABI (`ChessBoard.kt`) | 268 s | 8 s | chessUI, all, desktopApp |
| `util`, ABI (`CountFormat.kt`) | 141 s | 16 s | every module, each with almost nothing to recompile |
| core model, ABI (`Note.kt`) | 403 s | 411 s | every module |

**Tests a chess change reruns:** before, all of `commons:jvmTest` (6,786 tests, 329 s); after,
`feature:chess:jvmTest` (75 tests, under 1 s of test time).

**The package cycle:** `commons`' largest import cycle went from 76 packages (294k lines) to 70
(285k); `commonsUI`'s from 147 to 146. The baseline file holds the new numbers.

**Verdict.** Better, where the code left the two big modules: an edit there costs seconds instead
of minutes, since Kotlin's incremental compile pays a fixed cost of about two minutes (`commons`)
or four to five (`commonsUI`) whenever a file *inside* the module changes, and almost nothing
when only a dependency's ABI changes. An edit inside the core costs the same as before (`Note.kt`:
403 s vs 411 s), so the gain grows only as more code moves out: every feature extracted takes its
edits out of the slow path, and Phase 2 is what lets the core itself shrink. Not measured: a cold
build (the same code compiles, so no change is expected with one worker; more modules can only
help Gradle's parallelism on a machine with more), and Android incremental builds.

What the chess cut taught for the next features: feeds and data sources move cleanly through the
registries; note cards need `NoteRowArgs` (the row's parameters) and nothing else; strings move key
by key in every locale, byte for byte; the core's `NoteComposeKindCoverageTest` now also scans
`features/**` for `noteCard<T>`. The leftovers in the core (routes, nav item, account follow list)
are the Phase-2 work: a route registry and an account-feature registry.

## Second cut: five features in parallel

Five agents each extracted one feature from c95a12d1, on its own branch and worktree, sharing one
build lock; the branches were then merged one by one. Every pair builds for Android, Desktop and
iOS, its tests pass with counts that add up to the ones before, and the desktop app, run
headless, shows its screens and cards with data from relays.

| Feature | Moved | Tests now in the feature | Strings | Body edit in one of its screens | New hooks |
|---|---|---|---|---|---|
| git (NIP-34) | 135 files, 21.9k main lines | 84 + 18 | 359 | 293 s → 14 s | `dataSources(…, scope)`, `editsObserverFor`, `threadParts`, `rememberProfileTabs`, `composeNotification`, `replyContextFor` |
| workouts / fitness | 34 files, 5.6k | 61 + 1 | 140 | 294 s → 28 s | none |
| marketplace (NIP-99) | 21 files, 4.4k | 13 + 4 | 83 | 277 s → 23 s | `FeatureKindSlots` (thread header, thread page, Discover card), `DiscoverTabButton` |
| calendars (NIP-52) | 65 files, 9.7k | 43 + 0 | 98 | 293 s → 11 s | none |
| geocaches | 47 files, 7.4k | 4 + 4 | 125 | 291 s → 8 s | `GeohashFeedHeader` |

"Body edit" is one private function appended to a file of the feature's UI, timed as
`:desktopApp:compileKotlin` from a settled build; before, the file was in `commonsUI`. The UI
numbers match chess's: an edit in a feature costs seconds, because only the feature, `feature:all`
and the app recompile. Two features needed no new hook, the other three added nine between them,
each at the end of `AmethystUiFeature` / `AmethystFeature` with a no-op default.

**The package cycle:** `commons`' largest component went from 70 packages (285k lines) to 62
(274k); `commonsUI`'s from 146 (436k) to 137 (402k). The baseline holds the new numbers.

**What each feature left in the core** is the same list five times, and it is Phase 2's work:
its `Route.*` entries, its `NavBarItem`, `Account.live<X>FollowLists` and
`AccountSettings.default<X>FollowList`, its kinds in `EventCache`, `KindRegistry` and
`RenderableKinds`, and its `RememberForeverStates` keys. A route registry and an account-feature
registry would let all of it go with the feature.

**Gaps the cut found:**

- Nothing ran the moved tests. The pre-push hook and CI named only `:commons:jvmTest` and
  `:commonsUI:jvmTest`, so `commonsBase`'s and every feature's tests (chess's since the first cut)
  ran nowhere. Both lists now name every module's `jvmTest`, `verifyKmpPurity` and metadata
  compile, and `split_module_gates_check.py` fails when one is missing.
- Shared helpers used by both a feature and the core had to move down first: `StatusPill`,
  `LocalThreadRoot`, `formatLongDate`, the RSVP fold, `CatalogVisibility`, a few `internal`
  helpers made public. Each is a small file in the core.
- Strings move key by key: a key that a core screen also reads stays in `commonsUI` (12 for git, 21
  for calendars, 13 for marketplace).
- In parallel, the cost is the build lock, not the merges: each agent spent about 3.5 hours, most of
  it waiting for the lock in a 15 GB, 4-CPU container. The merges were mechanical (each side
  deleted its own lines next to the other's). More cores or one machine per agent would let the
  rest of Phase 3 go faster.

## Third cut: six features and the avatars leaf

Music and podcasts were extracted on this branch, one after the other; four agents extracted
communities with nests UI, drss, buzz and the avatars leaf in parallel, on worktrees branched from
46e6a540; the branches were merged one by one onto music and podcasts. The merged tree builds for
Android, Desktop and iOS, and the desktop app, run headless with a read-only `npub`, shows Music,
Playlists, Podcasts, Episodes, a podcast's show page and the new-track composer with data from
relays and no exceptions in the log.

| Module pair | Main lines (headless + UI) | Tests in the module | Strings moved | Body edit in one of its screens | New hooks |
|---|---|---|---|---|---|
| music | 1.3k + 4.3k | 14 | 50 | 22 s | `FeatureFeeds.hideReported` |
| podcasts | 1.9k + 4.4k | 16 | 91 | 15 s | none |
| communities (NIP-72) | 1.0k + 2.5k | 0 + 7 | 47 | 24 s | `ReplyComposerSubscription` |
| nests UI | 4.3k + 9.9k | 63 | 122 | 26 s | none |
| buzz | 1.6k + 8.0k | 4 + 2 | 337 | 22 s | none |
| drss | 0.5k + 3.9k | 13 | 126 | 13 s | `LongFormExtras` |
| avatars leaf (`:commonsBase`, `:avatarsUI`) | 3.6k + 7.4k | 59 | none | no screens | none |

"Body edit" is timed as in the second cut; the same edit in `commonsUI` cost 277 to 294 s there.

**The package cycle:** `commons`' largest component went from 63 packages (293k lines, after the
upstream merge) to 60 (285k); `commonsUI`'s from 138 (420k) to 132 (387k). The baseline holds the
new numbers. About 54k lines of main code left the two core modules.

**What the cut taught:**

- Music and podcasts are two pairs, not one. Their only shared code was the cover and upload
  widgets, which moved to `ui.components` first; nothing else crosses between them.
- A note card that every feed shows stays in the core even when the feature's screens move: the
  podcast episode and show cards, chapters, transcripts and value splits sit with the shared
  player and `NotePlatform` on all three shims; `MusicTrackCover` with the audio-first player; the
  nests lobby card with the live-activity chat; buzz's labels with the chat and profile screens.
  Moving them is a later step, once the player and the chat expose slots.
- Nests took `:nestsClient` with it: `commons` and `commonsUI` no longer depend on it, so the QUIC
  and MoQ stack reaches the apps only through `feature:all`.
- What each feature left behind is again Phase 2's list (routes, nav items, `Account` fields such
  as `Account.drss` and `model.buzz`, follow lists, kinds in `EventCache`), plus helpers made
  public for the feature (`relayGroupChannelOf`, `captionIn`, `openAppSettings`).
- The four agents' branches were based on a worktree created from `main`, not this branch; each
  reset itself onto 46e6a540 before starting, so their commits merged cleanly. Every conflict was
  a list union, imports both sides had dropped, or two hooks appended at the end of
  `AmethystUiFeature`; the single-line `jvm-tests` and purity lists in CI conflict every time and
  would merge cleanly as one task per line.
- The build lock is still the cost: five builders shared one 4-CPU container, and each agent
  spent about 4.8 hours, mostly waiting.

## Regroup: six domains and folders by role

Twelve feature pairs and a headless `avatars` leaf were more modules than the code needs. Commits
since 2026-09-25 touch each feature 18 to 121 times (`avatars` 6). Meanwhile 51 Gradle projects
doubled the configuration time without the configuration cache: 2.4 to 2.6 s on `main` with 22
projects, against 5.2 to 6.3 s here. So the regroup merges the pairs that share a domain:

| Pair | Holds | Former pairs |
|---|---|---|
| `features:git` | NIP-34 repositories, patches, issues | git |
| `features:chess` | Jester games | chess |
| `features:audio` | Music, podcasts, decentralized RSS | music, podcasts, drss |
| `features:nests` | NIP-53 audio rooms, over `:nestsClient` | nests |
| `features:groups` | NIP-72 communities, buzz, marketplace | communities, buzz, marketplace |
| `features:activity` | Calendars, geocaches, workouts | calendars, geocaches, workouts |

Each merged pair keeps one `*Feature` object per former pair, so `AllFeatures.install()` and the
registries are unchanged. Each pair has one string catalog: the members' catalogs were
concatenated per locale, with no key in two of them. The pair's `Res` is
`com.vitorpamplona.amethyst.features.<pair>.resources` (Kotlin aliases `AudioRes`, `GroupsRes`,
`ActivityRes`). `avatars` folded into `:commonsBase`, which every module already reached through
`commons`: it had no consumer of its own and no edge to `commonsBase`. The Compose half,
`:avatarsUI`, stays.

The folders now group modules by role: `apps/`, `core/`, `features/`, `clients/` and `bench/`.
Packages are unchanged. Outside `features/`, Gradle paths keep their short form (`:commons`,
`:amethyst`), because `settings.gradle.kts` sets each `projectDir`; the assistant and coding-agent
modules became `:features:assistant`, `:features:codingAgents` and their UI halves. Every path
in hooks, CI, scripts, skills and docs moved with them: files rooted at the repository directly,
and `../` paths in moved files by resolving them against the file's old folder.
`AndroidAppTargets` (the coding agents' device runner) now follows `projectDir` lines, and
`AmethystCheckout` also accepts `apps/desktopApp`.

Outside this repo, anything that names a module folder must change with it. The F-Droid recipe's
`subdir: amethyst` becomes `apps/amethyst`, and Flathub's manifest copies
`apps/desktopApp/build/...`.

## The finding that decides the order: one big cycle

A repo split needs an acyclic module graph, and the package graph inside `commons` is not one.

- **One strongly connected component holds 76 of `commons`' ~120 top-level packages and
  307,750 of its 337k main lines.** `model` (98k), `relayClient` (44k), `service` (25k),
  `viewmodels`, `feeds`, `actions`, `notices`, `relays`, `account`, `util` and nearly every
  feature package (`cashu`, `wot`, `tor`, `napplet`, `frontpage`, `nip34Git`, `nip64Chess`,
  `richtext`, …) all reach each other.
- **Only 14 packages, 6,519 lines, never reach `model`:** `sno`, `blurhash`, `privacylock`,
  `onchain`, `qrcode`, `drss`, `cyberspace`, `relayManagement`, `defaults`, `clink`, `kanban`,
  `nip53LiveActivities`, `playback`, `walletScrutiny`.
- The cycle is held by **back-edges from the core into the features**, not only the expected
  feature→core edges. The largest:

  | From the core | Into | Imports |
  |---|---|---|
  | `model` | `util` | 141 |
  | `relayClient` | `util` / `relayauth` / `defaults` | 38 / 27 / 13 |
  | `model` | `cashu` | 24 |
  | `model` | `connectedApps` | 15 |
  | `service` | `tor` | 10 |
  | `model` | `cordn` / `wot` / `relayauth` | 9 / 8 / 7 |
  | `viewmodels` | `wot` / `discover` / `geocaches` / `home` / `polls` | 9 / 7 / 4 / 4 / 4 |
  | `account` | `marmot` / `domain` / `localSigner` / `cashu` / `keystorage` | 7 / 7 / 5 / 4 / 4 |
  | `model` | `richtext` / `search` / `onchain` / `tor` / `browser` / `audio` / `dvms` | 6 / 6 / 5 / 4 / 3 / 3 / 3 |

  And some small edges let leaves back into the core: `util` → `notices` (4) and `model` (1),
  `tor` → `account.AccountCacheState` and `model.Account`, `cashu` → `notices` and
  `relayClient.subscriptions.SubPurpose`, `content` → `model.ImmutableListOfLists`.

`commonsUI` has the same shape in UI terms:

- **`ui.note` (92,660 lines) is the hub.** Almost every screen imports it, and it imports
  `model` 630 times.
- **`ui.navigation` imports 66 screen packages.** The nav host knows every screen by name, so no
  screen can leave without taking the nav host with it.
- **One string catalog**: 9,845 `<string>` and 442 `<plurals>`, × 41 locales, generated as one
  `Res` in `com.vitorpamplona.amethyst.commons.resources`. Every screen imports it, and the
  shims import it 678 times.

So **the work is first a modularization, and only then a repo move.** Copying today's packages
into repos would give repos that depend on each other in a circle, which Gradle cannot resolve
and Magpie cannot release in order.

## Is a repo the right unit? The lockstep cost

In the last week of history (Dec 5–12; this clone is shallow), 78 commits touched `commons`:

- 45 (58%) also touched `commonsUI`;
- 32 (41%) also touched a shim or another consumer (`amethyst`, `desktopApp`, `iosApp`, `cli`,
  `assistant`, `codingAgents`, `nappletHost`).

Each of those becomes a release plus a version bump when the two sides live in different repos.
A feature such as Hidden Words Lists, which touched quartz, `commons`, `commonsUI` and `amy` at
once, would span four repos instead of two.

Most of what the split buys does not need separate repos: incremental compile avoidance,
ownership, smaller units for review and for agents, and an enforced layering. Separate Gradle
modules in this repo give all of that. **Separate repos add two things only: independent release
cycles, and consumers outside Amethyst.**

The rule this plan applies, the same one AGENTS.md uses for the protocol libraries:

> A piece of `commons`/`commonsUI` gets its own repo when **another client would use it**
> (amy counts only for code that is not Amethyst's account and feed model), **or** when it is
> stable enough that it changes with the app in fewer than ~10% of commits, measured over 30
> days of history. Everything else becomes a Gradle module in this repo.

Phases 1–4 are the modularization that any split needs. Phase 5 moves the modules that pass the
gate into repos. It is a decision per module, not one for all of them.

## Target layout

```
Libraries (own repos, Magpie)          ── no Account, no LocalCache ──
  quartz  (+ absorbs the protocol leaves: NIP-86 relay management, CLINK offers,
           NIP-53 top-zappers aggregator, on-chain zap splitter, kanban board codec)
  nests-kmp      ← nestsClient (MoQ audio rooms)
  cashu-kmp      ← cashu/, CashuWalletOps, the mint client (NIP-60/61 events stay in quartz)
  content-kmp    ← richtext, content, rendering, emojicoder, unicodeEmoji, preview
  avatars-kmp    ← blurhash, thumbhash, base64Image, robohash, sno
  napplet-kmp    ← napplet host protocol (NIP-5D broker, NAP-* handlers), connectedApps' protocol half
  tor-kmp        ← TorManager, TorSettings, the routing policy

amethyst-core (repo or module group; Phase 5 decides)
  :core-base     util, notices, defaults, domain, storage, the HTTP role port,
                 ImmutableListOfLists, SubPurpose/ExplainedFilter (no model)
  :core-model    model, LocalCache/EventCache, account, keystorage, localSigner
  :core-relay    relayClient, relays, relayauth
  :core-feeds    feeds, actions, viewmodels base (BaseAccountViewModel), state, settings
  :core-ui       theme, components, icons + icon font, layouts, stringRes,
                 the shared strings (Res)
  :core-note     ui.note, ui.feeds, ui.actions: the note card and its renderers

Features (module pairs: :feature-x headless + :feature-x-ui; in the app repo by default)
  git (nip34Git, gitRepo, gitDashboard, gitRepositories)  chess (nip64Chess)
  wallet (wallet, paymentTargets, bolt12Offers, onchain UI)  chats (chats, publicChats)
  marmot / cordn groups  nests UI  calendars  geocaches  podcasts / music / drss
  workouts / fitness  marketplace (nip15, nip99, products)  frontpage / routstr / agents
  buzz  wot  discover / followPacks / communities  browser / napplet UI  devtools  …

App repo (amethyst)
  :app-shell     ui.navigation (nav host, bar / rail / drawer), the screen registry,
                 the service graph builder
  amethyst, desktopApp, iosApp, nappletHost, cli, assistant*, codingAgents*, …
```

Dependencies only point down: libraries ← core-base ← core-model ← core-relay ← core-feeds ←
features ← app-shell ← shims. `core-ui` and `core-note` sit beside `core-feeds` on the UI side.

## Phases

### Phase 0: guardrails (small)

1. **A package-cycle ratchet.** Add `tools/agent-hooks/package_cycle_check.py`: compute the
   strongly connected components of `commons` and `commonsUI` from imports, as the scripts below
   do, and fail when the largest one grows in packages or lines over a baseline file. Each later
   phase lowers the baseline. Run it before a push and in CI's `lint` job, like the other checks.
2. **Clear desktop-only dependencies out of `core/commons/jvmMain`.** It carries `java-keyring`,
   `dbus-java`, the Nucleus notification shims, `thumbnailator`, `commons-imaging` and `apksig`
   (for `amy releases publish`). Move each behind the port it already implements, with the
   actual in `desktopApp` or `cli`. Otherwise every repo extracted from `commons` inherits a
   desktop's OS libraries.
3. **Publish `nestsClient`.** `commons` depends on `project(":nestsClient")` with `api`, so
   `commons` cannot leave the repo before it. Move it to `nests-kmp` first (it already has its
   own plans, 18.7k lines of tests and only quic-kmp below it). This is the one Phase-5 move
   worth doing early.

### Phase 1: extract the leaves (medium)

Each leaf first becomes an in-repo KMP module with the same packages (the
`2026-09-12-commons-ui-split.md` method: `git mv`, no import changes), then a repo in Phase 5.

1. **`:core-base`.** `util`, `notices`, `defaults`, `domain`, `storage`, the
   `IRoleBasedHttpClientBuilder` port, `ImmutableListOfLists` / `EmptyTagList`, and
   `SubPurpose` / `ExplainedFilter`. First cut its 5 edges into the core: `util` →
   `notices` stays inside the module, and `util` → `model.ImmutableListOfLists` moves with the
   class. Every other leaf needs this module, so it comes first.
2. **Leaves that are already free:** the 14 packages above. Their protocol pieces go to quartz
   (`relayManagement`'s NIP-86 executor, `clink`, `onchain`'s zap splitter,
   `nip53LiveActivities`' aggregator, `kanban`'s board codec, `walletScrutiny`'s verdict) by the
   existing "what goes where" rule. The avatar generators (`sno`, `blurhash`, plus
   `core/commonsUI/robohash`, 7.4k lines with no commons imports) start `:commonsBase`. App features
   (`privacylock`, `drss`, `playback`, `decentralizedLists`, `cyberspace`) become feature
   modules in Phase 3.
3. **Leaves that need ≤3 edges cut:**
   - `tor`: replace `account.AccountCacheState` and `model.Account` with a
     `TorAccountPolicy` interface the account implements; replace `DualHttpClientManager` with
     the HTTP role port.
   - `cashu`: move `CashuMeltNotice`, `CashuMeltOutcome` and `NutzapNotice` into the module.
     They are cashu's own types, which `notices` re-exports.
   - `content` / `richtext` / `rendering` / `preview` / `emojicoder` / `unicodeEmoji`: their
     edges are `ImmutableListOfLists` (now in core-base), `actions.ConcordActions`,
     `BlossomAuthorHints`, `CaptionTrack`, `EmojiPackState.EmojiMedia` and the HTTP port. Pass
     the four app types in as interfaces. This is the `content-kmp` the 2026-11-25
     content-parsing plan already wants for amy and iOS. Do the two plans together.
   - `moderation`, `nipACWebRtcCalls`, `keystorage`, `localSigner`, `mavenReleases`,
     `relayauth`: two or three imports each, all of `Note`, `Account` or `LocalCache`. Pass the
     data in, or depend on a narrow interface in core-base.

Exit: the largest component no longer holds any of these packages, and the ratchet baseline is
lowered.

### Phase 2: cut the core → feature back-edges (large; the real work)

This phase breaks the 300k-line cycle. Most of it is in `Account` (5,451 lines),
`AccountSettings` (2,319), `EventCache` (5,148) and `BaseAccountViewModel` (3,621), so it also
shrinks the four largest headless files.

1. **An account-feature registry.** `Account` holds per-feature state today: the Cashu wallet,
   Marmot and cordn groups, WoT, connected apps, search history, browser state. Introduce
   `AccountFeature` (a lifecycle with `attach(account)`, `onEvent`, `close`) and a typed
   registry on `Account` (`account.feature<CashuWalletState>()`). Each feature module
   contributes its feature through a `FeatureModule` list that the app shell assembles, so
   `Account` stops importing them. Move one feature per PR, starting with the ones with the
   fewest call sites: `dvms`, `browser`, `audio`, `search`, `onchain`, then `wot`, `cordn`,
   `connectedApps`, `cashu`, `marmot`.
2. **The same for `EventCache` / `LocalCache` consumers.** Feature-specific indexes on the
   cache (git repositories, chess games, calendars, geocaches) become `CacheIndex`
   contributions registered by their feature, not fields of `EventCache`.
3. **`viewmodels` → features.** `BaseAccountViewModel` reaches into `wot`, `discover`,
   `geocaches`, `home` and `polls`. Move each of those calls into its feature's own ViewModel,
   or behind a contributed interface.
4. **`relayClient` → `relayauth`, `chats`, `search`, `tor`.** The filter assemblers for chats
   and search move to their features. `relayauth` and the Tor routing come in as core-base
   ports.
5. **`model` → `richtext` / `actions.ConcordActions`.** The parsed-content cache on `Note`
   becomes a `content-kmp` type stored on the note, not one `model` builds itself.

Exit: `core-model`, `core-relay` and `core-feeds` compile as modules that no feature module is
needed for. The ratchet's largest component is the core (~200k lines) alone.

### Phase 3: feature verticals (large, but parallel and mechanical once Phase 2 is done)

Each feature becomes a headless module plus a UI module, for example
`:feature-git` (`nip34Git`, `gitRepo`, `gitDashboard`, `gitRepositories`: 5.4k lines) plus
`:feature-git-ui` (`core/commonsUI/nip34Git` and `ui.screen.loggedIn.gitRepo`: 9.3k lines). Start
with the most self-contained, measured by imports out of the feature: chess, git, workouts /
fitness, marketplace, calendars, geocaches, podcasts / music / drss, then wallet, buzz, nests,
napplet / browser, frontpage / routstr / agents, chats last (47.9k UI lines, 244 imports of
`ui.note`).

Each feature module brings:

- its own `composeResources` with its strings, in all 41 locales (see "Strings" below);
- its routes and `INav` entries, contributed to the shell (see Phase 4.2);
- its tests, moved out of `core/commons/jvmTest` and `commonsUI` with it.

### Phase 4: split `commonsUI` (large)

1. **`:core-ui` and `:core-note`.** `ui.theme`, `ui.components`, `icons` (plus the icon font
   and `icon_font_check.py`'s path), `ui.layouts` and `stringRes` go to `:core-ui`. `ui.note`
   (92.7k lines), `ui.feeds` and `ui.actions` go to `:core-note`. `ui.note` then still imports
   `model` 630 times, which is fine: it is a core module on top of `core-model`.
2. **Invert navigation.** Instead of `ui.navigation` importing 66 screen packages, each
   feature-UI module exposes a `ScreenContributions` (its `Route` subtypes and their entries in
   the destination table that `NavigationHost`'s `entryProvider` reads through
   `destinations.entryFor`). `:app-shell` concatenates the contributions into that one table. The routes themselves (`model.navigation.Route`) are already in
   `commons`. Each feature keeps its own `Route` subtypes, and core keeps only the routes that
   core screens own.
3. **Settings, relays, profile, home, notifications** are the core-adjacent screens. Decide per
   screen whether it is a feature (most of settings is) or the shell.

### Phase 5: repo moves, each behind the gate

For each candidate, in this order: `nests-kmp` (Phase 0), `avatars-kmp`, `content-kmp`,
`cashu-kmp`, `tor-kmp`, `napplet-kmp`. Then, only if it passes the gate, `amethyst-core` (the
six core modules together, one repo). Feature modules stay in the app repo unless one gets an
outside consumer.

Each move follows the steps quartz, marmot-kmp and kiko-kmp already took:

1. `git filter-repo --path <module>/ --path <plans>/` into a new repo under `vitorpamplona/`,
   so history and blame survive.
2. Give the repo its own `AGENTS.md` (+ `CLAUDE.md` = `@AGENTS.md`), CI for Android / JVM /
   iOS, the Magpie release workflow signed with the `releases` key, and a Magpie group
   `com.vitorpamplona.<name>`.
3. Here: add `magpie { group(…) }` in `settings.gradle.kts`, the `-P<name>Dir` `includeBuild`
   substitution block, a `libs.versions.toml` entry, and the AGENTS.md "Libraries" row. Commit
   the `magpie.lock` change with the version bump.
4. Keep the packages (`com.vitorpamplona.amethyst.commons.*`) on the first release, so no
   import changes anywhere. Rename later, in its own change, if wanted.

**Gate for `amethyst-core`.** Over 30 days of history after Phase 4, fewer than 10% of the
commits that touch the core modules also touch a feature or shim, *or* a second app is built on
it. If neither holds, the core stays here as modules. Moving it would turn ~40% of commits
into release-and-bump round trips for no outside consumer.

## Strings across modules and repos

Compose resources generate one `Res` per module, so the single catalog must be split.

- **The rule:** a string lives in the lowest module that uses it. Shared words (OK, Cancel,
  Retry, the note actions) stay in `:core-ui`. Each feature's own strings move with the feature.
  Write `tools/strings-migrate/split_catalog.py` (on top of `migrate.py`, which already moves
  keys across every locale byte for byte) to move keys by usage: one key used by one module
  goes there, a key used by two goes down to their common base.
- **`Res` package per module:** `…commons.resources` stays for `:core-ui`; features use
  `…commons.<feature>.resources`. Shim imports of moved keys change. 678 imports today, mostly
  in screens still in `apps/amethyst/` that will have moved by then.
- **The checks.** `compose_escaping_check.py`, `orphan_strings_check.py` and
  `locale_layout_check.py` already glob `*/src/*/composeResources`, so new modules in this repo
  are covered. `plural_candidates_check.py` and the `find-missing-translations` skill name
  `core/commonsUI/src/commonMain/composeResources` directly: make them take every catalog they find.
  For other repos, publish `tools/agent-hooks` as a small shared repo (or a vendored copy with a
  version line that `agent_config_check.py` compares), so every repo runs the same checks.
- **Translations stay complete:** every module's catalog has all 41 locales. A new locale is
  added to every catalog at once, with a check that compares their locale lists.

## What else moves with the code

- **Skills and docs.** `agent_config_check.py` fails when a path cited by a skill does not
  exist, so each move updates `account-state`, `relay-client`, `compose-expert`,
  `kotlin-multiplatform` and the two `ARCHITECTURE.md` files in the same change. A skill whose
  subject leaves (for example `relay-client`) moves to the new repo, as `nostr-expert` did.
- **`verifyKmpPurity`** (`gradle/kmp-purity.gradle.kts`) is applied per module. Copy it into
  each repo's build logic.
- **Tests.** `core/commons/jvmTest` runs ~550 classes in two forks. Each test moves with the code it
  tests. Tests that need a socket relay stay where `geode` is (this repo), as quartz's do.
- **The iOS purity of `jvmAndroid`** (the iOS plan's A0 ratchet) applies per module.
- **`codingAgents`, `assistant`, `nappletHost`, `cli`** depend on `:commons` / `:commonsUI`
  with `api`. Each moves to the narrowest modules it uses. `cli` must not pick up any UI module
  (today's rule).

## Risks

- **Phase 2 touches `Account`, the object everything uses**, while feature work continues.
  Land it as one feature per PR, each with the ratchet lowered, never as a long-lived branch.
- **Compose stability.** `commons` applies the Compose compiler only so that unannotated
  classes get `@StabilityInferred`. Removing it turned 20→28 / 33→65 / 90→149 composable
  parameters unstable. Every new headless module must apply it too, or recomposition costs go
  up silently.
- **Magpie release overhead per repo**, and the three-mains alignment gate (`ngit-pr`)
  multiplied by the number of repos. Keep the repo count small: this plan proposes six library
  repos, plus core only if it passes the gate.
- **The two-process rule** (`:napplet`) applies to whatever moves into `napplet-kmp`: code
  reachable from the sandbox process must stay free of `Amethyst.instance` and app singletons.

## Order and size

| Phase | Size | Depends on |
|---|---|---|
| 0 Guardrails, jvmMain cleanup, `nests-kmp` | S–M | — |
| 1 `:core-base` + leaves | M | 0 |
| 2 Cut the core → feature edges | L | 1 |
| 3 Feature verticals | L (parallel) | 2 |
| 4 `commonsUI` split, navigation inversion, strings | L | 2, partly 3 |
| 5 Repo moves behind the gate | S each | 1 (leaves), 4 (core) |

Phases 0–1 and the leaf repos in Phase 5 pay off early and on their own. Phases 2–4 also pay
off without any repo move: smaller modules, faster incremental builds, and the four largest
headless files cut down.

## How the numbers were taken

Package graph: every `import com.vitorpamplona.amethyst.commons.<pkg>` in the main source sets
(any `src/*Main*`, tests excluded), grouped by the first package segment under `commons` (for
`commonsUI`, `ui.screen.loggedIn.<x>` and `ui.<x>`). The components come from Tarjan's algorithm
over that graph. Lines are `\n` counts of `.kt` files. Lockstep: `git log --name-only` over the
clone's history (2026-12-05 to 2026-12-12; the clone is shallow), counting commits that touch
`core/commons/` together with `core/commonsUI/` or a consumer module. Re-measure over a longer history
before Phase 5's gate.
