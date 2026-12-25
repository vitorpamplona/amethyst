# Instant UI feedback: a review of every action's tap-to-screen path

_Review of 2026-12-10. Read from the code, across `commons`, `commonsUI`, `amethyst` and quartz; nothing
was profiled or run on a device, so every timing below is an estimate from the code path. Findings
marked **(verified)** were re-read at the cited lines after the review; the rest are as the reviewers
traced them._

## Status

- **Phase 0 done** for bugs 1, 2, 3, 8 and 9. Bug 3 follows the optimistic rule: a pending
  Cashu-melt zap counts at once and drops out if the melt fails.
- **Dropped:** bugs 5 and 6, because drafts cover them. A draft is deleted only after the post is
  signed, so a signer failure leaves the text in the draft. Two limits remain: the last second of
  typing (the autosave debounce) is not in the draft, and drafts can be turned off.
- **Bug 4 is not a reload problem, and is left as is** by the user's decision. The lists come from
  the saved copies in `AccountSettings` and the outbox relays; with no event, an edit builds a
  fresh one-item list.
- **Bug 7 is dropped.** A NIP-29 relay is the group's authority: it signs 39000-39002 and enforces
  who may pin, because a pin is group-wide state.
- **Phase 1 done**, in six parts:
  - **S4:** observers emit leading-edge through `throttleLatest`.
  - **S5:** own events skip `LocalCacheFlow`'s batch and `FeedContentState`'s bundlers.
  - **S6:** a mute refilters at once.
  - **S7:** consume runs before publish.
  - **Mute:** a pending hide is visible on tap.
  - **Drafts:** `deleteDraftInBackground` takes draft deletion off the critical path.
- **UI round done** (what the user sees on tap, not how the action runs), in three parts:
  - **Navigation:** `Nav` starts on `Dispatchers.Main.immediate`, so a push lands in the tap's own
    frame. The keyboard wait stays only on Android (`imeInsetCanStrand`), where the inset can
    strand; iOS and desktop skip it. A thread opens on the cached note
    (`FeedContentState.seed`) instead of a spinner. Switching the home list shows `Loading` at
    once, and `FeedsKeptCurrent` skips the rebuild a list switch already made.
  - **Buttons flip on tap:** `PendingActions` (S1) backs like, boost, bookmark and follow. The
    entry is written on the tap and wins until the cache agrees (at most 3 s); a failure removes
    it and the signer notice shows. A second tap while one is signing is refused. The zap button
    spins from the tap until signing ends.
  - **Messages appear on send:** a NIP-17 DM shows its rumor in the room before the signer runs
    (the rumor id does not depend on the signature), marked sending, and turns failed with retry
    if signing or sending throws. Public chats and Concord are not echoed: the cache keeps the
    first copy of an id, so an unsigned public event would stay, and Concord signs inside quartz's
    `ConcordActions`. Both already clear the composer on send.
- **Second UI round done:** more actions show on tap, and screens move before the work:
  - **Delete:** the user's own notes leave every feed on tap (`HiddenUsersState.beginDelete`,
    `LiveHiddenUsers.pendingDeletedNotes`) and come back if signing fails.
  - **Unblock:** the user shows again on tap (`beginShow`), until the signed lists drop them or
    3 s pass; a failure hides them again.
  - **Other follow buttons:** hashtags, geohashes, communities, public and ephemeral chats, relay
    feeds, algo feeds, follow sets, emoji packs and people-list or follow-pack members use
    `PendingActions.Key.InList`. An emoji pack that can't be loaded rolls back
    (`launchPendingChecked`).
  - **Answers:** a poll vote, an RSVP and the drawer status show the choice on tap
    (`PendingActions.Key.Answer`).
  - **Profile:** it is published as soon as it is signed, before the identities are signed.
  - **Blossom servers:** the list already edits on screen first; a failed publish now puts the
    saved list back.
  - **Broadcast:** the note menu's Broadcast always goes through the tracker, and its entry is
    marked `alwaysShown`, so the progress banner shows it even with tracked broadcasts off (the
    Simplified default). With them off, the banner shows only those (`shownInBanner`); posts and
    reactions stay as the setting says. Decided by the user on 2026-12-10.
  - **Account switch and logout:** the screen moves to "Loading account" on tap. Logging out no
    longer waits on the signer logouts and the device-group sign-out (up to 15 s) with the old
    account on screen. Android's always-on notification service ignores that Loading.
  - **Menus:** Copy (text, user, note id, raw JSON) closes the menu on tap and copies on the
    account's scope.
  - **Wallet:** every wallet screen opens on the last balance the wallet reported
    (`Account.lastWalletBalances`), and a paid invoice comes off it as soon as the wallet confirms.
  - **Draft open is left as is:** drafts are decrypted as they arrive, the list shows a draft only
    once it is decrypted, and the editors read it from the cache, so opening one does not wait.
