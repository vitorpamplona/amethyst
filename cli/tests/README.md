# amy CLI test harnesses

Shell-based end-to-end harnesses that drive the `amy` CLI binary — against an
embedded relay (`amy serve`, i.e. **geode**, the relay this repo ships), live
public servers, or no relay at all, depending on the suite. Apart from
`buzz/buzz-relay-interop.sh`, which runs upstream Buzz's own relay, and the two
second-implementation suites (`relaygroup/relaygroup-relay29.sh` against fiatjaf/relay29,
`relaygroup/relaygroup-zooid.sh` against zooid, `dm/dm-nostr-tools.sh` against nostr-tools), no suite depends on
an external relay binary or a Rust toolchain for its relay: every relay-backed
harness boots geode from the `amy` binary it already built, so the relay under
test is the same server code that runs in production. Twelve directories:

```
cli/tests/
├── lib.sh                 # shared logging, results, assertions
├── headless/              # shared bits used by every harness
│   └── helpers.sh                  # amy wrappers, assertions, embedded relay boot
├── agents/               # NIP-FA agent keys + NIP-FB scheduled tasks vs embedded
│   ├── agents-headless.sh #   `amy serve` and a stub AI provider on loopback
│   └── stub-provider.py
├── interop/nipfa-nipfb/   # a signed 12000 + 34817 fixture (test key) for Brainstorm
│   └── make-fixture.sh
├── blossom/               # Blossom blob lifecycle vs LIVE public servers
│   └── blossom-live.sh
├── cache/                 # local-store-as-cache semantics (profile show
│   └── cache-headless.sh  #   cache/refresh, store stat) vs embedded `amy serve`
├── catallax/              # Catallax bounties: amy vs the reference client's parser and
│   ├── catallax-interop.sh  #   grantless's builders (REF_DIR, GRANTLESS_DIR; bun) on
│   └── catallax-apps.ts   #   embedded `amy serve`: worker/arbiter copies, conclusion order
├── chess/                 # Jester chess: scripted mate, refused moves, bot vs
│   ├── chess-headless.sh  #   bot, direct challenge vs embedded `amy serve`
│   └── chess-ui.sh        # bots vs the desktop app on a local relay (watch/play)
├── clink/                 # CLINK pointer decode — local-only, no relay
│   └── clink-headless.sh
├── dm/                    # NIP-17 DM interop (amy ↔ amy) vs embedded `amy serve`
│   ├── dm-interop-headless.sh
│   ├── dm-nostr-tools.sh           # amy ↔ nostr-tools (a second NIP-17 client)
│   ├── nostr-tools-peer/           #   the nostr-tools client it drives (Node)
│   ├── setup.sh                    # preflight + identities
│   └── tests-dm.sh
├── git/                   # NIP-34 git collaboration vs embedded `amy serve`
│   ├── git-nip34-headless.sh       # events, apply, status-deriving reads
│   └── git-grasp-e2e.sh            # GRASP server: PRs, merge, clone/fetch/pull, status/sync, private
├── install/               # packaging/install.sh against a stand-in for GitHub — no build, runs in CI
│   └── install-test.sh
├── marmot/                # Marmot / MLS group-messaging interop
│   ├── marmot-interop.sh           # interactive — prompts Amethyst Android UI
│   ├── marmot-interop-headless.sh  # zero-prompt
│   ├── setup.sh                    # preflight + wn + identities
│   ├── tests-create.sh             # tests 01–05
│   ├── tests-manage.sh             # tests 06–08, 11
│   ├── tests-extras.sh             # tests 09, 10, 12, 13
│   ├── tests-media.sh              # tests 20-29 (avatar, edits, deletions,
│   │                               #   media v2, retention, disband)
│   ├── tests-wn-origin.sh          # tests 55-67, 147-148 (wn-started edit, retention,
│   │                               #   disband; replies, unreact, description, demote,
│   │                               #   decline, polls, real media, AAC voice notes both
│   │                               #   ways, offline catch-up, routing)
│   ├── marmot-ui.sh                # the DESKTOP app's real UI vs wn on a local relay
│   ├── tests-tree-reference.sh     # tests 70-71: a Welcome's ratchet tree by
│   │                               #   reference (Blossom blob), both ways
│   ├── tests-mdk024.sh             # tests 72-80: two-invitee wn Welcome,
│   │                               #   add-members --admin, description, wn
│   │                               #   offline, polls amy->wn, gaps (77),
│   │                               #   consumed KeyPackage rotation (78),
│   │                               #   a group on two relays (79), a rejected
│   │                               #   device link (80)
│   ├── tests-gaps.sh               # tests 81-89, 100, 101, 149-153: a leave reads as "left"
│   │                               #   (81), a 20-member group both ways (82),
│   │                               #   reports (83), retention sweep (84), a link
│   │                               #   wn cancels (85), agent items (86), push and
│   │                               #   group image gaps (87, 89), a tree blob
│   │                               #   re-uploaded and deleted (88), invites split
│   │                               #   by a relay's size limit (100, a wn gap),
│   │                               #   wn's chosen name as amy reads it (101);
│   │                               #   the round-5 audit checks: a vote changed and
│   │                               #   withdrawn (149), a closed poll refusing a
│   │                               #   withdrawal (150), the group name removed both
│   │                               #   ways (151), the creator's first member_added
│   │                               #   row (152), the sender after commits (153)
│   ├── tests-pqid.sh               # tests 102-119: the account post-quantum
│   │                               #   identity (0x8011): proofs in KeyPackages,
│   │                               #   {0x8011} groups, enabling it in a group,
│   │                               #   pins, key-change alerts, held adds and
│   │                               #   Welcomes, confirm, a lost seed, wn gaps
│   ├── tests-pq-suite.sh           # tests 120-126: the post-quantum ciphersuite
│   │                               #   0x0020 both ways (KeyPackage slots, groups,
│   │                               #   device groups); skip unless wn runs 0x0020
│   ├── tests-pq-seed.sh            # tests 127-141: the account's post-quantum
│   │                               #   key between its devices (kind 478): both
│   │                               #   ways, the hold, a lost seed, #4237
│   │                               #   refusals, wn gaps; skip unless wn runs 0x0020
│   ├── patches/                    # the wn env patch applied when wn runs 0x0020
│   └── marmot-ui-latest.sh         # the desktop app vs MDK master: joining
│                                   #   from a referenced tree, through the UI
├── concord/               # Concord: amy's chat verbs vs amy (concord-headless.sh, tests 01-19:
│   ├── concord-headless.sh #   edit, delete, react, moderator hide, leave, `history` planes, Tenure,
│   │                       #   timers) vs embedded `amy serve`;
│   ├── concord-ui.sh       #   amy vs the desktop app on a local relay (setup/expect/stop)
│   ├── armada-interop.sh   #   amy vs Armada (ARMADA_DIR) on one geode, Armada's hooks in vitest:
│   ├── armada-driver.test.tsx #  the driver it runs inside the Armada checkout,
│   ├── armadaCommands.tsx  #     and its command table (scenarios a–k)
│   ├── slow-ok-relay.mjs   #     a relay front that holds kind 1059 OKs (scenario k)
│   ├── armada-ui.sh        #   the desktop app vs Armada's REAL web UI (Vite + Playwright)
│   └── armada-ui-driver.mjs #    the Playwright driver it runs (JSON over local HTTP)
├── emoji/                 # NIP-30 emoji packs: create/add/import (folder, zip,
│   └── emoji-headless.sh  #   list) vs embedded `amy serve` + a throwaway Blossom server
├── muteset/               # mute sets: create/add/remove/edit/delete, subscribe and the
│   └── muteset-headless.sh #   5,000-word limit (curator + subscriber) vs embedded `amy serve`
├── notes/                 # social loop (post/show/feed/reply/react/repost/quote/
│   └── notes-headless.sh  #   thread/notifications/delete) vs embedded `amy serve`
├── nests/                 # Audio-rooms interop (Amethyst ↔ nostrnests.com)
│   ├── nests-interop.sh            # 47-test manual harness
│   └── README.md                   # operator brief + per-test matrix
├── pow/                   # NIP-13 primitives (bench/mine/check) — no relay
│   └── pow-headless.sh
├── sno/                   # DECK-0003 conformance vs the cyberspace project's
│   ├── sno-conformance.sh #   own reference implementations — no relay
│   └── refdriver.py
├── cashu/                 # NIP-60 wallet vs local Nutshell and cdk-mintd mints on
│   ├── cashu-mints-headless.sh #  fake Lightning, over `amy serve`
│   └── setup-mints.sh     #   installs the pinned mints the harness runs against
├── buzz/                  # Buzz agent jobs/workflows vs `amy serve`, plus
│   ├── buzz-relay-interop.sh #  amy's Buzz + NIP-29 verbs vs a REAL block/buzz relay
│   ├── buzz-ui.sh         #   the desktop app + amy (+ Buzz's web invite page) on it
│   └── buzz-ui-drive.sh   #   its OCR-driven click-through (sourced by buzz-ui.sh)
├── lab/                   # a multi-app interop lab: lab.sh (relay, hosts, desktops off
│   ├── lab.sh             #   screen), offscreen.sh, the Staircase / cordn-web drivers
│   └── README.md          #   the runbook: rules, layout, "do not tap", a walk
├── orders/                # Open Markets orders: buyer and seller accounts vs embedded
│   └── order-flow.sh      #   `amy serve`: order, request, receipt, confirmed, shipped
├── relaygroup/            # NIP-29 round-trip vs embedded `amy serve` (geode)
│   ├── relaygroup-headless.sh
│   ├── relaygroup-relay29.sh       # amy vs fiatjaf/relay29, a second NIP-29 relay
│   ├── relay29-runner/             #   the relay29 build it boots (Go, pinned)
│   └── relaygroup-zooid.sh         # amy vs zooid (invite codes, hidden groups)
└── sync/                  # NIP-77 deletion propagation vs `amy serve`
    └── sync-deletions-headless.sh
```

