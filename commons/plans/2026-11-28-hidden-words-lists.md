# Hidden Words Lists: shareable, subscribable word lists

_2026-11-28, updated 2026-11-30. Built and integration-tested: every build
step (1 to 12), the multi-pattern matcher and three state fixes are on
`feat/hidden-words-lists`, and local integration (step 13) passed on
2026-11-30. The two kinds, 30029 and 10026, are in quartz since 2.33.1; neither
is a row in NIP-51 yet (step 14). See "How it gets built"._

_Update 2026-12-24: both kinds are in NIP-51, whose mute set also takes `p`, `t` and `e`. Lists now
hold and apply people, hashtags and threads too (`MuteSetEntries`), added from the same field as
words. "Not in this version" and "What a list holds" below describe the first version._

## Summary

A user can publish a named list of words (spam links, domains, phrases). Other
users subscribe to it, and posts that contain any of its words are hidden for
them, the same way their own hidden words hide posts. Only the owner's key can
change the list, and subscribers pick up each new version automatically.

Spam waves reuse a handful of links. Today every user adds each one to their own
mute list by hand. A list one person maintains serves everyone who opts in.

The list is a new NIP-51 set kind (a "mute set"). Subscriptions live in a new
standard list of the subscriber's own ("subscribed mute sets"), one `a` tag per
list. The mute list (kind 10000) is not touched. The UI calls the feature
**Hidden Words Lists**.

## Goals

- Create, rename, edit and delete word lists you own.
- Share a list as a link or in a note.
- Subscribe to and unsubscribe from someone else's list.
- Hide posts by subscribed words with the same matcher as the user's own hidden words.
- Say which list and which word hid a post, wherever a hidden-post placeholder
  already appears.
- Work on Android and desktop from shared code.

## Not in this version

Each is left for later.

- Browsing lists written by people you follow.
- List entries other than words (`p`, `t`, `e`).
- URL-aware matching (host match that ignores scheme, `www.` and path).
- A per-list log of what the list hid. Without it, a curator who adds a common
  word ("nostr", "bitcoin") thins a subscriber's feeds and nothing in a feed
  says so; the subscriber finds out from a placeholder in a thread or by
  reading the list. The 3-character minimum does not prevent this.
- A list image in the UI.
- Hiding NIP-17 direct messages by words, own or subscribed. Main matches words
  against a legacy NIP-04 message only (see "Matching"), and this version keeps that.

## Decisions

| Question | Decision |
|---|---|
| What a list holds | Words only. A URL or domain is a word. |
| Where a subscription lives | An `a` tag in a new standard list, "subscribed mute sets". Not in the kind 10000 mute list. |
| Public or private subscription | Private, always: the `a` tag goes in the encrypted content. |
| How lists are found | Shared links only: a card wherever the list's `naddr` is quoted or opened. |
| What a subscriber is told | The hidden-post placeholder names the list and the matched word. Feeds drop hidden posts silently, as now. |
| Where the feature lives | Its own row and screen in Security Filters, below Hidden Words. |
| Name in the UI | "Hidden Words Lists". |
| Direct messages | Subscribed words hide a DM exactly where own hidden words do. Today that is a legacy NIP-04 message only: its bubble becomes a tap-to-show row and it is left out of Notifications. A NIP-17 message, which is what the app sends, is not matched by words of either kind (seen on two devices on 2026-11-29). Hiding those by words would change main for own hidden words too, so it is not part of the first version. |
| What Share hands out | `nostr:naddr1…`, with nothing copied to the share relay. The app's usual web link would open a page that cannot show the kind. Revisit when a site can. |
| What is kept on the device | The subscription list as signed (its private part stays encrypted) and the subscribed and own sets, which are public. The decrypted entries are not saved: a cold start asks the signer, as it does for private mutes. |
| Languages | English in the first version. Czech and Swedish follow later. |

## NIP research

No existing kind fits, and no open proposal covers it (NIPs repo PRs and issues
searched on 2026-11-28).

| Candidate | Why it doesn't fit |
|---|---|
| Kind 10000 mute list | One per user, no title. Amethyst writes its entries encrypted, so a subscriber would read nothing. |
| Kind 30007 kind mute sets | `p` tags only; the `d` tag is a kind number. |
| Kind 30000 with `d="mute"` | Deprecated in favour of kind 10000. |
| NIP-32 labels, NIP-56 reports, NIP-C4 moderation services (PR 1957) | They label or score events and pubkeys, not strings. |
| Primal's "mutelists" (kind 30000, `d="mutelists"`, `p` tags) | Applies other users' kind 10000. Never specified, and commented out in Primal's web client. |

