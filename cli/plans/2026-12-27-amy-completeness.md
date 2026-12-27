# amy completeness: what the CLI lacks, and the order to add it

Audit of `cli/` against the shared app code and quartz on 2026-12-27, and the plan to close what it found. The bugs below describe the state before that work.

Priorities: **P1** a core flow is impossible or half done. **P2** the app does it, amy doesn't. **P3** protocol nicety.

Proof labels: **[ran]** reproduced by the coordinator. **[code]** the coordinator read the code path. **[agent ran]** / **[agent read]** from one slice agent, not rechecked.

The slices overlap (`mute` appears in five), so their row counts add up to more than the number of distinct gaps. No proposed command was prototyped: "exists" means the function is there, not that it is known to work headless.

## Status

Everything in section 1 is fixed, and the P1 verbs of section 2 and most of section 3 exist. `cli/README.md` lists every verb; `cli/ROADMAP.md` tracks parity. The sections below are the audit as it was written.

**Still missing**

| Area | Not built |
|---|---|
| Identity | `login --local-signer`, seed phrases, settings export and import, local backups and re-keying |
| Relays | relay sets, relay reviews, finding relays, `serve --config` |
| Notes | newest edit text in `show`, `feed` and `thread` (`edit list` has it), sharing a note, protected notes, unread notifications, feed algorithms and custom feeds, zapping or reporting a DM, `delete` of a bare `kind:pubkey:d` |
| Long form | public article drafts (30024), wiki relay lists (10102), answering a wiki merge request, highlights of an external id |
| Media | paying a Blossom server that answers 402, extra music fields, classified reviews |
| Live | listening to a room, hosting a stream |
| Money | finding, adopting and recovering a Cashu wallet, Fedimint, zap amount settings, decoding invoices and offers |
| Tools | routstr agents, drss, starting a CI run, code snippets, kanban boards, shell completion |

**Not proven against the real thing**: public OpenTimestamps calendars, a public NIP-29 or Buzz relay, the reference cordn coordinator, BOLT12 over NWC, silent payments, Namecoin lookups, paid DVM jobs.

**No confirmation asked**: `relaygroup delete`, `emoji pack delete` and `muteset delete` have no `--yes`, because requiring one breaks scripts that call them today.

**To fix in quartz**

- An event published while a connection replays its queue goes out twice (`NostrClient.publish` with `BasicRelayClient`). amy works around it for payment requests; the apps don't.
- `NostrSignerWithClientTag.sign` tags kind 13 seals. commons wraps with the bare signer instead (`PrivateWraps`).
- `ConsensusThresholdTag` writes `50.0` and reads only whole numbers.
- `SimpleGroupListEvent.remove` compares relay URLs as text.
- `KindRuleTag.toTagArray` drops an empty size field.
- `Event.threadRootIdOrSelf()` ignores kind 1111.
- `decodePublicKeyAsHexOrNull` accepts hex of any length.
- `OnchainBackendException` carries no HTTP status.

## Size of the gap

| | |
|---|---|
| Root verbs dispatched | about 97 |
| Event classes swept | 512 |
| Kinds the app writes and amy can't | 58 |
| Kinds amy writes but has no verb to read | 34 |

The recurring pattern: **amy can write things it cannot list, show, edit or undo.**

## 1. Fix before adding verbs

### Data loss

| Bug | Proof |
|---|---|
| `follow` replaces the whole contact list when no relay answers the read. `--timeout 0` from a fresh HOME published a one-entry kind 3 over the existing list, with `changed:true, based_on:null` | [ran]; also [agent ran] with the relay down, then up |
| The same missing guard in `bookmark add`, `pin add`, `badge accept`, `graperank register`. `relaygroup edit` only warns, then publishes a full replacement | [code] |
| Fresh login + `relay outbox add` + `publish-lists` wipes the published 10002 | [agent ran] |
| Edits start from a stale local copy (`ActionSupport.load`), so changes made on the phone or another machine are lost: article, calendar, bookmark, web bookmark | [agent ran] four times |
| `podcast20 metadata`, `community define`: every flag you leave out erases that field | [agent ran] |
| `cashu wallet create` a second time silently replaces the wallet and rotates its key | [agent ran] |
| Typos in destructive flags are ignored: `logoff --yes --keep-event` still purges; `cashu wallet destroy --dry-run --bogus` destroys | [agent ran] |
| `serve --db` forgets bans and config on restart | [agent ran] |

### Security and privacy

| Bug | Proof |
|---|---|
| `bunker --perms` / `--interactive` does not gate a client paired in an earlier ungated run. The ledger's stored FULL_TRUST answers before the gate is asked, and no verb revokes it | [code] and [agent ran]; `--interactive` not run |
| Boolean flags swallow the next word: `list add L --private B C` published C **publicly** and dropped B, exit 0. `--private=true` is ignored too | [ran]; `=true` [agent ran] |
| `concord ban` on a public community leaves the banned member able to read new private-channel messages | [agent ran] |
| `git announce --private` targets public outbox relays | [agent ran] |
| `blossom upload` never strips metadata (the app strips location by default) and has no flag or warning | [code] |
| The NIP-59 seal gets a `client` tag. It comes from shared code (`Nip17DmSender` / `NostrSignerWithClientTag`), so the apps probably do it too; not run in an app | [ran] in amy |
| `AMY_BOOTSTRAP_RELAYS` does not isolate a run: `workout log`, `webbookmark save`, `bookmark add` still publish to the stock public relays | [agent ran], see Side effects |
| `bunker list`, or any unknown word, starts a signer that approves everything | [agent ran] |
| `subscribe`, `count`, `sync` dial blocked relays | [agent ran] |

