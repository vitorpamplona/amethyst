---
title: "Android, iOS and amy: action parity and shared code"
type: review
status: findings; nothing fixed yet
date: 2026-12-22
owner: commons
consumers: cli, commons, commonsUI, iosApp, amethyst
parent: 2026-12-04-ios-parity-review.md
---

# Android, iOS and amy: action parity and shared code (2026-12-22)

A code read of every user action across the three front ends, done as six parallel reviews:
social core, messaging, payments, foundations (account, signers, relays, service graph),
long-tail content types, and the shared-code structure. Nothing was built or run. Findings
marked **(checked)** were re-read end to end while writing this; the rest cite where the
reviewer saw them. Paths: `C/` = `commons/src/commonMain/kotlin/com/vitorpamplona/amethyst/commons/`,
`CUI/` = the same under `commonsUI`, `CLI/` = `cli/src/main/kotlin/com/vitorpamplona/amethyst/cli/`.

Goal from the maintainer: the same features and feature details on all three, and amy exists to
test Amethyst without an app, so the more of the code path the three share, the better.

## Verdict

**Android and iOS are at parity for actions.** Both render the `commonsUI` screens on one
`AccountViewModel` (83 lines) over the headless `BaseAccountViewModel` (3.7k lines) and `Account`
(5.7k lines). No social, messaging or payment action is Android-only or iOS-only. iOS withdraws
`SoftwareApps`, `ScheduledPosts` and `UserSettings` on purpose and lacks `MyFitness` and
`NewHlsVideo`; its remaining gaps are lifecycle and platform wiring (§4).

**amy is not on the app's code path.** It never builds an `Account`, `LocalCache`,
`AccountSettings` or `AccountSessionManager` (grep of `CLI/` finds them only in KDoc).
`CLI/Context.kt` (1.4k lines) is a fourth service graph: a bare `NostrClient`, an `IEventStore`,
a per-run `OneShotNoteCache`, its own relay-set functions, its own NIP-42 policy and its own
`publish()`. amy shares the bottom layer (quartz builders, the stateless `C/actions/*`,
`ReactionAction`, `RepostAction`, `BroadcastRelayPlanner`, the one-shot loaders, Concord
builders, `MarmotManager`, cordn-kmp). It does not share the layer that holds policy: read the
latest list, merge, choose relays, apply PoW, check, echo locally, track delivery. Eleven cli
comments say "mirrors …" the app; each is a hand copy, and several have drifted (§2).

A real headless `Account` already compiles on the JVM:
`commons/src/jvmTest/.../muteSets/MuteSetScreenHarness.kt` and
`notifications/dal/NotificationFeedFutureEventTest.kt` build one. The cost of building one per
amy command is not measured.

Size (main source sets, `.kt`): commons 354k LOC, commonsUI 480k, amethyst 70k, iosApp 18k,
desktopApp 38k, cli 47k. 95 of cli's 182 files import commons; 24 call quartz `*Event.build(`
directly (84 sites), 35 call `signer.sign`, 8 run their own subscribe loops.

## 1. Structural causes

