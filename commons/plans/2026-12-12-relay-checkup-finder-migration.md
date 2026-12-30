---
title: "feat(relays): Relay Checkup, Relay Finder and Relay Move"
type: feature
status: proposed
date: 2026-12-12
owner: commons
consumers: commonsUI, amethyst, desktopApp, iosApp, cli
---

# feat(relays): Relay Checkup, Relay Finder and Relay Move

> The relay settings this plan calls `AllRelayListScreen` were rebuilt since:
> [2026-12-26-relay-settings-by-job.md](2026-12-26-relay-settings-by-job.md).

> **Status:** proposal. Nothing is implemented yet. This document reviews every relay list the
> account keeps: what each is for, who reads it, who writes to it, and which of the user's
> events should live there. It then proposes three tools built on that review, which replace
> today's single Relay Sync screen.
>
> **Visual mockup:** [`assets/2026-12-12-relay-checkup.html`](assets/2026-12-12-relay-checkup.html).
> It holds annotated phone and desktop screens for the Checkup (two layouts), a running check,
> the per-relay report, the Finder and the Move wizard. Open it in a browser. It uses the app's
> theme tokens and follows the viewer's light/dark setting.

## 1. The problem

A user has up to **fourteen** relay lists (§2). Each one has its own rules: who must be able to
write to it, who may read it, and which events it should hold. Nothing in the app tells them:

- **whether a relay in a list actually does its job.** Does the outbox really hold their notes?
  Does the DM inbox accept a gift wrap from a stranger and hide it from everyone else?
- **whether the world can find them.** Do the indexers hold their *latest* 10002 and 10050?
  If not, other clients route replies and DMs to relays they no longer use.
- **how to pick a good relay for a role**, beyond typing a URL.
- **how to move off a relay** without losing their history.

The pieces to answer all four already exist, scattered across the code:

- the assistant's relay tests;
- dev tools' `RelayProbeViewModel`;
- quartz's `RelayProber`, `count` and negentropy;
- `EventSync`;
- `RelayHealthStore`.

Only `EventSync` has a screen, and that screen does a single job: copy everything to everywhere.

## 2. Review: the relay lists and what they are for

`C` = `commons/src/commonMain/kotlin/com/vitorpamplona/amethyst/commons`. All lists are declared
in `C/model/Account.kt:782-848` and edited from `Route.EditRelays` (`AllRelayListScreen.kt`).
Several combined sets are built from them (`Account.kt:1123-1127`):

| Set | Built from |
|---|---|
| `homeRelays` | NIP-65 write + 10013 + local |
| `outboxRelays` | home + broadcast (10088) |
| `mineRelays` | NIP-65 write + 10013 + local + proxy |
| `dmRelays` | NIP-65 read + 10050 + 10013 + local |
| `notificationRelays` | NIP-65 read + local |

Publishing is routed by `BroadcastRelayPlanner.computeRelayListToBroadcast`:

| Event | Goes to |
|---|---|
| Kind 0, 10002 | "everywhere" + broadcast |
| 10050, 10051 | everywhere |
| Gift wraps | the recipient's 10050 |
| Personal events (drafts, app data, bookmarks) | `personalOutboxRelays`, never broadcast |
| Everything else the user authors | `outboxRelays`, plus each tagged user's inbox |

### 2.1 Lists that must hold the user's data

These are the lists the Checkup can test by **content**.

