# Hidden Words Lists: integration test on two devices

How to test Hidden Words Lists end to end: two emulators, a different throwaway account on
each, one creating and sharing a list in the app and the other subscribing in the app.
Design: [2026-11-28-hidden-words-lists.md](2026-11-28-hidden-words-lists.md).

It was first run on 2026-11-29 and took about five hours with an agent driving both
emulators over adb. "The first run" below means that one. Where the first run showed that a
step cannot work, the reason is given, so the next run does not find it again.

## What it adds to the automated tests

| Layer | Where | Covers |
|---|---|---|
| Unit tests | `commons` and `commonsUI` `jvmTest`, quartz | Rules, state, the matcher, the screens from plain data |
| `amy` to `amy` | `cli/tests/muteset/muteset-headless.sh` | The protocol between two accounts against `amy serve`: create, subscribe, limits, deletion |
| **This test** | Two emulators, a local relay, then public relays | Two apps doing it to each other: what the screens show, how fast a change arrives, what a signer app does, what real relays do with the two new kinds, and what the log says |

Run the first two before starting. This test changes no code. A defect it finds is written
down with its evidence, not fixed on the spot.

## What you need

- **Two emulators**, each its own AVD, started on fixed ports so the serials never move:
  A is `emulator-5554` (the subscriber), B is `emulator-5556` (the curator).
- **A local relay that sends nothing onward**, reachable from both emulators.
- **Two throwaway accounts**, `curator` and `subscriber`. Never a real one.
- **`amy`**, built from the branch under test, as the observer.
- **A NIP-55 signer app** (Amber) on B, for the signer part.
- For the last part, **two more accounts created in the app**, on the app's default relays.

```bash
# The second AVD, from the same system image as the first, then give it the first one's
# config.ini (avdmanager's defaults are 2 GB of RAM and no hardware keyboard).
avdmanager create avd -n hwl_b -k "system-images;android-36;google_apis_playstore;arm64-v8a" -d pixel_9a
emulator -avd hwl_b -port 5556 -no-boot-anim &

# The app, on each. Never a Gradle install task: it installs on every attached device,
# a real phone included. Every adb command names its device.
./gradlew :amethyst:assemblePlayDebug :cli:installDist
adb -s emulator-5554 install -r amethyst/build/outputs/apk/play/debug/amethyst-play-arm64-v8a-debug.apk
adb -s emulator-5556 install -r amethyst/build/outputs/apk/play/debug/amethyst-play-arm64-v8a-debug.apk

# The relay, from each emulator. Lost when an emulator restarts.
adb -s emulator-5554 reverse tcp:3366 tcp:3366
adb -s emulator-5556 reverse tcp:3366 tcp:3366
```

### The relay

