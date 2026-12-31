# Personal mode: one user's relays and Blossom server in one geode

**Date:** 2026-12-20
**Status:** geode side done (steps 1 to 9, 2026-12-21); next, the app side in the companion plan
**Modules:** quartz (policies, Blossom server logic), geode (hosting several relays, config, routes)
**Companion:** [`commons/plans/2026-12-20-personal-server-hosting.md`](../../commons/plans/2026-12-20-personal-server-hosting.md)
(deploying and updating it from Amethyst, deleting spam DMs)

## Goal

One container that is a user's Home, Inbox, DM and private relay plus their Blossom server. The
owner can always write. Others reach the owner only through the owner's NIP-85 web of trust.

## Addresses

One process, one port, one hostname, one data directory.

| Address | Accepts | Serves |
|---|---|---|
| `wss://host/` (Home, Inbox) | Anything by the owner; events that p-tag the owner from authors in the WoT. No gift wraps | Everyone |
| `wss://host/dm` | Gift wraps (1059, 21059) that p-tag the owner, from anyone; the owner's kind 5 | The owner, after NIP-42 AUTH |
| `wss://host/private` | The owner, after AUTH | The owner, after AUTH |
| `https://host/` (Blossom) | Uploads and deletes signed by the owner (kind 24242) | Everyone, by hash |

Each relay has its own database. DMs get their own address, not a filter on the public relay:
every read there needs the owner's key, so REQ, COUNT, NIP-77 and live events are covered by one
rule (`canSendToSession` only screens events, not counts or reconciled ids). It also matches
Amethyst's relay roles, which are assigned by URL: `OUTBOX` + `INBOX`, `DM_INBOX`, `PRIVATE_HOME`.

## Decisions

- **Only WoT decides who gets in.** No rate, size or storage limits as policy, and none that
  differ between DMs and other events. geode's `[rate_limits]` already default to off.
- **`/dm` is open to any sender.** A gift wrap is signed by a throwaway key, so there is nobody
  to rank. Requiring senders to AUTH would expose who writes to the owner and lose DMs from apps
  that don't. Amethyst ranks the real sender after decrypting and deletes the spam.
- **geode, not another relay.** HAVEN has this shape but is archived, has no NIP-85, and lets
  anyone in the WoT query the owner's gift wraps. vespa-relay filters by trust on reads and needs
  a Vespa server. Any non-Quartz base means rewriting the NIP-85 sync.

### The one ceiling that stays

`KtorRelay.maxFrameSize` (1 MB) is crash protection: Ktor allocates a frame's buffer from the
length its header claims, so a fake 2 GB header costs 2 GB. Make it configurable and, in personal
mode, derive it from the container's memory. `[http].max_body_bytes` (512 KB), its concurrency
caps and `[negentropy].max_sync_events` need the same review: raise them to what memory allows.

## The write rule on `/`

First match wins:

1. Signed by the owner: accept.
2. Gift wrap: refuse, naming `/dm`.
3. Kind 5 from someone in the web of trust: accept. People must be able to delete what they sent,
   and a kind 5 often has no p-tag. The store applies a deletion only to its signer's own events,
   so accepting it can't remove anyone else's. (Built as a hook, `acceptDeletion`; someone who has
   since left the web of trust can't delete here yet. Looking the target up in the store would
   need a suspend hook.)
4. Doesn't p-tag the owner: refuse.
5. A payment to the owner, proven against what the owner published (or, for an on-chain zap,
   claimed): accept, whoever paid. A payment already counted: refuse (`duplicate:`).
6. Author is followed by the owner, or ranked at or above the minimum: accept.
7. Otherwise refuse (`restricted:`).

**Payments** (decided 2026-12-21): paying is the spam filter, so a stranger's payment gets in.
Each proof leans on something the owner signed, never on the payer, and only that payment kind
gets the pass (the owner's Lightning service can't post notes here):

| Method | Kind | Proven by | Counted once per |
|---|---|---|---|
| Lightning zap (NIP-57) | 9735 | Signed by the `nostrPubkey` of the LNURL service in the owner's profile (`lud16`/`lud06`), invoice amount equal to the request's | Receipt |
| BOLT12 zap (NIP-B1) | 9736 | Payer proof bound to an offer in the owner's kind 10058, crypto verified | Payment hash |
| Nutzap (NIP-61) | 9321 | Mint in the owner's kind 10019, every proof P2PK-locked to its key with a DLEQ that checks against the mint's keys | Proof secret |
| On-chain zap (NIP-BC) | 8333 | Nothing on the relay: taken as a regular event; clients verify the transaction | Transaction |