| List | Kind, privacy | Read by the app for | Written by the app | Should hold | Default when unknown |
|---|---|---|---|---|---|
| **Outbox** (NIP-65 write) | 10002, public | own data load (`AccountMetadataEoseManager`, via `homeRelays`), Mine feed, drafts; **other clients read the user's posts here** | every authored public event, every list, kinds 0 and 10002 | `authors=[me]`: 0, 3, 10002, all 100xx lists, 30078, posts/reactions/reposts/comments | `eventFinderRelays` |
| **Inbox** (NIP-65 read) | 10002, public | notifications `#p=[me]` (`AccountNotifications*EoseManager`), NIP-46 bunker, gift-wrap tail; zap receipts land here (`AccountZapActions.kt:88`) | 0/10002/10050/10051 (everywhere); self-copy wraps if no 10050 | `#p=[me]`: replies, mentions, reactions, reposts, 9735 zaps, 1111; **must accept events from anyone** | `bootstrapInbox` |
| **DM inbox** | 10050, public | 1059/21059 `#p=[me]` (`AccountGiftWrapsEoseManager`, `…HistoryEoseManager`) | the user's self-copy wraps; others' wraps to the user | 1059 `#p=[me]`, incoming and self-copies; the 10050 itself. **Must accept from anyone and serve only to the recipient (NIP-42)** | none |
| **KeyPackage** | 10051, public | how others invite the user to Marmot groups | 30443 KeyPackages (`MarmotKeyPackageRelays.kt`) | 30443 `authors=[me]` (not 443); the 10051 | NIP-65 write |
| **Private home** (NIP-37) | 10013, encrypted | drafts, own data | drafts 31234, reading state, lists, own posts | 31234 drafts, 30078, lists. **Should not serve them to anyone else** | none |
| **Indexer** | 10086, private | others' 0/10002 lookups (`UserOutboxFinderSubAssembler`, `ProfileLoader`), own 10002 bootstrap | 0, 3 (on save), 10002, 10050, 10051 (everywhere) | the user's **latest** 0, 3, 10002, 10050, 10051 | `DefaultIndexerRelayList` |
| **Search** | 10007, public by default | NIP-50 user/post search, missing-event finder | kind 0 republished on save | the user's kind 0, findable by NIP-50 | `DefaultSearchRelayList` |
| **Broadcast** | 10088, private | never read | outbox events except personal ones | nothing stored; it only has to **accept** writes | none |
| **GRASP** | 10317, public | git repositories | repo events | 30617/30618 (unconfirmed, §9) | ngit defaults |
| **Local** | device setting | all the "mine" sets | drafts, everything personal | union of outbox, inbox, DM, drafts | none |

### 2.2 Lists that hold no data of the user

The Checkup tests these by **reachability and capability** only.

| List | Kind | What it changes | What "working" means |
|---|---|---|---|
| **Proxy** | 10087, private | replaces the follows' outboxes for every feed | reachable; returns the follows' recent posts; AUTH works |
| **Favorite relay feeds** | 10012, private | top-nav relay feeds, NIP-29 discovery | reachable; global feed not empty |
| **Trusted** | 10089, private | skip Tor, AUTH without asking | reachable (no content check) |
| **Blocked** | 10006, private | stripped from every REQ, publish and AUTH | not tested; listed for completeness |
| Relay groups 10009, Concord 13302, ephemeral 10023 | | per-group hosts | out of scope for v1 |
| Blossom 10063, NIP-96 10096, Nests 10112 | | HTTP servers, not relays | out of scope (a later "Media server checkup") |

### 2.3 What this review says about testing

Four kinds of check fall out of the table. Each list gets the ones that apply:

1. **Reach:** connect time, NIP-11, AUTH outcome, offline or blocked, Tor wait.
2. **Write:** sign a throwaway event and see whether the relay says OK, and why not if it doesn't:
   paid, auth, PoW, rate limit, restricted.
3. **Holds:** does the relay serve the events it *should* have? Compare it with the union of what
   the other relays of the same role serve.
4. **Policy:** the role's privacy promise.
   - An inbox or DM inbox must accept from **strangers**.
   - A DM inbox and private home must **refuse anonymous readers**.
   - A search relay must answer NIP-50.

Three things the app gets wrong silently today, which a Checkup would surface:

- **Stale index.** If indexers hold an old 10002 or 10050, everyone else routes to dead relays.
  Today nothing checks this.
- **Leaky DM relay.** A 10050 relay that serves 1059s to anyone leaks who-talks-to-whom
  metadata. `BasicRelaySetupInfoModel` shows the counts but never tests privacy.
- **Write-only outbox.** A relay can accept writes but refuse reads, or prune after N days. The
  user's posts are then "published" but unfindable.

## 3. Existing code to reuse