NIP-51 already has the shape: a standard list that points at sets with `a`
tags. Favorite follow sets (10021) is a list of `a` pointers to follow sets
(30000). Interests (10015) points at interest sets (30015) and Emojis (10030)
at emoji sets (30030); those numbers pair up. The two proposed here do not: no
pair near the other sets is free of use on relays (see "Protocol").

## Protocol

**The kinds are 30029 (the set) and 10026 (the subscription list).** Neither is
a row in NIP-51 yet. The maintainer's rule was to pick numbers nobody uses, so
they were chosen by what relays hold, and quartz has carried them since 2.33.1.
A NIP-51 pull request proposes the two rows.

How they were chosen (2026-11-28). A number is free only if it is in no
registry **and** nobody publishes it, so three things were checked: the NIPs
README and NIP-51, quartz, and what relays actually hold (seven public relays
asked through `amy`, and the kind census in `tools/kind-census/data/2026-10-08`,
2.36 million events from 355 relays).

- The first placeholders, 30010 and 10010, are unregistered but in use. Kind
  10010 carries another client's replaceable lists of `p` tags (27 authors in
  the 30 newest events), and 30010 an unrelated app's presence events. A
  replaceable kind shared with another client is the clobbering the separate
  list is meant to avoid (see below), so both were dropped.
- 10026: in no registry, not in quartz, no events on the relays asked, absent
  from the census.
- 30029: the same. A closed, never-merged NIPs pull request (1043, an audio
  track NIP) once planned it for albums; no such events were found. 30026, which
  would have paired with 10026, has two check-in events from a travel site, so
  it was passed over.
- Other numbers near the sets that were probed and are in use: 30014, 30016,
  30022, 30025, 30028, and 10014, 10016, 10022, 10029 among the lists. Open
  pull request 2489 claims 30027. Quartz also uses list numbers the README does
  not show (10023, 10044, 10058, 10081, 10086 to 10090), so check both before
  proposing another.

A second look on 2026-11-30, at the relays the kind crawler at
kinds.amethyst.social asks (820 asked, 288 answered): 10026 held nothing but
this feature's own test accounts, and 30029 one event of another author, seed
data of an unrelated project from July 2026. The other free set numbers asked
then (30011, 30012, 30013, 30021) were each in use by eight or more authors.

The relay check is a sample, not proof that a number is unused.

### The mute set

Addressable, so the newest version replaces the old one and only its author can
publish one.

```json
{
  "kind": 30029,
  "pubkey": "<curator pubkey>",
  "tags": [
    ["d", "k3x9q2"],
    ["title", "Crypto giveaway spam"],
    ["description", "Links and phrases from the airdrop spam waves. Updated weekly."],
    ["word", "claim-airdrop.xyz"],
    ["word", "free-btc-giveaway.top"],
    ["word", "dm me to double your sats"]
  ],
  "content": ""
}
```

- `d` is a random identifier, so two lists never collide and a rename doesn't
  change the address.
- `title`, `description` and `image` are the optional NIP-51 set tags.
- The NIP row lists the same expected items as the mute list: `p`, `t`, `word`,
  `e`. Amethyst reads and writes only `word` in this version. When it edits a
  set, it carries every other tag forward unchanged.
- Entries are public. NIP-51 lets any set hold encrypted entries too, but a
  subscriber can't read them, so Amethyst never writes them here.

### The subscription list

A new standard list, one per user, replaceable. Each subscription is an `a` tag
inside the encrypted content:

```json
{
  "kind": 10026,
  "pubkey": "<subscriber pubkey>",
  "tags": [],
  "content": "<NIP-44 ciphertext of the entries below>"
}
```

```json
[
  ["a", "30029:<curator pubkey>:k3x9q2", "wss://relay.example.com"],
  ["a", "30029:<another curator>:f8m2ab", "wss://nos.lol"]
]
```

The third element is a relay hint: where the subscriber's client saw the set.
The NIP allows public entries too; Amethyst writes private ones only.

### Why a separate list and not the mute list

The first draft put the `a` tags in the kind 10000 mute list, to propose one
kind instead of two. That was dropped, for these reasons:

- **Other clients can't clobber it.** A client that rewrites kind 10000 from
  its own model and drops tags it doesn't know would unsubscribe the user
  without a word, and nothing could detect it: the mute-list backup check
  compares private entries as one encrypted blob. Other clients clobbering
  lists has been a problem before. No client writes a kind it has never heard
  of.
- **It scales.** Mute lists hold hundreds of entries. Each subscribe would
  decrypt, re-encrypt and republish all of them, and the encrypted part has a
  ceiling (NIP-44 plaintext is at most 65,535 bytes) that a large enough mute
  list reaches. The new list is a few hundred bytes.