quartz's `OwnerPayments` makes the first three checks without a network call; geode's
`PersonalPaymentsWorker` loads the owner's settings from the inbox (refetching when the profile,
10058 or 10019 changes, and hourly for mint keys) and replays stored payments on start. A nutzap's
DLEQ proves the mint signed it, not that it is unspent. Proofs without a DLEQ, or before the
settings load, fall back to step 6.

**Who checks what** (decided 2026-12-21): clients always verify payments before they count or
show them, since no relay's word proves anything to a client. The relay's checks are admission
control only, like the web of trust: without them a fake zap would be a free way in. The relay
keeps a check only when nothing an attacker sends makes it call the network: the Lightning,
BOLT12 and nutzap checks fetch only the owner's own LNURL endpoint and mints, and cost per event
about what signature checks already do. An on-chain check would query a chain backend for every
txid an attacker makes up, so the relay makes none.

**On-chain zaps are regular events** (decided 2026-12-21). The relay takes one from anyone with
`OK true` and never looks it up, as any relay would; NIP-BC already asks clients to verify the
transaction before they count a zap (Amethyst's `OnchainZapResolver` does). A relay that verified
would query a chain backend for every txid anyone made up, and holding them in an extra route
would change how Nostr works. The cost: an on-chain zap event is free to forge, so this kind is
open to anyone, bounded only by one event per transaction id.

**Zap receipts (9735)** that aren't proven by step 5 (say, the owner zapping someone else, which
tags the owner as `P`) go to step 6 with the sender of the embedded zap request, after checking
its signature.

**Until the scores are complete**, only follows pass step 5. A partial download is never used.

Events that arrive by pull or import go through this same rule (`PersonalServer.admit` calls the
inbox's `OwnerInboxPolicy` outside a session). `[[mirror]]` doesn't, so `[personal]` still
refuses to boot with one.

## Where the scores come from

`downloadTrustNetwork` and `TrustNetworkIndex` in quartz
(`nip85TrustedAssertions/users/index/`) already sync one provider's kind 30382 cards into a
sorted index of 38 bytes per person, about 11 MB for 300k. geode needs a worker that runs the
first download, keeps it current, stores it with `TrustNetworkCodec` in the data directory and
swaps it into the policy.

The provider's pubkey and relay come from **config that Amethyst writes**, not from the owner's
kind 10040: that entry may be NIP-44 encrypted, and the server never holds the owner's key. The
minimum rank comes the same way.

## Work

1. **quartz: policies.** `OwnerInboxPolicy` (the rule above, over a follow set and a rank lookup),
   `OwnerDmPolicy` and `OwnerOnlyPolicy` (both on `FullAuthPolicy`). Tests on the in-process relay
   for each row of the table and each step of the rule, including COUNT, NEG-OPEN, live events and
   NIP-FE over `/dm` as a stranger. *Done* (quartz `73b3a51f9`, `OwnerPoliciesTest`), the policies
   on a stack with geode's optional sign-in rather than on `FullAuthPolicy`; NEG-OPEN and NIP-FE as
   a stranger are not tested yet.
2. **geode: several relays per process.** `KtorRelay` serves one `RelayEngine` at one path. Let it
   mount a list, each with its own URL (NIP-42 and NIP-98 bind to it), store, policy, NIP-11 and
   NIP-86. The single-relay constructor and config keep working.
3. **geode: `[personal]`.** Owner, trust provider, trust relay, minimum rank, data directory, the
   `/dm` and `/private` paths. TOML only: a VPS's setup script writes the file, so environment
   variables aren't needed. Each relay has its own SQLite file in the data directory. *Done:*
   `PersonalServer`, `KtorRelay.mounts`, `PersonalServerTest` (the three relays over real sockets,
   the owner and a stranger signing in).
4. **geode: the score worker**, plus the owner's kind 3 read from the `/` store, falling back to
   the owner's other relays on first boot. *Done but the fallback:* `PersonalTrustWorker` (cold
   download, hourly update, weekly reconcile, cached in the data directory) and
   `PersonalTrustWorkerTest`. Until the owner's client publishes a kind 3 to `/`, only the provider's
   ranks count.
5. **Memory test, before any hosting work.** The image in a 512 MB container, with a 300k index
   synced, 100k events and a hundred live subscriptions. Record the peak during the first sync.
   If it doesn't fit, tune the JVM or move the smallest plan to 1 GB, and say what that costs.
   *Done: it fits in 512 MB with two settings* (results below, "Memory"). The smallest plan stays
   at 512 MB.