These shell suites are the *interop* layer. The *contract* net — `Args`
parsing, the exit-code contract (bad_args → 2, timeout → 124), and `--json`
shapes — is the JVM unit suite at `cli/src/test/kotlin/` (`ArgsTest`,
`ExitCodeContractTest`, `JsonContractTest`), which drives `runCli`
in-process with an isolated `~/.amy` via the `amy.home` seam. Run it with
`./gradlew :cli:test` — no relay, no Rust, milliseconds.

Suite notes:

- **`clink/clink-headless.sh`** is local-only (no relay): asserts that
  `amy offer info` / `amy debit info` decode the canonical interop vectors
  (the same fixtures quartz's `ClinkInteropTest` uses) to the right fields,
  plus the argument-error paths. The round-trip verbs (`offer request`,
  `debit pay/budget`) need a live CLINK service and aren't covered here.
- **`sno/sno-conformance.sh`** is relay-free and diffs `amy sno` against the
  cyberspace project's own references: the deck's `sno-reference.py` for §1.9
  verdicts (the rejection table drives the run, so the fixtures are theirs and
  not ours) and cyberspace-cli's `avatar.py` for the §8.10 work ladder and its
  golden vectors. The two places our reader knowingly differs are asserted as
  divergences rather than skipped, so neither can drift quietly. Reference
  checkouts are cloned into `state/` unless `CYBERSPACE_DIR` /
  `CYBERSPACE_CLI_DIR` already point at them.
- **`agents/agents-headless.sh`** drives `amy agent` and `amy schedule` against
  `amy serve` and `stub-provider.py`, a loopback stand-in for an AI provider that
  answers `/models` with 200 for its key and 401 for any other. Keys go in through
  `--key-file` / `--key-stdin` only; the run checks `show`/`set`/`test` (ok, rejected,
  unreachable)/`default`/`remove`/`clear`, schedule `set` (named zone, this machine's
  zone, a new time keeping the zone, an unchanged set)/`list`/`show`/`pause`/`resume`/
  `delete`, the `--json` shapes, exit codes 0/1/2, and that none of its three
  throwaway keys appears in any stdout, stderr, the stub's or the relay's logs. No
  real relay or provider is touched.
- **`interop/nipfa-nipfb/make-fixture.sh`** is offline: it signs a kind 12000 and a
  kind 34817 with a fixed, public **test** key and writes `fixture.json` (events,
  decrypted contents, what a reader should show) for checking Brainstorm reads them.
- **`pow/pow-headless.sh`** is also relay-free: `pow bench` sanity,
  `pow mine` hitting its target (and exiting 124 on an impossible one),
  and mined-nonce round-trips through `pow check`.
- **`cache/cache-headless.sh`** proves the local store is the source of
  truth for reads: `profile show` served from cache vs `--refresh`, and
  `store stat` reporting the right histogram, vs the embedded `amy serve` relay.
- **`emoji/emoji-headless.sh`** drives `amy emoji` between two accounts
  against `amy serve`, with `marmot/blossom-server.py` as the Blossom server:
  pack create/list (and `exists` on a reused `d` tag), public and private
  `add` with skip/`--replace`, `import` from a folder (file-name shortcodes,
  `_2` for repeats, existing shortcodes skipped before upload, `--dry-run`),
  from a `.zip` (non-images and `__MACOSX/` ignored, the blob really on the
  server) and from a `shortcode url` list; the other account reads the pack
  without its private emojis, `use`s and `unuse`s it, and can't edit it; then
  `remove`, `pack edit` and `pack delete`. It binds `127.0.0.1` (`--host IP`
  to change it), so it needs no loopback alias on macOS.
- **`muteset/muteset-headless.sh`** drives `amy muteset` between a curator and
  a subscriber against `amy serve`: `create` (words cleaned by the app's rules,
  `exists` on a reused `d` tag), `list`, `show`; `add` and its refusals
  (`already_there`, `too_short`, `list_full` on a 1,000-word set, the set
  unchanged); the subscriber `show`s the set by `naddr`, `subscribe`s (a private
  entry: the raw list on the relay carries no `a` tag), sees a new word, and a
  second `subscribe` signs nothing; an account whose relays never answer signs
  nothing (`no_relay_served`); more sets take the subscriber past 5,000 words
  (the crossing set and every one after it `over_limit`, back to `applied` after
  an `unsubscribe`); `edit`, `remove`, `delete` (then `show` is `not_found` and
  the subscription `unavailable`); `create --subscribe`; repeated single-value flags and bad
  arguments exit 2; every verb's `--json` keys. Loopback is enough (`--host` to
  change it): no check reads another account's relay list.
- **`notes/notes-headless.sh`** runs the core social loop between two
  accounts in separate `$HOME`s against `amy serve`: `notes post` (with `t`
  tagging) → `notes show` / `notes feed --hashtag` from the other account →
  `reply` / `react` / `repost` / `quote` → `notes thread` laid out from the
  leaf → the author's `notifications` (reply, reaction, repost, quote-as-mention,
  `--type` narrowing) → `delete` refused for someone else's note, honoured by
  the relay for your own. A second section runs two more relays on a
  non-private IPv4 (amy drops loopback/RFC 1918 relays from other people's
  lists, so routing needs one; auto-detected, or `--routing-host IP`) and
  checks the outbox model: replies, reactions, reposts and mentions reach the
  other account's inbox relay, deletions reach both relays, a NIP-25 reaction
  to a reply is a notification, and a reply deleted while one relay was down
  stays out of the thread when that relay comes back. Without such an address
  the section is skipped; `sudo ip addr add 192.0.2.2/32 dev lo` provides one.
- **`relaygroup/relaygroup-headless.sh`** runs NIP-29 create/message/join/
  list/browse against an embedded relay (`amy serve`, which boots geode) —
  no external relay binary. geode doesn't sign 39000-39003, so browse/info
  emptiness is a relay capability, not a client bug. It also checks the
  app's group routing with a second geode as the account's outbox: a
  `nostr:npub…` in a group message is a `p` tag (`mention-p`); the kind 9, a
  reaction, a repost and the kind 5s deleting each carry the group's `h` and
  reach the group's relay only (`route-*`); and a group joined through loopback
  is listed in kind 10009 on the reachable host the list already names
  (`list-reachable-host`), loopback only when none is known
  (`list-local-host-kept`). The fresh local-only bootstrap from the reachable
  relays is the app's `LocalOnlyNetwork` path, which amy doesn't share; it is
  covered by commons' `DefaultRelaysLocalOnlyTest`.