- **Fewer lost writes.** A replaceable event is last-write-wins. Muting someone
  on a phone while subscribing on a laptop would race on one event; now they
  are two.
- **No existing kind changes meaning.** Kind 10000 keeps the items every client
  already expects. A client that never learns of this feature sees and loses
  nothing.
- **It can be thrown away.** If the proposal changes shape, a dedicated list is
  replaced or abandoned. Tags written into people's mute lists would stay
  there.

The cost is a second kind number and one more small event to fetch at startup.

### Deleting a set

A NIP-09 deletion request (kind 5) with an `a` tag for the set's address. It
covers versions up to the deletion's `created_at`; a version published after it
is a live list again.

### The NIP-51 pull request

Two new rows, and no change to any existing one:

1. Sets table: "Mute sets | 30029 | named groups of things to mute that others
   can subscribe to | `"p"`, `"t"`, `"word"`, `"e"`".
2. Standard lists table: "Subscribed mute sets | 10026 | mute sets the user
   applies on top of their own mute list | `"a"` (kind:30029 mute sets)".

## Client rules

**Matching.** Subscribed words join the user's own in one `HiddenWordsMatcher`,
so they are matched exactly where hidden words are today, by case-insensitive
substring:

- `Note.isHiddenFor`: the content of a `BaseThreadedEvent`, the scope of a
  `CommentEvent`, every hashtag, and the author's profile fields.
- `Account.isDecryptedContentHidden`: the decrypted text of an
  `EncryptedDmEvent`.
- User search (`CacheSearch`): a user whose profile holds a hidden word is left
  out of the results.

No new place is matched and none is removed.

**Own words.** "The user's own words" below means the words in their mute list
and in their block list; `HiddenUsersState` already merges both.

**Guardrails when reading a set.** These protect a subscriber from a careless or
hostile curator.

- A word is trimmed. A word shorter than 3 characters is ignored. The length is
  `String.length` (UTF-16 units), the same for every script. That keeps
  two-character words in Chinese, Japanese and Korean out of lists, and counts
  one emoji as two; both were weighed and accepted, to keep one simple rule.
- Only the first 1,000 words of a set are used.
- At most 5,000 subscribed words apply in total. Sets are counted in the
  order of the subscription list; a set that would take the total past the limit is not applied at all,
  and neither is any set after it. The user's own words don't count.

The total is the one that bounds the matcher: without it, ten subscriptions
would mean 10,000 words.

**The matcher carries these limits.** Both numbers hold with
`HiddenWordsMatcher` (`commons`, beside `HiddenUsersState`). It is built once
each time the words change, on `Dispatchers.IO`, and scans a text once whatever
the number of words: an Aho-Corasick automaton over a folded text that confirms
each candidate with the old two-case comparison, so it hides exactly what the
linear scan (`containsAny`, a scan per word) hid. An author's profile result is
remembered per profile version, so a feed scans each profile once, not once per
note. Measured with `HiddenWordsMatcherBenchmark` on an M5 Pro laptop with the
machine otherwise quiet (the emulator at a fraction of a core), both matchers
in the same run:

| 50-note page, short notes, typical profiles | 20 words | 5,000 words |
|---|---|---|
| linear scan, through `isHiddenFor` | 0.82 ms | 212 ms |
| new matcher, a refilter | 0.018 ms | 0.028 ms |
| new matcher, the first pass for these words | 0.041 ms | 0.059 ms |

Long notes cost 0.23 ms a page at 5,000 words (728 ms linear). At 5,000
words 200 decrypted DMs cost 0.16 ms (371 ms linear) and the profile check over
300 search candidates 0.44 ms, 0.001 ms when the same candidates are searched
again (918 ms linear). Building the matcher at 5,000 words takes 2.0 ms, and it
holds about 1.4 MB: 1 MB of automaton (42,000 nodes) on top of the 0.4 MB of
terms the linear scan held. A phone is, by estimate, several times slower,
which is still well under a millisecond a page. What the limits bound now is
memory and building time, and both are small at 5,000 words.

**De-duplication.** The merged word list is de-duplicated on the lowercased
word before the matcher is built (`HiddenWordsMatcher.matcherTerms`), so "Foo"
in one list and "foo" in another are matched once.

**Guardrails when editing a set.** The editor lowercases, trims and
de-duplicates each word, refuses a word shorter than 3 characters with an inline
message, and refuses to add past 1,000 words.

**Publishing.** Each add or remove publishes a new version of the set at once, as
hidden words do today. There is no Save step.

**Owning is not subscribing.** A list hides nothing for its owner unless they
subscribe to it. The editor has a "Hide these for me too" switch, which is an
ordinary subscription to your own list, on by default.

