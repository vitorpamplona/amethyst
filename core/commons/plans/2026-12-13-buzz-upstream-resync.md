# block/buzz upstream resync, 2026-12-13: `52cbc6113` → `5414efb66`

- **Previous pin:** `52cbc6113` (2026-11-20), `BUZZ_PIN` in `tools/interop-ci/suites/buzz.sh`, the
  head the [2026-11-18 resync](2026-11-18-buzz-upstream-resync.md) left us on.
- **New head:** `5414efb66` (2026-12-11), 287 commits.
- **Method:** the commit log and PR texts, the diffs of `crates/buzz-core` (`channel.rs`,
  `kind.rs`), the relay handlers (`ingest.rs`, `side_effects.rs`, `command_executor.rs`,
  `api/invites.rs`), `NOSTR.md`, `docs/nips/*` and `web/`. Every row marked "checked" runs against
  a real `buzz-relay` built from the commit, in `apps/cli/tests/buzz/buzz-relay-interop.sh`
  (`buzz-relay-interop-tests.sh` sections 11-16) and, for the app, `apps/cli/tests/buzz/buzz-ui.sh`.

Path conventions as in the previous plan: `Q:` is quartz's
`quartz/src/commonMain/kotlin/com/vitorpamplona/quartz/`, `C:` commons, `UI:` commonsUI.

## Changes and what we did