- **`relaygroup/relaygroup-relay29.sh`** runs the same verbs and the moderation
  ones against **fiatjaf/relay29** (MIT; khatru29, the NIP author's relay library,
  pinned in `relay29-runner/go.mod`, built with `go build`, or `--relay29-bin`), which
  signs 39000-39003 and enforces roles: create, browse, join (relay-issued 9000),
  members-only writes, put-user with a role, remove-user by a moderator, edit-metadata
  (admin only), delete-event, private + closed (reads refused to outsiders), invite
  codes (relay29 has no kind 9009: refused), back to public/open, leave (relay-issued
  9001) and delete-group. `rg-12` needs quartz > 2.24.0 (an edit that lifts `private`
  also sends relay29's legacy `public`).
- **`relaygroup/relaygroup-zooid.sh`** runs them against **zooid** (coracle, MIT; the
  relay behind Flotilla's spaces; `--zooid-bin`, or `--zooid-src` to `go build` a
  checkout of gitea.coracle.social/coracle/zooid) on a throwaway Postgres container:
  what relay29 lacks — invite codes (9009 + a 9021 `code`) and `hidden` groups — plus
  create, relay-signed state, joins, managers-only moderation, private/closed and back,
  leave, delete-event and delete-group. zooid's group admins are the relay's managers.
- **`buzz/buzz-relay-interop.sh`** is the one harness that runs an external relay:
  upstream block/buzz's `buzz-relay` (a checkout via `--buzz-src`, built with
  `cargo build --profile ci -j2 -p buzz-relay`, or `--relay-bin`) on Postgres, Redis
  and MinIO from `buzz/buzz-relay-compose.yml` (compose project `buzz-b-interop`,
  ports 7500-7512). Seven fresh amy identities, one `$HOME` each, drive channel
  create/edit/labels, join and the announce-channel guest role, posts, thread
  replies, edits, reactions and deletes, roles, Buzz DMs (history ask/include/exclude,
  the 9-people cap, an agent's untagged retry), jobs, pins, invite links and a
  community ban, plus a raw unauthenticated socket (`ws-probe.py`) for the AUTH
  answers. Thread replies, edits, reactions and 9005 deletes go through `amy buzz
  reply|edit|react|delete`; the reports queue through `amy buzz report list|resolve`;
  unlisted channels (`relaygroup create --unlisted`, `edit --unlisted`), live 44100/44101
  membership notices (`amy buzz membership --live`), NIP-LM live mentions (`amy buzz
  mentions --live`, the relay started with `BUZZ_LIVE_MENTIONS_ENABLED`), NIP-SL send later
  (`amy buzz send-later`; the relay gets both the `BUZZ_SCHEDULED_SENDS_*` settings of
  Buzz's settings registry and the older `BUZZ_FEATURE_FLAG_*` names, so pin and head both turn
  it on), a members-only workspace (`communities.require_relay_membership`), and kind 0
  profiles found by tag ahead of the limit plus the reserved all-zero channel id (section 29),
  community maintainers (`amy buzz community members|add|role|grant`, kind 9034, section 30) and
  agent role grants (`amy buzz agent grant|retire|grants`, kind 30181, the relay started with
  `BUZZ_AGENT_BINDINGS`, section 31) and groups people join, group handles and group
  mentions (`relaygroup create|edit --handle --mentionable`, `amy buzz post --mention-group`,
  the relay started with `BUZZ_MENTIONABLE_GROUPS`, section 32) have sections of their own.
  Section 33 runs relaygroup-headless.sh's routing checks on Buzz: a member whose outbox is
  Buzz plus a geode posts a mention, a reaction, a repost and deletes them, and every one
  carries the channel's `h`, is taken by Buzz and never reaches the geode. The suite needs
  bash 4+ (`declare -A`); on macOS run it with a Homebrew bash, not `/bin/bash` 3.2. Where amy still has no verb the event goes out through `amy event` in the
  app's shape and the missing verb is a GAP row. Rows for features newer than the
  `BUZZ_PIN` (writer role, admin-only adds, groups, agents added to a DM in place) run
  only when the relay lists them in NIP-11 `supported_extensions`, so one script covers
  the pin and upstream head. `BUZZ_PG_PORT` / `BUZZ_REDIS_PORT` / `BUZZ_MINIO_PORT`
  move the backing services; `--serve-only` starts and seeds the relay and leaves it
  running (state in `BUZZ_STATE_DIR/serve.env`); `--web-dir` serves Buzz's built `web/`
  bundle (invite and `/open/` pages) from the relay. With `--cli-bin` (upstream's `buzz`
  CLI, `-p buzz-cli`) Buzz's own client runs against amy both ways (sends, replies, replies shared in the
  channel (`["broadcast","1"]`), edits, reactions, diffs, DMs, forum, canvas), agent G is registered through a NIP-OA
  `BUZZ_AUTH_TAG`, and section 22 checks media (Blossom upload, imeta, private-channel
  reads with `BUZZ_MEDIA_READ_MODE=enforce`, the default here). Refusal rows use
  `refused`, which needs both a non-zero exit and the relay's reason.
- **`buzz/buzz-ui.sh`** puts the **desktop app** on that real relay
  (`start | drive | check | run | stop`): `--serve-only` on ports 7850-7855, amy seeds a
  workspace (a chat channel with messages, an admin-only-adds channel, a group) and mints
  an invite, and the app starts `--local-only --signup` with `AMETHYST_LOCAL_RELAYS` = the
  relay. The app claims the invite through **its own invite screen**: Continue opens the
  link in the app's browser (Chromium, when it could be set up) or the system browser, and
  the system browser here is an `xdg-open` shim first on the app's `PATH`. The shim runs
  `buzz-ui.sh claim-url`: with `--web-dir` (Buzz's `web/dist`) and `BUZZ_PW_MODULES` (a
  `node_modules` with `playwright-core` and `nostr-tools`) `buzz-web-invite.mjs` redeems it
  on Buzz's own invite page in headless Chrome with the app's key behind a NIP-07 shim and
  checks the relay's `/open/channel/<id>` page; without them it claims over HTTP with the
  app's key. `drive` (`buzz-ui-drive.sh`) first answers the app's "Set a password for your key"
  dialog (no OS keyring here, so the new account's post-quantum seed goes to the password
  file), then clicks through the app (paste the invite in
  search, Continue, Open my workspaces; the Groups section and the unlisted channel with
  its marker; a private channel that appears and goes as amy adds and removes the app; open
  the channel, join, post with the send button; the admin-only channel; a mention in
  Notifications; the Reports screen's Delete message and Dismiss). On a relay with the
  members-only setting the workspace is members-only for the drive, and amy, signing with
  the app's key, is refused before the claim and let in after it. It finds every button by OCR (`tesseract` and ImageMagick's
  `convert`, apt `tesseract-ocr imagemagick`) rather than coordinates, and checks **amy → app** by reading amy's
  messages off the app's screenshots (`state-buzz-ui/shots`), **app → amy** with amy on the
  relay. Still read the screenshots yourself: OCR proves text, not layout.
- **`sync/sync-deletions-headless.sh`** proves NIP-77 deletion propagation
  both directions (plus the `--no-sync-deletions` opt-out) against
  `amy serve`, with one `$HOME` per account so stores don't share.
- **`git/git-nip34-headless.sh`** drives the full NIP-34 collaboration surface
  against `amy serve`: `git init` bootstrapping a repo from the harness's own
  git checkout (announce + state derived via `git`), announce (30617) + state
  (30618) + GRASP list (10317),
  issue (1621), patch (1617), pull request (1618) + update (1619), NIP-22
  comment (1111), NIP-32 label (1985), and status events (1630-1633). It also
  publishes a real `git format-patch` and `git apply`s it back into a scratch
  working tree, and asserts the `issues`/`patches`/`prs`/`thread` reads derive
  the right status (a closed issue reads `closed`, an applied PR reads
  `applied`) and that `--open`/`--closed` filter correctly. Pass `--live` to additionally exercise
  the git smart-HTTP reads (`git browse`/`cat`/`log`) against a real public
  repo (`$LIVE_REPO`, default octocat/Hello-World) — skipped by default since
  it needs a reachable git host.
- **`git/git-grasp-e2e.sh`** does the same with real git objects, against `amy serve --git-root` (a
  relay that is also a dev GRASP server): signed pushes, `pr --source`, `edit` and `merge`, then a
  checkout (`git clone`, `fetch`, `pull` with a rebase and a conflict, an unsigned tag, a signed
  commit no server has), `git status` and `git sync` with a second server that was down (and a
  `git state` refused while it is), and a private
  repository. It takes three ports from `--port N`; nothing leaves the machine.

The Marmot harnesses come in two flavours, same scenarios:

- **`marmot/marmot-interop.sh`** — interactive. Drives B/C via `wn` and
  **prompts the human** to perform each Amethyst-side step in the mobile UI
  (Identity A). Use this for final UI verification.