**Creating a list is two writes.** The set is signed and sent first. Then, if
the switch is on, the subscription list is decrypted, re-encrypted with the new
`a` tag, signed and sent. With an external signer (NIP-55 app or NIP-46 bunker) the
second write can be refused or time out after the first has gone out. In that
case the list exists, the editor opens with the switch off and the existing
signer error is shown; turning the switch on retries the subscription. The app
never withdraws the set because the subscription failed. The second write can
also fail because the subscription list is not known yet (below); the same
holds then, with that message in place of the signer error.

**An edit never starts from "no list" by mistake.** A subscribe or an
unsubscribe builds on the subscription list in the cache, else on the saved
copy. With neither (a new device or a fresh login, before the account-data
request has brought the list) it first asks the account's outbox relays for the
list, as the emoji list does before its first write. While the account's relay
list is not known either, that outbox is only the app's defaults standing in
for it, so the relay list is looked for first: found, its write relays are the
ones asked; when a relay answers that the account has none, the defaults are
its outbox; when none answers, the list is not loaded. A list that comes back goes
into the cache and the edit builds on it, so an unsubscribe removes the entry
rather than reporting "not subscribed". Only when a relay answers without a list
does a subscribe start a new one. When no relay answers, nothing is signed or
sent, and the user is told their subscriptions have not arrived from their
relays yet (`MuteSetSubscriptionNotice.ListNotLoaded`); trying again once the
relays connect works. The lookup waits as relays do elsewhere: until each relay
has answered, or a few seconds of silence.

**A refused decryption is tried again.** If the signer refuses or times out
while decrypting the subscription list, the list shows its public entries only
(which this client never writes) until the private part is read. The decryption
is tried again 10 seconds later. After a timeout, or a signer app that can only
answer from the foreground, it keeps being tried, twice as long apart each time
up to every 5 minutes, with no cap, so a bunker that is away for an hour comes
back. A refusal by hand is the user's answer for that version of the list: they
see at most two prompts, the first read and one retry. An edit (subscribe,
unsubscribe, the editor's switch) still asks, and when the signer allows it the
entries come back. The retries also stop when the list is read, when it changes
(which starts over), or when the signer's answer will not change (a read-only
account, a key that cannot decrypt, an app that refused for good or is gone).
The saved sets are never dropped while the list is read only in part.

**Set states for a subscriber.**

| State | Meaning | Words apply | Shown as |
|---|---|---|---|
| Loaded | The set arrived from a relay this session | Yes | Normal row |
| Remembered | Not seen this session; a copy is saved on the device | Yes | Normal row |
| Unavailable | A deletion newer than every known version was seen, or the set was never loaded | No | "Unavailable list" with Remove |
| Over the limit | Loaded or Remembered, but the total word limit was reached before it | No | Normal row marked "Not applied: word limit reached" |

A saved copy keeps applying while the device is offline or relays are slow, so
spam doesn't reappear at each launch. A seen deletion clears the saved copy. If
the curator publishes a version newer than the deletion, the set is Loaded
again.

**The owner's own sets are saved too.** The latest version of each set the
account owns is kept on the device and restored at start, so "Your lists" shows
them, and the editor can edit them, while the device is offline or relays are
slow. An edit then builds on the restored version, the latest this device
knows, as any offline edit of a replaceable event does. A saved set is dropped
only when a deletion of it is seen: made here, or a kind 5 from another device,
which the account-data request asks for among the account's latest events. A
set the account both owns and subscribes to is in both copies and shows once in
each place.

**Attribution.** The feed path keeps asking a yes/no question. A second function
runs only when a hidden-post placeholder is drawn. That placeholder
(`HiddenNoteByMe`) is drawn for every hiding reason, so the function repeats
`isHiddenFor`'s other checks first and names a list only when none of them
applies:

1. A blocked or spamming author, a muted thread, sensitive content or a muted
   hashtag: today's wording.
2. One of the user's own words matches: today's wording.
3. A subscribed list's word matches: the list and the word. If several lists
   match, the first in subscription-list order.

A repost is hidden when its target is, so for a repost the steps run on the
repost first and then on the target. A boost of a post that a list hid names
that list.

**Read-only accounts** can open and read lists. Subscribe, create and edit show
the "read-only user" message Hidden Words shows.

## Where the code goes

### quartz (its own repo)

- `nip51Lists/muteSet/MuteSetEvent` (kind, `d`, title, description, words,
  `create` / `addWord` / `removeWord` / `updateMetadata`, all preserving unknown
  tags) with its `TagArrayBuilderExt`. Template: `interestSet/InterestSetEvent`.
  Quartz already has `kindMuteSet/KindMuteSetEvent` (kind 30007); the KDoc of
  each names the other. The name stays general because the kind is specified as
  a general mute set; the NIP discussion may change it.