| Need | Exists | Verdict |
|---|---|---|
| Per-relay reach / read / verdict | `assistant/…/ConfigToolServer.kt`: `testRelays` `:324`, `test` `:538`, `Reach` `:790`, `Verdict` `:800`, `suggestionOf` `:1153` | **Extract** into `C/relays/checkup/`. Today it lives in `assistant`, which `commonsUI` cannot see. The assistant then calls the shared engine. |
| Write test | `ConfigToolServer.testWrites` `:395` + `WriteVerdict` `:835`; quartz `RelayProbeWriteTest` (ephemeral 20166 with a NIP-40 expiry) and `publishAndCollectResults` | **Extract** with the above |
| Crawl client (no LocalCache, AUTH, blocked filter) | `BaseAccountViewModel.buildCrawlClient()` `:364` | **Reuse** |
| Per-relay status table pattern | `C/devtools/RelayProbeViewModel.kt` (semaphore, persistent map, phases) | **Reuse the pattern** |
| Counts | quartz `count()` (NIP-45), `BasicRelaySetupInfoModel.loadCounts()` | **Reuse** |
| Exact diff of event ids | quartz `negentropyReconcileIds`, with `fetchAllPages` as fallback | **Reuse** |
| NIP-11 + cards | `Nip11CachedRetriever`; `LimitationsCard`, `FeesCard`, `PoliciesCard` in `RelayInformationScreen.kt` | **Reuse** |
| Passive health | `RelayHealthStore` (7-day silence, slow p50), `RelayLatencyCard`; `UnhealthyRelayRow` (no callers) | **Reuse** as the Checkup's "since last run" layer |
| Candidates for the Finder | `UsersDeclaringRelay.kt` (`declaringRelay`, one relay at a time), `followsPerRelay`, `relayHints.relayDB`, `RelayProbeViewModel.discoverRelays()` (NIP-66 30166) | **Reuse** |
| Liveness at scale | quartz `RelayProber.probeFlow` | **Reuse** for the Finder |
| Copy events | `C/relays/eventsync/EventSync.kt` | **Split** (§6) |
| Edit lists | `AccountRelayListActions` (`MyRelayList`, `addRelayTo`), `RelayListMutator` (only `Noop` exists) | **Implement** `RelayListMutator` for real (replace = add + remove in one publish) |

## 4. Tool 1: Relay Checkup

**Purpose:** for every relay in every list, does it do the job the list asks of it?

**Entry points:**
- a "Check my relays" card at the top of `AllRelayListScreen`;
- Settings → Account (where Relay Sync is today);
- a chip on each `RelayListRow` that opens the report;
- the existing unhealthy-relay signal from `RelayHealthStore` as a badge on the card.
- a "Check" button on each list's section in Relay Settings, which opens the Checkup checking only
  that list (`Route.RelayCheckup(roles)`).

**One list or several (decided 2026-12-16):** one screen, not one per list. The intro has a chip
per list (all on by default), each role card ends with "Check this list again", and on wide
screens a list's column header offers the same. A run of some lists merges into the report:
`RelayCheckup.start(roles)` replaces only those lists' verdicts and keeps every other list, and a
relay's verdicts in the lists the run does not check, as the last run left them
(`RelayCheckupState.scope`, `roleCheckedAt`). When the lists were checked at different times,
each card says when its list was. "Run again" still checks everything. A relay in several lists
is connected once per run, so checking the lists together stays cheaper than one at a time.

**Names (decided 2026-12-16):** the tools use the app's own words, not their own. A list's card
title is the Relay Settings section string itself (`public_home_section`, `public_notif_section`,
`private_inbox_section`, …, through `RelayRole.titleRes()`), and its short label (map, chips, matrix
columns, Finder tabs) is that name without "Relays" ("Outbox", "Inbox", "DM Inbox", "KeyPackage",
…); the plain-language explanation lives in the subtitle. Other terms follow the app too:
"strangers" (Web of Trust), "log in" (relay login), "posts", "DMs", "key packages", "Relay Sync"
for the gather-all entry, "Check" rather than "Test", "Outdated" / "Up to date".

**Layout** (mockup screens A1, A2):
- A verdict header on top: "All good" / "3 things need attention".
- Then a "Can others find you?" card: the indexers' and outbox's copies of 0/10002/10050/10051
  compared with the newest the app knows.
- Then one card **per role**, not per list kind, with words the user knows: "Where your posts
  live", "Where people reach you", "Where your DMs arrive", …
- Each card lists its relays. Each relay shows a status pill and **one line on what the relay
  holds compared with its siblings** ("has 1,204 of your 1,210 notes").
- Each problem gets one primary fix button: **Copy missing**, **Find a replacement**,
  **Log in** (AUTH), **Remove**.
- On wide windows (`ScreenLayoutSpec.isLargeScreen`) the same data renders as a relay × role
  matrix (A2), so a relay used in four roles shows once.

**Checks per role** (as the engine sees them):

