# Amy Roadmap

The live checklist for growing `amy` from a Marmot test-bed into a
full command-line mirror of Amethyst.

**How to use this file:** update it in the same PR that ships a
feature. Move rows between tables, adjust ordering, add non-goals.
This is the single source of truth for "what's left".

- What amy is + how to use it: [README.md](./README.md)
- The public contract + how to extend amy: [DEVELOPMENT.md](./DEVELOPMENT.md)
- Ongoing design plans: [plans/](./plans/)
- Shared work consumed here: [../commons/plans/](../commons/plans/)

---

## North-star goal

> For every feature of the Amethyst Android app, there is a way to
> exercise it through `amy`, with byte-identical on-relay behaviour.

Why:

- Interop tests against the ~100 other Nostr clients need a
  reproducible harness that does not require running Android.
- Agents and LLMs can script real Amethyst flows without a GUI.
- Regressions in shared logic (signing, encryption, filter building,
  event parsing) become shell-scriptable.
- Power users get a command-line Amethyst for free.

**Non-goal:** Amy is not a second Nostr client implementation. It is
a thin assembly layer over `quartz` + `commons`. Protocol and business
logic in `cli/` are bugs.

---

## Parity matrix

Status legend: ✅ shipped · 📦 logic lives in `commons/`, needs a command ·
🆕 needs extraction from `amethyst/` first · ⚠️ blocked (see Notes).