6. **Blossom server.** Hash, auth and descriptor rules in quartz; storage and routes in geode as a
   `RelayHttpExtension`: GET/HEAD with ranges, upload, list, delete, mirror. Uploads stream to
   disk and are renamed into place once the hash matches. Never in memory. Storage sits behind an
   interface so S3 can follow. *Done:* quartz `BlossomAuthVerifier` (BUD-11's checks in its order,
   both base64 forms); geode `blossom/` (`FileBlobStore`, `BlossomServer`, `OwnerBlossomPolicy`,
   `BlobFetcher`), on in `[personal]` when `data_dir` is set. Routes: `GET`/`HEAD /<sha256>[.ext]`
   (one byte range), `PUT /<sha256>` and `PUT /upload`, `HEAD /upload`, `POST /<sha256>` and
   `PUT /mirror`, `DELETE /<sha256>`, `GET /list/<pubkey>`, `OPTIONS` everywhere. Mirroring
   fetches only from public addresses, after every redirect. Downloads are public, so a file the
   owner uploads is readable by anyone with its hash: private files stay encrypted by the client.
   Not done: BUD-05 `/media`, BUD-09 reports, S3. Tests: `PersonalBlossomTest`,
   `BlossomMirrorTest`.
7. **Pull mentions.** Follow the owner's other inbox relays with a `#p` filter, so people who
   never write here still arrive. Import of the owner's old posts uses the same path.
   *Done:* `PersonalPuller` reads the owner's kind 10002 from the inbox: `#p` mentions from its
   read relays, the owner's posts from its write relays, skipping this server's own addresses and
   any it can't dial. A relay seen first is walked back once (all the owner's posts, 90 days of
   mentions, `[personal].pull_mentions_days`), then tailed live, resuming from `pull.state` after
   a restart; the live mentions filter looks two days further back because NIP-59 backdates gift
   wraps. Every event goes through `PersonalServer.admit`: the inbox's own `OwnerInboxPolicy`, or
   for a wrap to the owner, `/dm`. `[[mirror]]` stays refused in `[personal]`. Not done: the
   owner's old DMs that need NIP-42 as the owner (the server has no key). Test:
   `PersonalPullerTest`.
8. **Owner-only status**: version, database and blob sizes, free disk, score sync state. Amethyst
   shows it and warns before the disk fills.
   *Done*, over plain NIP-86 with NIP-98 and no new route: the owner is the admin of all three
   relays, and each answers a `stats` method (NIP-86 lets a relay list its own methods in
   `supportedmethods`; quartz's `Nip86Server` takes them as `extraMethods`, admin-only). It returns `version`, `started_at`, `disk` (`free`, `total`), `stores` (bytes of
   `inbox`, `dm`, `private` with their WAL), `blobs` (`count`, `bytes`), `trust` (`follows`,
   `network`, `min_rank`, `provider`, `last_full_check`, `last_update`) and `pull` (each relay and
   the time it is caught up to), null for a part that isn't running. Bans and `banevent` (how the
   app deletes a spam DM: the wrap is removed and kept out) persist in
   `<data_dir>/<name>.state.json`, and `admit` applies them, so the puller can't bring a removed
   wrap back. Disk thresholds are the app's. Test: `PersonalStatusTest`.
9. **An arm64 image.** Only amd64 is published today.
   *Done:* the release builds `linux/amd64,linux/arm64`. Gradle runs once, on the builder's own
   platform (`--platform=$BUILDPLATFORM`): `installDist` only copies jars, and they carry both
   architectures' natives (secp256k1 `linux-aarch64`, SQLite `linux_arm64`).
10. **Image updates the owner asks for.** geode can't switch its own image (no Docker socket).
    *Done:* `[personal].update_dir`, a folder the host shares, turns on an owner-only `update`
    method (`PersonalUpdate`) that takes only a `sha256:` digest and writes it there; `stats`
    gains `update` (`current`, `wanted`, `result`) from what the host writes back. The host's half
    is the app's setup script (`commons/plans/2026-12-20-personal-server-hosting.md`, "Added
    2026-12-22"). Test: `PersonalUpdateTest`.