| # | Cause | Evidence | Effect |
|---|---|---|---|
| S1 | amy has no `Account` | `CLI/Context.kt`; no `Account`/`LocalCache` import in `CLI/` | Every policy in `Account`, `AccountZapActions`, `AccountMarmotActions`, `AccountRelayGroupActions`, `AccountConcordActions`, `CashuWalletState`, `Nip46SignerState` is untested by amy |
| S2 | Composer templates live in commonsUI ViewModels | `CUI/.../home/ShortNotePostViewModel.kt:1540-1752` (`createTemplate`, reads global `LocalCache` at :1717, :1737); `ChatNewMessageViewModel.kt:700-786`; `ChannelNewMessageViewModel.kt:453-480` (geohash); `LongFormPostViewModel`, `WikiPostViewModel`, `NewHighlightPostViewModel`, music, classifieds, nests, podcasts | amy cannot reach them, so it grew second builders (`OneShotNoteCache.textNote` `C/relayClient/oneshot/OneShotNoteCache.kt:136`, `ReplyActions`, `DmCommands`) |
| S3 | Event building in composables | 21 of 44 sign/build files in commonsUI are composables: `RoomReactionPopup.kt:115`, `CalendarRsvpRow`, `AddToCalendarSheet`, `GeocacheLogSheet`, `GeocacheOwnerActions`, `GitReviewPanel`, `GitTriageBar`, `GitInlineReview`, `RelayMembersScreen`, `NewChatroomSubjectDialog`, `ChatFileSender`, `ClinkOfferPreview.kt:185`, `SendPaymentScreen.kt:549` … | Untestable headless; logic repeated across composables |
| S4 | No shared app graph | `AppModules.kt` (1.9k), `DesktopAppModules.kt` (1.2k), `IosAppModules.kt` (1.0k) each hand-wire ~40 nodes; `PlatformFactories` from `2026-11-29-converge-platform-duplicates.md` not started | Pieces wired on one platform are missed on others (iOS items in §4; NIP-29 stores only on Android) |
| S5 | Two media uploaders + three Blossom clients | `amethyst/.../AndroidMediaUploader.kt` (1.1k), `iosApp/.../IosMediaUploader.kt` (590), Android `BlossomUploader.kt`, iOS `KtorBlossomClient`, amy jvmAndroid `BlossomClient` | Fallback, mirror, NIP-96 and hash checks written twice; amy tests a third path |

## 2. amy behaving differently from the apps (bugs or drift)