| Area | Status | Notes |
|---|---|---|
| Identity create / import (`nsec`, `ncryptsec`, mnemonic, `npub`, `nprofile`, hex, NIP-05) | ✅ | `LoginCommand` + Quartz NIP-05 / NIP-06 / NIP-49 |
| Account bootstrap (nine events) | ✅ | `commons/account/AccountBootstrapEvents.kt` |
| Account logoff (`amy logoff`) — delete key + per-account state + the account's events in the shared store | ✅ | `LogoffCommand`. `--yes`-gated; `--keep-events` skips the shared-cache purge. |
| Status overview (`amy status`) — who is signed in (profile name, npub, signer + can-sign), what each account has saved (follows, relay lists, own events, contacts, Marmot groups + messages, key package, Concord communities, Cashu wallet, DM cursor), whether an account is actually selected, and the machine operator key | ✅ | `StatusCommand` + `StatusReport` + `StatusText`. Cross-account and read-only: no keychain prompt, no network, and it never creates the event store it reads. Store size/backend is `amy store stat`. |
| Relay config — every relay-list bucket (nip65 10002 via `outbox`/`inbox`/`nip65` nouns with spec read/write merge, dm 10050, key-package 10051, search 10007, private-outbox 10013, blocked 10006, trusted 10089, proxy 10087, indexer 10086, broadcast 10088, favorite 10012) — noun-first `relay <noun> add/remove/set/clear/list` + fan-out `relay add/remove` + publish | ✅ | `RelayCommands`. Mirrors the Android relay-settings screen, local relays included (`relay local`). Edits read the published lists first and `publish-lists` refuses to drop one it never saw (commons `RelayListDrafts`). Relay sets (30002) and the Relay Finder (`relay find`) are not covered. |
| Relay tools: Checkup with its fixes, Move, Relay Sync (`relay gather`), per-relay login exceptions (`relay auth`) | ✅ | `RelayCheckupCommand`, `RelayCopyCommands`, `RelayAuthCommands` over commons `relays/checkup`, `relays/move`, `relays/eventsync` |
| MLS KeyPackage publish + fetch | ✅ | marmot-kmp's `MarmotManager` |
| Marmot group create / add / rename / promote / demote / remove / leave | ✅ | `commons/marmot/` |
| Marmot messages (send / reply / edit / react / delete / polls / media, `list`, `show`, `watch`, read state and chat settings) | ✅ | `commons/marmot/`, `commons/model/marmotGroups/MarmotRooms`. Left: `mute --until`, several files in one message. |
| cordn (coordinators, KeyPackages, groups, messages, polls, calendar, attachments, backup, migration) | ✅ | cordn-kmp + `commons/cordn/`, `commons/model/cordn/`; the message list is the app's `CordnGroupChatroom`. |
| Marmot device groups (`amy marmot devices`: link with seven emoji, list, sync, remove) | ✅ | commons `MarmotDevices` over marmot-kmp, behind `devices enable`. Live against `wn devices link` (both roles, chats, removal): `cli/tests/marmot/tests-devices.sh`. History deliveries (473) not yet. |
| `await` polling (KP / group / member / admin / message / rename / epoch) | ✅ | `AwaitCommands` |
| NIP-01 note publish (`amy notes post TEXT`) | ✅ | `PostCommand` — outbox via `RelayCommands` configured set. |
| NIP-13 proof of work (`amy notes post --pow N`, `amy pow check/mine/bench`) | ✅ | `PostCommand` + `PowCommands` — mines pre-signature via quartz `PoWMiner`; `pow mine --pubkey` covers delegated PoW; `pow check` applies the commitment cap. |
| NIP-01 feed read (`amy notes feed [--following \| --author NPUB \| --hashtag TAG]`) | ✅ | `FeedCommand`; rows carry the shared renderer's fields. `--global`, `--relay`, `--geohash`, `--list` and `--community` are Home's other top-bar choices (commons `HomeFeedSelections`). |
| Event view (`amy notes show EVENT`) | ✅ | `NoteShowCommand` over the shared `commons/rendering/` `EventRendererRegistry` + `JsonEventFormatter` (any kind; specialised 0/1/3/5/6/7/16/1111/9735/10002/10050/30023). |
| NIP-10 / NIP-22 replies (`amy notes reply EVENT TEXT`) | ✅ | `NoteActionCommands` → `commons` `ReplyActions.reply` (kind:1 → NIP-10, anything else → NIP-22 kind:1111), text through the composer's `NewMessageTagger` + `messageTags`. Every interaction is routed by `commons` `BroadcastRelayPlanner` — the app's `EventBroadcaster` routing — with the call the app makes for that action. |
| NIP-02 follow list add / remove / list, followed hashtags and geohashes, quiet follows | ✅ | `FollowCommand` over `lists/FollowPeople` (commons `FollowActions`, `FollowActivityChecker`) and `lists/ListKinds` — every edit starts from the freshest list. |
| NIP-09 event deletion (`amy delete EVENT…`) | ✅ | `DeleteCommand` → `commons` `DeletionActions` (own events only, 200 targets per kind:5). |
| NIP-17 DMs send / files / rooms / list / show / watch / await / react / delete / drafts / pin / mark-read | ✅ | `DmCommands`, `DmReadCommands`, `DmRoomCommands`, `DmDraftCommands` over commons `DmInboxReader`, `dmRooms`, `DraftTemplates`. Left: zap and report a DM. Reuses Quartz `NIP17Factory` + `RecipientRelayFetcher`; filter extracted to `commons/relayClient/nip17Dm/`. Plan: [`cli/plans/2026-04-23-nip17-dm.md`](./plans/2026-04-23-nip17-dm.md). |
| NIP-18 reposts / quotes (`amy notes repost` / `notes quote`) | ✅ | `commons` `RepostAction` (kind:6 / 16); a quote is the composer's own pre-filled text (`quoteMessage`) posted through the composer's tagging. |
| NIP-25 reactions | ✅ | `amy notes react EVENT` via `commons` `ReactionAction`; `marmot message react` covers MLS group reactions. |
| NIP-29 relay groups (`amy relaygroup`) | ✅ | `RelayGroupCommands` and its `RelayGroup*Commands` — the directory (browse/tree/discover), info/share, chat and forum threads, create/join/leave/delete, edit/archive/invite/requests/log/put-user/remove-user/pins, await, and the kind:10009 list (add/remove/move/moved) against a host relay. Left: `--reason` on moderation events (Quartz's builders write an empty `content`). |
| Buzz workspaces (`amy buzz`) | ✅ | `BuzzCommands` — messages (kind:9 in Buzz's shape, with files, threads, edits, reactions), DMs, invites, forum, canvas, reports, send-later, the community roster, `attest` (issue and hold a NIP-OA attestation), `console` (kind:44200 turn metrics via the shared `AgentFleetAggregator`), `observe`, `persona` (kind:30175). Create/join/leave reuse `amy relaygroup` (Buzz workspaces are NIP-29 groups). Missing: typing, presence, identity archival (9035/9036), agent identity and engram kinds, `--live` on job and workflow lists. |
| Buzz agent jobs (`amy buzz job` / `agent serve`) | ✅ | `BuzzJobCommands` (request/list/show/cancel/upvote, kinds 43001-43006) + `BuzzAgentCommands` (`agent serve` responder loop: gate on `--accept-from`, run `--exec`, report accept/progress/result/error). Correlation + state via the shared `BuzzJobAggregator` in `commons`. Schema provisional (43001-43006 reserved upstream). See `cli/plans/2026-07-25-buzz-agent-support-channel.md`. |
| NIP-51 lists: mutes, bookmarks and groups, pins, people lists, favorites, follow packs, interest sets | ✅ | `cli/commands/lists/`: `ListVerbs` runs list/show/create/edit/add/remove/move/clone/delete over any `ListKind`; edits are commons `ListDraft` and `MuteListActions`. |
| NIP-57 zaps (send) | ✅ | `ZapCommand` on the app's `ZapPlanner` (`OneShotZapContext`): splits (pubkey and lnAddress-only), live hosts, app lud16, `lnurl` tag, `--poll-option`, `--nonzap`, `nevent`/`naddr` ids, receipt relays on your NIP-65 inbox or the NIP-29 room's hosts; `--with NDEBIT\|debit\|nwc\|cashu` pays, BOLT12 first when an NWC wallet pays offers; podcast value splits; `--dry-run`. `zap list/received/verify` and `goal show` read every rail. `amy notifications` checks receipts (Appendix F). |
| BOLT12 zaps (NIP-B1, kinds 9736/9737/10058) | ✅ | `Bolt12Commands` + `Bolt12SendCommands`; `zap --with nwc` sends end to end through the app's `Bolt12ZapSender` (anonymous zaps on a throwaway key, BOLT11 fallback); the two-step `intent`→`zap` (with `--anon`) stays for out-of-band wallets. Interop harness still 🆕. |
| NIP-65 outbox model queries | ✅ | `OutboxCommand` — `amy outbox USER [--refresh]`, cache-first. |
| CLINK offers + debits (`amy offer` / `amy debit`) | ✅ | `OfferCommands` + `DebitCommands` — pointer decode, NIP-05 discover, kind:21001/21002 round-trips, stored debit pointers, `offer pay --with` any wallet end-to-end settlement. `--timeout` is SECONDS. |
| Geochat (Bitchat geohash, ephemeral kind:20000) | ✅ | `GeochatCommands` — listen/send/react/presence/keys with per-geohash throwaway identity, join/leave/joined + geo-nearest relay routing; doubles as the Bitchat interop harness. |
| Concord Channels (encrypted communities) | ✅ | `ConcordCommands` — `amy concord --help` lists the sub-verbs (community, channels, chat, invites, roles, moderation, rotations, `await`) over shared `commons` `ConcordActions`; secrets in `concord.json`. |
| NIP-5A nsites + NIP-5D napplets | ✅ | `NsiteCommands` + `NappletCommands` — fetch/show/publish/unpublish/snapshot/serve/list/browse with sha256 + aggregate-hash verification and `requires` capability reporting. |
| Chess (Jester kind:30) | ✅ | `ChessCommands` — `chess list/challenge/show/move/resign/accept-draw/claim/await/play` over commons' `ChessGameSnapshot` and `moveTemplate`; `play` runs a commons `ChessBot` (random or minimax). Harnesses: `cli/tests/chess/`. |
| Release publishing (NIP-82: desktop updater + Zapstore + Orchard) | ✅ | `ReleasesCommands` — `releases apps/list/latest/download` read the Apps screens' data; `releases publish` signs the desktop, APK and Flatpak asset + release events (zsp's Android event shape, apksig-checked APKs; header-checked Flatpak bundles for Orchard). |
| Podcasting 2.0 / podstr (`amy podcast20`) | ✅ | `Podcast20Commands` — kind:30078 metadata, 30054 episodes, 30055 trailers (all edited in place), list, show with chapters and transcript. |
| Media posts, voice, gallery | ✅ | `MediaCommands`, `VoiceCommands`, `GalleryCommands` — kinds 20/21/22/1063, 1222/1244 and 1163 on commons `MediaPostTemplates`, `VoiceMessageTemplates` and `ProfileGalleryTemplates`. |
| Music playlists, listings, workouts, web bookmarks | ✅ | create/edit/list/delete on the app's templates; `MarketCommands` reads NIP-15 and NIP-69. |
| llama.garden (`amy llamagarden`) | ✅ | `LlamaGardenCommands` — catalog, model requests, listings, seeder requests, curator verdicts. |
| drss.io reader (folders, read/write lists, clips, listening progress) | 🆕 | No verb yet: the app's `DrssState` drives kinds 30004/30100-30104/31985/30078. |
| Follows-of-follows (`amy fof get/list/sync`) | ✅ | `FofCommand` — single-hop social proof from the local store (`wot` kept as deprecation alias). |
| NIP-85 GrapeRank web-of-trust (`amy graperank`) | ✅ | `GrapeRankCommand` — outbox-model crawl + scoring engine in `commons/wot/` (`GrapeRank`, `TrustGraph`, `TrustGraphBuilder`); every score run persists kind:30382 `UserAssertionEvent` cards to the local store (diffed against prior ranks, kind:5 retractions), `publish` mirrors that set to the operator relays via NIP-77 up-sync, `rank` reads cards back, plus `register` / `unregister` / `providers` for the kind:10040 `TrustProviderListEvent` discovery layer. |
| NIP-85 Web of Trust network (`amy trust sync/status/check/setup/copy`) | ✅ | Thin layer over commons `TrustNetworkState` (the apps' index, sync and verdict), `wot/onboarding/` (Brainstorm sign-up, which publishes the rows Brainstorm serves) and `ScoreProviderEdits` (copying another user's rows); the consumer side of `graperank`. |
| NIP-FA AI agent keys (`amy agent show/set/test/models/default/remove/clear`) | ✅ | `AgentCommands` over commons `AgentKeyEdits` / `readAgentKeysForRewrite` / `rewriteAgentKeys` (the app's read-modify-write) and `agents/AgentKeyProbe`. Keys come from a file or stdin and are only ever printed masked. Harness: `cli/tests/agents/`. |
| NIP-FB scheduled tasks (`amy schedule list/show/set/pause/resume/delete/param/runner`) | ✅ settings only | `ScheduleCommands` over commons `ScheduledTaskRelays` (the quorum'd read-modify-write `ObserverScheduleState` runs) and `ScheduledTaskEdits`. amy never claims or runs a task. Harness: `cli/tests/agents/`; Brainstorm fixture: `cli/tests/interop/nipfa-nipfb/`. |
| NIP-72 communities (`amy community`) | ✅ | `CommunityCommands`, `CommunityReadCommands` — show/feed/queue/browse/join/leave/joined/post/approve/define/rules, on commons' `CommunityTemplates` and `CommunityLoader`. |
| NIP-28 channels, ephemeral rooms (`amy chat`) | ✅ | `ChatCommands`, `ChatChannelCommands` — send/list/listen/show/browse, create/edit, join/leave/joined, mute, hide-message/mute-user, on commons' `PublicChatTemplates`. |
| NIP-78 app-specific data (settings sync) | ✅ | `amy settings` reads the newest blob, changes one key and publishes it (`SettingKeys`). Not covered: feed filters and custom feeds, the navigation bars, accent color, reaction-row layout. |
| Long-form (NIP-23) publish / edit / draft (`amy article`) | ✅ | |
| Audio rooms and live streams (NIP-53) | ✅ | `NestCommands`, `LiveCommands`: list, show and chat; rooms can also be hosted. Streams are read-only, as in the app. Joining the audio is 🆕. |
| Calendars (NIP-52) | ✅ | `CalendarCommands` over commons' `CalendarTemplates`: events, calendars, RSVPs, `.ics` export. |
| Geocaches and hunts (NIP-CC) | ✅ | `GeocacheCommands`, `GeocacheHuntCommands` over commons' `GeocacheTemplates` / `GeocacheHuntTemplates`. |
| Polls (NIP-88) and zap polls (kind 6969) | ✅ | `PollVoteCommand` (list, vote, results), `notes post --poll-option [--poll-zap]`, `zap event --poll-option`. |
| PGN games (NIP-64 kind:64) | 🆕 | |
| Badges, calendars, geocaches, goals, workouts, classifieds, music, wiki, highlights, labels, reports, web bookmarks, polls, DVM requests, app recommendations, user statuses, NIP-41 edits, public chats | ✅ | One `amy` group each, on the app's shared templates; `amy <group> --help`. |
| Account keys and names: `key export`, `account rename`, `alias`, `nip05 resolve/verify`, NIP-39 `profile identities` | ✅ | `KeyCommands`, `AccountCommands`, `AliasCommands`, `Nip05Commands`, `ProfileCommands` |
| NIP-62 request to vanish (`amy vanish`) | ✅ | `VanishCommands` over commons `VanishActions` |
| NIP-43 relay membership (`amy relay-member list/join/leave`, `serve --membership`) | ✅ | `RelayMembershipCommands` over commons `relayRoster` |
| Simple Nostr Objects (DECK-0003) | ✅ read-only | `SnoCommands` — `sno parse` (§1.9 verdict + the rule a refusal broke), `sno work` (the §8.10 proof of work an avatar owes), `sno verify` (whether a kind:11333 avatar has paid). Thin over quartz `cyberspace/deck0003Sno/`. Conformance harness at `cli/tests/sno/` diffs all three against the cyberspace project's own `sno-reference.py` and `cyberspace-cli`. Publishing/authoring 🆕. |
| Blossom blobs (NIP-B7) | ✅ | `BlossomCommands` — upload (camera metadata removed)/media/download/list/delete/check/mirror/files/sync/import and the kind:10063 server list on shared `commons` `BlossomClient`; live-server harness at `cli/tests/blossom/`. |
| Custom emoji packs (NIP-30) | ✅ | `EmojiCommands` + `EmojiImportCommand` — pack list/show/create/edit/delete, add/remove (public or private), bulk `import` from a folder, `.zip` or `shortcode url` list (Blossom uploads), kind:10030 `list`/`use`/`unuse`. Builders are commons `EmojiPackActions` (shared with the app's `OwnedEmojiPacksState`); file naming and zip reading are commons `EmojiImport` / `extractEmojiArchive`. Harness at `cli/tests/emoji/`. |
| NIP-51 mute sets and subscriptions | ✅ | `MuteSetCommands` (+ `MuteSetEditCommands`, `MuteSetSubscriptionCommands`, `MuteSetSupport`) — list/show/create/edit/add/remove/delete, `subscriptions`/`subscribe`/`unsubscribe`. Edits and the word rules are commons `MuteSetActions` (shared with the app's `OwnedMuteSetsState` and `SubscribedMuteSetsListState`), the 5,000-word walk is `SubscribedMuteSet.fromSubscriptions` (shared with `SubscribedMuteSetsState`); entries are read through `SubscribedMuteSetsListDecryptionCache`. Harness at `cli/tests/muteset/`. |
| NIP-60 / 61 Cashu wallet + nutzaps | ✅ | `cashu wallet {create,edit,show,export-key,stop-nutzaps,start-nutzaps,rotate-key,destroy}`, `mint {ping,info,list}`, `sync`, `balance`, `history`, `nutzaps`, `receive {ln,quotes,complete,cancel,resume,token,nutzap-sweep}`, `send {ln,token,nutzap}`, `move`, `token {show,redeem}`, `maintenance {scrub,restore,migrate-keysets}`, `mint-rec {show,add,remove}` — all on shared `commons` `CashuWalletOps` + `CashuSpender` + `CashuWalletReader` (the exact path the Android wallet runs). Reads project the local store; `cashu sync` (or `--sync`) is what fills it, paging every relay to exhaustion so a cap can't truncate the proof set. Left: finding and adopting older wallets (`wallet find/adopt/recover`), duplicate-proof cleanup. Harness: `tests/cashu/cashu-mints-headless.sh`. Plan: [`cli/plans/2026-05-28-cashu-cli.md`](./plans/2026-05-28-cashu-cli.md). |
| NIP-BC on-chain zaps / NIP-A3 payment targets | ✅ | `onchain balance/address/history/fees/send/zap` on `OnchainZapSender` and `OnchainWalletState`; `payment-targets list/add/remove` on `PaymentTargetsEdit`. Regtest harness still 🆕. |
| NIP-47 Wallet Connect | ✅ | `NwcCommands` (`nwc add/list/remove/export/info/balance/budget/history/lookup/pay/keysend/invoice/listen/backup`) on the Wallet screen's `NwcWalletService`; secrets kept with the account key. Harness against a local NWC service still 🆕. |
| NIP-46 bunker signer | ✅ | `BunkerCommand` + `NostrConnect` + `LoginCommand` — host (`amy bunker[ connect]`) and client (`amy login bunker://` / `--nostrconnect`) sides, `--perms`/`--interactive` gating of every request, `--trust` to run by the stored grants, `auth_url` challenges; `BunkerAppCommands` lists and edits the pairings (`apps/trust/allow/deny/reset/forget/uri/renew-secret/rotate`). |
| NIP-5F local socket signer | ✅ | `SignerCommand` (+ `SignerGate`, shared with `bunker`, and `LocalSignerClients`) on quartz `Nip5fSignerServer`; requests are mapped to bunker permissions through commons `LocalSignerHost.requestOf`. Tested against Amethyst Desktop's local-signer login. |
| Profile view (`amy profile show NPUB`) + edit | ✅ | `ProfileCommands`. Cache-first; `--refresh` forces a relay drain. |
| Thread view (`amy notes thread EVENT`) | ✅ | `ThreadCommand` → commons `relayClient/oneshot/ThreadLoader`, which runs the app's thread code over a per-run `EventCache` (`OneShotNoteCache`): the thread screen's relay filters, `ThreadAssembler`, `ThreadFeedFilter.thread` ordering, `ThreadLevelCalculator` depths. |
| Notifications feed (`amy notifications`) | ✅ | `NotificationsCommand` → commons `relayClient/oneshot/NotificationsLoader` over `NotificationKinds` (filter + "is it for me") + `NotificationItem.classify` (extracted from Desktop). DMs stay in `amy dm list`. |
| Composer modes (`notes post --private/--anonymous/--at/--draft/--attach`, `notes fork/comment/message/scheduled`) | ✅ | `NoteDelivery` over commons `actions/notes/` (`NotePostBuilder`, `PrivateNoteTemplates`, `ExternalCommentTemplates`, `PublicMessageTemplates`) and `scheduledposts/`. |
| Drafts (`amy draft`) | ✅ | `DraftCommands` over commons `drafts/actions/DraftTemplates`. |
| OpenTimestamps (`amy ots`) | ✅ | `OtsCommands` over commons `model/nip03Timestamp/OtsActions`. |
| Wiki (`amy wiki`), articles (`amy article`), highlights (`amy highlight`) | ✅ | Write, edit, list, delete; wiki topics, redirects and merge requests. |
| Search (NIP-50) | ✅ | `SearchCommand` — `search user` (kind:0) + `search note` (`--kind`, `--kinds` alias) + `search emoji` + `search all` over the kind:10007 search-relay list, `--relay` or the local store; default limit 50. |
| Namecoin NIP-05 resolve (`amy namecoin resolve .bit\|d/\|id/`) | ✅ | `NamecoinCommand` — reuses Quartz `NamecoinNameResolver` + `ElectrumXClient` (also behind every `USER` given as `name@domain.bit`) + the default ElectrumX server set the Android/Desktop apps ship with. Stateless. On-chain `name_history` + Core RPC backend pending separate PRs. |

### `nak` parity — army-knife primitives

Tracking [`fiatjaf/nak`](https://github.com/fiatjaf/nak)'s command surface. amy
adapts the verbiage where its own conventions differ (`req` → one-shot `fetch`
vs streaming `subscribe`). Stateless verbs run with no account or network.

| nak command | amy verb | Status | Notes |
|---|---|---|---|
| `decode` | `amy decode` | ✅ | NIP-19/21 → JSON. Quartz `Nip19Parser`. |
| `encode` | `amy encode` | ✅ | npub/nsec/note/nevent/nprofile/naddr/nembed. |
| `verify` | `amy verify` | ✅ | id-hash + signature, reported separately. |
| `key` | `amy key generate\|public\|encrypt\|decrypt\|validate` | ✅ | generate/derive + NIP-49 encrypt/decrypt (bidirectionally nak-verified) + `validate` (npub/hex parse check). `expand`/`combine`(MuSig2)/`default` still 🆕. |
| `event` | `amy event` | ✅ | build/sign an arbitrary event, optional `--publish`/`--relay`/`--pow`; `--template` signs an unsigned one as written. |
| `publish` | `amy publish` | ✅ | broadcast a pre-made event JSON (verified first); `--file` streams a file of events to one relay through quartz's windowed `publishStream`, with per-reason OK counts and round-trip percentiles. |
| `req` (one-shot) | `amy fetch` | ✅ | filter → collect-until-EOSE, dedupe, sort, cap. `--paginate --limit 0 --out FILE` exports a whole walk as one event per line. Also accepts a nip19/nip05 code and resolves relays via the outbox model (code hints + author's NIP-65 write relays), like nak's `fetch`. |
| `req` (stream) | `amy subscribe` | ✅ | filter → live NDJSON stream to stdout. |
| `count` | `amy count` | ✅ | NIP-45, per-relay counts. |
| `encrypt` / `decrypt` | `amy encrypt\|decrypt` | ✅ | raw NIP-44 (default) / NIP-04. |
| `gift` | `amy gift wrap\|unwrap` | ✅ | NIP-59 seal+wrap / unwrap+unseal. |
| `relay` (NIP-11) | `amy relay info` | ✅ | stateless NIP-11 doc fetch. |
| Relay Checkup | `amy relay checkup` | ✅ | commons' `RelayCheckup` engine over the lists in the local store. |
| — | `amy dvm list\|request\|result\|favorite`, `amy app list\|search\|show\|recommend\|unrecommend` | ✅ | NIP-90 content discovery and NIP-89 handlers. |
| `outbox` | `amy outbox` | ✅ | NIP-65 read/write relays, cache-first. |
| `filter` | `amy filter` | ✅ | stateless — assemble + print a filter JSON. |
| `blossom` | `amy blossom` | ✅ | upload/media/download/list/delete/check/mirror/files/sync/import/servers (reuses commons `BlossomClient`). |
| `nip` | `amy nip` | ✅ | repo-first lookup + Nostr fallback (NipText kind:30817, wiki:30818, long-form:30023); `nip list`. |
| `kind` | `amy kind` | ✅ | quartz `KindNames` registry (kind → English label + NIP) covering every event kind quartz defines; number lookup + name search, `kind usage` samples one from relays. |
| `sync` | `amy sync` | ✅ | NIP-77 Negentropy reconcile with the local store (down/up/both). |
| `git` | `amy git` | ✅ | NIP-34 as the app and `ngit` do it: repositories (30617: `init`, `announce`, `update`, `explore`), followed ones (10018), signed branches and tags (30618: `state`, `refs`, `push-ref`, `tag`, `delete-branch`), GRASP server list (10317); issues, patches and pull requests with their statuses, labels, titles, reviews (7321), cover notes (1624), inline comments and CI; `inbox` (the app's git dashboard). Git objects go both ways over smart-HTTP v2 (quartz `GitHttpClient`): `browse`/`cat`/`log`/`blame`/`grep`/`diff` read them, `pr --local`/`pr --source`/`edit`/`merge` push them to the GRASP servers. `checkout`, `apply` and `send` work on a local checkout with its own `git`. Missing: `clone` (use `git` or `ngit`), starting a CI run, and code snippets (1337). |
| `podcast` | `amy podcast` | ✅ | NIP-F4 show metadata (10154) + episode publish (54) + list + authored shows (10064). |
| `bunker` | `amy bunker[ connect]` + `amy login bunker://`/`--nostrconnect` | ✅ | NIP-46 remote signer + login, both the `bunker://` and `nostrconnect://` flows, each direction, plus `auth_url` challenge handling (client surfaces the URL + keeps waiting). Interop-verified vs real `nak`. |
| `signer` | `amy signer` | ✅ | NIP-5F local signer over a Unix socket: login, ping, disconnect, sign, NIP-04/44; same `--perms`/`--interactive` gating as `bunker`; remembers clients across restarts. |
| `admin` | `amy admin RELAY METHOD` | ✅ | NIP-86 Relay Management over NIP-98 HTTP auth — full method set (ban/allow pubkey + event, NIP-43 roles + invite claims, kinds, IP block, change name/desc/icon, list-*). Reuses quartz `Nip86Client` + shared `commons` `Nip86Retriever`. Interop-verified against `amy serve`. |
| `serve` | `amy serve` | ✅ | Embeds **geode** (the standalone Ktor relay on quartz's relay-server code) — in-memory by default, `--db FILE` for SQLite, account is admin so `amy admin` works against it. NIP-86 + NIP-77 included. |
| `wallet` (NIP-60 Cashu) | `amy cashu` | ✅ | See the Cashu row above — full NIP-60/61 wallet + nutzaps. |
| `mcp` / `fs` / `spell` | — | 🆕 (niche) | MCP server, FUSE mount, MuSig2/FROST; some pull new deps. |

### Full nak comparison (introspected both binaries)

nak has 34 functional commands (introspected from `nak --help`). Coverage:

- **Full / equivalent (24):** `event`, `req`(→`fetch`+`subscribe`), `fetch`
  (nip19/nip05-hint resolution), `filter`, `count`, `decode`, `encode`,
  `verify`, `relay`, `bunker`(+nostrconnect+auth_url), `encrypt`, `decrypt`,
  `gift`, `publish`, `sync`, `profile`, `podcast`, `nip`, `kind`, `blossom`,
  `nsite`(NIP-5A), `admin`(NIP-86), `serve`(geode), `wallet`(NIP-60/61 Cashu).
  Protocol-sensitive ones (`bunker`, `sync`, `key` NIP-49, `encode`/`decode`,
  `admin`) are interop-verified against the real `nak` binary or `amy serve`.
- **Partial / adapted (3):** `key` (no `expand`/`combine`(MuSig2)/`default`),
  `git` (everything but `clone`), `outbox`
  (NIP-65 model vs nak's local hints DB).
- **Missing (6):** `dekey` (NIP-4E), `mcp`, `curl` (NIP-98), `fs` (FUSE),
  `spell` (MuSig2/FROST), and event-schema validation (`amy verify` checks id
  and signature).

**Design differences (not gaps):** amy is a *stateful client* (accounts,
`~/.amy/`, shared event store) with a stable JSON contract; nak is a *stateless*
per-invocation tool that prints bare values for shell substitution. amy also has
a large surface nak lacks: Marmot/MLS, NIP-29 relay groups (offered side by
side with MLS, not substituting for it), Concord communities, geochat, NIP-17
DMs, zaps, CLINK offer/debit, NIP-02 follow, NIP-50 search, nsites/napplets,
podcast20, GrapeRank/fof, profile edit, store management, account management.

**Cheap remaining wins:** the `key` `expand` (hex left-pad) and `default`
(print the active account's key) sub-verbs. `key combine` needs MuSig2.

---

## Order of operations

Proposed sequencing. Each step is one PR. Each step should extract
at least one file from `amethyst/` into `commons/`; if it doesn't
move anything, re-audit — you're probably duplicating logic.

1. **Event rendering core** in `commons/commonMain/.../rendering/` — ✅
   shipped with renderers for kinds 0 / 1 / 3 / 5 / 6 / 7 / 16 / 1111 /
   9735 / 10002 / 10050 / 30023 and the JSON formatter amy emits. The
   Compose formatter and the Android/Desktop switch-over are the plan's
   remaining steps. Design: `commons/plans/2026-04-21-event-renderer.md`.
2. **`amy notes post|show|reply|quote|react|repost|thread`, `amy delete`,
   `amy notifications`** — ✅ shipped: the core social loop outside Marmot.
3. **`amy notes feed`** — `--following`, `--author NPUB`, `--hashtag TAG` ✅;
   `--global`, `--relay`, `--geohash`, `--list`, `--community` ✅.
4. **`amy follow|unfollow`** (NIP-02) — ✅ shipped, with `follow list`.
5. **`amy dm send|list`** (NIP-17) — ✅ shipped. Reuses the gift-wrap
   path also exercised by Marmot.
6. **`amy mute|bookmark|pin|list|pack|interest …`** (NIP-51) — ✅ shipped.
7. **`amy zap send|verify`** (NIP-57) — send ✅ (invoice fetch +
   optional CLINK auto-pay via `--with NDEBIT`); receipt verify pending.
8. **Distribution** — Homebrew + Scoop + `.deb` in the same release
   pipeline as desktop. Plan: `cli/plans/2026-04-21-cli-distribution.md`.
9. **Test suite** — largely in place, two layers:
   - **Shell harnesses** under `cli/tests/` — among them: `blossom`
     (live servers), `cache`, `clink`, `dm`, `git` (NIP-34 vs `amy serve`),
     `marmot` (vs MDK), `nests` (manual audio-rooms matrix), `notes` (the
     social loop vs `amy serve`), `pow`, `relaygroup`, `sync`, plus the shared `headless/` helpers. See
     `cli/tests/README.md`. Every relay-backed suite runs against the
     embedded `amy serve` relay (geode) — no external relay binary.
     None run in CI yet (the Marmot ones need Rust for MDK's `wn`).
   - **JVM unit suite** at `cli/src/test/kotlin/` — `Args` parsing,
     exit-code contract, and `--json` shape tests driving `runCli`
     in-process via the `amy.home` isolation seam.
10. **Everything else in the matrix.**

---

## Non-goals

- Interactive TUI or REPL.
- Native image (GraalVM) until Quartz has a pure-Kotlin signer
  fallback — `secp256k1-kmp-jni-*` needs JNI today.
- A Gradle dependency on `:amethyst` or `:desktopApp`. Ever.
- Re-implementing any Nostr protocol piece that's already in
  `quartz/` or in another client's library.