| Role | Reach | Write | Holds | Policy |
|---|---|---|---|---|
| Outbox | ✓ | own ephemeral 20166 | `authors=[me]`: replaceables 0/3/10002/100xx compared by `created_at` with the newest known; recent 30 days compared by id with the union of the other outboxes (negentropy if NIP-77, else paged REQ); NIP-45 count for older history | serves `authors=[me]` without AUTH (otherwise others can't read the posts) |
| Inbox | ✓ | **stranger** ephemeral 20166 with `p=me`, signed by a throwaway key | `#p=[me]` last 30 days compared with the union of the other inboxes | accepts the stranger's write; **delivers it**: the user's own live `#p=[me]` subscription, opened before the stranger writes, receives it within 5 s |
| DM inbox | ✓ | stranger 1059 with `p=me` and a 10-minute NIP-40 expiry | 1059 `#p=[me]` compared with the other DM relays | serves 1059 to the user after AUTH (**read back by id**); **refuses an anonymous `#p=[me]` read** and **the same read by the stranger logged in with its own key** (NIP-17 "Relays"); the user's NIP-09 deletion removes the wrap (NIP-59 "Other Considerations") |
| KeyPackage | ✓ | own 20166 | the newest 30443 is present and matches the one the app published | serves 30443 without AUTH |
| Private home | ✓ | own 20166, and an empty 30078 (`d=amethyst-relay-checkup`, 10-minute expiry) read back by id, then deleted (kind 5) | the newest 31234 drafts and 30078 are present | **refuses** an anonymous read of 31234/30078, and a logged-in stranger's; shows the user no one else's events (a `limit=20` read with no author: any other author is a public relay) |
| Indexer | ✓ | — | the newest 0/3/10002/10050/10051 are present (newest `created_at` wins); **the 10002 of up to 20 follows** (those whose list the app holds first), outdated copies counted as missing: ≥ 80 % current is good, ≥ 50 % a warning, less a problem | — |
| Search | ✓ | — | a NIP-50 query for the user's display name returns their kind 0 | `supported_nips` contains 50 |
| Broadcast | ✓ | own 20166 | — | — |
| Proxy | ✓ | — | recent posts (3 days) of up to 20 follows: events and distinct authors served; none is missing data | — |
| Favorite | ✓ | — | a sample REQ returns recent events | — |

The policy probes need a second connection **without AUTH**. The crawl client always answers
AUTH, so the engine opens a separate anonymous client with no `RelayAuthenticator`.

**Verdicts per relay and role:** `GOOD`, `SLOW`, `MISSING_DATA` (with counts), `STALE` (an old
replaceable), `LEAKY` (privacy probe failed), `READ_ONLY`, `PAID`, `NEEDS_LOGIN`, `OFFLINE`,
`NOT_TESTED`. This extends the assistant's `Verdict` with `STALE`, `LEAKY` and `READ_ONLY`.

Accepted is not delivered (added 2026-12-15). An OK only proves the relay took an event, so the
roles that receive are also tested for handing it over, and the verdicts grew:

| Verdict | Severity | When |
|---|---|---|
| `NOT_DELIVERED` | problem | inbox: the stranger's mention never reached the user's live subscription; DM inbox: the stranger's wrap is not served back by id; private: the user's 30078 is not served back |
| `TRUSTED_ONLY` | warning | inbox or DM inbox refused the stranger as `restricted:`/`blocked:`, with web-of-trust words ("not in web of trust", "follow", "whitelist", "member"…), after a login the stranger passed, or plainly with NIP-11 `restricted_writes`; or turned the user's own read away as restricted. A WoT inbox can be a choice: the user is told not everyone reaches them |
| `STRANGERS_PAY` | warning | inbox or DM inbox refused the stranger for payment (or a paid relay refused it as restricted) |
| `LEAKY` | problem | private storage serves the user's private items to strangers, anonymous or logged in with their own key |
| `NOT_PRIVATE` | note | the same for gift wraps on a DM inbox. A DM relay fails only when it doesn't take DMs or doesn't hand them over |
| `NO_DELETE` | note | DM inbox kept the wrap after the user's kind 5 |
| `PUBLIC` | warning | private storage shows the user other people's events |
| `PARTIAL_INDEX` / `POOR_INDEX` | warning / problem | indexer holds < 80 % / < 50 % of the follows' current relay lists |

The Finder reads the same results: `DELIVERS` (inbox, DM, private), `KEEPS_OTHERS_OUT` (private)
and the soft `LETS_YOU_DELETE` (DM inbox: a lesser fit, GOOD at best, not POOR) join the fit
criteria; `TRUSTED_ONLY`/`STRANGERS_PAY` fail `ACCEPTS_STRANGER_WRITE`, a logged-in stranger's
leak fails `AUTH_TO_READ`, and the follows check decides `INDEXES_RELAY_LISTS`.

Every new probe is short-lived and goes only to the relay under test: the stranger's wrap and the
30078 expire in 10 minutes and are deleted by the user's kind 5 (which expires with them); the run
signs one wrap and one deletion per run, not per relay. History counted only with NIP-45, or past
the 2,000-event paging cap, shows as an estimate ("about 1,200 older").

**Relay count per role (decided 2026-12-12): aim for 3.** A role with a single relay has no backup
when it goes down, and nothing to compare it with. Besides the per-relay verdicts, each role gets
a role-level advice:

| Role | Advice |
|---|---|
| Outbox, Inbox, DM inbox, KeyPackage, Private home | **0 relays:** problem ("Nobody can reach you here"). **1 or 2 healthy relays:** warning, "Add N more. 3 is the ideal number", with a **Find a relay** button that opens the Finder for the role. **3:** good. **More than 3:** a soft note only: every extra outbox or inbox is one more relay that other people's apps have to read from or send to. |
| Indexer, Search | fewer than 3 healthy: warning; more is fine |
| Broadcast, Proxy, Favorite, Trusted | no count advice |

The advice counts **healthy** relays. Three relays where one is offline show "Add 1 more", next to
the offline relay's own problem. The existing list explainers say "Insert between 1–3 relays"
(`public_home_section_explainer`, `private_inbox_section_explainer`, …). Reword them to
recommend 3, and translate the rewording into every locale.

**With a single relay**, "Holds" has no siblings to compare with. It compares against LocalCache's
copy of the user's events plus a NIP-45 count from the indexers. The "add more relays" advice
appears either way.

**Cost:**
- About three REQs per relay and role, one write and one NIP-11 fetch.
- The engine deduplicates by relay URL, so a relay in four roles is opened once.
- It reuses the 12-wide semaphore and a 30-relay cap from the assistant.
- Metered networks get the same confirmation as Relay Sync today.
- Results are kept per account (last run time plus per-relay verdicts), so the screen opens on
  the last report and shows "checked 3 days ago".

## 5. Tool 2: Relay Finder

**Purpose:** pick good relays *for a role*.

**Entry points:**
- "Find a relay" in each list section of `AllRelayListScreen`;
- "Find a replacement" from a Checkup problem;
- the empty-list nudge cards (`AddInboxRelayForDMCard`, `AddOutboxRelayCard`, …).

**Candidates** come from, in order:
1. relays the user's follows declare for that role (`declaringRelay`, computed on demand), which gives
   social proof: "used by 48 people you follow";
2. relays the app already talks to (`relayHints.relayDB`, by bytes);
3. NIP-66 30166 discovery from the monitor relays (`discoverRelays()`), filtered by the role's
   needed NIPs.

The list removes relays already in the list and blocked relays.

**Role fit,** shown as ticks on each candidate:

| Role | Fit criteria |
|---|---|
| Outbox | accepts the user's write; free or the user can pay; no AUTH to read; keeps history (NIP-11 `retention`) |
| Inbox | accepts a stranger's write; serves `#p` |
| DM inbox | accepts a stranger's 1059; AUTH required to read 1059 (NIP-11 `auth_required` + probe) |
| KeyPackage | accepts 30443; no AUTH to read |
| Search | NIP-50 |
| Indexer | holds many 10002s (NIP-45 count of kind 10002) |

**Liveness:**
- The top candidates are tested with `RelayProber.probeFlow` when the screen opens.
- The full role probe from §4 runs on tap ("Test"). Results stream in.
- Adding a relay goes straight to `AccountRelayListActions.addRelayTo`. For data roles the
  screen then offers "Copy my events there" (Tool 3).

## 6. Tool 3: Relay Move, and what happens to Relay Sync

**Purpose:** move a role from relay A to relay B, or fill a new relay, without losing history.

A wizard (mockup screens E1–E3):

1. **Plan:** from which relay or relays, to which, and for which roles. The default comes from the
   Checkup problem that opened it.
2. **Preflight:** the §4 probe on the destination. A move to a relay that refuses the user's
   writes stops here.
3. **Copy:** `EventSync` with *sources* = the old relay + the other relays of the role + the
   relays the app knows, and *targets* = the new relay only. It uses negentropy
   (`negentropyReconcileIds`) when both ends support NIP-77, and paged REQ otherwise.
4. **Verify:** re-run the Holds check on the destination: "1,210 / 1,210 notes, 40 / 40 DMs".
5. **Switch:** one list publish that adds B and removes A (the real `RelayListMutator`), sent
   everywhere as `sendNip65RelayList` does today. The 10002/10050 then reaches the indexers.
   Optionally keep A for 30 days as an extra relay.

**Relay Sync is split three ways:**

| Today in `EventSync` | Becomes |
|---|---|
| "Find my events on every known relay and copy them to all my outbox/inbox/DM relays" | Checkup → **Copy missing** for one role or one relay (narrow targets, same engine) |
| Same, with a date range | stays as an **advanced** action at the bottom of the Checkup ("Gather all my events…"), with today's UI cards (`SyncProgressCard`, `DestinationRelaysCard`, `ActivityLogRow`, `DateRangeFilterCard`) |
| (missing) copy to *one new* relay and then switch | **Relay Move** |

`EventSync` becomes a parameterised engine:
- `sources: () -> List<NormalizedRelayUrl>`
- `targets: Map<Role, Set<NormalizedRelayUrl>>`
- `kindsFilter` and `since`/`until`
- an optional `useNegentropy`

Its errors become `UserNotice`s, not English strings. `Route.EventSync` stays as a deep link to
the advanced action so the assistant tools keep working.

## 7. Architecture

New and changed parts, all in `commons/relays/`:

```
commons/relays/checkup/
  RelayRole.kt                 // OUTBOX, INBOX, DM_INBOX, KEY_PACKAGE, PRIVATE_HOME, INDEXER, SEARCH, BROADCAST, PROXY, FAVORITE
  RoleExpectations.kt          // §4 table as data: filters, write probe kind, policy probes
  RelayCheckupEngine.kt        // extracted from ConfigToolServer.test/testWrites; reach, write, holds, policy
  RelayCheckupResult.kt        // per (relay, role) verdict + evidence (counts, created_at, OK message)
  RelayCheckupViewModel.kt     // phases, streaming per-relay map, persistence of the last run
commons/relays/finder/
  RelayCandidateSource.kt      // follows / relayDB / NIP-66 merge + dedupe + blocked filter
  RelayFinderViewModel.kt
commons/relays/eventsync/
  EventSync.kt                 // parameterised sources/targets/kinds; negentropy path
  RelayMoveViewModel.kt        // plan → preflight → copy → verify → switch
commons/relays/health/
  AccountRelayListMutator.kt   // real RelayListMutator (add/remove/replace in one publish)
```

UI goes in `commonsUI/…/ui/screen/loggedIn/relays/checkup/`, `…/finder/` and `…/move/`, with
new routes `Route.RelayCheckup`, `Route.RelayFinder(role, replacing?)` and
`Route.RelayMove(from, to, roles)`. They are registered in `SharedDestinations`, so Android,
Desktop and iOS get them together.

`ConfigToolServer` keeps its tool schema and calls `RelayCheckupEngine`. An `amy relay checkup`
verb becomes a thin wrapper over the same engine, which gives the interop tests and agents a
CLI.

## 8. Phases

1. **Engine extraction** with no new UI: move `ConfigToolServer`'s tests into
   `RelayCheckupEngine`; the assistant tests stay green; add `amy relay checkup`; add geode tests
   for each verdict, including a leaky DM relay and a stale indexer.
2. **Checkup screen**, phone and wide; "Copy missing" wired to the parameterised `EventSync`.
3. **Real `RelayListMutator`** + **Relay Move**.
4. **Finder**, which needs NIP-66 discovery to be fast. Cache the 30166 set for a day.
5. **Retire the Relay Sync entry** in Settings; keep the route for the assistant.

## 9. Decisions

- **Stranger writes are acceptable** (2026-12-12). The inbox and DM probes publish from a
  throwaway key, and they run by default. They are ephemeral (20166) or expire in 10 minutes
  (1059); some relays ignore NIP-40, and leaving those traces is an accepted cost.
- **3 relays per data role** (2026-12-12). See "Relay count per role" in §4.

## 10. Open questions

- **Paid relays** reject the probe until the user pays. Show "Paid relay: open payment page"
  (NIP-11 `payments_url`) instead of a failure.
- **GRASP** routing for public repo announcements is unconfirmed (§2.1). Check before adding
  GRASP to the Checkup.
- **iOS** has no `relayHealth` host, so the "since last run" layer would be blank there. Either
  port the latency monitor or keep the Checkup to active checks only on iOS.