| # | Area | Difference | Evidence |
|---|---|---|---|
| 1 | Zap | Receipt relays are the sender's **outbox**, the app uses NIP-65 **inbox** (and the room host for NIP-29 content) **(checked)** | `CLI/commands/ZapCommand.kt:134,203` vs `C/model/AccountZapActions.kt:91-94` |
| 2 | Zap | No `lnurl` tag; no poll vote; no NONZAP; `zap_request_id` printed even when the server lacks `allowsNostr` and the request was dropped | `ZapCommand.kt:252`; `ZapPaymentHandler.kt:507` |
| 3 | Zap | Two resolvers and two request builders: amy `ZapActions` + `LightningAddressResolver` (jvmAndroid), app `AccountZapActions.createZapRequestFor` + `LightningInvoiceResolver`; Android AppFunctions is a third copy | `AmethystAppFunctions.kt:1383-1745` |
| 4 | Zap receipts | `amy notifications` lists 9735s without LNURL `nostrPubkey` validation, so forged zaps show as real | `NotificationsLoader.kt:102-105` vs `EventCache` + `HttpLnurlEndpointResolver` |
| 5 | Cashu melt | amy skips `validateMeltQuote` (refuses inflated amount/fee quotes), the planner's mint choice and the spend lock | `CLI/commands/cashu/CashuSendCommands.kt:74` vs `CashuWalletState.kt:1922` |
| 6 | Nutzap | amy picks the **first** shared mint with a balance, the bug the app fixed (most balance); no scrub; compares URLs with `trimEnd('/')` **(checked)** | `CashuSendCommands.kt:182-184` vs `CashuWalletState.kt:1257-1260,1761` |
| 7 | CLINK offer | amy signs offer requests with the user's key; the app uses a throwaway key; amy skips the money-relay Tor registration | `OfferCommands.kt:189,271` vs `CUI/service/ClinkOfferPayer.kt:82` |
| 8 | BOLT12 zap | `anonymous = false` hardcoded; no fallback to BOLT11/nutzap | `Bolt12SendCommands.kt:115` vs `AccountZapActions.kt:227,260` |
| 9 | Index relays | amy reads `PreferencesIndexRelays` (a `java.util.prefs` leftover of the legacy desktop); the apps read kind 10086; `amy relay indexer add` writes a 10086 amy never reads **(checked)** | `CLI/Context.kt:763-766` vs `Account.kt:663` |
| 10 | Outbox | Three definitions: app NIP-65 + 10013 + local + broadcast; amy `outboxRelays()` NIP-65 or defaults; amy planner adapter NIP-65 + 10013 + 10088, no local | `Account.kt:1187`, `Context.kt:674`, `NoteSupport.kt:110-160` |
| 11 | Relays | Signs every NIP-42 challenge (no `RelayAuthPermissionLedger`); no `BlockedRelayFilteringClient` (dials relays the user blocked); no `LocalRelayCopyClient` | `Context.kt:227-232,326-337` vs `AppModules.kt:876-893`, `IosAppModules.kt:541-556`, `Account.kt:726-748` |
| 12 | Signer | No `NostrSignerWithClientTag`, so amy events carry no NIP-89 client tag; `switch_relays` re-implemented | `Context.kt:242-257,604-627` vs `AccountCacheState.kt:458-463,554` |
| 13 | Search | Raw query as `search`, kind 1 only; the app parses `from:`/`#tag`/`kind:` and spans every renderable kind **(checked)** | `C/actions/SearchActions.kt:55,83` vs `C/relayClient/search/SearchPostsByText.kt:52-59` |
| 14 | Home feed | Bespoke kind-1 filter on the user's own outbox; no outbox-per-follow, no reposts, no hashtag/geohash/community follows | `FeedCommand.kt:103-110` vs `HomeFilterAssembler` |
| 15 | Moderation | `feed`, `thread`, `notifications` show muted users and hidden words | no mute handling in `NotificationsLoader` / `FeedCommand` |
| 16 | Reply | Two builders. App tags every author up the chain and repairs stale e-tag author/relay hints from cache; amy `ReplyActions` tags parent mentions + author only; group `h` tag rules differ. amy is `ReplyActions`' only caller | `ShortNotePostViewModel.kt:902,1694,1709-1745` vs `C/actions/ReplyActions.kt:93,148`, `NoteActionCommands.kt:68` |
| 17 | Post | amy kind 1 has no CW, expiration, geohash, zap splits, zapraiser, subject, emoji, imeta, PoW policy | `PostCommand.kt:84`, `OneShotNoteCache.kt:136` |
| 18 | React | No `hasReacted` dedupe or toggle-to-delete, no PoW, no gift-wrapped reaction on rumors | `NoteActionCommands.kt:107` vs `Account.reactTo` :2292 |
| 19 | Follow | Base is a fresh relay fetch, hint from `dialableWriteRelays().first` not `bestRelayHint`, publishes to outbox only, no list lock | `FollowCommand.kt:105,119-175` vs `Kind3FollowListState.kt:125-153` |
| 20 | Profile | NIP-39 claims go into kind 0 and no kind 10011; not sent everywhere; no picture/banner meta | `ProfileCommands.kt:203-271` vs `UserMetadataState.kt:62-115` |
| 21 | Delete | Routing differs for NIP-29 content and notified replies; **unknown which is right** | `DeleteCommand.kt:84-93` vs `Account.delete` :2479-2487 |
| 22 | NIP-17 DM | amy is strict (fails `no_dm_relays`), app falls back 10050 → inbox → hints → own notification relays; amy skips the NIP-17 toggle, wrap PoW, client tag, delivery tracking, `NewMessageTagger`, imeta/CW/expiration | `DmCommands.kt:105-176,408-418` vs `Account.kt:3796`, `BroadcastRelayPlanner.kt:120-144,302-313` |
| 23 | DM list | Drops kind-5 rumors, so deleted DMs still list; re-drains relays every run | `DmCommands.kt:692-717` |
| 24 | File DM | Single recipient; no thumbhash, alt or CW; raw `UploadOrchestrator` without metadata strip | `DmCommands.kt:279-330` vs `ChatFileSender.kt:50-78` |
| 25 | Marmot | Different KeyPackage publish relays, Welcome relays and founding ciphersuite (always `0x0001`); re-publishes a commit the manager already published; catch-up is `MarmotSyncPolicy` in amy only, and its KDoc claiming Android uses it is false **(checked)** | `KeyPackageCommands.kt:69-95`, `GroupAddMemberCommand.kt:162-234`, `GroupCreateCommand.kt:70-125`, `Context.kt:1137-1190` vs `AccountMarmotActions.kt:657-761,1325`, `DecryptAndIndexProcessor.kt:462-560` |
| 26 | Marmot stores | Unencrypted `CLI/stores/FileStores.kt` and a second `MarmotManager(...)`; amy never exercises the at-rest format | `Context.kt:409` vs `Account.kt:1420`, `C/account/EncryptedFileAccountStores.kt` |
| 27 | NIP-29 message | `ChatEvent.build(text){hTag}` although `channelMessageTemplate` exists: no `previous`, reply, `q`, mentions, emoji | `RelayGroupCommands.kt:313-322` vs `C/chats/publicChannels/ChannelMessageTemplate.kt` |
| 28 | Geohash chat | Fresh random seed per run (not the account's geohash identity), `--pow 0` default (app: 8 bits), no post-as-self **(checked)** | `GeochatCommands.kt:284-289` vs `ChannelNewMessageViewModel.kt:453-480` |
| 29 | Bunker | Advertises the identity key as transport, on outbox relays, in-process approval; the app uses a separate transport key, inbox relays and a persistent ledger | `BunkerCommand.kt:154-157,259-265` vs `Nip46SignerState.kt:122` |
| 30 | Login / logoff | Own key parser and bunker identity path; logoff skips device-group sign-out | `LoginCommand.kt:157-180` vs `AccountSessionManager.kt:437-533,771` |
| 31 | Keys | `CLI/secrets/SecretStore.kt` re-implements Keychain / secret-service beside `C/keystorage` | `SecretStore.kt:56-345` |
| 32 | Git | Announce, issue, status (different tags), patch, PR and comment built in cli; only `git propose` and merge share `GitProposals` / `GitMergeEngine` | `GitCommands.kt:162,300`, `GitInitCommand.kt:93`, `GitStatusCommands.kt:84-114`, `GitPrCommands.kt:73,136`, `GitPatchCommands.kt:96` vs `NewGitRepository.kt:75`, `GitStatusPublishing.kt:48,79` |
| 33 | Podcast 2.0, cyberspace | Each side assembles events itself; amy has its own sweep loop beside `C/cyberspace/BagSweep` | `Podcast20Commands.kt:128,171,218`, `CyberspaceCommands.kt:321` |

## 3. App features amy cannot exercise

Ranked by testing value:

1. NWC (add wallet, balance, history, pay, invoice; `zap --with nwc`). The orchestration is locked in `CUI/.../wallet/WalletViewModel.kt` (1.1k lines).
2. Long-form (NIP-23) with edit and NIP-37 draft round-trips; drafts in general.
3. Picture, video, voice posts (NIP-68/71/A0): the media chain.
4. Calendars + RSVP, geocaches (their ViewModels are already headless in commons: cheapest).
5. Communities (define, approve) and badges (define, award, accept): two-account flows.
6. Polls and zap polls (create, respond).
7. Report (NIP-56), bookmarks and pins, kind 10000 mute list (users, words), hashtag/geohash/community follows, people lists, follow packs, NIP-41 edit.
8. NIP-28 public chat, ephemeral rooms, live-activity chat, NIP-29 read and delete, NIP-04 read, DM deletion.
9. On-chain zaps (NIP-BC), payment targets (NIP-A3).
10. Audio rooms (create, presence, hand raise), highlights, wiki, music, classifieds, zap goals, workouts, status (NIP-38), labels, web bookmarks, DVM requests, NIP-89 recommendations, Routstr, scheduled posts, account settings, Tor, NIP-5F local-signer login.

amy-only (no app publishes these): nsite / napplet publish and serve, NIP-F4 podcast publish,
Zapstore releases, sno mining, cyberspace coord/region/hint, local-git operations.

## 4. iOS: still open from the 2026-12-04 review

- #8: nothing calls `flushMarmotReceivedState()` on background (Android `MainActivity.kt:127`, desktop `AmethystDesktop.kt:314,362,573`) **(checked)**.
- `marmotNotifier = None`, `marmotHistoryBlobs = null`, `marmotEmojiMediaPortOf` null, though `KtorBlossomClient` is wired (`IosAppModules.kt:746-759`).
- No `NotifyCoordinator`, no `RelayLatencyMonitor`, bunker consent `Unanswered` (`:750`), scheduled-post store empty (`:682`).
- No URL types / `onOpenURL`, so `nostr:` and `nostr+walletconnect:` hand-offs fail; no NWC payment notifications.
- `HideFromScreenshots` is a no-op on skiko.
- Desktop too: `RelayGroupDeletionStore`, `RelayGroupAdminCacheStore` and `GeohashRelays.liveRelayLoader` are wired only in `AppModules.kt:511-516,827`.

## 5. Plan

Ordered so each step removes a class of drift rather than one bug.

**Phase 0: quick fixes in amy (S, no structure change).** Items 1, 2 (drop the false
`zap_request_id`), 6, 9, 13 (delegate `SearchActions.searchNotesFilter` to `QueryParser` +
`RenderableKinds`), 23, 28 (persist the geohash seed, default PoW 8), and the false KDoc in 25.
Settle item 21 in `BroadcastRelayPlanner.computeDeletionRelays`.

**Phase 1: pure functions out of `Account` and the ViewModels (S–M each).** Both `Account` and
amy call them; this is the chess `*Template` / `GitProposalHost` pattern, which already works.
- Relay sets: outbox / inbox / index / `bestRelayHint` as pure functions over the list events (`C/relays/`); delete `Context.outboxRelays/inboxRelays/indexRelays` and `PreferencesIndexRelays`.
- `buildAppRelayClient(base, blocked, localRelays)` in `C/relayClient/`, used by all three.
- `AccountSignerFactory` (client tag, `switch_relays`) from `AccountCacheState.kt:331-400`.
- `ShortNoteTemplate` / `NotePostBuilder` (options data class) from `createTemplate`, taking an `EventCache`; `ReplyActions` becomes its reply branch; one p-tag rule, one `h`-tag rule. Then `dmMessageTemplate` beside `channelMessageTemplate`, the geohash send, and the kind-15 file template.
- `UserMetadataState` merge, `Kind3FollowListState` merge, NIP-98 auth, `ReactionAction.reactAllowingRepeat`.
- `CashuSpender` (melt validation, mint choice, spend lock, scrub) out of `CashuWalletState`; `ZapPaymentHandler` behind a `ZapContext` port; `NwcWalletService` out of `WalletViewModel`; `ClinkOfferPayer` to `C/clink/`; receipt validation as a function over `LnurlEndpointResolver`.
- Git, Podcast 2.0 and the composable-built kinds (calendar RSVP, geocache logs, git review/triage, room reactions, NIP-43 members) into `C/<feature>` actions.

**Phase 2: one service graph (L).** A `commons` `AppGraph(platform: PlatformFactories)` (the
converge plan's A3b), with Android, iOS and JVM implementations. amy builds the JVM one with Tor
and notifications as explicit no-ops and gets a real `Account` / `AccountSessionManager` over
`EncryptedFileAccountStores` and its `IEventStore` as a local relay. `Context` becomes a thin
adapter; verbs become calls (`account.reactTo`, `account.sendNip17PrivateMessage`,
`account.marmot.*`, …); `NoteSupport.planner`, `CLI/stores/FileStores.kt` and the hand-written
routing are deleted. Measure the per-command start cost first. This also closes the iOS wiring
items in §4.

**Phase 3: fill the verb gaps** in §3 order; with Phase 2 most are ~20-line verbs.

**Phase 4: one upload orchestration** in `C/service/uploads` over the `MediaUploader` port;
platforms keep compress, strip and URI I/O.

## 6. Guard

1. Rule for `AGENTS.md` "Where code goes": an event is built, signed or broadcast only in `commons` (or a library), through an action taking a signer and an `EventCache` / `IAccount`. ViewModels collect input and call it; composables never build or sign; cli verbs call the same action, and may call a quartz `*.build(` directly only for a kind no app UI writes.
2. `tools/agent-hooks/action_layer_check.py` (pre-push and CI): flag `[A-Z]\w*Event\.(build|create\w*)\(`, `signer\.sign\(`, `signAndSend\w*\(` in `commonsUI`, `amethyst`, `iosApp`, `desktopApp`, and in `cli` for kinds a commons action covers. Seed an allowlist with today's files so it only blocks growth; shrink it as Phase 1 lands. Also flag `Mirrors` comments in `cli/`.
3. Parity tests: each commons action gets a `commons/jvmTest` that drives it the way `Account` does and the way amy does and asserts equal tags and relay sets, so the `cli/tests` harnesses become end-to-end tests of the app's path.

### Fourth round: the small gaps

- `amy poll results POLL`: the poll and its votes go through an `EventCache`, so the tally is the
  app's `PollResponsesCache` (one vote per person, NIP-88's window, single choice reads the first
  option).
- Relay hints: on a store hit `EventLocator` falls back to the author's NIP-65 write relays
  (`storedHints`), and the cli verbs that built a bare `EventHintBundle` use
  `ActionSupport.hinted`, so votes, reactions, labels, approvals and git events carry the relay
  slot the app's `Note.toEventHint` writes.
- DMs on a local relay: `Nip17WrapRelays.resolve` dials a local relay of the recipient's kind:10050
  or NIP-65 inbox when it is also one of ours (notification plus outbox relays). We dial it anyway,
  so it aims nothing new at our machine or LAN; two accounts on one localhost or home relay now
  reach each other, in the app and in amy.
- A NIP-22 reply no longer tags the parent's author twice (`replyBuilder` writes the reply `p`;
  the composer's notify list leaves it out).
- "Everywhere" publishes: `AccountSync.awaitRoutingLists` fetches the follows' kind:10002 that
  amy's store lacks from the index relays before planning.

### Fifth round: the audit

A read-only audit of this branch, then fixes:
- Relays: stored-event hints keep only relays others can dial; our own kind:10050 counts as ours.
- amy's account: blocked relays are known before the first publish; Marmot and settings saves on
  exit are logged and given time; the catch-up finish can't be cancelled; the account load reads
  only the kinds its states use; follows with no relay list are remembered for 24 h; amy opts out
  of the account's eager background work (`PlatformFactories.eagerAccountBackgroundWork`), and
  Marmot restores on first use. `amy status` never decrypts the Marmot history:
  `marmot_messages` is null for the app's encrypted groups.
- DMs: routing waits on follows' relays only when it goes everywhere; wraps publish at once;
  `OneShotNoteCache` keeps what it loads alive (a GC dropped relay lists mid-command).
- Payments: a cross-process Cashu spend lock; a named nutzap mint is kept or refused; an
  unreadable BOLT12 reply is unconfirmed, not paid; an NWC request every relay refused is "not
  sent". A wallet relay that is down still reads as unconfirmed: quartz reports a closed port as
  `disconnected before OK`, the same as a socket that dropped after the send.
- Uploads: HLS trusts the NIP-96 descriptor; an optimized image is downloaded once; Android
  hashes a file only when a Blossom token needs it; removing a git label keeps the others as
  written.

## Unverified

- Per-command cost of a headless `Account` in amy.
- Which deletion routing is correct (item 21).
- Whether Concord attachment formats match between amy `ConcordMedia.seal` and the app's `toConcordImeta`.
- How each cordn verb maps onto `CordnRuntime`.
- Whether the app's DM subject is set by a path other than `innerSendPost`.
- How far the two media uploaders differ in behaviour (function lists compared, not logic).