| # | Upstream change | Affects us? | What we did |
|---|---|---|---|
| 1 | **Writer role** (`199778f42`): a write-only channel role. A writer posts but cannot read the channel, add people or pin; joins never grant it. 39002 `p[3]` = `writer`. | Yes: our role model knew owner/admin/member/guest/bot. | `Q:buzz/workspace` `BUZZ_ROLE_WRITER`, `buzzRoleFor`; `GroupMembersEvent.buzzWriters()`. `C:RelayGroupChannel` keeps writers, `buzzMemberRole`, `canPin` / `canAddMembers` exclude them; the members roster shows the role. amy `put-user --buzz-role writer`, `relaygroup info` lists writers. Checked (section 11). |
| 2 | **Admin-only adds** (`d87e13874`, NIP-11 `buzz-admin-adds`): `["admin_adds","true"|"false"]` on 9007/9002; the 39000 carries a bare `["admin_adds"]` plus `restricted` and `closed`. Only owners and admins add people; a 9021 join is refused (`restricted: only owners and admins can add people to this channel`). Not on DMs, `general` or the welcome-everyone starters; only stream, forum and group channels. | Yes: our Join button and "add member" bar offered actions the relay refuses. | `Q:nip29RelayGroups/tags/BuzzAdminAddsTag`, `buzzAdminAdds()` readers and builder. `C:RelayGroupChannel.isBuzzAdminAdds`, `canSelfJoin`, `canAddMembers`; `relayGroupCreateTemplates(buzzAdminAdds=)`. UI: no Join button, a notice instead of the composer (`buzz_channel_admin_adds_only`), the add bar only for those who may add. amy `relaygroup create --admin-adds`, `edit --admin-adds true|false`. Checked (section 12). |
| 3 | **Groups** (`59af4a0e8`, `0e10182fd`, NIP-11 `buzz-groups`): channel type `group`, a named list of people. Always admin-only adds; no posts (`invalid: a group is a list of people and takes no posts`), no agents, no writer role; names unique (`invalid: a group named "<name>" already exists`); read only by id or `#t:["group"]`; `group` is a reserved label. | Yes: a group would have shown a composer that always fails. | `Q:BuzzChannelTypeTag.GROUP` (and `SYSTEM` in `TYPES`), `isBuzzGroup()`, reserved label. `C:RelayGroupChannel.isBuzzGroup`, `canPost` false; UI notice `buzz_group_takes_no_posts`. amy `relaygroup create --group`. Checked (section 13). |
| 4 | **Who may add (9000)** (`d87e13874`): any member but a guest or writer adds people in open and private channels; a non-member adds in an open `join_role=member` channel; nobody in a DM or an archived channel. | Yes: we let only moderators add. | `C:RelayGroupChannel.canAddMembers` follows it (NIP-29 relays keep moderators only). Checked (sections 11, 12, 14). |
| 5 | **DMs: agents in place** (`5e00da8bb`, NIP-11 `buzz-dm-agents`): `["history","agents"]` adds agents to the DM itself (refused for people: `invalid: only agents join this DM in place`). **Anyone in a DM removes an agent** (`2196a157e`). | Yes for amy and the members screen. | `Q:DmHistoryTag.AGENTS`; amy `buzz dm add-member --history agents`. Members screen in a DM: remove only agents, no role menu. Checked (section 14). |
| 6 | **Edits need exactly one `e`** (`6e3b34350`). | Checked our builders: they send one. | Regression rows in section 15. |
| 7 | **Invites: 30-day default, `never_expires`** (`95cff20a2`, `40bc07aaa`; response `expires_at: null`). | `BuzzInviteLink` already reads a null expiry. | Rows in section 16 (`invite-default-ttl`, `invite-never-expires`, claim by amy). |
| 8 | **`/open/` https front** for `buzz://` links (`9043b510f`): `https://<host>/open/channel/<id>`, `/open/message?channel=&id=`, plus repo/pr/issue/`dm/new`. | Yes: such links would open a browser page that hands off to an app we are not. | `Q:buzz/links/BuzzOpenLink`; `C:…/uri/UriToRoute.buzzOpenRoute` and the search bar open the channel. The web leg of `buzz-ui.sh` checks the relay's page hands off `buzz://channel/<id>`. |
| 9 | **NIP-IA replacement key** (`03b60a205`): kind 13535 `["p", archived, replacement]`. | Yes: we read the third value as a relay hint. | `ArchivedIdentitiesListEvent.replacements()`; `pubKeyHints()` empty. Unit test. |
| 10 | **NIP-LM live mentions** (`13f41c08f`, NIP-11 `buzz-live-mentions` + `live_mentions`): one REQ `{kinds, #p, #t:["buzz:mentions"]}` gets mentions live across readable channels. | Would improve notifications from Buzz workspaces. | **Not done.** Follow-up: a filter in the Buzz notification subscription when the relay advertises it, and an amy verb. |
| 11 | **NIP-SL send later** (`16f2ae127`): 30360 instruction / 30361 status, author-only. | Optional feature (scheduled posts). | **Not done.** No kind collision in quartz. |
| 12 | **Governance and git** kinds 9060-9062, 39010 (`1bddbd97c` and friends). | No: git hosting. | None; no kind collision. |
| 13 | **Owners subscribe to agents' control frames** (`ef022f46f`). | Agent console only. | None yet. |
| 14 | **Media variants** `.emoji/.medium/.large.webp` (`31b8a0340`). | No: URLs pass through. | None. |
| 15 | **Per-community members-only** (`42c2148aa`), **`/buzz/v1/me/activity`** replacing `/me/sidebar`, per-message read state (`37253b579`, `aac967c62`). | We use neither v1 endpoint; members-only only changes who may connect. | None. Row 10 of the previous plan (read state) still stands. |
| 16 | Webhooks, search, Postgres, mesh, loadgen, admin web. | No wire change. | None. |
| 16a | **More NIP-11 extensions at head**: `buzz-unlisted-channels` (channels left out of lists for non-members, `channels create --unlisted`), `buzz-solo-member-role` (kind 9050), `buzz-search-sort` / `buzz-search-from`, and the `nip-er` (reminders, 30300), `nip-ar` (agent config docs, 45010) and `nip-cl` drafts. | Unlisted: a channel we cannot browse still opens by id (link, invite). The rest are agent/desktop features. | **Not done.** Follow-ups below. |
| 17 | **Clients moved out**: the mobile and desktop apps now live in `block/buzz-mobile` and `block/buzz-app`; this repo keeps `buzz-cli`, the SDK, `buzz-acp` and `web/` (invite, `/open/`, repo pages). | Our interop partner on the client side is now `buzz-cli`. | The suite builds `-p buzz-cli` next to the relay; section 18 runs it both ways against amy. |

## Found while testing (not upstream changes)