- `nip51Lists/subscribedMuteSetsList/SubscribedMuteSetsListEvent`: the
  subscription list, with `create` / `add` / `remove` taking an `isPrivate`
  flag and carrying unknown tags forward, and its diff class. Template:
  `favoriteFollowSetsList/FavoriteFollowSetsListEvent`, which is the same thing
  for follow sets. `MuteListEvent`, `MuteTag` and `MuteListDiff` are not
  touched.
- Both kinds registered as the `nostr-expert` skill's table requires: the event
  factory, `KindNames`, the searchable decision, the regenerated catalog.
- Tests: build and parse round trips; unknown tags preserved when a set is
  edited; an `a` tag for another kind is not read as a subscription; adding and
  removing a subscription leaves every other entry of the list in place; the
  same address added twice is kept once.

Both were released in quartz 2.33.1, which `gradle/libs.versions.toml` names.
While the feature was being built they lived on a local branch of a checkout at
`../quartz`, used through `-PquartzDir=../quartz`.

### `commons`

- `model/nip51Lists/muteSets/OwnedMuteSetsState`: the account's own sets as a
  flow, and create, rename, add word, remove word, delete. Template:
  `interestSets/InterestSetsState`.
- `model/nip51Lists/subscribedMuteSetsList/SubscribedMuteSetsListState` and its
  decryption cache: the subscription list as a flow of addresses, plus
  `subscribe(address, relayHint)` and `unsubscribe(address)`, both private.
  Template: `favoriteFollowSetsLists/FavoriteFollowSetsListState`.
  `MuteListState` is not touched.
- `model/nip51Lists/muteSets/SubscribedMuteSetsState`: turns the subscribed
  addresses into a `StateFlow<List<SubscribedMuteSet>>` (address, title,
  curator, words after guardrails, state), and applies the total word limit. `nip30CustomEmojis/EmojiPackState`
  is the template for resolving addresses into addressable notes and combining
  their flows, and for nothing else (see the loader below).
- Relay loading, alive for as long as the account is:
  - Own sets and the subscription list: add both kinds to the account-data
    kinds in
    `relayClient/reqCommand/account/metadata/FilterAccountInfoAndListsFromKey.kt`
    (where `InterestSetEvent.KIND` and `FavoriteFollowSetsListEvent.KIND`
    already are). Not `relayClient/account/metadata/FilterBasicAccountInfoFromKeys.kt`:
    that one serves the account switcher's other accounts, one event per kind.
  - Both kinds need a branch in `EventCache.justConsumeInnerInner`, or the
    events are dropped as "Event Not Supported".
  - Subscribed sets: a new account-scoped filter (kind, author, `d`) sent to
    the hint relay and the curator's outbox relays:
    `relayClient/account/metadata/FilterSubscribedMuteSets.kt`, run by its own
    `SubscribedMuteSetsEoseManager` for as long as the account is active.
  - Selected emoji packs are **not** the model: they load from
    `WatchAndLoadMyEmojiList`, a composable that runs only while a composer or
    the reaction dialog is open.
- A saved copy of the last-known subscription list and subscribed sets in
  `AccountSettings`, beside `backupMuteList`. Both are needed: without the
  list, a cold start doesn't know which sets apply. The account's own sets have
  a copy of their own (`OwnedMuteSetsSavedCopy`), restored by
  `OwnedMuteSetsState`.
- `HiddenUsersState` takes the subscribed sets as a new input. In
  `LiveHiddenUsers`:
  - `hiddenWordsMatcher`, in place of `hiddenWordsCase`, is built from the
    de-duplicated union of own and list words, and handed out as the same
    instance while the words stay the same.
  - `hiddenWords` stays the user's own words. The Hidden Words screen, its
    count badge and `AccountObservers` read it.
  - A new `listWords: Set<String>` holds the subscribed words, and
    `spammersAddedOnly` and `FeedsKeptCurrent.onlyHidesMoreThan` compare it as
    they compare `hiddenWords`. Without that, a list change would look like
    "nothing but spammers changed" and feeds would not refilter.
  - Titles and per-list grouping stay out of `LiveHiddenUsers`, so a set
    version that changes only its title or description emits no new value.
- `Note.hiddenWordSource(choices, subscribedSets)`: implements the three
  attribution steps above, reading the per-list words from
  `SubscribedMuteSetsState`, and follows a repost to its target as
  `isHiddenFor` does. Returns null for steps 1 and 2.