- **`marmot/marmot-interop-headless.sh`** — zero prompts. Drives A via the
  `amy` CLI (`./gradlew :cli:installDist`) and B/C via `wn`. Runs every
  scenario end-to-end and exits with a pass/fail summary. Use this for CI
  and for iterating on the Nostr/Marmot plumbing without needing to touch a
  phone.

  Most features are covered in BOTH directions — founding (02/03), adding
  (04/05), removal (06/14), leaving (11/15), keypackage rotation (13/16),
  avatar URL (20/21), encrypted media v2 (24/25),
  deletion (23/27), retention (26/28), edits (22/55), disband (29/57),
  replies (58), reactions with unreact and re-react (59), the group
  description (60). Test 61 has amy demote B and wn refuse B's rename after;
  test 62 has B decline amy's invite (`wn groups decline`) and amy commit it.
  63 checks wn receives amy's poll and vote (wn cannot start one), 64 a real
  PNG with its dimensions, 65 wn's three-attachment message (PNG, PDF, Ogg),
  66 wn catching up after its daemon was down while amy sent, renamed and
  added C, and 67 a second relay: C's inbox list names only it. amy
  never dials a loopback or LAN relay that another user's list names, so on
  loopback 67 checks that amy withholds that inbox and records a gap. Inside
  the network namespace of `tools/interop-ci/netns-run.sh --addr 192.0.1.2/32`
  (`NETNS_ISOLATED=1`) 67 routes for real: the second relay binds `0.0.0.0`, a
  fresh wn account X names `ws://192.0.1.2:<port>/` as its kind 10050, amy's
  Welcome goes there and X joins. Not a TEST-NET address: quartz's
  `isDialableFromOthers` refuses the documentation and benchmarking blocks
  (192.0.2/24, 198.51.100/24, 203.0.113/24, 198.18/15) in another user's list,
  as it should in production, so the namespace puts an ordinary global-unicast
  address on its loopback instead. The namespace has no route out (netns-run
  checks), so that address is only another name for lo; no shipped rule is
  relaxed, and only the test adds it to `AMY_ALLOW_HOSTS`. wn refuses plain
  `ws://` off loopback, so X keeps its own relays on 127.0.0.x. A full run (no `--tests`) records a skip as a failure
  (`INTEROP_SKIP_AS_FAIL`): every prerequisite is produced there, so a skip
  hides one that broke.
  Tests 149-153 (`tests-gaps.sh`) make the round-5 audit's live Marmot checks
  repeatable. wn-cli (MDK 0.24) has no poll verb and prints no tally (its
  `messages list --json` leaves MDK's poll projection out), so 149-150 add a
  second amy account, V, as the voter: V votes, changes the vote in the same
  second (the `marmot-poll-revision` tag ranks it), withdraws
  (`amy marmot message withdraw`) and votes again, and both amy accounts' tallies
  (`message list` › `.poll.tally`, MDK's counting rule from marmot-kmp) follow
  each step; 150 checks that once `--ends-at` passes a withdrawal fails with
  `poll_closed`, a vote fails too and nothing goes out. wn stays in both groups
  and must keep reading them. 151 has wn clear the name (`groups update --name ""`)
  and then amy (`group rename GID ""`): each side holds a `group_renamed` row
  with an empty name by the right actor and names the group no longer. 152 needs
  marmot-kmp 289d684 (the creator's founding baseline): without it amy has no
  `member_added` row for the first member it adds. 153 checks every author
  after wn's rename and add and after amy's rename (wn's `.from`).
  On macOS without the `127.0.0.2` alias these run with `RELAY_HOST=127.0.0.1
  AMY_LOCAL_ONLY=1` (amy then drops the relay from other users' lists, but
  dials nothing off the machine either).
  Tests 55-57 (`tests-wn-origin.sh`) used to be listed here as gaps of the
  reference CLI: `wn messages edit`, `wn groups retention --set` and
  `wn groups enable-disbanding` / `disband --confirm` have been in `wn` since
  MDK's #1789 (2026-09-14), so the White Noise side now starts each of them.

- **`marmot/marmot-ui.sh`** — the Amethyst **desktop app**, driven through
  its real UI (`tools/desktop-run`: Xvfb, `Drive.java` clicks, screenshots),
  against `wn`/`wnd` B and C on a geode relay it starts itself. The app signs
  up a fresh account with `--local-only`, so nothing reaches public relays.
  Eighteen scenarios: wn invites the app (it joins on the Welcome: Marmot has no
  accept step) and its message shows; the app types a message; reactions,
  replies, edits and deletions both ways from the bubble's action sheet; the
  app creates a group and adds B and C by npub in Group Info; B sends an
  encrypted picture (MIP-04, on a loopback Blossom store) and the app fetches
  and draws it (ui_16); B sends a voice note as White Noise records one (AAC in
  an `isom` MP4, declared `audio/mp4`) and the app draws it as audio (ui_18); the app attaches a picture through the composer and
  B decrypts it (ui_17; the app's kind 10063 names only that store); the app
  makes B an admin (ui_12), B renames the group and the app shows it (ui_13),
  the app takes the admin back and wn then refuses B's rename (ui_14), the app
  renames it in Edit Group Info and B reads the name (ui_15); the app removes
  C; B leaves; the app creates a 1-day disappearing group and changes it to a
  week in Group Info; the app disbands it; the app leaves B's group. Each asserts on the wn side (`messages timeline list`:
  `reactions.by_emoji`, `reply_to_message_id`, `edit.edit_count`, `deleted`;
  `groups show .self_membership`) and on the app's log (what it decrypted),
  and saves numbered screenshots to `marmot/state-ui/shots/` — read them:
  they are the evidence of what the app showed. `start` leaves the app, relay
  and daemons up for a human; `stop` tears them down.

  ```bash
  WN_REPO=/path/to/mdk AMETHYST_DISPLAY=:92 AMETHYST_RUN_DIR=/tmp/amethyst-ui \
    cli/tests/marmot/marmot-ui.sh run --no-build --port 7820
  ```

  Clicks are coordinates on the 1600x1000 wide shell: when a screen's layout
  moves, read the new spots off a screenshot and update the `ui_*` helpers.
  Status (2026-12-13, MDK v0.23.0): all 17 scenarios pass, and their
  screenshots show what each asserts.
  `marmot-ui-latest.sh` (MDK master) is green: the app joins from a
  referenced tree, shows wn's sender under its chosen name, and B reads the
  app's reply. The desktop runs with `-Dsun.awt.disableGtkFileDialogs=true`:
  with no window manager the GTK chooser never takes the keyboard, so ui_17
  stages its picture under `desktopApp/build/` and picks it with the mouse.
  The White Noise apps themselves are not driven: the Android app needs an
  emulator (KVM), the iOS app a Mac; `wn` runs the same MDK they embed.
  When wn runs `0x0020` (an MDK with #4310, see below) the run adds ui_40-ui_48
  (`marmot-ui-pqseed.sh`): wn daemons on the app's own key link the app and take or
  send the account's post-quantum key (kind 478), and ui_48 shows a chat the app
  founds with its linked wn device on `0x0020`, which wn B joins. ui_42 waits up to
  17 minutes, the window the app refreshes its leaf in after taking the key.

  Tests 70 and 71 send a Welcome's ratchet tree by reference
  (`features/ratchet-tree-reference.md`, MDK 0.24+). amy does so for a large
  Welcome only, unless `AMY_MARMOT_TREE_REFERENCE=always` (`inline` never,
  `off` also stops advertising `0xf2e1`), which test 70 sets. MDK does so when
  the inline Welcome would not fit the invitee's inbox relay, so test 71 gives
  a fresh amy account a DM inbox of its own: a second `amy serve` that
  advertises a small `max_message_length` (`--max-message-length`, port
  `TREE_REF_RELAY_PORT`, default the relay port + 2).

A third, slimmer harness covers the NIP-17 DM surface:

- **`dm/dm-interop-headless.sh`** — two `amy` processes (Identity A and
  Identity D) exchange NIP-17 DMs through the embedded `amy serve` relay.
  No MDK, no Rust — only `amy`.
- **`dm/dm-nostr-tools.sh`** — amy against a second NIP-17 client,
  `dm/nostr-tools-peer/peer.mjs` on nostr-tools 2.26.1 (Unlicense; `npm ci` from its
  lock file), both ways: text routed by kind 10050, replies, subjects, wrapped
  reactions, kind-15 file messages, group rooms and nostr-tools' unwrap checks.
  Needs node and a routable relay address, like the harness above.

A harness covers Blossom blob storage (BUD-01/02/04/09) against **live**
public servers rather than a loopback relay:

- **`blossom/blossom-live.sh`** — drives the full `amy blossom` lifecycle
  (upload → HEAD check → download-and-verify-hash → list → cross-server
  mirror → delete) against a real Blossom server. Server-side write
  rejections (whitelists, rate limits, payment) record as SKIP, not FAIL —
  only a broken client contract (bad descriptor, hash mismatch) fails.
  Defaults to `https://files.sovbit.host`; pass `--mirror-server URL` to
  exercise BUD-04. Example:
  `blossom/blossom-live.sh --server https://files.sovbit.host --mirror-server https://blossom.primal.net`.

A fourth harness covers audio rooms (NIP-53 + moq-lite):

- **`nests/nests-interop.sh`** — fully manual interop between Amethyst
  Android and the [nostrnests.com](https://nostrnests.com) reference
  web client. 47 tests spanning host/listener flows, audio round-trip,
  hand-raise + role promotion, reactions, in-room chat (kind 1311),
  kick (kind 4312), close-room, schedule, network-drop reconnect,
  10-min JWT refresh, custom moq servers (kind 10112), and PIP /
  background audio. See `nests/README.md` for the full matrix and
  prereqs.

Both Marmot harnesses validate Amethyst against **MDK**
(https://github.com/marmot-protocol/mdk), the reference Rust implementation of
the Marmot protocol, via its `wn` / `wnd` binaries (the `wn-cli` package).
Every test records a pass/fail/skip result into a tab-separated log, and the
summary is printed at the end of the run.

The MDK checkout is pinned (`MDK_PIN` in `marmot/setup.sh`) to the commit the
shipping White Noise apps embed, read from their `MARMOT_VERSION` lockfiles;
when Android and iOS disagree the newer one wins. As of 2026-12-21 that is
`17ed8861`, MDK v0.24.0, on which both agree (Android `v2026.12.21`, iOS
`v2026.12.18`); it was `64d29df9` (v0.23.0) before. At this pin wn runs `0x0020`
by default, so preflight applies the local patch and the post-quantum tests run.
Override with `MDK_PIN=<sha>` to test another MDK.
White Noise Android 2026.12.7 still runs v0.22.0: matrix cell G below runs that engine.

`marmot/marmot-matrix.sh --cell X` runs one cell of the suite matrix: A-D cross a post-quantum or
classical amy with MDK v0.23.0 and MDK master, and E-H run wn/wnd at the MDK commit a White Noise
release ships (its MarmotKit `MARMOT_VERSION` lock, `mdk-sha`), against a post-quantum amy:
E the last tagged Android release, `android-v2026.11.17` (MarmotKit 0.17.0, `4df811ae`); F the
last tagged iOS release, `v2026.11.23` (MarmotKit 0.19.0, `3fce9546`); G Android 2026.12.7, whose
release branch is merged but untagged (MarmotKit 0.22.0, `6ef5a348`). iOS 2026.12.09, likewise
untagged, ships v0.23.0, cell A's engine. E-G predate post-quantum by default, so the
post-quantum tests skip there. H runs the White Noise releases on MarmotKit 0.24.0 stable, MDK
`v0.24.0` (`17ed8861`): Android `v2026.12.21` (build 32) and iOS `v2026.12.18`, the first with
post-quantum on by default and the account proof `0x8011` in every KeyPackage. H runs wn as they
ship it, its automatic ReInit upgrade on (the local patch only sets its ciphersuites): the upgrade
waits for `0x8010` on every leaf, which amy does not advertise, so it never starts in a group with
amy. amy and the app found classical groups on `{0x8009}`, as MDK 0.24's app still does (its
`require_push_v2_only` is off in both White Noise apps, so push v1 keeps working), and an older
White Noise can still be added later;
under `AMY_MARMOT_NEW_GROUP_PQ=require` a group founded alone requires `0x8011`, and amy refuses one
with `lacks_pq_identity` (test 82 then records it as a gap). Each cell keeps its own
state dir and ports; the script's header lists them.

amy and the app run the post-quantum ciphersuite `0x0020` beside `0x0001` by default
(`AMY_MARMOT_CIPHERSUITES=0x0001` plays a classical-only amy). MDK does from #4310 (`95e961d1`,
not in v0.23.0): against an MDK that contains it, preflight applies
`marmot/patches/mdk-wn-ciphersuites-env.patch` and tests 120-141 run (127-141: the account key
transfer, kind 478). The patch is local and not upstream: wn-cli has no switch for the suite, so it
lets wn read `WN_SUPPORTED_CIPHERSUITES` (tests 133 and 137 start a classical wn with `0x0001`),
and `WN_REINIT_AUTO_UPGRADE=0` turns off the automatic ReInit upgrade, which marmot-kmp does not
follow yet (cell H turns it on, as shipped). Against an MDK without `0x0020` (v0.23.0) they skip,
and the other tests show classical wn beside post-quantum amy; a run there takes a patch left from
an earlier run out again. A device that
runs `0x0020` links only into a `0x0020` device group (marmot#565, mdk#4237): amy refuses a
classical wn's device group with `update_other_device`, so against a wn without `0x0020` the
device-group amy accounts of tests 40-54 run `0x0001` only. `WN_REPO` may be a `git worktree`.
`WN_PQ_SUITES=1` without `MDK_PIN` pins MDK master `073d7a32` (2026-12-18); with an older
`MDK_PIN` it builds MDK's `pq-ciphersuites-experimental` feature too.

> These harnesses previously targeted `marmot-protocol/whitenoise-rs`, which was
> archived on 2026-08-05 pinned to `mdk-core 0.8.0`. Testing against it meant
> testing against a frozen MIP-era client. The reference moved into `mdk`, and
> so did we — see marmot-kmp's `marmot/plans/2026-09-08-marmot-spec-resync.md` for what that
> change exposed.

## What gets tested

| # | Test | Needs 3rd identity |
|---|---|---|
| 01 | KeyPackage publish & discovery (MIP-00) | – |
| 02 | Amethyst creates group, invites wn | – |
| 03 | wn creates group, invites Amethyst | – |
| 04 | 3-member group, add-after-create | yes |
| 05 | wn adds Amethyst to existing group | yes |
| 06 | Member removal + forward secrecy | yes |
| 07 | Group metadata rename round-trip (MIP-01) | – |
| 08 | Admin promote / demote | yes |
| 09 | Reply / react / unreact (inner event kinds 9, 7) | – |
| 10 | Concurrent commits race | – |
| 11 | Leave group | – |
| 12 | Offline catch-up / replay | – |
| 13 | KeyPackage rotation | – |
| 14 | Push notifications (MIP-05) — a recorded gap, see Known gaps | – |

### DM (amy ↔ amy, NIP-17) — `dm/dm-interop-headless.sh`

| # | Test |
|---|---|
| dm-01 | Text round-trip A↔D (kind:14) |
| dm-02 | `dm list` returns prior exchange with `type:text` discriminator |
| dm-03 | A recipient nothing is known about is refused (`no_dm_relays`), with or without `--strict` |
| dm-04 | Without a kind:10050 the wrap goes to the NIP-65 inbox, as the app routes it; `--strict` refuses |
| dm-05 | File message reference mode round-trip (kind:15 with manual key/nonce) |
| dm-06 | `dm list --since` filters out older messages (window-slide past the newest event returns 0) |
| dm-07 | `dm delete` gift-wraps a kind:5 to the room; the DM leaves `dm list` on both sides |

**Relay binding note:** Quartz's `RelayTag.parse` drops loopback, RFC 1918
and link-local relays (`isLocalHost()`, all of `127.0.0.0/8` included) from
other people's relay lists, so a kind:10050 inbox on such a relay never
reaches A's recipient-relay resolution and strict-mode sends fail with
`no_dm_relays`. The DM harness therefore runs its relay on the first IPv4
outside those ranges it finds on an interface, or on `--host IP`. Without
one it falls back to `127.0.0.2` and records dm-01/02/04/05/06/07 as skipped
(dm-03 still runs). Any host can provide an address on loopback:

```bash
sudo ip addr add 192.0.2.2/32 dev lo     # Linux
sudo ifconfig lo0 alias 192.0.2.2 up     # macOS
```

**macOS:** Linux answers every `127.0.0.0/8` address on `lo`; macOS only
answers `127.0.0.1` until you add an alias, once per boot:

```bash
sudo ifconfig lo0 alias 127.0.0.2 up
sudo ifconfig lo0 alias 127.0.0.3 up     # the Marmot headless run's second relay (tests 71, 79)
```

macOS also ships bash 3.2, so the scripts avoid `mapfile` and expand a possibly empty array
as `${a[@]+"${a[@]}"}` (a bare `"${a[@]}"` is an unbound variable there under `set -u`).

The harnesses check for it and stop with that command instead of failing
later with "Can't assign requested address". Two more macOS traps are handled
for you: `wnd` sockets are moved to a short `/tmp/wnd.*` directory when the
checkout path is too long for `sun_path` ("path must be shorter than
SUN_LEN"), and `amy` is rebuilt incrementally on every run (a stale
`cli/build/install/amy` from another branch produces misleading publish
failures), unless you pass `--no-build`. A run killed mid-way can leave
`amy serve` holding the relay port; `pkill -f "amy.*serve"` frees it.

**Note:** dm-05 validates the kind:15 wire format via reference mode
(caller supplies the URL + AES-GCM key/nonce). The upload-mode variant
(`dm send-file --file PATH --server URL`) needs a local Blossom server
and isn't scripted here — the upload classes are unit-tested on desktop
at `desktopApp/src/jvmTest/kotlin/.../service/upload/`.

### Concord vs Armada — `concord/armada-interop.sh`, `concord/armada-ui.sh`

Armada (soapbox.pub's Concord web client, AGPL-3.0) is never copied here: point
`ARMADA_DIR` at a scratch checkout of the commit `tools/interop-ci/suites/concord.sh`
pins (`ARMADA_PIN`), with `npm ci` done.

**`armada-interop.sh`** (headless, CI) mounts Armada's own hooks in vitest's jsdom
(`armada-driver.test.tsx`, commands in `armadaCommands.tsx`) against amy on one geode
relay. Scenarios a–h: invites and links both ways, messages/edits/reactions/deletes,
Roles v2 vs legacy roles, kicks/bans/Refoundings, private channels, pins, the
disappearing timer, a member stranded by a Refounding that `recover --rejoin` brings back,
dissolve, (g) channel conversions: Public → Private → Public → Private again off the
community root (Armada v0.69.19's `convertsChannel`), and (h) inline and thread replies,
invite-link revocation, leaving, one key signed in on both clients (Armada's kind 33302
list imported by amy), a Locked channel, and a plain member's kick and hide that the other
side must ignore (amy's `--unchecked` and Armada's ungated message Delete publish them),
and Tenure both ways: banning a Mod who made a Channel leaves the Channel standing (h30–h35);
amy refuses to post where it is no writer (h16b, `not_writer`) and drops a non-writer's post
from its own read (h16c), and amy's `concord publish-list` reaches Armada on the same key
(h12c). (i) runs in fresh communities with a throwaway Blossom server
(`marmot/blossom-server.py`) on the relay's address: encrypted attachments both ways (AES-256-GCM,
`ox` checked, bytes compared), community / channel / category edits both ways with another
client's fields kept (Armada's `av_brokers` and a channel `topic` across amy's edits), Role
edits that write Tenure and Role deletes both ways, wrap-owner scrubs (the deleter's kind 5
retires the wrap on the relay; with one key on both clients each retires the other's wraps),
Guestbook snapshots on a Refounding both ways, the role-revoke cut and live sealed pins. (j)
puts one community on three relays (`relay2`/`relay3.concord-interop.test`, the driver's
`RELAY_MAP`): both clients' wraps land on every relay, and they talk on with one stopped. (k)
is NIP-17 DMs between amy and Armada's `useDm17Thread`: both ways on kind 10050 inbox relays, a
peer with no 10050 (Armada's "without inbox" note, which ends once that peer answers; amy
refuses that peer's own sends with `--strict` and then sends nothing), and inbox
relays that answer an EVENT late: `slow-ok-relay.mjs` is a websocket front on the geode relay
that holds the OK to a kind 1059. `relay4.concord-interop.test` holds it `SLOW_OK_MS` (95 s:
past Armada's 8 s window and its 60 s retry of a silent inbox, inside its 120 s late-OK listen),
so the row's miss notice goes up and the late OK must clear it (Armada `6a62142c`);
`relay5` holds it `AMY_SLOW_OK_MS` (12 s), inside amy's 15 s wait, so amy's `dm send` counts it.
(l) runs in fresh communities: Timeouts and Nicknames both ways (CORD-04 §8, §10; `amy concord
timeout`, `amy concord nick`, and `concord members`' `timeouts` / `nicknames`, against Armada's
`useMemberStanding`). A running Timeout silences its target's own nickname and refuses their posts
and self-naming on both clients; at expiry the name and the right to post come back with no new
event (the refold the app's members screen and chat run on a clock, audit N4/N6); amy lifts a
Timeout early and names an Armada member as owner; a plain member is refused. Forum titles
(CORD-03 §3: `amy concord send --title`, `read`'s `title`) go both ways, and a 258-byte title
refuses the send while 256 bytes still goes out (audit N1). What only the app's UI does is in unit
tests, not here: an unchanged topic publishes nothing
(`ConcordModerationActionsTest.anUnchangedTopicPublishesNothing`, N8), a community you posted in
is Known (`ConcordCommunityOpenedTest`, `ConcordQuietCommunitiesFeedTest`), and previews name
authors by nickname (`ConcordNicknameFoldNameOfTest`). A
check that something is absent first sees it present, and only a whole read (or a specific
refusal) counts as absent. A `gap` line names a behaviour amy lacks (today: community pauses,
polls / calendar / channel zaps, the approval gate), or one the
Armada driver could not produce (h10: a Guestbook Leave that never reached the relay); it is
not a failure. Armada re-folds a timeline only when a row
arrives, not when one expires, so h29 posts a later message before it checks that an
expired one is gone. Every Armada service must stay up
(`z-armada-*`), and on the pinned CI channel quartz's `ConcordAppEventVectorTest` vectors
must come from the pinned Armada commit (`harness-vectors-at-pin`).

```bash
ARMADA_DIR=~/src/armada RELAY_IP=192.0.2.2 cli/tests/concord/armada-interop.sh [--only a,g,h,i,j,l]
```

It needs bash ≥ 4 (associative arrays; macOS's `/bin/bash` is 3.2, so put a newer one first on
`PATH`), node ≥ 22 and a JDK; no Docker. `RELAY_IP` must not be loopback: amy refuses a relay from
someone else's link or list whose name resolves to loopback, so on a Mac without a spare routable
address use the LAN address (everyone still names it `relay.concord-interop.test` through the
private hosts file, so amy dials only that relay). Give the harness its own Armada checkout
(`git clone` of the pin plus `npm ci`, or a copy-on-write `cp -c -R` of another checkout's
`node_modules`): it writes its driver into `$ARMADA_DIR/src/__interop__/`, so never point it at a
checkout a running Armada serves.

**`armada-ui.sh`** drives both REAL user interfaces: Armada's web app served by its own
Vite and driven in Chromium by `armada-ui-driver.mjs` (Playwright, JSON over a local
HTTP port), and the Amethyst desktop app (`tools/desktop-run/run-headless.sh --local-only
--signup`, driven with `Drive.java` at fixed coordinates of a 1600x1000 screen). Scenarios
u1–u7: Armada's wizard creates a community and invites the app user, who accepts in
Concord Channels; messages, a reaction and an edit both ways; the app creates a community
and invites the Armada user, who accepts in Armada's message requests; the app owner bans
the Armada member. Screenshots of both UIs land in `concord/state-armada-ui/shots/`,
numbered in order: read them, as the app side is checked by its effects on Armada and on
the relay (amy reads the app account's own state). The app is clicked at fixed coordinates
of the wide shell, so the screen is 1600x1000. The first steps answer the app's key-password
dialog (no OS keyring here) and switch the app's Tor off (Privacy options), because a relay with a
dotted name is not "local" to the app's default Tor policy and `--local-only` leaves Tor no way
out. `run-headless.sh --local-only` runs
Gradle `--offline`: build the desktop app online once first.

```bash
ARMADA_DIR=~/src/armada RELAY_IP=192.0.2.2 cli/tests/concord/armada-ui.sh [--keep] [--only u1,u2,u3]
```

Needs node ≥ 22, Playwright with its Chromium (`npm i -g playwright && npx playwright
install chromium`), Xvfb and a JDK. Nothing leaves the machine: Chromium resolves only
the relay's name (`--host-resolver-rules`, no proxy) and the driver aborts every request
off the Vite origin and the relay; the app runs `--local-only` with a private hosts file.
Chromium is started with `--proxy-server=direct://` and the pages with `bypassCSP`
(Armada's CSP allows only `wss:`/`https:` relays). Both harnesses name the relay
`relay.concord-interop.test` on a non-loopback address, for the reason in the DM
section's relay binding note.

### Concord (amy ↔ amy, amy ↔ the desktop app) — `concord/`

`concord-headless.sh` runs amy against amy on one `amy serve`: tests 01–12 are the chat verbs
(create and join, roles, send order, edits, reactions, deletes, moderator hides, leave); 13 and 14
are a Public Channel's `history` (CORD-03 §2): making a Private Channel public publishes its
private era's plane, and a Refounding publishes each Public Channel's pre-Refounding plane, so a
member who joins later reads both with `amy concord read --history`. 15–18 run on a Roles v2
community (`amy concord create --roles-v2`, CORD-04 §2): two Mods each make a Channel; banning one
and kicking the other writes each Mod's Tenure first (CORD-04 §9) and strips their Grant, so both
Channels still stand for a third member; lifting the ban writes the departure Kick dated at the Ban
(CORD-04 §6), so the pre-ban Join doesn't count them again. 19 is disappearing messages (CORD-08): a
5 s timer, its notice in `concord read`'s `timer_notices`, `expiration` on the rumor and the wrap
(`concord send` prints both), and the message gone from readers once it expires. 20–26 are the
structure verbs: Categories (create, file, sidebar order, rename, delete unfiles), a Channel rename
that keeps its Category, a Role edit that writes the holders' Tenure first and a Role delete, one
Grant of several Roles, a self-delete that retires the author's own wrap by its wrap-owner key
(CORD-01 Deletions), a metadata rename, and the Guestbook snapshot (kind 3312) a Refounding writes.
27 is a ban on a Public community by a member who holds only BAN: it rotates the Private Channel the
banned member could read (CORD-06 §3), so they read nothing said after it.
amy has no verb that Locks a Channel, so Locked Channels are covered by armada-interop (h13–h16c).

`concord-ui.sh` is the real-UI check, modeled on `chess/chess-ui.sh`. `setup` starts the relay on
a routable address named through a private hosts file (neither amy nor the app dials a private
relay read from an invite), has Pat (amy, the owner) create "UI Hall" with #announcements and
#lounge filed under a "Notices" Category (the sidebar's headers), a Moderator and a Keeper
(MANAGE_METADATA: the app may set the disappearing timer) role, Quinn (amy) join and both post, then starts the desktop app through
`tools/desktop-run/run-headless.sh start --fresh --local-only --signup` with
`AMETHYST_LOCAL_RELAYS` on that relay, and sends the app user a Direct Invite. The relay's dotted
name isn't local to the app, so its DM and untrusted relays wait for Tor, which never starts in a
sandbox: set the Tor engine to Off first (the onion icon at the bottom of the drawer), or nothing
loads (`Relays 0/N`). Drive the app with
`tools/desktop-run/Drive.java`, act as the second party with `concord-ui.sh amy P|Q …`, and check
what the app wrote with `concord-ui.sh expect WHO CHANNEL TEXT [--edited|--gone|--reaction E]`:

```bash
AMETHYST_DISPLAY=:93 AMETHYST_RUN_DIR=/tmp/desktop-concord cli/tests/concord/concord-ui.sh setup --port 7831
# in the app: onion icon › Tor Off; Concord Channels › Pat's invite › Accept; #general, type "hi from the app"
cli/tests/concord/concord-ui.sh expect P general "hi from the app"
cli/tests/concord/concord-ui.sh amy P concord react '$C' general "$(cli/tests/concord/concord-ui.sh id P general 'hi from the app')" "+"
cli/tests/concord/concord-ui.sh amy P concord grant '$C' '$APP' <MOD_ROLE from state-concord-ui/env>
AMETHYST_DISPLAY=:93 AMETHYST_RUN_DIR=/tmp/desktop-concord cli/tests/concord/concord-ui.sh stop
```

`$C` (the community) and `$APP` (the app user's hex) expand inside `amy` arguments.
Last run by hand (2026-12-13, 1600x1000): the Direct Invite card shows in Concord Channels and in
Notifications, Accept opens UI Hall with #announcements and #general, the app's message reaches
amy (`expect` passes), Pat's reply and his edit render live (marked "(edited)"), Quinn's `+`
reaction shows as a heart on the app's message, and the app's own reaction from the long-press
sheet reaches amy.

### cordn (amy ↔ the reference coordinator, ts-mls and Staircase) — `cordn/`

Run by hand only: the reference coordinator in Docker (`ghcr.io/cordn-msg/cordn`) has no licence,
so none of these is in a build or in CI (`stack.sh`'s header, and `suites.json`'s `cordn` entry).
Each needs Docker with that image pulled, `./gradlew :cli:installDist :geode:installDist`, python3
and bash; relay and coordinator listen on loopback only.

- `tier-b.sh`: amy against amy through the reference coordinator, the whole lifecycle and all
  eleven coordinator tools. Then two round-5 audit checks: **K2**, a reader away across a Commit
  reads the messages in order, each at its own epoch, with the Commit between them named by its
  committer (`cordn fetch` prints `epoch_changes[].committer`); and **K6**, a burst of twenty
  interleaved writes then a restarted reader loses and repeats nothing, and a member who joined
  just before reads all twenty. The burst's senders fetch first: `cordn send` seals at the epoch
  its process last read, so a sender that never read a Commit writes at the old epoch and a
  member who joined at the new one cannot open it (an open question for cordn-kmp).
- `interop-client.sh`: amy and the reference client (ts-mls, `@cordn/cli` from npm, so Node and
  npm too) in one group, with K2 (ts-mls commits an Add between two of its messages) and K6
  (interleaved bursts from both clients).
- `staircase-interop.sh`: amy and Staircase, the second reference implementation (MIT, pinned at
  `7591d138`). It clones Staircase into `STATE` (default `$TMPDIR/amethyst-staircase-interop`,
  outside the repo; `STAIRCASE_SRC` clones a local copy instead), applies
  `patches/staircase.patch` with the relay, coordinator and label filled in (every public default
  goes to loopback or a closed port), builds the web app with JDK 21 (about 20 minutes the first
  time, reused while the commit, the patch, `PORT` and the coordinator key in `STATE` hold), serves
  it on loopback, and drives two headless Chromiums with `staircase-driver.mjs` (Playwright from
  npm into `STATE`, or `PLAYWRIGHT_DIR`). Chromium resolves no host name and blocks any request or
  socket off loopback, and the run fails if it logged one. It checks messages both ways, the
  identity proof (component `0x8009`: amy confirms every key, Staircase shows no "key not
  confirmed", in a group Staircase made and in one amy admitted it to), links with `?m=` both ways
  (`cordn ref decode` reads Staircase's link and code, Staircase reads the name out of amy's
  `group info` `share_code` before joining), polls both ways (kinds 1068 and 1018), Staircase
  making amy an admin (amy reads the Commit by its committer, then answers a join request as
  admin), a Staircase forward into a second group, and `cordn group forget --goodbye`
  (`forgetGroup`): Staircase shows the goodbye and still counts amy.

```bash
cli/tests/cordn/tier-b.sh
cli/tests/cordn/interop-client.sh
cli/tests/cordn/staircase-interop.sh          # KEEP=1 leaves the stack and the browsers up
```

What amy has no verb for is a unit test in `commons` instead: **K1** (a system-rows file that
cannot be read is left as it is, not overwritten), **K2** and **K6** at the `CordnRuntime` level, and
the catch-up path after a restart (`CordnRuntime.fileMessages`: a rename read while filing a
catch-up batch survives the next restart) are `CordnRuntimeCatchUpTest`; **K3** (concurrent admin
changes against a stale list) is `CordnAdminChangesTest`; **K4** (calendar events in an offset time
zone) is `commonsUI`'s `CordnCalendarZoneTest` and cordn-kmp's `CordnCalendarOutboundTest`.

## Interop runs stay local

Every interop run, scripted or by hand, talks only to relays and services on this machine:

- amy runs with `AMY_LOCAL_ONLY=1` (`lib.sh` sets it): it refuses any host that isn't
  loopback, link-local or private, whatever a relay list or a link names. A local name
  the check can't see as local (a hosts-file name for the LAN IP) goes in `AMY_ALLOW_HOSTS`
  or `AMY_BOOTSTRAP_RELAYS`.
- A desktop app starts only with `--local-only` (`tools/desktop-run/run-headless.sh start
  --local-only`, or `lab/lab.sh start desktop`, which always passes it). Never log an interop
  desktop in with a public `npub` (it reads public relays) and never `--signup` without
  `--local-only` (it publishes the new account's lists to Amethyst's default relays). More
  local relays the run may reach, such as a group relay or a second relay name, go in
  `AMETHYST_REACHABLE_RELAYS` (the lab's `LAB_EXTRA_RELAYS`), not in an account's lists.
- The other app runs from its own checkout, pointed at the local relay by a patch or its
  settings, its browser or process limited to local hosts (the drivers in `lab/` resolve only
  the lab names; MDK's `wnd` runs under a loopback-only sandbox).
- A feature that needs a public service (push, a public Blossom server, NIP-05, link previews)
  is recorded as needing a server, not configured. If anything reaches a public host, stop it.

`lab/` holds the tooling for a multi-app lab (one relay, desktops off screen, the other apps'
drivers): see `lab/README.md`.

## Prerequisites

On the machine that runs the harness:

- **Rust 1.90+** — install via https://rustup.rs (for MDK's `wn`/`wnd` only;
  the relay is `amy serve`, no Rust needed for it)
- **git**, **curl**, **jq** — package manager
- **~5 GB disk** for the first-run build of `wn` + `wnd`
- Internet access for fetching crates on the first build. Test traffic
  stays on the machine unless you pass `--public-relays`.

On the Android side:

- Amethyst installed on an **emulator** or a **physical device**
- The device must reach the harness's embedded relay over the network
  (see below), or the public relays when running with `--public-relays`

## Quick start

```bash
cd cli/tests/marmot
./marmot-interop.sh
```

The script will, in order:

1. Verify `jq`, `git`, `cargo` etc. are present.
2. Clone `mdk` into `state/mdk/` and build `wn`/`wnd`
   (`cargo build --release -p wn-cli`). First build takes ~5 minutes;
   subsequent runs reuse the binaries. MDK pins its own Rust toolchain in
   `rust-toolchain.toml`, so rustup may fetch a toolchain on the first run.
3. Launch two `wnd` daemons (one for Identity B, one for Identity C).
4. Create Nostr identities for B and C, persist their npubs in `state/run.env`.
5. Ask you to paste **your Amethyst account npub** (Identity A). This is
   cached for subsequent runs.
6. Boot the embedded relay (`amy serve`, i.e. geode, on `0.0.0.0:8080`),
   add it to both daemons and run a sanity check (publish a KP from B,
   fetch it from C). With `--public-relays` the default public set is used
   instead and the relay is not started.
7. Print an **Amethyst setup checklist** — add the same relay to Amethyst,
   publish a KP, verify you are logged in with A.
8. Run all 13 tests sequentially. Each test either:
   - runs `wn` commands fully automatically and asserts on JSON output, **or**
   - prints a "DO THIS IN AMETHYST" prompt and waits for you to press `<Enter>`,
     then verifies the Amethyst action via `wn`.
9. Stop the daemons and print a results table.

## Command-line flags

```
--public-relays   Use the public relay set below instead of the embedded relay.
                  The only mode whose test traffic leaves the machine; the
                  public relays may reject kinds 444/445/30443.
--port N          Port for the embedded relay (default 8080).
--transponder     Accepted for old scripts; Test 14 (MIP-05 push) is a recorded gap.
--no-build        Fail instead of rebuilding wn/wnd. Useful when iterating.
-h, --help        Show help.
```

Environment overrides:

```
WN_REPO=/some/path/mdk             # use an existing checkout
AMY_P_VERBOSE=1                    # the post-quantum device tests (124-139) run amy with --verbose,
                                   # so the log shows marmot-kmp's DEBUG lines (convergence, seeds)
```

## Relays

By default the harness owns the only relay: `amy serve` (geode) bound to
`0.0.0.0:8080`. The `wn` daemons reach it on loopback; Amethyst reaches it
over the network:

- **Android emulator:** add `ws://10.0.2.2:8080` to Settings → Relays,
  Settings → Key Package Relays and Settings → DM Inbox Relays.
- **Physical device on same Wi-Fi:** add `ws://<laptop-LAN-ip>:8080`.

With `--public-relays` the daemons are bootstrapped on

```
wss://relay.damus.io
wss://nos.lol
wss://relay.primal.net
wss://nostr.bitcoiner.social
wss://nostr.mom
```

instead and Amethyst is left on its own relay set, so the run surfaces
real-world discovery failures (A's inbox behind NIP-42, whitelists, kinds the
public relays drop). If the **sanity check fails** in that mode — meaning C
cannot read the KeyPackage that B just published — the harness warns you and
continues; re-run without `--public-relays` to rule the relays out.

## How human interaction works

When the script needs you to do something in Amethyst, it prints a yellow
block like this:

```
---- DO THIS IN AMETHYST ----
In Amethyst:
  1. Tap + -> Create Group
  2. Name: Interop-02
  3. Add member: npub1abc...
  4. Tap Create / Send Invite
-----------------------------
[Press Enter to continue]
```

After you press Enter the script resumes. For UI-only verifications (e.g.
"does Amethyst show reaction 🌮?"), the script asks:

```
? Does Amethyst show the 🌮 reaction?  [p]ass / [f]ail / [s]kip:
```

Pick `p`, `f`, or `s`.

## Output

- **`state/logs/run-<timestamp>.log`** — every step, assertion, and human
  prompt, with the exact `wn` stdout that was parsed.
- **`state/results-<timestamp>.tsv`** — tab-separated `test_id \t status \t
  note` lines. Easy to grep.
- **`state/results-<timestamp>.jsonl`** — the same results, one JSON object
  per scenario (`suite`, `counterpart`, `id`, `status`, `note`, `section`,
  `feature`, `direction`, `ts`, `elapsed_s`). Every harness that records
  through `lib.sh`'s `record_result` writes one next to its TSV (the `.tsv`
  suffix swapped for `.jsonl`, or `.jsonl` appended), and also appends to
  `$INTEROP_RESULTS_DIR/$INTEROP_SUITE.jsonl` when that variable is set.
- **`state/run.env`** — persistent key/value state (npubs, group ids) so you
  can kill and resume the harness mid-run without losing context.
- **Final summary table on stdout** — colored per-test status and totals.

## Nightly CI

`.github/workflows/interop-nightly.yml` runs the counterparty suites every night
and on demand (Actions → "Interop nightly" → Run workflow, optionally naming
suites and the channel). Everything it needs is in `tools/interop-ci/`:

- `suites.json` — the registry: one entry per suite with its counterpart, the
  channels it runs on (`pinned` blocks, `latest` only warns), its isolation, the
  toolchains, caches and logs its job needs, and the rules that file each
  scenario under a feature and a direction for the matrix. A suite that must not
  run in CI stays listed with `enabled: false` and a `reason` (cordn's reference
  coordinator, for one: it has no licence).
- `suites/<id>.sh` — the driver, sourced by `run-suite.sh`: `suite_resolve`
  (which commit `pinned` and `latest` mean; the pin lives here, or for Marmot in
  `marmot/setup.sh`), `suite_prepare` (fetch and build it, network allowed, cached
  per commit) and `suite_run` (start the harness).
- `run-suite.sh resolve|prepare|run <suite> <pinned|latest>` — what each job
  runs, and what you run to reproduce a night locally after
  `./gradlew :cli:installDist`. `run` starts the harness inside `netns-run.sh` (a
  network namespace with only loopback, plus any address the suite lists, checked
  to be cut off before the harness starts; needs `iproute2` and root or
  passwordless sudo) or, for a suite that needs Docker-published ports, on the
  host with `AMY_LOCAL_ONLY=1`. Results go to `build/interop-ci/<channel>/<suite>.jsonl`;
  a harness that aborts (dies before recording anything, exits non-zero with no
  failure recorded, or runs past `INTEROP_TIMEOUT`) is filed as a
  `"status":"aborted"` row naming its exit code and the last test it reached, and
  fails the run, so a suite that stopped halfway cannot pass on the results it
  recorded before it stopped. `test-run-suite.sh` checks this against fake suites
  (offline, a few seconds; the workflow's `plan` job runs it).
- `results_matrix.py --results build/interop-ci [--markdown m.md] [--junit-dir d]`
  — turns those files into the feature × counterpart × direction matrix (per
  channel: an overview, the aborted runs, the matrix, failures, known gaps,
  suites not run) and JUnit XML, where an abort is an error. A test can name its own feature and direction by setting
  `RESULT_FEATURE` / `RESULT_DIRECTION` before `record_result`.

Adding a suite: write the harness so it records through `lib.sh`, add
`suites/<id>.sh` and an entry in `suites.json`; the workflow needs no change.
Counterparts under a copyleft licence (White Noise, Armada) are fetched at a
commit and run as separate programs, never copied into this repository.

## State cleanup

The harness leaves `state/` on disk so daemons and identities survive across
runs. To start completely fresh:

```bash
# stops daemons if still running; removes identities, groups, logs
./marmot-interop.sh --no-build   # Ctrl-C when it waits for input, then:
rm -rf state/
```

Published KeyPackages on public relays will remain until they expire naturally
or are deleted via `wn keys delete-all --confirm`. Use a throwaway identity
for B/C if this matters to you.

## Known gaps

- **Test 10 (concurrent commits)** is inherently human-timing sensitive. It's
  a best-effort race; expect occasional flakes.
- **Test 14 (push, MIP-05)** is a recorded gap: `wn`/`wnd` cannot register a
  push token, so no counterpart ever gossips a 447/448/449 and Amethyst never
  sends one a 446. Polls (1068/1018) and reports (1984/1985) are gaps for the
  same reason: MDK reserves the kinds and `wn` has no verb to send them.
- **Group image wn→amy** is a gap: `wn groups set-image` uploads to White
  Noise's public media server (the deployment's `group_image_endpoint`), which
  a harness with no public network cannot reach.
- **Test 100 (invites split by a relay's size limit)** is a gap: `wn groups
  add-members` never runs MDK's durable invite plan, so 20 invites on an
  8192-byte relay fail with `event_too_large`. amy splits them (one Commit per
  invitee), which test 82 exercises the other way.
- **wn->amy reports (83) and agent-item versions (86)** are gaps: kind 1984 is
  MDK-reserved with no `wn` verb, and `wn messages edit` carries no item tags.
  amy->wn works for both.
- **Test 82 (b), an open amy bug, not a counterpart gap**: amy founds a group,
  adds 20 amy accounts and then `wn` in one `group add` (one Commit each, 22
  leaves), and `wn` accepts. Later, A and `wn` sit at epoch 22 and read each
  other, and the last amy members (M19, M20) also report epoch 22 and read A's
  messages, but A and `wn` never read theirs; on MDK v0.23.0 those members
  sometimes stay at 21 instead. Reading A on "no canonical epoch or retained
  candidate branch" points to two Commits for epoch 22, with the members on the
  other branch than A and `wn`. amy alone passes the same shape (21 or 22
  leaves, a Commit from the newest leaf, every leaf sending after it), so it
  takes `wn` in the group. The test logs what A and the newest member ingest.
- The harness assumes Amethyst exposes UI affordances for add-member,
  remove-member, rename, promote/demote, and leave. If any of those is missing
  from the current build, the corresponding test will fail with a clear note
  rather than crash.

## Files

- `marmot-interop.sh` — main entry point; orchestrates preflight, daemons,
  identities, relays, and runs the 13 tests in sequence.
- `marmot/marmot-ui.sh` — the desktop app's UI against wn; its scenarios and
  coordinates are in its header. `marmot/state-ui/` (gitignored) holds its
  wnd data, logs, results and `shots/`.
- `lib.sh` — helpers (logging, prompts, polling, jq wrappers, result table and
  its JSON-lines twin).
- `state/` — runtime directory, gitignored. Contains the `mdk/` source
  checkout, per-daemon data/log dirs, the session `run.env`, logs, and
  results TSVs.