| # | Finding | What we did |
|---|---|---|
| A | **Workflow approval used the wrong `d`.** amy and the app put the run id in a 46030/46031's `d`; buzz-relay looks the grant up by the hex SHA-256 of a relay-issued approval token (`buzz workflows approve --token`, `handle_approval_grant`), so every grant answered `invalid: approval not found`. Buzz also wants a UUID workflow `d` and only the workflow's owner may trigger it. | `Q:buzz/workflow/BuzzApprovalToken` (`isToken`, `hash`); `C:AccountRelayGroupActions.approve/denyBuzzWorkflowRun(token=)`; amy `workflow approve|deny --token`, `workflow def` (UUID `d`). Section 19 checks owner trigger, non-owner and non-UUID refusals, the token lookup. **Buzz itself does not run approval gates yet** at `5414efb66` (its `WF-08`: `finalize_run` fails a run that reaches `request_approval` with `approval_not_supported`, and no 46010 is ever sent), so the full approve path is a recorded gap until it does. |
| B | **Job board (43001-43006).** Buzz refuses every job kind (`restricted: unknown event kind`). | Kept: the app never files a job (the board only reads, cancels and upvotes existing ones), so on a Buzz relay the board simply shows the workflow runs and no jobs. amy explains the refusal (`job-request`), and the row `job-protocol` records the gap. |
| D | **Buzz wants `size` in every imeta** (`invalid: imeta tag must include url, m, x, and size`). | The app's `IMetaAttachments` writes size from the upload header; section 22's own posts carry it. |
| E | **Blossom `server` tag and ports.** Our BUD-11 `server` tag is the bare host (`BlossomServerUrl.domain` drops the port); buzz-relay binds it to `host:port`, so on a non-default port (any loopback test, a self-hosted relay on :3000) every upload and signed read is `401 server_mismatch`. Equal on a real https deployment. | Recorded as the gap `media-amy-upload`; changing the tag is a NIP-B7 interpretation question for quartz, left to a maintainer. |
| F | **A DM changes in place**: `--history include` adds the person to the same DM id; amy's `buzz dm list` still showed the `dm_created` participants. | amy folds the later 40099 `member_joined` / `member_left` (unit test); the app reads the 39002 roster and was right. |
| G | **The invite screen lost its step** when the browser opened in another tab: back on it, only Continue showed again, never "Open my workspaces". | `BuzzInviteScreen`: the step survives (`rememberSaveable`), and a workspace already joined offers Open at once. |
| H | Private media: a member reads with Blossom get auth, a non-member is refused (404) in `enforce`, an anonymous GET is 401 (what the app's `BlossomReadAuthInterceptor` keys on), and an edit without imeta makes the file unreadable. | Section 22, with buzz-cli as the uploader and authenticated reader. |
| C | Forum (45001-45003) and canvas (40100 with an expected revision) were written by the app but never run against Buzz. | amy `buzz forum post|comment|vote|read`, `buzz canvas get|set --expected`; sections 20-21, both ways with buzz-cli, the stale-revision refusal included. |

## Harness

- `buzz-relay-interop.sh`: new identities E, F; `has_ext` gates the post-pin rows on NIP-11
  `supported_extensions`, so the same script runs on the pin (rows skipped) and on head;
  `BUZZ_PG_PORT`/`BUZZ_REDIS_PORT`/`BUZZ_MINIO_PORT` keep every port in a range; `--serve-only`
  leaves a seeded relay running for the UI harness; `--web-dir` serves Buzz's `web/` bundle;
  `--cli-bin` runs upstream's `buzz` CLI (sections 18-21, and agent G registered through NIP-OA
  `BUZZ_AUTH_TAG` instead of SQL). `refused` rows pass only on a non-zero exit with the expected
  relay reason; `gap` rows are counted apart from passes.
- `buzz-ui.sh` + `buzz-ui-drive.sh`: the desktop app (`--local-only --signup`) and amy on that
  relay. The app claims the invite through its own screen: Continue opens the link in the app's
  browser or, without Chromium, the system browser, which the harness replaces with an `xdg-open`
  shim that drives Buzz's own invite page in headless Chrome (`buzz-web-invite.mjs`) with the
  app's key. The drive finds buttons by OCR (tesseract) and asserts amy → app by reading amy's
  messages off the app's screenshots.

## Results

- `buzz-relay-interop.sh` on head `5414efb66` (relay and buzz-cli built from it, media read
  mode `enforce`): **176 passed, 0 failed, 10 known gaps** of 186. The gaps: amy has no verb for
  thread replies, edits, group reactions or 9005 deletes (sent with `amy event`), no community
  ban, no invite list/revoke, no report resolve; Buzz ingests no job kinds; Buzz issues no
  approval tokens (WF-08); amy's Blossom upload on a non-default port (finding E).
- The same script on the old pin `52cbc6113` (its relay and buzz-cli): **136 passed, 0 failed,
  16 known gaps** of 152; the post-pin rows are gated on NIP-11 and the pin's own refusal texts
  and missing `canvas set --expected` are allowed for.
- `BUZZ_PIN` moves to `5414efb66`.
- `buzz-ui.sh run` on head, **12 passed, 0 failed**: the desktop app pasted the invite into search, opened the invite screen,
  Continue sent it to the (shimmed) system browser, Buzz's own invite page claimed it with the
  app's key, back on the tab "Open my workspaces" opened the workspace's channel list; the app
  showed amy's two messages and the join rows, joined, posted (amy read it), showed amy's
  answer, and in the admin-only-adds channel showed amy's announcement and the notice in place
  of Join and the composer. buzz-cli's picture shows the app's lock placeholder
  ("won't share this file"): finding E again, on the read side.

## Round 2: the gaps closed