11. **Logs for the owner.** *Done:* with `update_dir` set, an owner-only `logs` method
    (`PersonalLogs`) answers `[lines]` (100 by default, up to 500) with geode's own recent lines
    (INFO and up, kept in memory, teed from `Log`'s sink) and the last lines of the files the
    host writes to the shared folder: `host.log` (the setup script's five-minute report),
    `update.log` and `setup.log`; a file the host doesn't write yet comes back null. Test:
    `PersonalLogsTest`.
12. **A copy from another geode.** *Done:* the server's own key (`relay.key`, NIP-11 `self`);
    owner-only `grantread`/`revokeread`/`listreadgrants` let a key read the DM and private relays
    and list the files for up to 30 days; `importfrom`/`importstatus` copy every relay over
    NIP-77 (a paged fallback) and the files by hash, signed in as `self` (`RelayTransfer`). Test:
    `PersonalTransferTest`.
13. **Health over time.** *Done:* `PersonalHealth` samples the machine (`/proc/meminfo`,
    `/proc/loadavg`), geode's heap and GC time, and the disk every 5 minutes into
    `data_dir/health.log`, a week of it, with `started` and `died` events (a `health.running`
    marker the shutdown hook removes; one found at start means the last run was killed, dated by
    its heartbeat). Owner-only `health [since]` returns samples and events, merged to 300 worst-of
    samples for a long look; `stats.health` is the latest. It records only: the app decides what is
    too little. In a container with limits of its own it records those (`ContainerLimits`, cgroup v1 or
    v2) instead of the host's memory, and no load. Test: `PersonalHealthTest`.
14. **The owner's own domain.** *Done:* owner-only `setdomain ["name"|null]` keeps it in
    `data_dir/domain`; from then on the relays' NIP-42 and NIP-98 checks and Blossom's tokens
    take either the IP or the domain (quartz's `Nip86HttpHandler` and `BlossomAuthVerifier` take
    a set of addresses), Blossom links name the domain, the puller treats both as its own, and
    `stats` says `domain` and `domain_ready`. With `[personal].domain_ask_port`, a listener on
    that port answers Caddy's on-demand TLS `ask` with 200 for that name alone, so no one can make
    the server request certificates for names it doesn't serve; the setup never publishes the
    port. Nothing changes on the relay's port. Test: `PersonalDomainTest`.

## Memory

Measured 2026-12-21 with `PersonalMemoryHarness` (`geode/src/test/.../perf/`). Setup: the
installed geode in `eclipse-temurin:25-jre`, `docker run --memory=512m --memory-swap=512m`, on
Docker Desktop (arm64 Linux VM). The test had 300,000 rank cards on a provider geode, a cold
sync, 100,000 owner notes in `inbox.sqlite`, then 100 sockets with a live subscription each and
2,000 published notes, which makes 200,000 live deliveries. Peaks come from `docker stats`
sampled every second, so a short spike can fall between samples.

| JVM (`JAVA_OPTS`) | `MALLOC_ARENA_MAX` | Cold sync peak | Under load |
|---|---|---|---|
| default (25 %, 128 MB heap) | unset | 333 MiB, heap OOM in OkHttp's dispatcher (sync still drained) | not run |
| `MaxRAMPercentage=60` | unset | 477 MiB | killed by the kernel |
| `MaxRAMPercentage=40` to `50`, also with direct memory, stacks, code cache and metaspace capped | unset | 360 to 430 MiB | killed by the kernel, no Java OOM |
| `MaxRAMPercentage=45` | 2 | 350 MiB | 352 MiB, all delivered |
| `MaxRAMPercentage=50` | 2 | 361 MiB | **378 MiB**, all delivered (2,000 notes in 8.4 s) |
| same, quartz's SQLite defaults (4 readers, 32 MiB cache) | 2 | 360 MiB | 382 MiB |

The kernel kills came from native memory outside every JVM pool: glibc's per-thread malloc arenas
under Ktor, OkHttp and SQLite threads. `MALLOC_ARENA_MAX=2` is the fix. The geode image and the
systemd unit now set it. A personal deployment also sets `JAVA_OPTS=-XX:MaxRAMPercentage=50`: the
default 128 MB heap is too small for the cold sync.

Personal stores also default to 2 readers and an 8 MiB page cache per connection
(`[database].readers`, `[database].cache_size_kib`). That caps the three stores' caches near
72 MiB instead of about 480 MiB. The test's stores were too small to fill either size, so the
last row matches; the cap matters once the stores grow.

So 512 MB is enough, with about 130 MiB of headroom at this load.

Blossom (step 6), same container and settings: a 300 MiB file uploaded with `PUT /<sha256>` in
1.7 s and downloaded in 0.7 s. The peak was 220 MiB (`PersonalMemoryHarness.upload`), so files
stream through and never sit in memory. A larger inbox needs measuring when one exists.

## Risks

- **Disk.** With no limits, anyone can fill the volume through `/dm`. Spam leaves only when
  Amethyst runs and deletes it. Status and early warnings are the mitigation.
- **The host can read the disk**, including `/private`. Drafts and app data are encrypted by the
  client; anything stored there in the clear is visible to the hosting company.
- **Others' posts are served publicly** from `/`, as on any inbox relay.

## Open questions

- ~~Should a zap from outside the WoT be kept?~~ Settled: payments to the owner are accepted
  (see "Who checks what").