- `Account`: thin actions that sign and send (`createMuteSet`,
  `addWordToMuteSet`, `subscribeToMuteSet`, and so on).
- View models for the create/rename form, the editor and the detail screen, in
  `commons/…/commons/muteSets/`. The hub has none: it collects the two flows.

### `commonsUI`

- A "Hidden Words Lists" row in `SecurityFiltersScreen`, with a count badge
  like its neighbours: the number of subscribed lists.
- `ui/screen/loggedIn/muteSets/`: the hub, the create/rename screen, the editor
  and the detail screen. Templates: `interestSets/` for the first two,
  `settings/HiddenWordsScreen` for the editor's rows and add field.
- A card renderer for the set in `NoteCompose`, and the kind added to
  `RenderableKinds` / `KindRegistry`.
- `HiddenNoteByMe` gains the attributed wording and a "View list" button at
  both call sites (`ThreadFeedView`, `BlockReportChecker`).
- Routes and their entries in `SharedDestinations`.
- Strings in `composeResources/values/strings.xml`. Word and list counts are
  `<plurals>`.

### `cli`

`amy muteset` over the same `commons` code: `list`, `show`, `create`, `edit`,
`add`, `remove`, `delete`, `subscriptions`, `subscribe`, `unsubscribe`. The
edits are `commons/…/actions/MuteSetActions`, which the app's state classes
call too, so `cli/` decides nothing. They let interop tests drive the feature
without a UI, and give the local integration run its second client. Harness:
`cli/tests/muteset/muteset-headless.sh`.

## Data flow

```
curator edits list ──► MuteSetEvent (new version) ──► relays
                                                        │
subscription list (decrypted) ───────► subscribed addresses
                                                        │
       account-scoped filter (SubscribedMuteSetsEoseManager) ◄──┘
                            │
                            ▼
              LocalCache addressable notes ──► SubscribedMuteSetsState ──┐
                                                   │        │            │
                                     saved copy ◄──┘        ▼            │
                                                   HiddenUsersState      │
                                                        │                │
                                                        ▼                ▼
                                  LiveHiddenUsers ──► Note.isHiddenFor   Note.hiddenWordSource
                                                      (feeds, old DMs)   (placeholder only)
```

A new version of a set updates its addressable note, the flow emits, and
`HiddenUsersState` recomputes. Feeds that already react to hidden-word changes
pick it up. The Notifications feed has a known gap here: it is not refiltered
when the hidden words change.

## Screens

Mockups were reviewed in the browser on 2026-11-28. These are their outlines.

**Security Filters › Blocked content**

```
Blocked Users            214 users          ›
Spamming Users           3 users            ›
Hidden Words             18 words           ›
Hidden Words Lists       2                  ›     ← new (subscribed lists)
Muted Threads            5 threads          ›
```

The Hidden Words count stays the user's own words.

**Hub** (title "Hidden Words Lists")

```
YOUR LISTS
  Crypto giveaway spam        23 words · updated 2 days ago        ›
SUBSCRIBED
  (avatar) Phishing domains   by nostr.watch · 142 words · updated 3 h ago   ›
  (avatar) Engagement bait    by fiatjaf · 31 words · updated 12 Nov         ›
  Unavailable list            Deleted by its owner, or not found   [Remove]
To subscribe to a list, open one that someone has shared and tap Subscribe.
                                                         [+ New list]
```

The empty state is the hint line and the button. A set over the total word
limit keeps its row, with "Not applied: word limit reached" in place of the
count line.

**New list** (top bar action "Create")

```
Name                      [ Crypto giveaway spam ]
Description (optional)    [ ...                  ]
Start from my hidden words            ( off )
  Copies your 18 hidden words into the list.
Lists are public. Anyone can read the words, and people who
subscribe will have matching posts hidden.
```

"Start from my hidden words" is off by default: those words are private today
and this publishes them. Copied words pass through the editor's guardrails.

**Editor** (title is the list name; top bar has Share and an overflow menu)

```
Hide these for me too                     ( on )
23 WORDS
  claim-airdrop.xyz                       [Remove]
  free-btc-giveaway.top                   [Remove]
  ...
[ Add a word or link                        (+) ]
```

Overflow: Rename or edit description, Copy link, Share in a note, Delete list.

**Card** (wherever the `naddr` is quoted or opened)

```
HIDDEN WORDS LIST
Phishing domains
(avatar) by nostr.watch
Domains used in wallet-drainer and fake airdrop posts. Checked daily.
142 words · updated 3 h ago                       [Subscribe]
```

The card shows no words, so a spam list doesn't replay its links into feeds.