### Money

| Bug | Proof |
|---|---|
| `onchain zap event` ignores zap splits and pays the author only | [code] |
| `zap` ignores a podcast's value split, so the money goes to different people than in the app | [agent read] |
| `zap --with` exits 0 when the payment failed | [code] |

### Wrong results

- `event … --publish --relay URL` fails with `unknown flag: --relay` [ran]. It is the workaround most gaps below rely on.
- nsite/napplet `--server A,B` uploads only to A [code].
- `init --nsec X` on an existing account ignores X, exit 0 [agent ran].
- `dm list` hides history, and one future-dated DM from a stranger blinds the inbox [agent ran].
- `search note from:NAME` ignores the author; `fetch <hex>` runs unfiltered; `notes feed --since abc` is accepted (last one [ran]).
- `poll vote` succeeds on closed polls; `nest edit`/`close` write on other people's rooms.
- `nest edit` and `geocache log` publish, then report `bad_args`.
- `git state --branch` drops the other refs; `git issue` drops a piped body.
- `podcast20 list --limit N` can hide the show; bad numbers in `workout log` and `podcast20 episode` are dropped silently.

**Four shared fixes cover much of this:** (1) declare boolean flags centrally in `Args` and reject unknown flags and words before any side effect; (2) one "fetch newest, refuse if no relay answered" read used by every list edit (`FetchAllResult.anyRelayServed` already guards `settings`, `trust` and others); (3) make `AMY_BOOTSTRAP_RELAYS` replace the public relays on every publish path; (4) `event --publish --relay`.

## 2. P1: missing actions

**Mute (no verb at all)**: `mute add|remove` for user, word, hashtag, thread; `mute list`.

**Read back what amy writes**

| Area | Missing |
|---|---|
| Lists | `bookmark list`, `pin list`, `list list|show|edit|delete`, `pack list|show|edit|delete`, `follow list` |
| Drafts | `draft list|show|publish|delete`, `draft save` for notes |
| Events and places | `calendar list|show`, `geocache list|show`, `nest list|show` |
| Communities | `community show|feed|queue`, `relay-member list`, `relaygroup threads` |
| Social | `badge received`, `user-status show`, `zap list|verify`, `goal show`, `chess list`, `webbookmark list|delete` |
| Messages | `dm rooms`, `dm get-file`, `cordn messages`, `cordn media get`, `marmot message poll-results`, `concord links` |
| Tools | `dvm result`, `store query|import|export|delete`, `cashu history`, `cashu receive quotes|cancel`, buzz `workflow defs` |

**Create, join, follow**
- `calendar event create|edit`, `calendar create`
- `geocache create|edit|found`
- `chat create|edit|join|leave|joined|listen`
- `community join|leave`, `geochat join|leave`
- `follow hashtag|geohash`
- `relaygroup thread|share`
- `music playlist create|add|remove|edit`
- `media post` (20/21/22/1063) and `notes post --attach`

**Undo**: `notes unreact`, `git label remove`, `cordn group remove-member|edit`, `nest kick`, nsite/napplet unpublish, a `concord leave` that sticks.

**Money**: `onchain balance|address|send`, `nwc lookup`, `cashu wallet edit`, `offer pay --with nwc`, zap polls.

**Identity and signing**
- `key export`: a key made by `create` has no way out, and `logoff` deletes it
- `vanish`, `nickname set|show|clear|list`, `profile edit --bluesky/--discord`
- `bunker apps|forget|trust`
- `event --template`

**Infrastructure**: `blossom servers list|add|remove|set`, `relay refresh`, `serve --state-file/--membership`.

**Git**: `git update`, `git diff`, inline `git comment --path --line`, reading `git state`.

**Buzz**: `invite`, `invites accept|decline`, `attest hold`, `persona set`.

## 3. P2: app features with no verb

- **Settings**: 20+ missing keys (sensitive content, spam filter, report warnings, minimum trust score, zap amounts and type, reactions, relay login trust, signature, languages, uploads).
- **Lists and feeds**: bookmark groups (30003), interest sets (30015), custom feeds, quiet follows, gallery.
- **Posting**: scheduled posts, OpenTimestamps, comments on URLs/hashtags/geohashes, public messages (24), voice.
- **Browsing**: polls, live streams, releases (`list`, `download`), music, classifieds, workouts and stats, DVMs, app handlers, badges.
- **Relays**: `find`, `replace`, `move`, `gather`, `local`, `auth`, `checkup --send-lists/--remove-dead`, `defaults`.
- **Agents**: Routstr key purchase, `agent models`, `schedule param`, `bunker rotate|uri|allow|deny`, `login --local-signer`.
- **Git**: follow and inbox. **Other**: drss, LlamaGarden.


## 4. Docs

- `amy --help`, `cli/README.md` and `cli/ROADMAP.md` omit many shipped verbs (concord 25, buzz 13, plus cashu, admin, serve).
- Sub-group `--help` is unreachable for many groups. There is no `amy --version`.

## 5. Suggested order

1. **Safety**: section 1, starting with the four shared fixes.
2. **Read side and mute**: mostly thin verbs over state classes that exist.
3. **Create, join, undo**: several need logic moved from ViewModels to `commons` first (calendar, geocache, NIP-28 channels, music playlists).
4. **Money and key export**: small, but each needs a run against a real wallet.
5. **P2**, by demand.