| Gap | Quartz | commons / commonsUI | amy | Harness |
|---|---|---|---|---|
| Thread reply, edit, reaction, 9005 delete | (existing builders) | `AccountRelayGroupActions.deleteRelayGroupEvents` | `buzz reply\|edit\|react\|delete` | section 5 and section 18 both ways with buzz-cli; no `amy event` gap rows left there |
| Live 44100/44101 | (existing) | `BuzzRelayImportViewModel.followLiveMembership`: the channel list adds and drops channels as the notices arrive (`removed`) | `buzz membership --live` | section 25; UI step `live-added/removed-in-app` |
| NIP-SL send later | `buzz/slSendLater` (30360, 30361, `SendLaterDescriptor` from NIP-11 `send_later`) | `scheduleBuzzMessage`, `cancelBuzzScheduledSend`; note cards for both kinds | `buzz send-later schedule\|list\|status\|cancel` | section 27 (feature flags from the environment). No composer entry yet |
| Unlisted channels | `BuzzUnlistedTag`, `GroupMetadataEvent.buzzUnlisted()` | create/edit switch, the row's Unlisted marker | `relaygroup create --unlisted`, `edit --unlisted` | section 24 both ways; UI step |
| NIP-LM live mentions | `buzz/lmLiveMentions/LiveMentionsDescriptor` (NIP-11 `live_mentions`), `Nip11RelayInformation.supported_extensions` | `BuzzLiveMentionsEoseManager`: the one marked REQ per workspace, feeding Notifications | `buzz mentions --live` | section 26 both ways; UI step |
| Resolving reports | (9044 builders) | `BuzzReportsReader`, `BuzzReportsViewModel`, `BuzzReportsScreen` (workspace menu, Reports) | `buzz report list\|resolve` | section 23 both ways; UI step |
| Groups in the channel list | | the directory REQ adds `#t:["group"]`; a Groups section opens the roster | | UI step |
| Members-only real effect | | | | section 28 and the UI drive: refused before the claim, let in after |

Results of round 2: `buzz-relay-interop.sh` on head `5414efb66` **226 passed, 1 failed, 5 known
gaps** of 232 (the failure was the harness expecting a 30361 for an author's cancel, which NIP-SL
does not publish; the row now checks the stored cancel); on the pin `52cbc6113` **166 passed, 0
failed, 14 known gaps** of 180 (the NIP-LM, NIP-SL and members-only sections are gaps there: the
pin advertises none of them). The head gaps left: community ban verb, invite
list/revoke, Buzz's job kinds, WF-08, the Blossom port. Two Buzz behaviours found: buzz-cli
refuses to mention a non-member of the channel (a client check; the relay takes amy's), and a
members-only refusal reaches a client as `auth-required` on its post, the AUTH having been
refused with `restricted: not a relay member`. And a **community admin** may read and resolve the
reports queue (`moderation_authz` grants it `DeleteMessage` too), but Buzz's 9005 path
(`may_delete_channel_event`) takes only the author or a channel owner/admin, so a community
admin's "Delete message" is refused with `deletion target not found or not deletable by you`
unless it also holds the channel's admin role; the app shows that refusal and leaves the report
open. Worth raising upstream.

Still open: **WF-08** (Buzz needs to persist an approval record, emit a 46010 carrying the
token, and match 46030/46031 by the token's hash; `buzz-workflow` `lib.rs` still fails a gated
run) and the **Blossom port** (finding E: BUD-11 says the `server` tag "MUST be a lowercase domain
name only ... not a full URL", and Buzz's `normalize_server_host` compares it with `host:port`;
the choices are to keep the bare domain, send `host:port` on a non-default port, or send both
tags, and NIP-FI strict mode wants exactly one: a maintainer's call).

## Follow-ups

- The other extensions of row 16a.
- A send-later entry in the channel composer (the action and the cards exist).
- The reports queue on iOS (no HTTP client there yet, as for invite minting).
- What Buzz's own apps send (`block/buzz-app` desktop at `d19c28cdf`, `block/buzz-mobile` at
  `9fb41ce2`), beyond what we read: verified profiles 30382, app data 30078, statuses 30315,
  personas 30175/30177, emoji sets 30030, reminders 30300, agent config docs 45010, observer
  frames 24200, DM visibility 30622 and leave requests 28936, solo member role 9050, product
  feedback 42000, huddles 48100-48103, typing 20001-20003. None of these breaks a channel for us;
  each is a feature gap, and the desktop is the reference for what a Buzz user expects.
- Unban and timeouts have no amy verb or app screen; the harness drives them with buzz-cli.
- Approval gates once Buzz implements WF-08: read the relay's token from the run and grant with
  `approve --token`.
- Previous plan's open rows (read state, NIP-FI, emoji entries) are unchanged.
