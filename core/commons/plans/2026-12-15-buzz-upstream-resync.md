# Buzz and Armada upstream resync, 2026-12-15

- **Buzz:** `5414efb66` (2026-12-11, the [2026-12-13 resync](2026-12-13-buzz-upstream-resync.md))
  → `173681929` (2026-12-15), 27 commits. Buzz's own clients: `block/buzz-app` at `a0a4cf7e3`
  (79 commits since the last look), `block/buzz-mobile` at `027e8a2e` (8 commits).
- **Armada:** `01ac8ac2` (2026-12-11, v0.69.19) → `aa71c893` (2026-12-14), 5 commits, all NIP-17
  DMs. `concord-spec` has not moved.
- **Method:** each commit's message and diff where it touches the wire (Buzz `crates/buzz-relay`,
  `crates/buzz-core`, `crates/buzz-cli`, `NOSTR.md`; buzz-app `src/features/relay`; Armada
  `src/hooks/useDm17.ts`, `src/lib/nip17/`), then every Buzz and Concord/Armada suite on the new
  heads and on the old ones, so each new row is seen failing where the behaviour is missing.

## What changed upstream, and what we did

| # | Upstream change | Affects us? | What we did |
|---|---|---|---|
| 1 | **kind 0 tag filters before LIMIT** (Buzz `f5c47f1a7`): `#t`/`#k`-style tag filters on profiles now match in SQL, so a REQ or `POST /query` `{kinds:[0], #t, limit}` finds an older tagged profile behind newer untagged ones. Before, the tags were matched after the limit, and such a query came back empty. | Yes for any profile search by tag (amy `fetch --kind 0 --tag`, the app's tag lookups). | Section 29: `profile-tag-before-limit`, `profile-tags-all-names`. Both fail on `5414efb66` (`[]`), pass on `173681929`. |
| 2 | **The all-zero channel id is reserved** (`65a966a0b`): any event whose `h` is `00000000-0000-0000-0000-000000000000` is refused with `invalid: channel ID is reserved` (before, only migration writes were). | No client of ours writes it; a regression guard. | Section 29: `home-channel-id-refused` (on `5414efb66` the refusal is `restricted: not a channel member`, so the row fails there). |
| 3 | **Settings registry** (`c515f62a9`): settings get canonical names (`BUZZ_SCHEDULED_SENDS_ENABLED`, `…_ACCEPTING`); the old `BUZZ_FEATURE_FLAG_*` names stay as aliases and the `environment` provider is a deprecated alias of `static`. | The harness turns NIP-SL on through those variables. | `buzz-relay-interop.sh` sets both spellings, so the same script runs on either side of the change. |
| 4 | Agent rate tiers through the operator admin API (`7d229251b`), `buzz-search-has` (`1b9a5c660`, OpenSearch only), faster `#h` matching (`36421d754`), a `user_mentions` index (`09a84dc96`, off by default), media shadow mode (`3ce3edcf2`), buzz-cli `agents draft-*` exiting 1 (`691f7d02b`), push-gateway fixes. | No wire change for a client (we use media `enforce`, no draft verbs). | None. |
| 5 | **buzz-app sends a thread reply to its channel too** (`dfefcced1`): a direct reply with `["broadcast","1"]`; reading it was already in the fold. | Amethyst already reads it (`MinichatReply`) and amy sends it (`buzz reply --broadcast`); the harness never checked it. | Section 18: `bc-broadcast-reply-read-by-amy` (buzz-cli `messages send --reply-to --broadcast` → amy) and `bc-get-amy-broadcast-reply` (amy → buzz-cli). |
| 6 | buzz-app: relay-hosted custom emoji forwarded without imeta (`4a805a110`), `.emoji.webp` variants (`84eef3351`), granting the writer role (`9a3cad11f`), `/open/` links (`f52d561e2`), relay refusal reasons shown (`ee1d723bc`), an outbox that waits to send (`7e516bb41`), agent names in DMs (`f9f4faedf`). buzz-mobile: UI only (`7c657bc9` addresses an agent-only thread to the viewer's agent). | Nothing new on the wire for us: the writer role and `/open/` were done in the last resync. | None. |
| 7 | **Armada listens for a late inbox OK** (`6a62142c`): a DM wrap's OK is listened for up to 120 s past the 8 s send window (`WRAP_LATE_OK_MS`), and an inbox that takes it late clears the row's inbox-miss notice. | Our inbox relays answer an Armada send as any relay does; a slow one now stops showing a false miss. | Scenario k: `k7-armada-notes-silent-inbox`, `k7b-late-inbox-ok-clears-notice`, with `slow-ok-relay.mjs` holding relay4's OK past the window and the silent-inbox retry. |
| 8 | **No-inbox reported above the composer** (`f4c05029`): a recipient with no kind 10050 is a note over the composer ("without inbox"), not a failed delivery on each row. | An amy account without a 10050 is exactly such a peer. | `k4-armada-no-inbox-note`, `k5-amy-reads-without-inbox`. |
| 9 | **Found inbox kept; answered peers drop out of the note** (`6eb2cd1d`): a later lookup no relay answers keeps the inbox already found (`keepFoundInbox`), an unanswered inbox is looked up again before a send, and `withoutInbox` leaves out a peer who answered one of our messages (`peersRepliedAfter`). | An inboxless amy account that answers must stop being shown as unreachable. | `k6-amy-answer-ends-no-inbox-note`. `keepFoundInbox` needs a re-lookup that no relay answers: not tested. |

## Found while testing

| # | Finding | What we did |
|---|---|---|
| A | **amy sent part of a DM, then reported failure.** `dm send` resolved and published one wrap at a time; for an account with no kind 10050 the recipient's wrap went out first, then the sender's own copy found no inbox and the command exited `no_dm_relays`. The user sees a refusal for a message the peer already has, and a retry delivers it twice. | `DmCommands.publishWraps` resolves every wrap's relays before it publishes any, so a refusal sends nothing. Row `k5b-amy-refuses-before-sending` (fails with the old amy, Armada holding the "refused" message). |
| B | **The desktop asks for a key password at sign-up** on a machine with no OS keyring (the post-quantum seed goes to the NIP-49 password file). The dialog covered the Import screen, so `buzz-ui.sh` clicked nothing and every app row failed. | `buzz-ui-drive.sh` and `armada-ui.sh` answer "Set a password for your key" first, as `marmot-ui-pqid.sh` does. |
| C | Armada retries a silent inbox for 60 s after its 8 s window (`retryAfterAuth`, `AUTH_WAIT_MS`), so an inbox OK later than 8 s but earlier than 68 s never shows a miss at all. | relay4 holds its OK for 95 s (past 68 s, inside 120 s); relay5 holds 12 s for amy's own 15 s wait (`k9`). |

## Results

Before = the last runs of the 2026-12-13 resync (Buzz `5414efb66`, Armada `01ac8ac2`). After =
this round, on the new heads. Ids are the result rows.

| Suite | Before | After |
|---|---|---|
| `buzz-relay-interop.sh` on Buzz head | 226 pass, 1 fail (`sl-cancelled-status`, a harness fix since), 5 gap | **232 pass, 0 fail, 5 gap** on `173681929` |
| same script on the previous head `5414efb66` | — | 229 pass, 3 fail (the new section 29 rows: `profile-tag-before-limit`, `profile-tags-all-names`, `home-channel-id-refused`), 5 gap |
| `buzz-ui.sh run` | 25 pass | 25 pass, the same rows, after finding B (the first run failed 23 of them behind the key-password dialog) |
| `armada-interop.sh` a–j | 185 pass, 6 gap | 184 pass, 6 gap, the same rows (`harness-vectors-at-pin` is recorded only on the pinned CI channel) |
| `armada-interop.sh` k (new) on Armada head | — | 12 pass (`k0`–`k9`, `k5b`, `k7b`); the full a–k run: **196 pass, 0 fail, 6 gap** |
| k on the previous pin `01ac8ac2` | — | 10 pass, 2 fail: `k6` (N stays in `without_inbox` after answering), `k7b` (the miss stays after relay4's late OK) |
| k with the amy before fix A | — | 11 pass, 1 fail: `k5b` (Armada received the message amy reported refused) |
| `concord-headless.sh` | 19 pass | 26 pass (tests 20-26 came with the Concord work since) |
| `armada-ui.sh` | 10 pass (u1–u7) | 10 pass (u1, u2, u3, u4a, u4b, u4c, u5, u6, u6b, u7) |

Gaps, unchanged: Buzz `ban-verb`, `job-protocol`, `invite-manage`, `wf-approval-gate` (WF-08:
Buzz still issues no approval token), `media-amy-upload` (the Blossom `server` tag and ports,
finding E of the last plan); Armada `h10`, `h40`, `h41`, `h42`, `h44`, `h45`.

## Pins

- `BUZZ_PIN` → `173681929` (section 29 needs it).
- `ARMADA_PIN` → `aa71c893` (`k6` and `k7b` need it). Armada's Concord code did not change
  between the two (the five commits touch only DMs), but quartz's `ConcordAppEventVectorTest`
  vectors name their Armada commit, and the pinned channel's `harness-vectors-at-pin` wants it to
  be `ARMADA_PIN`. They have to be regenerated (`quartz/tools/concord-vector-gen/gen.sh` at
  `aa71c893`) and released in quartz, then `quartzKmp` bumped here. Note the check already
  disagreed before this round: quartz 2.36.0 ships vectors from Armada `848e12f0`.

## Follow-ups

- `keepFoundInbox` (row 9): a test needs Armada's DM lookup to run again with no relay answering.
- Last plan's open items stand: WF-08, the Blossom port, the extensions of its row 16a.