- **Phase 2 done** (S2, S3, S8):
  - **S2:** every list edit in `Account` goes through `ListEditLocks`, one lock per list held from
    build through sign to consume, so a second tap builds on the first's result instead of the same
    base. A version is stamped past the last one this lock signed and past the version in the
    cache: on a tie with a version from elsewhere it waits into the next second and rebuilds once
    (at most 2 s; a version from a clock far ahead is not waited for). Edits queue rather than
    coalesce into one sign: each tap still costs one signature, but none is lost.
    `AccountListEditsTest` loses a follow in each of its two tests without the lock.
  - **S3:** mute, block, ephemeral-chat and bookmark edits build from the plaintext the app
    already holds (Quartz's `PrivateTagsCache`), and the version just signed is seeded with its private
    tags, so it is not decrypted again. A mute costs encrypt + sign (was decrypt + encrypt + sign
    + decrypt); a private bookmark decrypts the list once in total. `AccountPrivateListEditsTest`
    counts the signer calls. The seeding lives in `commons` until quartz has
    `PrivateTagArrayEventCache.put`; move it there with the next quartz release. Still decrypting
    on each edit, through quartz's builders: relay-group, git-repository and trust-provider lists,
    follow, interest and bookmark sets, starter packs and emoji packs; `BookmarkSetsState` also
    re-decrypts every set on any change.
  - **S8:** the Concord confirms the user waits on (control editions, create, invite list, link
    revoke and remint, direct invite) return on the first relay that accepts; the client
    still queues the wrap to every relay. Leave, re-founding and rekey keep waiting for all of
    them: the client drops a leave's gated relays (and their AUTH) once it returns.
- **Audit fixes (2026-12-11):**
  - A delete that signs nothing (a room or a gift-wrapped delete that declines) brings its notes
    back, and the feeds rebuild for it, while a delete that went through keeps them hidden.
  - Muting a user again right after unmuting hides them at once.
  - A mined boost or reaction keeps its button lit until the mined event exists (at most 10 min).
  - Status edits queue under one lock, stamped past each other; the row shows the latest edit.
  - A failed logout or account switch goes back to the saved account, or the login screen,
    instead of staying on Loading.
  - The fast path for the user's own events reads a flag before taking its lock.
  - A public bookmark edit keeps the decrypted private part, so it is not decrypted again.
  - A Concord message that did not go out says so in the user's language.
- **Moved to Quartz (2026-12-11), adopted with Quartz 2.36.0:**
  - List edits are stamped with Quartz's `awaitCreatedAtToSupersede` (`ListEditLocks`), so a version
    from a clock far ahead is stepped past, not lost. Quartz's list builders default to
    `TimeUtils.nextCreatedAt(earlierVersion.createdAt)` too.
  - `PrivateListCache` is gone: the mute list, block list, ephemeral chats and bookmarks use Quartz's
    `PrivateTagsCache` (`PrivateTagArrayEventCache`, `PrivateReplaceableTagArrayEventCache`) and the
    `add`/`remove` overloads that take it, which build on the held plaintext and `put` the new
    version's. A restamped list carries its plaintext over (`carryPrivateTags`).
  - A sent NIP-17 message shows `RumorAssembler.assembleRumor(signer, template)` and wraps that
    same rumor (`NIP17Factory.wrapMessageNIP17`; the mined path seals it too), so the bubble and
    the copies recipients open share an id by construction, and the rumor costs no signer call.
    Signers that forward to another (`MeteringNostrSigner`, the gift-wrap prefetcher) forward
    `NostrSigner.finalTags`, which also puts the client tag into a mined template's tags.

## The problem

Almost every action does the work first and lets the screen follow:

```
tap → launchSigner (IO hop) → read list → [decrypt] → build → [encrypt] → sign → publish → justConsumeMyOwnEvent
    → note/list flow emits → [sample / debounce / bundler] → recomposition
```

With a local key the signer steps take milliseconds and what the user feels is the bracketed delays
at the end. With a NIP-46 bunker or a NIP-55 app each signer step is a round trip of hundreds of
milliseconds to seconds (and an approval prompt), and the button looks dead the whole time: no
pending state exists anywhere except the Marmot and NIP-17 chat bubbles, follow packs' "follow all"
and relay-group Join.

The fix is the same everywhere: **the screen moves on the tap, the work runs behind it, and the
screen reconciles (or rolls back with a notice) when the work ends.**

## Systemic causes (fix once, every action gets faster)

### S1. No pending state between tap and signed event
`BaseAccountViewModel.launchSigner` (`core/commons/.../viewmodels/BaseAccountViewModel.kt:1836`) launches
and forgets. The UI only learns the outcome from the cache. Consequences beyond slowness:

- **Double taps sign twice.** The "already done?" checks (`ReactionAction.kt:211`, `Account.kt:2218`,
  `tryBoost`, `deleteOwn`) read state that only changes after signing, so a second tap while the
  first is with the signer signs a second like, repost or deletion (two Amber prompts, count +2).
  Only the PoW path dedupes (`powQueue.cancelByKey`); `mineInBackground` for reposts has no key.
- Toggles cannot be undone while pending (Follow → Unfollow both run against the same base).

### S2. Read-modify-sign list edits are not serialized, and same-second edits lose (verified)
Every replaceable list (kind 3, 10000, 10003, 10015, 10004, 10005, 10009, 10012, 30000 sets…) is
edited by reading `note.event`, building a new version and signing it, with no lock:

- The live `nip02FollowLists/Kind3FollowListState` (used by `Account.kt:96`) has no mutex. The copy
  in `nip02FollowList/` that has one is dead code, and its lock is released before the consume, so
  it would not have helped.
- New versions are stamped `TimeUtils.now()` (`ContactListEvent.followUser`, quartz
  `ContactListEvent.kt:126`). Two edits in the same second tie, and NIP-01 supersession
  (`ReplaceableSupersession.kt:34`) keeps the **lexically smaller id**: the later edit is dropped
  about half the time, **even with a local key** (two Follow taps on user cards within a second).
- With a remote signer, two edits launched during one signing both build from the same base and the
  second overwrites the first, locally and on relays.

Precedents already in the code: `profileBadgesMutex` (`Account.kt:2944`), `muteSetEditLock`
(`Account.kt:3950`), `DrssState.nextCreatedAt` (`drss/DrssState.kt:286`), `AgentKeyEvent.nextCreatedAt`.

### S3. Private lists cost ~4 signer round trips per edit
`MuteListEvent.add` (quartz `nip51Lists/muteList/MuteListEvent.kt:126`), `BookmarkListEvent.add`
(`:122-144`) and their siblings decrypt the earlier version through `privateTags(signer)`, bypassing
the app's decryption caches, then encrypt and sign. After the consume, the list state decrypts the
new ciphertext again because `PrivateTagArrayEventCache` cannot be seeded. Decrypt + encrypt + sign +
decrypt, sequentially, before a mute, hidden word, private bookmark, hashtag/geohash/community/chat
follow or private people-list edit shows. `BookmarkListState.privateBookmarks` (`:73-105`) has no
cache at all and `BookmarkSetsState.listFeedFlow` (`:104-109`) re-decrypts every set on any change.

### S4. Observers that wait out a window even for one change (verified)
`.sample(n)` emits at the end of each window, so an isolated change waits up to n ms:

| Observer | Window |
|---|---|
| `observeNoteReactionCount`, `observeNoteRepostCount`, `observeNoteMinichatReplyCount` (`core/commonsUI/.../relayClient/event/EventObservers.kt:267, 305, 384`) | 200 ms |
| `observeUserTagFollowCount` (`AccountUserObservers.kt:148`) | 1000 ms |
| bookmark, pinned, tag-follow counts (`AccountUserObservers.kt:176, 225, 238, 269`) | 200 ms |
| `BookmarkListState`, `OldBookmarkListState`, `PinListState`, `GitRepositoryListState` | `debounce(100)` |

The house leading-edge pattern already exists for the reply count
(`BaseAccountViewModel.kt:987-993`: `conflate()` + `transform { emit(it); delay(200) }`): first value
at once, later ones at most every 200 ms. Use it everywhere a user action is observed.

### S5. Own events go through the same bundlers as relay traffic (verified)
`LocalCacheFlow` (`core/commons/.../model/cache/EventCache.kt:5031-5047`) hands new and deleted notes to
feeds through `BundledInsert(1000)`; feeds add `BasicBundledInsert(250)` (`FeedContentState.kt:336-337`,
`ChannelFeedContentState.kt:138`, 1000 ms in `CardFeedContentState.kt:563`). Both are leading-edge but
hold a tail, and with relays streaming they are almost always in it: **my own post, reply, boost or
delete reaches the home, profile, thread or video feed 0–1.25 s after the composer closes.** The
thread screen re-assembles the whole thread per bundle. DMs and chats already bypass this
(`newNotesPreProcessor.consume`, `changesFlow`).

`justConsumeMyOwnEvent` already marks the event (`LocallySignedEvents.mark`, `EventCache.kt:3938`),
so the bypass is a check at `refreshNewNoteObservers` / `refreshDeletedNoteObservers`.

### S6. Feeds wait 2 s to drop a muted user or apply a setting (verified)
`FeedsKeptCurrent` (`core/commons/.../viewmodels/FeedsKeptCurrent.kt:80-97`) debounces both the input
changes and the hidden-users changes by 2 s, even on the cheap `refilter()` path for "hides more".
It also rebuilds every Home feed again 2 s after a top-nav list switch that the screen already rebuilt.

### S7. Publish before consume
`Account.delete` (`Account.kt:2353-2354`), `repostNow` (`:2440-2441`) and
`EventBroadcaster.sendMyPublicAndPrivateOutbox(List)` (`EventBroadcaster.kt:175-179`) call
`client.publish` (synchronous: per-relay outbox marking, sends, `reconnect`) before
`justConsumeMyOwnEvent`. The single-event paths already consume first.

### S8. Waiting for every relay where one is enough (verified)
`publishAndConfirm` defaults to `untilFirstAccept = false` (quartz `NostrClientPublishExt.kt:132`).
Concord's `publishConcordWrapConfirmed` (`AccountConcordActions.kt:1772-1788`) and about a dozen
other Concord call sites (create, invite, leave, refounding, rekey) wait for every community relay,
up to 15 s with one dead relay, before the change is ingested and shown.

## Bugs found along the way (not latency, fix regardless)

1. **Concord loses the message on a silent failure.** `ConcordNewMessageViewModel.sendPost`
   (`core/commonsUI/.../concord/send/ConcordNewMessageViewModel.kt:224-227`) ignores the `false` from
   `sendConcordChannelMessage` and clears the text. **(verified)**
2. **Zap errors are dropped once the note scrolls away.** Progress and error toasts go through the
   row's `rememberCoroutineScope` (`core/commonsUI/.../note/ReactionsRow.kt:1285-1313`); NWC timeouts
   (up to 60 s) and CLINK failures arrive after the scope is cancelled. **(verified)**
3. **Cashu-melt zaps never show in the counter until the receipt.** `ObserveZapAmountText`
   (`ZapAmountText.kt:66`) only takes the pending-aware branch when `zapPayments` is non-empty.
   **(verified)**
4. **Lists published over the real one when not loaded yet.** `MuteListState:91,125`,
   `InterestListState:92`, `GeohashListState:92`, `BookmarkListState:223`, `Kind3FollowListState:128,142`
   build a fresh list when `note.event` is null; only `addEmojiPack` guards with `lookUpOwnReplaceable`.
5. **Comment and long-form composers empty the text before signing** (`CommentPostViewModel.kt:631`,
   `LongFormPostViewModel.kt:390`): a signer failure loses it.
6. **Public/group/live chat loses text on a signer failure** (`ChannelNewMessageViewModel.kt:429`):
   cleared first, never restored. Nest chat and NewPublicMessage likewise.
7. **NIP-29 non-Buzz pin refusals can never surface**: fire-and-forget returns `null`, so `PinRefused`
   (`BaseAccountViewModel.kt:2010`) cannot fire.
8. **Synced-setting writes can land out of order**: applied on the multi-threaded IO pool by two
   `launchSigner`s; `applyBottomBarItems` (`Account.kt:1834-1842`) shows the synchronous way.
9. `markZapInFlight` starts a 45 s timer per call, so a second zap on a note is cleared by the first
   one's timer.

## Findings by area, ranked by how often users hit them

Columns: what the user does · what it waits for today · fix.

### Note actions
| Action | Waits for | Fix |
|---|---|---|
| Like / react (`ReactionsRow.kt:1086`, picker `:1896`) | sign; count +≤200 ms | pending overlay (S1); leading-edge count (S4) |
| Un-react (`BaseAccountViewModel.kt:583`) | sign, publish, then consume | S7 + overlay |
| Boost / un-boost (`:1579`, `tryBoost` `:3073`) | sign; publish first on direct path | S7 + overlay; PoW dedupe key |
| Delete own note | sign; publish first; +1 s bundler before the feed drops it | optimistic hide set, S5, S7 |
| Mute thread, hide/block user, report + hide | decrypt+encrypt+sign+decrypt, then 2 s feed debounce | call `hiddenUsers.hideUser` before launching (`Account.hideUser`, `Account.kt:4316`, never does, **verified**); muted-thread transient set; S2, S3, S6 |
| Unblock (`Account.showUser`, `:4332`) | two full list rewrites in sequence, transient flip last | flip first, skip lists that don't hold the user, run in parallel |
| Bookmark public/private, add to list, pin | private: 3–4 RTs; `debounce(100)`; no lock | overlay, S2, S3, S4 |
| Broadcast | nothing shown at all | tracked broadcast or a notice |
| Zap button | progress sits at 2% through remote signing | indeterminate state on tap |

### Profile and lists
Follow/unfollow (user, hashtag, geohash, community, channels, relay feeds, algo feeds), people-list
membership, emoji packs: all wait on S2/S3 and show nothing pending (`FollowButtons.kt:47-75` has no
pending parameter). Report user signs the report (maybe after PoW) before the hide starts
(`BaseAccountViewModel.kt:1568`). Relay-group join/leave signs the 9021/9022 then the 10009 in
sequence (`AccountRelayGroupActions.kt:124-131, 422-426`). New/deleted people lists appear through
the 1 s bundle (`FollowSetsState.kt:204, 270` don't `forceRefresh()`). Onboarding import navigates
Home before the kind 3 is signed.

### Posting and messaging
| Path | Waits for before the composer clears / the message shows | Fix |
|---|---|---|
| NIP-17 DM (`ChatNewMessageViewModel.kt:447-464`) | linked images (≤3 s), rumor sign, encrypt+sign per recipient; no spinner; double tap sends twice | build the rumor locally (`RumorAssembler`, the rumor signature is discarded anyway: `Rumor.kt:64`), echo with `markSending` + consume, clear, seal/wrap on `account.scope`, `markFailed` + retry |
| Short note / reply / quote / poll | upload, sign, **draft deletion (2 RTs) inline** (`ShortNotePostViewModel.kt:1438`) | delete the draft on `account.scope` as `ChatNewMessageViewModel.kt:461` does |
| Comment, long-form | same, with an already empty composer | same; keep text until signed |
| Public chat, NIP-29, live, geohash | Buzz join (1+ RTs) before clear; bubble after sign | `markSending` echo before signing; restore text on failure |
| Concord | rumor sign before clear; no busy guard | echo before signing; check the result (bug 1) |
| Edits (kind 1010) | sign; `canPost()` stays true | `tryStartPosting`/`isBusy` |
| Draft autosave | a save in flight sits ahead of Send in the bunker queue | cancel the draft job on Send |

Model to copy: **Marmot** (`MarmotNewMessageViewModel.kt:178-217`, `beginMarmotGroupMessage`
`BaseAccountViewModel.kt:2645-2670`): pending bubble, background send, failure on the bubble with retry.

NIP-17 trade-off for the maintainer: without the rumor signature, Amber/bunker approval shows the
seal (kind 13) instead of the readable kind 14.

### Zaps and wallets
- Zap requests are all signed before any LNURL HTTP starts (`ZapPaymentHandler.kt:294`); the 9734
  needs only the amount and the lnurl. Run sign and `GET lnurlp` concurrently per recipient.
- The lnurlp document is fetched on every zap (`LightningInvoiceResolver.kt:151`). Quartz's
  `LnurlEndpointCache` already holds it but keeps only `nostrPubkey`/`allowsNostr`. Keep `callback`,
  min/max and `commentAllowed` with a TTL and prefetch on press-down / dialog open (additive quartz API).
- No pending amount after CLINK or external-wallet handoff; Cashu registers the zap only after three
  bookkeeping signatures (`CashuMeltRail.kt:102`). One own-pending entry per note covers all rails.
- Wallet screens start blank every time (a new `WalletViewModel` per screen). Keep an account-scoped
  last balance and decrement on pay.

### Navigation and screens
- Every navigation and back press waits for the keyboard to settle, up to 700 ms
  (`ImeSettler.kt:34`, `Nav.kt:95-116`), typically 200–300 ms when the keyboard is up. **(verified)**
  Deliberate (stranded-inset bug); freeze the leaving screen's `imePadding` instead of serializing.
- `Nav.open` launches dispatched (`RememberNavs.kt:46`): use `CoroutineStart.UNDISPATCHED`.
- Thread and chat screens open on a spinner frame, build on IO, then crossfade 100 ms
  (`FeedContentState.kt:78`, `FeedView.kt:131`) though the tapped note is cached: seed
  `FeedState.Loaded(listOf(note))`, no crossfade on the first load.
- Top-nav list switch keeps the old feed up while ~50k notes are re-walked for 3–4 feeds, then
  `FeedsKeptCurrent` walks them again 2 s later (S6). Show progress at once; drop the duplicate.
- Logout waits up to 15 s on device-group sign-out (`AccountSessionManager.kt:756-781`) with the old
  account on screen; account switch 50–300 ms of disk/Keystore with no feedback. Switch first.
- Opening a draft decrypts before navigating (`RouteMaker.kt:531-536`): use `preCachedDraft` or
  decrypt on the destination.
- Menus dismiss after the clipboard write / JSON pretty-print (`NoteActionSections.kt:247-270`,
  one of them from IO); long-form markdown parses in composition when not prefetched
  (`RenderDocument.kt:186`).

### Settings and rooms
Already right, and the pattern to copy: synced settings write local state before signing;
`pickerPublisher` (`BaseAccountViewModel.kt:2244-2262`) and `RelayListAutoSaver` apply on the UI
thread and publish debounced and serialized. To fix:
- Concord pin/unpin, leave, remove member, ban: S8, plus "Removing…" / done / failed notices and a
  local pending-leave set (the comment at `ConcordChannelListScreen.kt:924` says the list edit is
  local; it isn't).
- NIP-29 pin/roles/metadata appear only when the relay republishes 39000-39002: optimistic, rolled
  back on refusal (bug 7).
- Poll vote, calendar RSVP, user status, community approve, profile save (two signatures before the
  header changes), Blossom server list (one sign per edit, snaps back on re-entry): local pending
  value until the event lands.
- Burst toggles of synced settings sign once each: route them through `pickerPublisher` after a
  local snapshot, so N toggles cost one signature.

## The design

### 1. `PendingActions` (commons)
One account-scoped store, written **synchronously on the tap**, read by every observer:

```kotlin
// key: (target id, action) e.g. (noteId, React("+")), (noteId, Boost), (pubkey, Follow), (listAddr, Add(item))
class PendingActions {
    val state: StateFlow<PersistentMap<PendingKey, Pending>>   // Pending(target state, job)
    fun begin(key, target, work: suspend () -> Unit): Job?      // null when key already pending → toggle/cancel
}
```

- `begin` refuses or reverses a second tap on a pending key (cancel the job if signing hasn't
  returned; otherwise queue the reverse), so no action is signed twice.
- Cleared when the signed event is consumed; on `SignerExceptions` or error it rolls back and posts
  a `UserNotice`. Work runs on `account.scope`, not `viewModelScope`, so it survives leaving the screen.
- Observers `combine` the cache flow with the pending entry for their key and render the target state
  (optionally with a pending tint). The existing `transientHiddenUsers`, `RelayGroupMembership.PENDING`,
  `ChatDeliveryTracker` and `zapsInFlight` become instances of it, or stay and follow the same contract.

### 2. `ListEditor` per replaceable list (commons, with quartz helpers)
- One `Mutex` per list address held across read → build → sign → `justConsumeMyOwnEvent`.
- `createdAt = max(now, previous.createdAt + 1)` for every list edit (quartz builders take `createdAt`).
- Coalesce: edits queued while a sign is in flight merge into the next single sign.
- Build from the cached plaintext; after signing, seed the decryption cache with the tags just
  encrypted (quartz: `PrivateTagArrayEventCache.put(event, tags)`, additive). 4 RTs → 2.
- Refuse to build from nothing when the list was never loaded (bug 4).

### 3. Delivery path for my own events
- `LocallySignedEvents` bypass in `LocalCacheFlow` and in `FeedContentState.updateFeedWith` (S5).
- Leading-edge throttle helper (`Flow<T>.throttleLatest(ms)`) replacing `sample`/`debounce` in the
  observers of S4 and in `FeedsKeptCurrent` for the "hides more" path (S6).
- Consume before publish everywhere (S7). `untilFirstAccept = true` where "landed somewhere" is
  enough (S8).

## Order of work

| Phase | Scope | Why first |
|---|---|---|
| 0 | Bugs 1–9 | Data loss and lost errors; small, independent |
| 1 | S4 throttle, S5 bypass, S6 refilter, S7 order, `hiddenUsers.hideUser` on mute, draft delete off the critical path | Local-key users feel these today; no new concepts, each a few lines |
| 2 | `ListEditor` (S2, S3) + quartz additions (`PrivateTagArrayEventCache.put`, `createdAt` bump) | Correctness under fast taps; halves private-list latency |
| 3 | `PendingActions` + the note action bar, follow buttons, bookmarks, mute/block | The remote-signer experience; the biggest visible change |
| 4 | Composers and chats onto the Marmot pattern (NIP-17 local rumor, echo before signing) | Needs the NIP-17 approval decision |
| 5 | Zap pipeline (concurrent sign + LNURL, LNURL cache/prefetch, own-pending zap entry, VM-scoped progress) | Needs the quartz `LnurlEndpointInfo` addition |
| 6 | Navigation: IME settle, undispatched open, seeded thread, list-switch progress, logout/switch first | Each is local to its screen |
| 7 | Settings and rooms: Concord `untilFirstAccept` + notices, NIP-29 optimistic roles, poll/RSVP/status/profile pending values, burst toggles through `pickerPublisher` | Lower frequency |

### How to check each phase
- Unit tests in `core/commons/jvmTest` with a **slow fake signer** (a `NostrSigner` that suspends until
  released) assert: the pending state is visible before the signer returns; a second tap while
  pending signs nothing; two rapid list edits both survive; a signer failure rolls back and notifies.
  `ShortNotePostSignerFailureTest` is the existing model.
- A same-second test for S2: two follows with a frozen clock must both be in the final kind 3.
- Desktop headless run (`tools/desktop-run`) with the NIP-46 path against a local bunker for the
  visible checks; Android and iOS builds per `AGENTS.md`.
- A tap-to-frame measurement (a `Trace` section from click to first frame showing the new state) on
  the like, follow, mute and post paths, before and after, so the gains are measured, not estimated.