**Detail** (someone else's list)

```
Phishing domains
(avatar) by nostr.watch · updated 3 h ago
Domains used in wallet-drainer and fake airdrop posts.
[            Subscribe            ]
Posts containing any of these words will be hidden. nostr.watch can
change the list at any time, and you'll get each change automatically.
142 WORDS
  claim-airdrop.xyz
  ...
```

Subscribing is one tap with no dialog. Once subscribed, the button reads
"Unsubscribe" and a line reads "Subscribed · hiding 142 words", or "Subscribed,
but not applied: word limit reached" for a set over the total limit. Opening
your own list from a card goes to the editor.

**Hidden-post placeholder** (threads, quotes and boosts)

```
This post was hidden by the list Phishing domains
Matched: claim-airdrop.xyz
[Show anyway]   [View list]
```

The matched word is plain text, never a link. For any other hiding reason the
placeholder is unchanged.

Where it is seen: on a quoted or boosted note, and in a thread on a hidden
reply that a visible reply answers or that is the note the reader opened. A
hidden reply nobody visible answered is dropped from the thread with no row,
as a feed drops a hidden post; that rule is older than this feature.

## Edge cases

- **A set with no title** shows as "Untitled list".
- **The same word in two lists, or in a list and the user's own words:** it is
  matched once. Attribution follows the three steps under Client rules.
- **Unsubscribing** removes the `a` tag, drops the saved copy and stops
  requesting that address.
- **The subscription list can't be decrypted** (signer refused or timed out): subscribe
  and unsubscribe fail with the existing signer error and nothing is published.
  During list creation the set has already gone out; see "Creating a list is
  two writes". The list's entries are decrypted again on a growing delay; see
  "A refused decryption is tried again".
- **Subscribing on a new device before the list has arrived:** the account's
  relays are asked for it first, and its relay list before them when that is not
  known either; see "An edit never starts from 'no list' by mistake".
- **A cold start with no relay reachable:** subscribed sets apply from their
  saved copy, and the owner's own sets are listed and editable from theirs.
- **An own set deleted on another device while this one was offline** leaves
  "Your lists" when its kind 5 arrives with the account's latest events.
- **A curator's set grows past 1,000 words:** the first 1,000 apply and the
  detail screen says the list is too long to apply in full. Those 1,000 are
  what count toward the total limit.
- **Subscriptions add up to more than 5,000 words:** the sets that fit, in
  subscription-list order, apply. The rest stay subscribed and are marked as not
  applied; unsubscribing from an earlier one lets them in.
- **A deleted set is published again:** it leaves Unavailable once a version
  newer than the deletion arrives.

## Testing

- **quartz:** as listed above.
- **`commons` commonTest** (`NoteIsHiddenForTest` lives there): subscribed
  words reach `isHiddenFor`; short words and words past the per-set cap are
  ignored; words differing only in case are merged; a set past the total limit
  contributes nothing, and applies once an earlier set is removed.
- **`commons` attribution:** a post by a blocked author that also contains a
  list word gets today's wording, not the list; the same for a muted thread and
  a muted hashtag; an own word beats a list word; two matching lists resolve to
  the first in subscription-list order; a repost of a post hidden by a list word names
  that list.
- **`commons` state:** a Remembered set applies and an Unavailable one doesn't;
  a deletion clears the saved copy; a version newer than the deletion restores
  the set; unsubscribing stops hiding; a title-only change emits no new
  `LiveHiddenUsers`; a word change makes `spammersAddedOnly` return null and
  `onlyHidesMoreThan` see it; `OwnedMuteSetsState` create, edit and delete;
  creating a list when the subscription write fails leaves the list and no
  subscription; a restart lists and edits the saved own sets, and a seen
  deletion keeps one from coming back; an edit with no list on the device
  builds on the relays' list, starts one only when a relay answers without one,
  and sends nothing when none answers, and with the relay list unknown asks
  the relays the account writes to, never the defaults standing in for them; a
  decryption refused once comes back without the list changing, one that keeps
  timing out backs off to the cap, a refusal by hand is asked twice in all, and
  an allowed edit afterwards brings the entries back.
- **Benchmark:** the old linear scan and `HiddenWordsMatcher` side by side at
  0, 20, 100, 1,000, 2,500 and 5,000 merged words (own plus every applied
  list), over a realistic feed page through `isHiddenFor` (a refilter and the
  first pass), over decrypted DMs (the scan `isDecryptedContentHidden` runs),
  over the profile check of user search (first and repeated), building the
  matcher, and its memory. The linear scan showed the limits could not hold on
  it; the new matcher's cost does not grow with the words. See "Client rules".
- **Matcher:** a differential test against `containsAny` on thousands of
  generated word sets and texts (mixed case, words inside one another,
  Cyrillic, Greek final sigma, `ß`, `ı` / `İ`, `ſ`, the Kelvin sign, CJK,
  surrogate pairs), including a tiny-alphabet round that plants each term
  from its own two cases; the profile check against quartz's
  `anyPropertyContains` on every text field; the remembered profile result
  per matcher and profile version.
- **UI:** a desktop run of every screen, in the phone-sized and the wide
  window. On the Mac that is the windowed app; `tools/desktop-run` needs Xvfb.
- **Local integration, two throwaway accounts on the local relay** (the
  emulator, and the desktop app or `amy` as the other account): the curator
  creates and shares a list; the subscriber subscribes from the card and
  matching posts disappear; the curator adds a word and the subscriber's feed
  updates without a restart; the subscriber sees the attributed placeholder in
  a thread and unsubscribes from "View list"; the curator deletes the list and
  the subscriber's row turns to "Unavailable"; with the relay stopped, a
  relaunch still applies the subscribed words; a boost of a hidden post names
  the list; a NIP-17 DM with a subscribed word is shown, as one with an own
  hidden word is (words reach only legacy NIP-04 messages). With an external signer
  installed, refusing the subscription prompt while creating a list leaves the
  switch off. How to run it, step by step, and where the first run differed from
  this list: [2026-11-29-hidden-words-lists-integration-test.md](2026-11-29-hidden-words-lists-integration-test.md).

## How it gets built

**Locally first.** The first version is built and tested on one machine.
Nothing is pushed, no pull request is opened, quartz is not released and the
NIP proposal is not filed until local integration passes.

- **Branches.** `feat/hidden-words-lists` is the integration branch. Each step
  works on its own branch cut from it and is merged back locally. Git cannot
  hold `feat/hidden-words-lists/<x>` beside `feat/hidden-words-lists`, so they
  are named `feat/hwl-<slug>`.
- **quartz.** A local branch of a checkout at `../quartz`, built here with
  `-PquartzDir=../quartz`. Stop the Gradle and Kotlin daemons when switching
  that flag.
- **Relay and clients.** An isolated local haven relay, the Android emulator,
  and `amy` as the second account.
- **Accounts.** Fresh throwaway keys, never a real account. `amy` and scripted
  publishes go to the local relay only. An app run on the emulator keeps its
  networking, so a throwaway account there may publish placeholder-kind test
  lists to the app's default relays; that was accepted, because the account is
  anonymous and the events are test data.

### Setup

0. The quartz checkout, the branches, the relay's URL and write rules, the
   emulator and the two test accounts.

### Build, local

1. quartz: `MuteSetEvent`.
2. quartz: `SubscribedMuteSetsListEvent`, the subscription list.
3. `commons`: `OwnedMuteSetsState`, the owner's account actions, and the kind in
   the account-data filters.
4. `commons`: subscribe and unsubscribe, `SubscribedMuteSetsState`.
5. `commons`: the account-scoped filter for subscribed sets, and the saved copy.
6. `commons`: `HiddenUsersState` merge, `listWords` in the change detectors, and
   `hiddenWordSource`.
7. `commons`: the matcher benchmark, and the two limits it settles; then the
   multi-pattern matcher the limits need.
8. `commonsUI`: Security Filters row, hub, routes.
9. `commonsUI`: create/rename screen and editor.
10. `commonsUI`: card, detail screen, share actions.
11. `commonsUI`: attributed placeholder.
12. `cli`: `amy` verbs.

Step 1 unblocks 2 and 3; step 2 unblocks 4. Step 4 unblocks 5 and 6. Step 8
unblocks 9 and 10. Step 6 unblocks 11.

### Local integration

13. Every step's branch merged into `feat/hidden-words-lists`, the tests green
    with `-PquartzDir`, and the full local run under Testing. This is the gate
    for leaving the machine.

### Going upstream

14. The NIP-51 proposal, and the two kind numbers agreed with the maintainer.
15. Czech and Swedish strings: not part of the first version, which ships in
    English (decided 2026-11-29). They follow later.
16. The agreed numbers into quartz; the quartz pull request and release; the
    version bump here; the local run once more with the real kind; then the
    branch and a test plan handed over for the pull request.
17. A user guide.

## Open items

- The two kinds (30029 and 10026) are in quartz but not in NIP-51: the pull
  request for the two rows is still to be opened. It also settles the
  subscription list's name.
- Going upstream: `HiddenWordsMatcher` is self-contained and could move to
  quartz beside `containsAny`. Its profile check repeats the nine fields of
  `UserMetadata.anyPropertyContains` (a test pins them to quartz's); in
  quartz both could share one walk over the fields.