The first run used [haven](https://github.com/bitvora/haven) in a directory of its own:
`RELAY_BIND_ADDRESS="127.0.0.1"`, port 3366, `OWNER_NPUB` the curator, the subscriber in
`whitelisted_npubs.json`, `relays_blastr.json` and `relays_import.json` both `[]`, and the
rate limits raised (the default outbox limit is 10 events an hour). Haven's `/` accepts
writes only from the owner and the whitelisted keys.

Check that it rebroadcasts nothing: its log writes `blasted event … relays=0` for each note,
reply and boost. It writes no such line for a list or any other replaceable event, so for
those the empty `relays_blastr.json` is the proof.

### `amy` as the observer

```bash
A=cli/build/install/amy/bin/amy
amyh() { HOME=~/hwl-relay/amy-home AMY_LOCAL_ONLY=1 AMY_BOOTSTRAP_RELAYS=ws://localhost:3366 "$A" "$@"; }

amyh --account curator    --secret-backend plaintext --json init     # once per account
amyh --account subscriber --secret-backend plaintext --json init
amyh --account curator muteset list                    # d tag, naddr, title, word count
amyh --json --account subscriber muteset subscriptions # each entry, its state and relay_hint
HOME=$(mktemp -d) "$A" --json fetch --kind <kind> --author <hex> --relay ws://localhost:3366   # raw, anonymous
```

`AMY_LOCAL_ONLY` keeps `amy` off the index relays. `amy fetch` keeps only the last of two
`--kind` or two `--tag` flags: write `--kind 1,5`.

Give each account a profile and a relay list naming only `ws://localhost:3366` before the
first login.

## Rules

1. **The apps publish, `amy` reads.** Every note, list, follow and subscription is made by
   tapping. The few `amy` writes this test uses are named where they happen.
2. **Throwaway keys only.** Keep them out of reports, screenshots and messages.
3. **After a fresh login, set the relay before posting anything.** The app does not find a
   relay list that exists only on the local relay, and until it does it writes to its
   default, public relays. Add `ws://localhost:3366` to the account's outbox and inbox by
   hand, check the profile name appears, then post.
4. **Make up the words for each run**, so nothing already on the relay or saved on a device
   can explain a hidden post:
   `python3 -c 'import secrets; print("hwl"+secrets.token_hex(4))'`. Check the relay has
   neither before using them.
5. **"Hidden in a feed" is a pair, never an absence alone.** A feed drops a hidden post with
   no row, and a note that has not loaded looks the same. Each "is hidden" check needs a
   clean note from the same author, posted after the one under test, on screen in the same
   dump, and the note under test on screen in an earlier dump.
6. **"Without a restart" means no force-stop, no relaunch and no pull to refresh** between
   the change on one device and the look on the other. Note the time it took.
7. **Read the screen from `uiautomator dump`, parsed as XML.** Delete the old dump file
   first, or a failed dump is read as the current screen. Attribute order varies, so no
   regular expressions. Keep a screenshot of each state. `tools/device-run/ui.py` does all
   of this: `dump`, `has`, `tap`, `wait`, `shot`.
8. **Mark each step in the device's log** before doing it:
   `python3 tools/device-run/ui.py mark A "1.5 start"`.

## What a local relay cannot test

The app refuses to dial a local relay it finds in someone else's data
(`isDialableFromOthers()`, `commons/…/relays/OthersRelays.kt`): a relay on localhost or the
LAN is fine in the user's own list and hostile in another user's. Both test accounts' relay
lists name only `ws://localhost:3366`, so on the local relay:

| Does not work | Use instead |
|---|---|
| Home's follows filter never asks for the other account's notes | The **Global** top filter (selector → Relays → Global), which reads the account's own relays. The follows filter is tested on public relays |
| The lists loader gets no outbox for the other account, so it asks only the subscription entry's relay hint | Check each new entry's `relay_hint` with `amy`. An entry with no hint stays "unavailable" here |
| The other account's DM relays are filtered too, so the app cannot send it a NIP-17 DM, and it offers no NIP-04 | DMs are tested on public relays |
| A reply that tags the reader | It arrives through the reader's own inbox relay, so Notifications can be checked |

Two things that look like ways around this and are not:

- **A LAN address** is refused by the same check.
- **A public hostname that resolves to 127.0.0.1** (`127.0.0.1.nip.io`) passes the check,
  which reads the URL only, but inside the app the name does not resolve
  (`UnknownHostException`, while `ping` on the same emulator resolves it). Not diagnosed.
  Notes posted while it was the account's only relay were lost without a word to the user.

## The log

Capture both devices whole for the run, not by pid: the pid changes at every force-stop, and
on B the signer's lines matter.

```bash
adb -s emulator-5554 logcat -v threadtime > logcat-A.txt &
adb -s emulator-5556 logcat -v threadtime > logcat-B.txt &
```

Never read these files whole. `tools/device-run/logs.py` cuts them by the step marks:

```bash
L="python3 tools/device-run/logs.py"
$L count logcat-A.txt baseline_start baseline_end     # the app's lines per tag in a window
$L lines logcat-A.txt --tags MuteSets,OwnEventLookup 1.7 1.8
$L bad   logcat-A.txt --tags MuteSets,OwnEventLookup \
   --names 'MuteSet|SubscribedMuteSets|HiddenWords|muteSets|nip51Lists' --relay 'localhost:3366'
$L leaks logcat-A.txt words.txt --tags MuteSets,OwnEventLookup   # must print total 0
$L leaks logcat-A.txt words.txt                                  # the whole file, by tag
```

Take a baseline first: both apps idle on Home for two minutes between two marks.

The feature writes under two tags, at INFO in a debug build. What each action wrote in the
first run:

| Action | Lines, in order |
|---|---|
| A start with subscriptions | `Restored the saved subscription list`, `… read: entries=N`, `Restored the saved subscribed sets: sets=N`, then `Subscribed mute sets resolved: …` once or more as sets go from `remembered` to `loaded` |
| Creating a list (its owner is subscribed) | `Saved subscription list is now`, `read: entries=1`, `resolved: sets=1` |
| Subscribe, unsubscribe | `read`, `Saved subscription list is now`, `resolved`; on an unsubscribe also `Dropped saved subscribed sets the subscription list no longer holds` |
| The curator adds or removes a word | Only `resolved`, with `wordsApplied` up or down by one |
| The curator deletes the list | `resolved` with `unavailable` up by one, and `Dropped saved subscribed sets their curators deleted` |
| A start with the relay unreachable | The start lines, with `resolved` staying at `remembered=N, loaded=0` |
| The signer refuses to write the subscription | `Subscription list edit not signed …` at INFO with the signer's refusal, then `New own mute set published, but subscribing to it failed …` |
| The signer does not answer | `could not read its private part (… mayRetry=true …)` at INFO, then `the signer did not answer in time; asking again later` at WARN |

**Must not be there:** `FATAL EXCEPTION`, an ANR, the tag `Event Not Supported` for either
of the two kinds, a WARN under the two tags outside the signer part and the offline step, a
relay refusal naming the local relay, a `StrictMode` violation with a `muteSets` frame.
Compare `Choreographer` "Skipped frames" in the baseline, in part 1 and with 4,000 words
applied: they must not grow with the words.

**Must be there:** the app's start line after each relaunch (tag `AmethystApp`), and in the
relay's log one `relays=0` line per note posted.

**No line may name what it must not.** At the end run `logs.py leaks` on both captures,
restricted to the two tags, with a file listing every word used, every list title, `seed-`
and every account's hex key: all zero. Then the same over the whole files, by tag. The first run found shared code that
prints note text (the on-device translation library, tag `native`) and an account key (a
relay's `Failure sending` line).

## The run

Part 0 sets up; parts 1 to 6 run on the local relay with the Global feed; part 7 on public
relays. W1 and W2 are the run's words.

### Part 0: setup

1. A is logged in as `subscriber`. B: log in as `curator`, then rule 3.
2. Each follows the other.
3. Save the subscriber's kind 10000 mute list as the relay holds it, id and JSON, for the
   comparison at the end.
4. Start the log capture and take the baseline.

### Part 1: one curates, the other subscribes

| # | Do | Expect |
|---|---|---|
| 1.1 | B posts N1 containing W1, N2 clean, N5 containing W2, N6 clean | A's Global shows all four |
| 1.2 | B: Settings → Security Filters → Hidden Words Lists → New list, a name and a description; in the editor add W1, then try a 2-character word and W1 again. Look at B's own feed, then switch "Hide these for me too" off | The switch starts on: creating a list subscribes its owner, and B's own N1 is hidden from B until the switch is off. "Words need at least 3 characters." and "This word is already in the list." |
| 1.3 | B: the editor's ⋮ → "Share in a note" | The card on A: "Hidden words list", title, "by …", description, word count, Subscribe |
| 1.4 | A: open the card, Subscribe | "Subscribed · hiding 1 word"; the hub lists it; `amy` shows the entry with a `relay_hint` |
| 1.5 | A: Global, no restart | N1 gone; N2, N5, N6 there |
| 1.6 | B posts N3 with W1 in upper case inside a sentence, then N4 clean | A shows N4, never N3 |
| 1.7 | B adds W2 | A, no restart: N5 goes, N6 stays. About 1 s in the log |
| 1.8 | B removes W2 | N5 comes back |

### Part 2: the placeholder

A thread drops a hidden reply with no row unless a visible reply answers it or it is the
note that was opened. Build that shape.

| # | Do | Expect |
|---|---|---|
| 2.1 | A posts T. B replies R1 containing W1, then replies to R1 with R2, clean | In T's thread on A: R1 is "This post was hidden by the list …", "Matched: W1", Show Anyway, View list; R2 is drawn |
| 2.2 | B posts Q, clean, quoting N1 | On A, Q is drawn with the same placeholder inside it |
| 2.3 | B boosts N1 | The boost shows in no feed on A: it is hidden with its target |
| 2.4 | A posts a note of its own containing W1 | It is hidden from A too, with no row, as with A's own hidden words |
| 2.5 | A: the placeholder → View list → Unsubscribe | N1, N3 and R1 are back, no restart |
| 2.6 | A: Subscribe again from the card | Hidden again |

### Part 3: offline, the other direction, deletion

| # | Do | Expect |
|---|---|---|
| 3.1 | `adb -s emulator-5554 reverse --remove tcp:3366`, force-stop A, launch | The hub lists every subscription at once, from the saved copy. The feed is empty (nothing is cached across a cold start), so judge the hiding from the log's `wordsApplied` |
| 3.2 | Put the mapping back | The feed loads. The first run waited four minutes for the reconnect |
| 3.3 | A creates a list with "Start from my hidden words" on, adds W2, shares it; B subscribes from the card; A posts a note with W2 and a clean one | The list holds A's own words of 3 characters or more and W2. On B the W2 note goes, the clean one stays |
| 3.4 | B: the first list's ⋮ → Delete list | On A the row becomes "Unavailable list", "Deleted by its owner, or not found", in about 3 s; N1, N3 and R1 come back |

### Part 4: a signer app

With Amber 6.6.9 as the first run found it:

- Log out on B and "Login with Amber". Amber's Connect grants the app's login permissions
  as Allow / Always even under "Manually approve each permission", NIP-44 decryption
  included. To see a decryption prompt at all, set "Decrypt data using nip 44" to Ask in
  Amber's permissions for the app.
- A relaunch asks for no decryption: the saved copy holds the entries. A logout and login
  does.

| # | Do | Expect |
|---|---|---|
| 4.1 | B: New list. Accept "Wants you to sign a Event kind …", **Reject** "Wants to encrypt this list of tags with NIP44" | The list is created and is not under "Subscribed"; "Hide these for me too" is off. The app shows no message |
| 4.2 | Turn the switch on, accept both prompts within 30 s | Subscribed. Reading Amber's details for longer than 30 s times the request out and the switch falls back |
| 4.3 | Log out and in again with decryption on Ask; Deny in Amber's batched "Is requiring some permissions" screen | The Deny never reaches the app: each request times out after 30 s, the hub has no "Subscribed" section and no message, and the app asks again on a backoff. An allowed edit brings the entries back |

Keep a screenshot of every Amber prompt, in order. Amber names the two kinds "Event kind N"
with "Report missing event kind translation".

### Part 5: the limits

A list holds at most 1,000 words, and at most 5,000 words apply in total. Seed, as the
curator and to the local relay only, five lists of 1,000 words and one of 1,200:

```bash
for n in 1 2 3 4 5; do
  amyh --account curator muteset create --title "Bulk test $n" --d "seed-bulk-$n" \
    --words "$(python3 -c "print(','.join(f'hwl-bulk-$n-{i:04d}' for i in range(1000)))")"
done
# 1,200 words is more than `muteset create` will write: sign a raw event and publish it.
TAGS=$(python3 -c "import json; print(json.dumps([['d','seed-too-long'],['title','Too long test']]+[['word',f'hwl-long-{i:04d}'] for i in range(1200)]))")
amyh --account curator --json event --kind <mute set kind> --tags "$TAGS" --content "" \
  | python3 -c "import sys,json; d=json.load(sys.stdin); print(json.dumps(d.get('event',d)))" \
  | amyh --account curator --json publish - --relay ws://localhost:3366
```

| # | Do | Expect |
|---|---|---|
| 5.1 | `amyh --account subscriber muteset subscribe <kind>:<curator hex>:seed-bulk-N --relay ws://localhost:3366` for N = 1 to 4 | Each reaches A in 1 to 2 s with no restart: the app picking up a list another client wrote. **Give `--relay`:** without a hint the entries stay "unavailable" here |
| 5.2 | B shares "Bulk test 5"; A subscribes from the card. B posts a note with a word of list 5 and one with a word of list 1 | "Subscribed, but not applied: word limit reached" on the detail screen, "Not applied: word limit reached" in the hub. The list-5 note is shown, the list-1 note hidden |
| 5.3 | `amyh … muteset unsubscribe` list 4 | List 5 turns to "Subscribed · hiding 1000 words" in about 3 s |
| 5.4 | Unsubscribe lists 2 and 3 to make room. B shares "Too long test"; A subscribes | "This list is too long to apply in full: only its first 1,000 words apply." on the detail screen. A note with `hwl-long-0001` is hidden, one with `hwl-long-1199` is not |
| 5.5 | B: add a word to "Bulk test 1" in the editor | "This list is full. A list holds at most 1,000 words." |
| 5.6 | Unsubscribe A from every seeded list | `amy` lists none of them |

### Part 6: what the relay holds, and a relay hint

1. The mute sets the apps wrote carry `d`, `title`, `description` and `word` tags, the app's
   usual `client` tag, and empty content.
2. Each subscription list has no public `a` tag; its entries are in the encrypted content.
3. The subscriber's kind 10000 is the event saved in part 0, same id and JSON.
4. Fetch both keys' events from the app's default relays and the index relays: expect one
   relay list per key and nothing else.
5. **The app must not dial a local relay hint.** Listen on a spare port
   (`python3 tools/device-run/listen.py 3399 120`), map it with `adb reverse`, and have
   `amy` subscribe the subscriber to an unsubscribed list with
   `--relay ws://localhost:<that port>`. No connection may arrive in two minutes, nor in two
   more after a relaunch. Prove the path works first with a plain client from the emulator.

### Part 7: public relays

What only real relays show: the follows filter, the loader finding a list through the
curator's outbox, the default Tor routing, DMs, and what relays do with the two new kinds.

- **New accounts only**, created in the app on each emulator (drawer → Accounts → Add New
  Account → Sign Up). They keep the relays the app gives them. Never the two local test
  accounts.
- Tor at the app's default.
- **Neutral wording, because this is public and stays:** profile `test-<4 hex>`, notes
  "test note <word>", the list "test list <4 hex>", words as bare hex. No name of a person,
  an app or a feature.
- `amy` only reads, with an empty `HOME`, and never signs.

| # | Do | Expect |
|---|---|---|
| 7.1 | Each new account follows the other. The curator posts a note with a word and a clean one | The subscriber's Home, **All Follows**, shows both |
| 7.2 | The curator creates the list, switches "Hide these for me too" off and shares it; the subscriber subscribes from the card | The note with the word goes, the clean one stays |
| 7.3 | The curator posts a note with a second word, then adds that word | The note is shown, then goes. 1.6 s in the first run |
| 7.4 | Force-stop and relaunch the subscriber | Applied at once from the saved copy, then `loaded` within seconds: found through the curator's outbox |
| 7.5 | Fetch the mute set from each of the curator's write relays, and the subscription list from each of the subscriber's | A table per relay: stored and served, or missing |
| 7.6 | The subscriber adds an own hidden word; the curator sends three DMs: clean, with that word, with a list word | See "Known behavior" |
| 7.7 | The curator deletes the list | "Unavailable list" on the subscriber within seconds. Two minutes later, fetch again: which relays stopped serving it |
| 7.8 | Clean up: unsubscribe; delete each test note from its own menu (Request Deletion), one at a time, checking the relays hold the kind 5 before the next; switch both emulators back to the local accounts | A final count per kind and relay of what remains |

In the first run nostr.mom, nos.lol and nostr.bitcoiner.social all stored and served the
mute set and stopped serving it after the deletion. The subscription list was stored by two;
nos.lol kept nothing at all from that new key. A relay the app is not connected to at the
moment never receives a deletion, and the app offers no second try.

### The desktop app

The shared UI also runs on the desktop, in a phone-sized and a wide window. It needs an
unlocked screen. With its own data directory and a transient login, the user's own desktop
profile is not touched:

```bash
export AMETHYST_LOGIN=<the subscriber's nsec>      # amy --json encode nsec <hex>
export AMETHYST_LOCAL_RELAYS=ws://127.0.0.1:3366
./gradlew :desktopApp:run -Damethyst.dataDir=/tmp/hwl-desktop-profile
```

Look at the Security Filters row, the hub, the new-list form, an own list's editor, a card,
the detail screen and a placeholder in a thread, in both window sizes. The first run started
the app this way and it loaded the subscriptions, but nobody drove it: this pass is still
owed.

## Known behavior, so it is not reported again

- A boost of a hidden note shows in no feed. On a profile's Notes tab it may show or not,
  depending on load order.
- A note of your own containing a subscribed word is hidden from you, as with your own
  hidden words.
- Neither own hidden words nor subscribed words hide a NIP-17 DM; the chat list previews it.
- Replies to a kind 1 note went out as kind 1111 comments, which the Home tabs do not show.
- The over-limit and too-long states are not on the card, and the word counts differ between
  the card, the hub row and the editor for a list over 1,000 words.
- The entry the app writes for a list its own user just created carries whatever
  `bestRelayHint()` returns, which on these accounts was a public index relay.
- A version of the subscription list signed by another client that drops a private entry is
  taken over without a question: the backup guard sees the private part as one blob.
- When the signer refuses or times out, the app shows no message.

## Traps

The scripts and their own traps are in [`tools/device-run`](../../tools/device-run/README.md).

- `adb shell input text` loses characters when the keyboard shows a first-use sheet or a
  handwriting toolbar. Check what landed in the field.
- A swipe that ends on a note can be taken as a long press and open its menu. The first run
  deleted one of its own notes that way.
- Tapping by matched text breaks when the app translates a note: the case changes.
- The "New list" button has no label in the accessibility dump, like every such button in
  the app. Tap it by its bounds.
- Write clock times from `date`, not from memory: the first run's notes were up to twenty
  minutes ahead of the clock where they were estimated.

## Exit criteria

Every numbered step has a result: passed, failed with what was seen, or not run with the
reason. The log section is filled in, with the counts. What was left on public relays is
listed. Nothing in the repository changed.
