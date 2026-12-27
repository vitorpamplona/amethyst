# Amy — Amethyst CLI

`amy` is the command-line face of [Amethyst](https://github.com/vitorpamplona/amethyst).
It speaks the same Nostr protocol as the Android and Desktop apps and shares
their codebase. From a terminal you can post notes, send NIP-17 DMs,
manage MLS group chats, switch identities, and pipe machine-readable JSON
into the rest of your toolbox.

`amy` is built for three audiences at once: humans at a terminal,
agents/LLMs driving an account through a deterministic JSON interface,
and interop test harnesses pinning Amethyst against the rest of the
Nostr-client ecosystem.

> **Looking for the architecture and the public-API contract?** See
> [DEVELOPMENT.md](./DEVELOPMENT.md). For what's coming, see
> [ROADMAP.md](./ROADMAP.md).

---

## Install

`amy` builds from this repository — no package manager yet.

```bash
# build the runnable distribution
./gradlew :cli:installDist

# the launch script
./cli/build/install/amy/bin/amy --help

# put it on your PATH if you want
ln -s "$PWD/cli/build/install/amy/bin/amy" ~/.local/bin/amy
```

Requires **JDK 21**. All state lives under `~/.amy/` — delete to reset.

The first run also makes a class archive (AppCDS, about 50 MB) in the background, so later ones start
faster: in `cds/` beside `bin/`, or in `${XDG_CACHE_HOME:-~/.cache}/amy/cds` when that isn't writable. A
new JDK or a rebuilt amy makes its own. `AMY_CDS=off` turns it off; `amy.bat` has none.

---

## Quick start

```bash
# 1. Create an account named alice — keypair, default relays, kind:0 metadata,
#    everything Amethyst stamps on first run.
amy --account alice create --name "Alice"

# 2. With one account you can drop the flag from now on (auto-pick).
amy whoami

# 3. Post a short note.
amy notes post "hello from amy"

# 4. Send a NIP-17 DM.
amy dm send bob@example.com "hey"

# 5. Read your inbox.
amy dm list
```

That's the full loop. Add `--json` to any command if you want a single-line
JSON object instead of human-readable text — same data, machine shape.

---

## Examples

### 1. Post a note

```text
$ amy notes post "good morning nostr"

event_id:     a3c1f9c2…(64 hex)
kind:         1
published_to:
  - wss://relay.damus.io/
  - wss://nos.lol/
rejected_by:  (none)
```

If **every** targeted relay refuses the event, amy reports
`error: rejected` and exits 1 — a total rejection never exits 0.

`amy notes feed` reads recent kind:1 notes from your follows; `--limit N`
caps the count, `--author npub1…` narrows to one user, `--hashtag nostr`
reads a topic.

Interacting with an existing note takes its id, `note1…`, `nevent1…` or
`naddr1…`:

```text
$ amy notes reply nevent1qq… "agreed"
$ amy notes react nevent1qq…              # a like; --content 🤙 for an emoji
$ amy notes repost note1…
$ amy notes quote nevent1qq… "worth reading"
$ amy notes thread nevent1qq…             # the whole conversation, depth-first
$ amy delete note1…                       # NIP-09, your own events only
$ amy notifications --type reply,mention
```

### 2. Send a direct message

```text
$ amy dm send npub1uu8m… "lunch friday?"

event_id:   18bd0a7e…
kind:       14
recipients:
  - pubkey:        e70fb804…
    relay_source:  kind_10050
    relays:
      - wss://nostr.wine/
```

`recipients[*].relay_source` tells you where each gift wrap went, by the
app's own rule (`Nip17WrapRelays`): `kind_10050` is the recipient's NIP-17
inbox; without one, `notification` (your own copy: your NIP-65 inbox),
`nip65_inbox` (their NIP-65 read relays) or `hints` (where they were seen).
`--strict` delivers only to a `kind_10050` and refuses otherwise. The message
is the app composer's (mentions rewritten, hashtags, links, `q`, custom emoji,
`--subject`, `--cw`, `--expiration`), and `--pow BITS` mines each wrap.

### 3. Read a DM thread

```text
$ amy dm list --peer npub1uu8m… --limit 5

messages:
  - event_id:   a82f04e1…
    author:     71cf3ab2…
    type:       text
    created_at: 2026-04-25 13:42:11Z (8m ago)
    content:    sounds good
  - event_id:   18bd0a7e…
    author:     e70fb804…
    type:       text
    created_at: 2026-04-25 13:30:02Z (20m ago)
    content:    lunch friday?
```

`amy dm await --peer NPUB --match TEXT --timeout 60` blocks until a matching
DM arrives — useful in scripts.

### 4. View a profile

```text
$ amy profile show npub1th9z…

pubkey:         5dca27ae…
found:          yes
source:         cache
event_id:       a041df5a…
created_at:     2026-04-25 13:36:23Z (1h ago)
metadata:
  name:    Alice
  picture: https://example.test/a.png
  about:   demo identity
  nip05:   alice@example.test
queried_relays: (none)
```

`source: cache` means the local store served the lookup; pass `--refresh` to
force a relay round-trip. Profiles for `name@domain.tld` (NIP-05) are
resolved transparently.

### 5. Create a group, invite someone, send a message

```bash
# Mint a group and invite Bob.
GID=$(amy --json marmot group create --name "Lunch Plans" | jq -r .group_id)
amy marmot group add "$GID" npub1...bob

# Send an MLS-encrypted message.
amy marmot message send "$GID" "hello group"
```

On the other side:

```bash
# Bob waits for the invite to land, then sees the message.
amy --account bob marmot await group --name "Lunch Plans" --timeout 60
amy --account bob marmot message list "$GID"
```

### 6. Switch between accounts

```text
$ amy whoami
error: bad_args: multiple accounts in /home/me/.amy (alice, bob); pick one with --account <name> or `amy use <name>`

$ amy use bob
current: bob
root:    /home/me/.amy

$ amy whoami
name:     bob
npub:     npub1uu8m…
data_dir: /home/me/.amy/bob
```

`amy use --clear` removes the pin; `amy --account alice <cmd>` overrides
it for one command.

### 7. Add a relay

```text
$ amy relay add wss://nostr.wine

url:             wss://nostr.wine
added_to:
  - nip65
  - inbox
  - key_package
already_present: (none)

$ amy relay search add wss://relay.nostr.band    # search-only bucket
$ amy relay blocked set wss://bad.relay          # replace the blocked list
$ amy relay outbox add wss://nostr.wine          # NIP-65 write relay

$ amy relay publish-lists      # broadcast every updated relay list
$ amy relay dm add wss://nostr.wine --publish    # or edit and publish in one go
```

---

## Commands

### Primitives (stateless — no account or network)

Army-knife verbs that operate purely on their arguments. They never touch
`~/.amy/`, so they run with zero state — handy for scripting and piping
(`amy decode … | jq`, `… | amy verify`).

| Command | What it does |
|---|---|
| `amy decode ENTITY` | Decode a NIP-19/21 entity (`npub`/`nsec`/`note`/`nevent`/`nprofile`/`naddr`/`nrelay`/`nembed`) to JSON. Accepts an optional `nostr:` prefix. |
| `amy encode npub HEX` / `nsec HEX` / `note ID` | Encode a single 32-byte hex value into the matching NIP-19 entity. |
| `amy encode nevent ID [--author HEX] [--kind N] [--relay URL[,URL…]]` | Encode an event pointer with optional author/kind/relay hints. |
| `amy encode nprofile HEX [--relay URL[,URL…]]` | Encode a profile pointer with optional relay hints. |
| `amy encode naddr --kind N --pubkey HEX --identifier D [--relay URL[,URL…]]` | Encode an addressable-event (`a` tag) pointer. |
| `amy verify [EVENT-JSON]` | Check an event's id hash and signature. Reads stdin when the argument is omitted or `-`. Reports `id_ok` + `signature_ok` separately. Also takes a relay frame (`["EVENT",…]`) or an `nembed1…`, and adds `computed_id`, `kind_name`, `source` and `issues` (`bad_signature`, `id_mismatch`, `created_in_future`, `unknown_kind`). |
| `amy pow check EVENT-JSON\|-` | NIP-13 difficulty of a signed event: `actual_bits`, `committed_target`, `has_commitment`, and `effective_pow` (capped at the commitment so lucky low-target spam doesn't over-count), plus `valid` (id + signature). |
| `amy pow mine --target N [--pubkey HEX] [--timeout SECS] [--threads N] TEMPLATE-JSON\|-` | Mine an **unsigned** template to N leading zero bits and print it back with the nonce tag. Ids don't commit to signatures, so amy can mine on behalf of any pubkey (NIP-13 delegated PoW); defaults to the active account. Mines on all cores by default (`--threads` to override). Exit 124 on timeout. |
| `amy event --template -` | Sign what `pow mine` printed (its `template_json`) without changing it, so the work survives. |
| `amy pow bench` | Benchmark this machine's hash rate — `hashes_per_second` is the all-cores rate `pow mine` uses by default, `hashes_per_second_single_core` the one-thread rate — and print expected mining time at 16/20/24/28 bits. |
| `amy key generate` | Mint a fresh keypair (`nsec` + `npub` + hex). Does not persist — use `init`/`login` for that. |
| `amy key public NSEC\|HEX` | Derive the public key from a secret key. |
| `amy key encrypt NSEC\|HEX --password X` | NIP-49 encrypt a secret key to an `ncryptsec1…`. `-` in place of the key or the password reads it from stdin. |
| `amy key decrypt NCRYPTSEC --password X` | NIP-49 decrypt back to nsec/hex/npub (`-` reads from stdin too). |
| `amy key validate NPUB\|HEX` | Parse-check a public key. Prints `{valid, pubkey, npub}` or `{valid:false}` — never errors, so scripts branch on the field. |
| `amy filter [filter flags]` | Assemble and print a NIP-01 filter JSON from the same flags `fetch`/`subscribe` use — no query is sent. |
| `amy nip N` / `amy nip list` | Look up a NIP — the `nostr-protocol/nips` repo first, then a Nostr wiki/long-form fallback. `list` fetches the index, also as `nips[{nip, title, unrecommended}]`. |
| `amy kind N` / `amy kind NAME` | Look up an event kind's label, defining NIP and `class` (regular, replaceable, ephemeral, addressable), or search labels by name. Backed by quartz's `KindNames` registry. |
| `amy kind usage N [--relay URL[,URL…]] [--examples]` | Sample recent events of kind N from relays, as the app's Kind Lookup does, grouped `by_client` and `by_shape` (tag names and content format). |
| `amy sno <parse\|work\|verify>` | Simple Nostr Objects (DECK-0003): validate a payload against §1.9, price the proof of work an avatar owes for it (§8.10), or check whether a kind:11333 avatar event has paid. Local and accountless; every rule lives in quartz. |
| `amy namecoin resolve IDENT [--server HOST:PORT[:tcp][,…]] [--timeout SECS]` | Resolve a Namecoin identifier (`.bit`, `d/`, `id/`, `alice@example.bit`) to a Nostr pubkey + relays via the Namecoin blockchain. Stateless: talks directly to one or more ElectrumX servers over TLS (`:tcp` for plaintext), no account needed. Reuses the same NIP-05-Namecoin parser, server set, and pinned trust store as the Android and Desktop apps. |
| `amy namecoin servers` | Print the default ElectrumX server list (host, port, TLS flag). |
| `amy nip05 resolve ID` | The pubkey and relays `name@domain` points at. |
| `amy cyberspace coord\|region COORD_HEX` / `hint\|open\|sweep [EVENT\|-]` | Cyberspace places: decode a coordinate, derive a region key, read a bag's hint, open or sweep it. |
| `amy --version` / `amy help [CMD…]` / `amy CMD --help` | amy's version; one command's full usage. None of them needs an account. |
| `amy namecoin test [--server …] [--name d/NAME]` | Connect to each server and report the time, TLS version and certificate; exit 1 when none answers. |
| `amy namecoin settings` / `amy namecoin settings set enabled\|backend\|servers\|core\|fallback-custom\|fallback-default VALUE` / `amy namecoin settings reset` | The apps' Namecoin settings, used by `resolve` and by every USER given as `name@domain.bit`. |
| `amy relay info URL` | Fetch and print a relay's NIP-11 information document. |

### Remote signing (NIP-46 bunker)

Two amy processes can talk: one **hosts** a bunker with its local key; the other **logs in** through it and signs remotely (events come out authored by the host's key).

| Command | What it does |
|---|---|
| `amy bunker [--relay URL[,URL…]] [--secret S] [--perms P] [--interactive] [--timeout SECS] [--dev-transport-self]` | Run a NIP-46 remote signer for the active local-key account: the app's own (`Nip46SignerState`), listening on the account's inbox relays plus `--relay`, under its own transport key (the URI does not name the account; `transport_pubkey` in the output) and its pairing secret, both kept in the account's settings (`--secret` replaces it). Paired clients are kept in the account's Connected Apps ledger: an ungated run pairs them with full trust and approves everything a paired client asks that the ledger doesn't deny (a client that never connected with the secret is always refused); a gated one (`--perms`/`--interactive`) pairs them as paranoid and asks its gate about **every** request, whatever the ledger says, so a client an earlier ungated run trusted gets no more than the gate allows. `--trust full\|reasonable\|paranoid` runs by the ledger instead: each client by its stored trust and overrides, new ones getting that level. Prints a `bunker://…` URI once the listener is on, then services requests until interrupted (or `--timeout`). `--dev-transport-self` runs the old interop driver: the account key is the transport key, the relays default to the outbox, and nothing is kept. |
| `amy login bunker://PUBKEY?relay=…&secret=…` | Log in through a bunker (signer advertises), as the app does (`BunkerLoginUseCase`). Mints a local transport keypair, connects, and asks the bunker which account it signs for (`get_public_key`): the account is that key, which for most signers is not PUBKEY (their transport key). Every signing/encryption call is delegated to the remote signer. A bunker that can't answer fails the login with `signer_error` and saves nothing. Percent-encoded relay params are decoded. |
| `amy bunker connect nostrconnect://…` | Client-initiated (NostrConnect) flow, signer side, as the app pairs (`connectViaNostrConnect`): ack a client's offer from the transport key (echo its secret), keep the client and its relays, and service its requests. Same gate and `--dev-transport-self` as `bunker`. |
| `amy bunker apps` | The paired clients: `client`, `name`, `url`, `trust`, `last_used`, `relays` and per-operation overrides. |
| `amy bunker trust CLIENT full\|reasonable\|paranoid` / `allow CLIENT OP[,OP] [--for SECS]` / `deny CLIENT OP[,OP]` / `reset CLIENT [OP[,OP]]` | Edit what a client may do under `--trust` (a `deny` also holds in an ungated run). CLIENT is its key or an unambiguous start of it; OP is written as in `--perms` (`sign_event:1`, `nip44_encrypt`, …). |
| `amy bunker forget CLIENT` | Revoke a pairing: grants, name and relays. The pairing secret stays, since other apps may have been given it too, so the client **can pair again** with the one it saved, and only an `--interactive` bunker asks first; the operations you had denied it are gone. Run `bunker renew-secret` to keep it out. |
| `amy bunker renew-secret [--relay …] --yes` | Replace the pairing secret and print the new address, whose key is the same. Paired clients keep working, also when they connect again with the old secret; the old secret pairs nobody new, so a link not used yet stops working and a forgotten client can't come back. |
| `amy bunker uri [--relay …]` / `amy bunker rotate --yes` | Print the address without serving it / replace its key and secret, so the old address goes dark and every client needs the new one. |
| `amy login name@domain [--read-only] [--timeout SECS]` | Log in from a NIP-05 address. When the domain's `nostr.json` advertises a NIP-46 signer for it (`nip46`, either the `nip46[<pubkey>]` relays or the `name=_` announcement), amy logs in through that signer: it connects with no secret, or opens the signer's `nostrconnect_url` page with a `nostrconnect://` code (printed to stderr, like any page to approve). The signer's account must be the address's key, or the login fails with `signer_error`. Without a signer, or with `--read-only`, the address logs in read-only as before. Output adds `nip05`. |
| `amy login --nostrconnect [--relay URL[,URL…]] [--name N] [--perms P] [--timeout SECS]` | Client-initiated flow, client side: print a `nostrconnect://` offer, wait for a signer that answers with its secret, ask it which account it signs for (`get_public_key`), then persist a bunker account for that key. `timeout` when no signer answers, `signer_error` when one answers but won't say. |

The flows were verified against the real [`nak`](https://github.com/fiatjaf/nak)
binary during development — `amy login bunker://` ⇄ `nak bunker`, `nak event
--sec bunker://` ⇄ `amy bunker`, and `amy login --nostrconnect` ⇄ `nak bunker
connect` (amy signs, event authored by nak's key). A scripted nak harness
under `cli/tests/` is still pending, so treat these as dev-verified, not
CI-pinned.

Supports `connect` (secret-checked), `get_public_key`, `get_relays`, `sign_event`, `nip04_encrypt/decrypt`, `nip44_encrypt/decrypt`, `ping`, `switch_relays` and `logout`. When a bunker answers with an `auth_url` challenge, amy prints the authorization URL to stderr and keeps waiting for the real response (open the URL in a browser to authorize).

A bunker account asks its signer `switch_relays` at most once a day, right after the connect handshake (waiting at most 10 s), and saves a new relay list into `identity.json` for the next run. `amy logoff` sends the signer `logout` before deleting the account (`--offline` skips it).

Example (two terminals, shared `$HOME`):

```bash
# terminal 1 — host alice's key as a bunker
amy --account alice bunker --relay wss://relay.example --secret s3cret
#   → bunker://<alice-pubkey>?relay=wss://relay.example/&secret=s3cret

# terminal 2 — bob signs through it
amy --account bob login 'bunker://<alice-pubkey>?relay=wss://relay.example/&secret=s3cret'
amy --account bob event --kind 1 --content "signed remotely"   # authored by alice
```

### Local signing (NIP-5F socket)

`amy signer` signs for programs on the same computer over a Unix socket, so a desktop app (Amethyst Desktop's "Login with a local signer", ngit, a script) uses amy's key without holding it.

| Command | What it does |
|---|---|
| `amy signer [--socket PATH] [--perms P] [--interactive] [--timeout SECS]` | Serve the active local-key account at `$HOME/.local/share/nostr/signer.sock` (or `$NOSTR_SIGNER_SOCKET`, or `--socket`) until interrupted. Prints `{socket, pubkey}`. `--perms`/`--interactive` gate requests as in `bunker`, and `--interactive` also asks before each login; with neither, every login and request is approved. Logged-in clients are remembered in `~/.amy/<account>/local-signer.json` by their secret, so they stay logged in across restarts; a client's `disconnect` forgets it. `socket_in_use` when another signer (Amber, Amethyst) holds the socket; amy never takes it over. |
| `amy signer clients` / `amy signer logout CLIENT` | The programs logged in over the socket, and log one out. |

```bash
# terminal 1: sign relay AUTHs only, refuse everything else
amy --account alice signer --perms sign_event:22242
# terminal 2: any NIP-5F client finds the socket at the default path
```

### Raw events

| Command | What it does |
|---|---|
| `amy event --kind N [--content TEXT] [--tags JSON] [--created-at TS]` | Build + sign an arbitrary event with the active account. Prints the signed event. `--tags` is a JSON array-of-arrays, e.g. `'[["t","nostr"],["e","<id>"]]'`; `--tag t=nostr,p=npub1…` writes plain ones. `--content-file PATH\|-` reads the content, `--pow BITS [--pow-timeout SECS]` mines NIP-13 work first (exit 124 on timeout), `--no-client-tag` leaves out the NIP-89 client tag. |
| `amy event --template JSON\|- [--pow BITS]` | Sign an unsigned event exactly as written (a missing `created_at` is now); never adds a client tag. |
| `amy event … --publish` / `--relay URL[,URL…]` | As above, then broadcast (to the outbox, or to the given relays). |
| `amy publish [EVENT-JSON] [--relay URL[,URL…]]` | Broadcast a pre-made signed event (verified first). Reads stdin when the argument is omitted or `-`. |
| `amy publish EVENT [--relay URL[,URL…]]` | Send an already published event again, named by its code: to `--relay`, or everywhere the app's Broadcast would. |
| `amy publish --file PATH --relay URL [--in-flight N] [--skip N] [--take N] [--no-verify] [--progress SECS] [--timeout SECS]` | Stream a file of signed events, one JSON event per line (gzipped when PATH ends in `.gz`, stdin for `-`), to one relay with up to `--in-flight` (default 512) awaiting their `OK` at once: a backfill, a migration, or an ingest benchmark. Events that fail to parse or verify are counted and never sent (`--no-verify` skips the client-side check); the rest go out as the lines were read, never re-serialized. Prints `sent`, `accepted`, `duplicate` (NIP-01's `OK true duplicate:`), `refused` with `refused_reasons` by message, `unanswered`, `events_per_sec` and `mb_per_sec` up to the last answer, and the OK round trip's `ok_ms` percentiles; `--progress SECS` adds a stderr line per interval. A relay silent for `--timeout` (default 30s) with events outstanding ends the run: those count as `unanswered`, `stalled` is true and the exit is 1. |

### Queries

Filter flags are shared by `fetch`, `subscribe`, `count`, `sync`, `filter` and `store query/export/delete`: `--kind K[,K]`, `--author U[,U]` (npub/nprofile/hex), `--id ID[,ID]` (note/nevent/naddr/hex), `--tag e=ID,p=PK,t=hashtag` (`&t=a,&t=b` asks for both; `\,` is a comma inside a value), `--since TS`, `--until TS`, `--limit N`, `--search TEXT`, `--relay URL[,URL…]`, or `--filter JSON\|-` for whole NIP-01 filters. Names in `--author` and `p` tags may be aliases or NIP-05 addresses. Anything that can't be read is `bad_args`, never dropped. Relays default to your outbox, then the bootstrap set.

| Command | What it does |
|---|---|
| `amy fetch [filter flags] [--timeout SECS]` | One-shot query — collect until every relay sends EOSE or goes silent for `--timeout` (default 8s — an **idle window**, reset by every arriving event, so a slow-but-streaming relay is never cut off; a wall-clock ceiling still bounds a relay that trickles forever), dedupe, sort newest-first, print and exit. `--limit` defaults to 100. A relay that refuses the REQ is never silent: its `CLOSED` reason (e.g. relay.zapstore.dev's `filters are too vague` for a `limit` above ~50), an auth refusal, or its connect error lands in `relay_errors` (`{url: {reason, message}}`, reason `closed`/`auth_required`/`unreachable`, or `timeout` for a relay that never sent EOSE within `--timeout`) with a warning on stderr when another relay did serve; when no relay served the request it fails with `no_relay_served`, whose error carries the same `relay_errors`. `--seen-on` adds which relays sent each event. |
| `amy fetch [filter flags] --paginate [--limit N]` | Walk each relay page by page on `until` cursors (alias `--all`) instead of stopping at its per-REQ cap, deduping across relays. `--limit N` caps the **walk**: each `REQ` asks for what is still missing, so a relay that serves it all answers in one page, and one that refuses a large `limit` outright (purplepag.es: `limit too high: 50000 (max 500)`) is re-asked at the max it states, or at half, and paged at that; the walk stops at N, newest-first as above. A relay that throttles by shrinking its pages and then answering an empty page or a CLOSED (relay.damus.io: `read bandwidth budget exhausted`) is re-asked at the same cursor after a 2 s / 5 s / 10 s backoff before that answer is believed. **`--limit 0` streams**: the whole matching history is written out event by event as it arrives, so memory stays flat however large the walk — and the order is **arrival order** (several relays page at once, so their events interleave; each relay's own pages come newest-first), *not* sorted. A slow consumer (`\| jq`, a slow pipe) holds the walk back rather than letting it buffer. The output keeps the same shape (one JSON object on one line under `--json`), with `count` and `relay_errors` written after the `events` array; sort downstream if order matters (`jq '.events \| sort_by(-.created_at)'`). A `search` with words is not paged: NIP-50 hits are relevance-ranked, so the walk takes each relay's first page. A search of only `key:value` extensions (`--search include:spam`, search.brainstorm.world's access token) has nothing to rank and pages like any filter, except `observer:<pubkey>`, which ranks by web of trust and gets one page. Any relay read only one page deep, for a ranked search or because it ignores `until`, is listed under `unpaged_relays` with a stderr warning; to download every match from it, use `amy sync --relay URL` with the same filter flags. **A walk survives its connection**: when a relay hangs up mid-walk (relay.ditto.pub does every few hundred thousand events) or goes silent for `--timeout`, amy waits 2 s / 5 s / 10 s / 30 s / 60 s and asks again from the oldest event it has, dropping the repeats of that second; the waits reset whenever a re-ask delivers something new, and a stall that outlasts them ends the walk with the relay in `relay_errors` (reason `unreachable`, or `timeout` when it went silent; a relay silent from the start fails the fetch with `no_relay_served` instead of an empty success). A relay silent before its first event is not waited on; one that hangs up before it is asked once more, after 2 s. A deep walk (ten pages or more) that ends on an empty page is quietly asked once more from its cursor before that is believed, since a relay can answer a deep page empty while it still holds events below it. Each re-ask after a dropped or silent connection is a `warning:` on stderr, and their counts per relay come back as `resumes`. **A walk that delivered events and then gave up** (refused, unreachable or silent past its re-asks) fails with `incomplete` (exit 1) **after** writing what arrived — the events on stdout, or the `--out` file plus its summary — so a partial export is never taken for a full one; the error names each such relay with the count it delivered (`incomplete_relays`) and repeats `count`, `out` and `relay_errors`, so a rerun can resume with `--until`. |
| `amy fetch [filter flags] --paginate --limit 0 --out FILE` | The same streamed walk written to FILE, one JSON event per line (gzipped when FILE ends in `.gz`): the shape `amy publish --file` reads back. Events are verified but not added to the local store, since an export is the walk too large for it; stdout carries only the summary (`count`, `out`, `relay_errors`, `unpaged_relays`). A connection the relay drops does not end the export: see `--paginate` above. |
| `amy fetch CODE [--timeout SECS]` | Code mode — pass a single `nevent`/`naddr`/`nprofile`/`npub`/`note` or `name@domain`. Resolves relays the outbox way: the hints embedded in the code **plus** the author's NIP-65 write relays (draining their kind:10002 on a cache miss), exactly how the app opens a shared link. |
| `amy subscribe [filter flags] [--timeout SECS]` | Live stream — print each matching event as it arrives (NDJSON under `--json`). Runs until `--timeout` SECS or until interrupted; `--limit-events N` stops after N, `--new` skips what is stored. Each event is printed once; a refusing relay is named on stderr. When a relay drops and comes back, what it received meanwhile is printed too, also with `--new`. |
| `amy count [filter flags] [--timeout SECS]` | NIP-45 COUNT — per-relay match counts, no event download. `total` merges the relays' HyperLogLog sketches when they send them (`total_approximate`), else it is the largest count. Relays that can't count are in `relay_errors`; none answering is `no_relay_served`. |
| `amy outbox USER [--refresh] [--timeout SECS]` | Show USER's NIP-65 read/write relays (outbox model). Cache-first; `--refresh` forces a relay drain. |
| `amy sync --relay URL[,URL…] [filter flags] [--down] [--up] [--dry-run] [--or-fetch]` | NIP-77 Negentropy reconcile between the local store and a relay. `--down` (default) pulls events we lack; `--up` pushes events the relay lacks; both for bidirectional. `--dry-run` only says what each side lacks; `--or-fetch` pages through a relay with no NIP-77 instead of failing. |

### Search (NIP-50)

Runs against your kind:10007 search-relay list, falling back to Amethyst's
default search relays.

| Command | What it does |
|---|---|
| `amy search user QUERY [--limit N] [--timeout SECS]` | Search kind:0 profiles. Default `--limit 50`. A query that is only a code or a NIP-05 address is looked up (`direct: true`). |
| `amy search note QUERY [--kind K[,K…]] [--limit N] [--timeout SECS]` | Search event content the way the app's search screen does: `from:`, `to:`, `#tag`, `kind:`, `since:`/`until:` become filter fields and the rest is the NIP-50 text; negated terms and `kind:reply`/`kind:media` are applied to the results. Default window is every kind the app renders; `--kind 1,30023` narrows it (`--kinds` is an alias). `from:NAME` accepts an alias or NIP-05 address. |
| `amy search emoji QUERY` / `amy search all QUERY` | Single custom emojis in published packs / people and notes in one answer. |
| … `--relay URL[,URL…]` / `--local` / `--follows` / `--include-muted` / `--sort newest\|oldest\|relevance` | Where to search, only the local store, only people you follow, keep what your mute lists hide (counted in `muted`), and the order of notes. |

### Encryption

| Command | What it does |
|---|---|
| `amy encrypt --to USER [TEXT] [--nip04]` | NIP-44 (default) or NIP-04 encrypt with the active account's key. Reads stdin when TEXT is omitted or `-`. USER accepts npub/nprofile/hex/NIP-05. |
| `amy decrypt --from USER [CIPHERTEXT] [--nip04]` | Inverse of `encrypt`. |
| `amy gift wrap --to USER [EVENT-JSON] [--relay …] [--no-backdate]` | NIP-59: seal a signed inner event for USER and wrap it in a kind:1059 gift wrap. Prints the wrap; `--relay` also broadcasts it. The seal and the wrap are each dated at random up to two days in the past; `--no-backdate` dates both now. |
| `amy gift unwrap [GIFTWRAP-JSON]` | Decrypt + unseal a kind:1059 wrap addressed to the active account; prints the inner event, and `verified`: whether the seal (or a signed event the wrap carries bare) has a valid id and signature. It prints the event either way; trusting it is the caller's call. |

### Git (NIP-34)

`amy git` covers what the app's repository screens, [`ngit`](https://github.com/DanConwayDev/ngit-cli)
and `nak git` do: repositories and their signed branches, issues, patches, pull requests, reviews and
CI, plus reading, proposing and merging commits on GRASP servers. Cloning a repository is left to
`git` itself (or `ngit`).

`REPO` is an naddr, ngit's clone URL (`nostr://npub/relay/id`), `npub:id` or `30617:pubkey:id`.
`TARGET` is a note, nevent or 64-hex id. The relays either one names are asked too.

Every verb accepts `[--relay URL[,URL]]`. Writes go there instead of the repository's own relays (or,
when it names none, your outbox); reads ask there and the repository's relays. A **private** repository
(`["private", "true"]`, GRASP-08) and everything in it is only ever sent to the relays its announcement
names, and its git requests carry your authorization.

**Repositories**

| Command | What it does |
|---|---|
| `amy git init [--name N] [--description D] [--clone URL,..] [--relay URL,..] [--grasp HOST,..] [--private] [--no-state] [--repo PATH] [--d ID]` | Announce the local git checkout (like `ngit init`): name, clone URL, earliest unique commit, branches and tags come from `git`; any flag overrides. A login kept in the `origin` URL is left out, and `--clone`/`--web` with one are refused. Publishes the kind:30617 announcement and, unless `--no-state`, the kind:30618 state. |
| `amy git announce --name N [--description D] [--clone URL,..] [--web URL,..] [--relay URL,..] [--grasp HOST,..] [--maintainer USER,..] [--hashtag T,..] [--earliest-commit C] [--personal-fork] [--private] [--d ID]` | Announce a repository with no checkout. `--grasp` adds each server's clone URL and relay, and sends the announcement there. |
| `amy git update REPO\|IDENTIFIER [--name N] [--description D] [--clone URL,..] [--web URL,..] [--relays URL,..] [--hashtag T,..] [--maintainer USER,..] [--add-maintainer USER,..] [--remove-maintainer USER,..] [--default-branch B]` | Change your announcement. What you don't name stays; a list flag replaces its list, and `""` empties it. |
| `amy git list [USER]` | A user's repositories (default: yours). |
| `amy git show REPO [--counts]` | One repository: its members, signed branches, and with `--counts` its open issues, patches and PRs. |
| `amy git explore [--following] [--hashtag T,..] [--geohash G,..] [--limit N]` | Repositories others announce, newest first; one row for a repository several maintainers announce. |
| `amy git follow\|unfollow REPO` | Your followed repositories (kind:10018). A private repository goes to the list's encrypted half. |
| `amy git following [USER]` | The repositories a user follows; the encrypted half only for you. |
| `amy git grasp list [USER]`, `amy git grasp set\|add\|remove URL,..` | The kind:10317 GRASP server list, in preference order: where PR tips get pushed. |

**Branches and tags** (kind:30618)

| Command | What it does |
|---|---|
| `amy git refs REPO` | The branches, tags and default branch the maintainers sign. |
| `amy git state REPO\|IDENTIFIER [--branch name=commit,..] [--tag name=commit,..] [--head BRANCH] [--delete-branch B,..] [--delete-tag T,..] [--replace]` | Sign changes on top of the maintainers' newest state. With no flags it reads it; `--replace` drops every ref you don't give. A repository no relay knows an announcement of is `not_found`, as it may be private; `--relay` names where to send its state anyway. |
| `amy git push-ref REPO --branch B --commit C` | Sign a branch at a commit the GRASP servers already hold, and move it there. |
| `amy git tag REPO NAME BRANCH\|COMMIT` | The same for a new tag. |
| `amy git delete-branch REPO BRANCH --yes` | Drop a branch from the state and the servers. |

**Read repository content** (git smart-HTTP; `REPO` may also be a raw `http(s)` clone URL)

| Command | What it does |
|---|---|
| `amy git browse REPO [PATH] [--ref R] [--clone URL]` | A tree's entries at PATH (default: root). |
| `amy git cat REPO PATH [--ref R] [--out FILE]` | A file's contents (or its raw bytes to `--out`). |
| `amy git log REPO [--ref R] [--path P] [--depth N]` | Recent commits, or the ones that changed one file. |
| `amy git blame REPO PATH [--ref R] [--depth N]` | The commit that last changed each run of lines. |
| `amy git show-commit REPO OID [--stat\|--name-only]` | One commit and what it changed against its first parent. |
| `amy git grep REPO TEXT`, `amy git find REPO NAME` `[--ref R] [--limit N]` | Search file contents or file names, in any case. |

**Issues, patches & pull requests**

| Command | What it does |
|---|---|
| `amy git inbox [--needs-you\|--unread\|--all] [--mark-read] [--limit N]` | The app's git dashboard: the items of your and followed repositories, and any you took part in. By default the ones whose next move is yours. |
| `amy git issue REPO --subject S [BODY] [--hashtag T,..] [--imeta 'URL k=v'\|..]` | Open an issue, tagging every co-maintainer. BODY from arg, `-` or a pipe. |
| `amy git issues\|patches\|prs REPO [--open\|--applied\|--closed\|--draft\|--status a,b] [--label L,..] [--search TEXT] [--author USER] [--limit N]` | List them with their current title, labels and status. `patches` lists each series once; `--parts` lists every patch. |
| `amy git thread TARGET` | One item: statuses, renames, labels, reviews, comments (with file and lines), updates and CI. |
| `amy git diff TARGET [--stat\|--name-only] [--revision N]` | What a PR or patch series changes, each line with its old and new number, for `comment --line`. |
| `amy git checks TARGET [--logs] [--all]` | Its CI runs and jobs, the newest attempt of each unless `--all`. |
| `amy git pr REPO --local [--repo PATH] [--branch B] [--into B] [--subject S] [--label L,..] [DESC]` | A PR from a checkout's branch: pushes its commits to the repository's GRASP servers. |
| `amy git pr REPO --source URL --branch NAME [--into B] [--subject S] [--label L,..] [DESC]` | A PR from a branch another server holds; its commits are copied to the GRASP servers. |
| `amy git pr REPO --commit TIP --clone URL,.. [--into B] [--subject S] [--branch-name N] [--merge-base C] [--label L,..] [DESC]` | A PR of a commit those URLs already serve; nothing is pushed. |
| `amy git pr-update PR --local [--repo PATH] \| --source URL [--branch B] \| --commit TIP --clone URL,..` | Move a PR to a new tip (kind:1619). |
| `amy git edit REPO --path P --message M (--file F \| --text T \| --delete) [--branch B] [--subject S] [--description D]` | A commit that changes one file, opened as a PR. |
| `amy git send REPO [BASE] [--repo PATH] [--title T] [--description D] [--revision-of ID]` | A checkout's commits after BASE as a patch series with a cover letter, like `ngit send`; `--revision-of` sends a new version of one. |
| `amy git patch REPO [--file PATH] [--root\|--root-revision] [--commit C] [--parent-commit P] [--in-reply-to ID]` | Publish one kind:1617 patch from `git format-patch` output (`--file` or stdin). |
| `amy git checkout PR [--repo PATH] [--branch NAME] [--print]` | Fetch a PR's latest commits onto a local branch, named as ngit names it. |
| `amy git apply PATCH_ID [--series] [--check\|--print] [--repo PATH]` | Apply a patch, or its whole series, to the local tree (`git am`); `--check` dry-runs, `--print` emits it. Refused (`am_in_progress`) while a `git am` or rebase of your own is under way. |
| `amy git merge PR_OR_PATCH [--yes]` | Merge a pull request or patch series on the repository's GRASP servers, as gitworkshop does: a merge commit (or the patches applied to the tip), the signed kind:30618 state published to each server's relay, the push, then a kind:1631 status naming the merge commit. Without `--yes` it prints the plan. Needs every clone URL to be a GRASP server and you to be a confirmed maintainer. |

**Comments, labels & status**

| Command | What it does |
|---|---|
| `amy git comment TARGET\|COMMENT\|REPO [BODY] [--imeta 'URL k=v'\|..]` | A NIP-22 kind:1111 comment, or an answer to one. BODY from arg, `-` or a pipe. |
| `amy git comment TARGET [BODY] --path F --line N[-M] [--removed] [--commit C]` | An inline comment on a change's lines (`--removed`: lines of the old file). |
| `amy git resolve TARGET COMMENT`, `amy git unresolve COMMENT` | Mark an inline review thread resolved, or take your resolution back. |
| `amy git review TARGET ack\|nack\|concept-ack\|concept-nack\|changes-required [--summary S]` | A kind:7321 review. |
| `amy git label TARGET LABEL,.. [--namespace N]` | NIP-32 kind:1985 labels. Without `--namespace`, one hashtag label per label, as the app writes them. |
| `amy git label remove TARGET LABEL,..` | Take back labels you added. |
| `amy git rename TARGET TITLE` | Retitle it (a kind:1985 `#subject` label). |
| `amy git cover-note TARGET [TEXT]` | The summary shown above its description (kind:1624). |
| `amy git open\|applied\|close\|draft TARGET [MSG]` | Its status (kind:1630/1631/1632/1633). `applied` takes `[--merge-commit C] [--commit C,..] [--patch ID,..]`; its aliases are `merged` and `resolved`. |

### Podcasts (NIP-F4)

| Command | What it does |
|---|---|
| `amy podcast metadata --title T --image URL --description D [--website URL[,URL]] [--author USER[:host\|cohost\|editor],…]` | Publish kind:10154 show metadata (replaceable). Needed in full the first time; later, a flag left out keeps what the show says and an empty one clears the websites or authors. |
| `amy podcast publish --title T --description D --audio URL[,URL] [--audio-type MIME] [--image URL] [--content MD]` | Publish a kind:54 episode. |
| `amy podcast list [USER] [--limit N]` | List a user's show metadata + episodes. |
| `amy podcast authored [USER]` / `amy podcast authored set SHOW…` / `amy podcast authored clear --yes` | The kind:10064 list of shows a person says they make: an author of a show counts once the show and the person both say so. `set` replaces the list. |

### Podcasts (Podcasting 2.0 / podstr)

The podstr-compatible surface — Podcasting 2.0 tags carried in addressable
events. `--identifier` is accepted as an alias of `--d` everywhere here.

| Command | What it does |
|---|---|
| `amy podcast20 metadata --title T [--description D] [--author A] [--email E] [--image URL] [--language L] [--categories A,B] [--funding URL,URL] [--website URL] [--copyright C] [--type episodic\|serial] [--[no-]explicit] [--[no-]complete] [--[no-]locked] [--guid G] [--value-json JSON] [--relay URL[,URL…]]` | Publish or edit the kind:30078 show metadata (JSON body). An edit keeps the keys and tags it does not change, other clients' too; one that is not readable JSON is `unreadable` and left alone. `--value-json` is the value-for-value split block. |
| `amy podcast20 episode --title T --audio URL[,URL] [--d ID] [--audio-type MIME] [--description D] [--image URL] [--duration SECS] [--video URL] [--video-type MIME] [--episode N] [--season N] [--transcript URL] [--chapters URL] [--value-json JSON] [--topic A,B] [--content MARKDOWN] [--pubdate RFC2822] [--relay URL[,URL…]]` | Publish a kind:30054 episode, or edit the one with that `--d`. |
| `amy podcast20 trailer --title T --url URL [--d ID] [--type MIME] [--length BYTES] [--season N] [--pubdate RFC2822] [--relay URL[,URL…]]` | Publish a kind:30055 trailer, or edit the one with that `--d`. |
| `amy podcast20 list [USER] [--limit N] [--relay URL[,URL…]]` | List a creator's metadata + episodes + trailers. |
| `amy podcast20 show EPISODE [--chapters] [--transcript]` | One episode in full; `--chapters` and `--transcript` also fetch the files it links to (`chapter_list`, `transcript_text`). |

An edit starts from what is published, as the app's editors do: a flag you leave out keeps its value
(`podcast20 episode --d ID --image URL` changes only the image) and an empty one (`--description ""`,
`--season ""`, `--value-json ""`) clears it. People, soundbites, extra audio files and the pubdate are
kept too. The three verbs build through the app's `PodcastTemplates`, and fail with `no_relays` rather
than replace a version they could not read. `list` and `show` print the value-for-value block in the
shape `--value-json` takes.

### Content (shared templates)

These verbs build their events with the same commons `*Templates` the app's screens use, so an
event from `amy` and one from the app match tag for tag. Each accepts `[--relay URL[,URL]]` and
`--help`.

| Command | What it does |
|---|---|
| `amy article publish [BODY\|-] --title T [--summary S] [--image URL] [--slug D] [--topic A,B] [--published-at UNIX] [--file PATH]` | Publish a NIP-23 kind:30023 article, tagged and routed like the app's article composer. Takes the note composer's `--cw`, `--expire`, `--geohash`, `--zap-split`, `--zapraiser`, `--emoji`, `--imeta`, `--attach` and `--pow`; prints its `address` and `naddr`. |
| `amy article edit ARTICLE [BODY\|-] [--title …] …` | A new version of one of your articles: keeps its `d` and `published_at` (`--slug` is refused); unset flags keep the old values. |
| `amy article draft [BODY\|-] --title T [--draft-tag TAG] …` | Save the article as a private NIP-37 draft (kind:31234) to your private outbox (kind:10013). With the TAG of a saved article, what no flag sets stays as it was. |
| `amy article list [USER] [--limit N]` / `amy article delete ARTICLE… --yes` | An author's articles (default: yours) without the bodies (`notes show` prints one); delete yours. |
| `amy highlight QUOTE (--url URL\|--event NOTE\|--article ADDR) [--comment C] [--context C] [--prefix P] [--suffix S]` | Publish a NIP-84 kind:9802 highlight. A shared text-fragment link (`https://…#:~:text=…`) as the QUOTE or `--url` fills in the quote and what surrounds it. An addressable event goes in `--article`. |
| `amy highlight list [USER] [--url URL \| --article ADDR \| --event NOTE] [--limit N]` / `amy highlight delete ID… --yes` | An author's highlights (default: yours), or everyone's of a page, article or note; delete yours. |
| `amy badge define --id ID [--name N] [--image URL [--dim WxH]] [--thumb URL] [--description D]` | Publish a NIP-58 kind:30009 badge definition. |
| `amy badge edit DEFINITION [--name N] [--image URL [--dim WxH]] [--thumb URL] [--description D]` / `amy badge delete DEFINITION --yes` | Change some fields of one of your badges (an empty value clears one, the rest stays), or delete it. |
| `amy badge award DEFINITION USER[,USER]` | Award it (kind:8), sent to your outbox and each awardee's inbox. |
| `amy badge received` | The awards given to you, accepted ones first, then the newest: `{pubkey, count, accepted_count, awards: [{award_id, accepted, awarded_at, address, naddr, id, issuer, name, description, image, dim, thumbs}]}`. Definitions come from each issuer's own relays. |
| `amy badge accept AWARD` / `amy badge unaccept AWARD` | Add an award to (or take it off) your profile badges list. |
| `amy badge list [USER] [--worn]` / `amy badge show DEFINITION` | The badges a user defined, or with `--worn` the ones on their profile; one badge with its awards and `awardee_count`. |
| `amy community show COMMUNITY` | Name, description, image, guidelines, owner, moderators, relays (with their NIP-72 markers), kind:34551 rules, `naddr`, `joined`, `moderating`. COMMUNITY is an naddr, `34550:<pubkey>:<d>` or the `d` of one of yours. |
| `amy community feed COMMUNITY [--limit N] [--include-hidden] [--hide-violations\|--include-violations]` / `queue …` | The app's Feed tab (posts a moderator wrote or approved) and Mod queue (the rest), newest first, without what you mute. Posts that break the rules follow the app's setting (shown unless you turned it on), or the flag. |
| `amy community browse [--following\|--hashtag T] [--limit N] [--relay URL[,URL…]]` | Communities, most recently active first (the Discover tab). |
| `amy community join COMMUNITY` / `leave …` / `joined` | Your kind:10004 list, edited over its newest version; private entries stay private. |
| `amy community post COMMUNITY TEXT [--force] [note flags]` | Post to it as `notes reply` does; refused as `rules_violation` when it breaks the kind:34551 rules. |
| `amy community define --d ID [--name N] [--description D] [--image URL] [--rules R] [--moderators USER,USER] [--community-relays URL[#author\|#requests\|#approvals],URL] [--no-join]` | Define a NIP-72 kind:34550 community (`--name` required; you join it), or edit yours: a flag you leave out keeps its value, an empty one clears it. |
| `amy community rules COMMUNITY [--kind K[:MAXBYTES[:PERDAY]],…] [--ban USER,…] [--allow USER,…] [--wot USER:DEPTH,…] [--max-size BYTES]` | Show the kind:34551 rules, or (owner and moderators) write them; what you leave out stays. |
| `amy community approve COMMUNITY EVENT` | A moderator approves a post (kind:4550; EVENT may be an naddr), sent to the community's relays and the author's inbox. |
| `amy calendar list [SCOPE] [--upcoming\|--calendars] [--limit N]` | The Calendars screen: events (kinds 31922/31923), or calendars (31924) with `--calendars`. `SCOPE` is `--mine`, `--following` (default), `--global`, `--author USER`, `--hashtag T` or `--geohash G`. |
| `amy calendar show APPOINTMENT\|CALENDAR` / `amy calendar rsvps APPOINTMENT` / `amy calendar going [--mine] [--within MIN]` | One event with who answered, or a calendar with its events; the answers alone; the upcoming events your follows (or you, with `--mine`) are going to, optionally only those starting within MIN minutes. |
| `amy calendar export APPOINTMENT\|CALENDAR [--out FILE]` | The same `.ics` the app exports. |
| `amy calendar event create --title T --start WHEN […]` / `amy calendar event edit APPOINTMENT […]` | Publish an event, or change only the flags given. `WHEN` is `YYYY-MM-DD` (all day), unix seconds, or a date and time in `--tz` (default: this machine's zone; in an edit, the event's own). |
| `amy calendar create --title T [--description D] [--events A,…]` / `amy calendar edit CALENDAR […]` | Your calendars. |
| `amy calendar rsvp APPOINTMENT accepted\|declined\|tentative [--note TEXT]` | RSVP (kind:31925) to a NIP-52 appointment. |
| `amy calendar add\|remove CALENDAR APPOINTMENT` | Add an appointment to (or remove it from) one of your calendars. |
| `amy geocache list [SCOPE] [--archived]` / `amy geocache show CACHE [--reveal]` | Caches (kind:37516), or one with its finds and logs. `--reveal` prints the hint in plain words. |
| `amy geocache create --name N --geohash G […]` / `amy geocache edit CACHE […]` | Publish a cache, or change only the flags given. `--verification-key new` makes the key to print in the box and shows it once. |
| `amy geocache found CACHE [MESSAGE] [--key NSEC] [--answer TEXT]` | Log a find (kind:7516); `--key` is the code printed in the box, which proves it. |
| `amy geocache log CACHE dnf\|note\|maintenance MESSAGE` | A log comment on a geocache. |
| `amy geocache archive\|unarchive CACHE` / `amy geocache lock-ftf CACHE` | Owner revisions: archive the cache or bring it back, or lock in its first finder. |
| `amy geocache hunt list\|show\|create\|edit\|add\|remove\|move …` | Routes through caches (kind:37517). `amy geocache hunt --help` lists the flags. A hunt's last cache can't be removed. |
| `amy nest watch ROOM [--timeout SECS]` | What happens in a room as it happens, one JSON object per line: chat, presence and hands, reactions, zaps, the host's commands. |
| `amy nest list [SCOPE] [--status live\|planned\|ended]` / `amy nest show ROOM` | The Nests screen: rooms (kind:30312) with someone on stage first; or one room, who is in it and whose hand is up. |
| `amy nest create\|edit\|close\|presence\|hand\|leave\|react …` | Host a room, or take part: presence and hand raises (kind:10312) and reactions. Only the host can edit or close it (`not_yours` otherwise). `amy nest --help` lists the flags. |
| `amy nest role\|remove\|mute\|kick ROOM USER …` | The host sets a stage role or drops someone; the host or a moderator mutes or kicks (kind:4312). |
| `amy nest chat send\|list ROOM …` | The room's chat, as `amy chat`. |
| `amy nest servers [USER]` / `amy nest servers add RELAY_URL [AUTH_URL]` / `amy nest servers remove RELAY_URL` | The audio servers you saved (kind:10112); the first is where `nest create` opens rooms. Adding a saved one again changes its AUTH_URL in place. |
| `amy live list [SCOPE] [--status live\|planned\|ended]` / `amy live show STREAM [--top N]` / `amy live chat send\|list STREAM …` | Live streams (kind:30311): the app's list, one stream with its top zappers, and its chat. |
| `amy relay-member list RELAY` | A NIP-43 relay's members and role definitions, only as signed by the relay's own NIP-11 `self` key, and whether you are one (`member`). |
| `amy relay-member join RELAY CLAIM` / `amy relay-member leave RELAY` | NIP-43 membership requests to a relay. |
| `amy wiki publish SLUG --title T [BODY\|-\|--file PATH] [--summary S] [--image URL] [--fork ARTICLE]` / `amy wiki edit SLUG [BODY] [--title T] [--summary S] [--image URL]` | A NIP-54 kind:30818 wiki article; the slug is normalized as the app does. A new version of your own keeps the summary and image no flag sets, the fork it came from and its first publication date. |
| `amy wiki topic SLUG` / `amy wiki list [USER]` | Every author's article on a topic, the ones you follow first, with the `redirects` away from it; one author's articles. |
| `amy wiki redirect SLUG ARTICLE` / `amy wiki merge-request SOURCE --into ARTICLE [--message TEXT]` / `amy wiki delete SLUG… --yes` | Point your SLUG at an article (kind:30819); ask its author to merge your version (kind:818); delete yours. |
| `amy goal create --amount SATS [DESCRIPTION] [--summary S] [--image URL] [--website URL] [--closed-at UNIX]` | A NIP-75 kind:9041 zap goal counted on your relays. |
| `amy goal show EVENT [--limit N] [--relay R] [--explorer URL]` / `amy goal list [USER] [--limit N]` | A goal and what it raised: checked zaps from the goal's own relays, none made after it closed / a user's goals (yours by default). |
| `amy workout log --exercise X --duration SECS [NOTES] [--title T] [--start UNIX] [--distance N] [--unit km\|mi] [--calories K] [--avg-hr BPM] [--max-hr BPM] [--steps N] [--elevation METERS] [--source NAME]` | A workout record (kind:1301), as the app's workout logger writes it. `--start` logs one done earlier. |
| `amy workout list [USER] [--since UNIX] [--until UNIX] [--limit N]` / `amy workout stats [USER]` | A user's workouts, and the My Fitness numbers of the last 28 days: totals, this and last week, per exercise, bests, active days, streak. |
| `amy classified publish --title T --price N [DESCRIPTION\|-] [--currency C] [--frequency month\|…] [--summary S] [--stock N] [--location L] [--condition C] [--category C] [--image URL,URL] [--geohash H] [--cw REASON] [--expire WHEN] [--zapraiser SATS] [--zap-split USER[:W],…]` | A NIP-99 kind:30402 classified listing, priced in sats unless `--currency`. One without a picture warns: the marketplace screens skip it (`shown_in_marketplace`). |
| `amy classified edit LISTING [--title T] [--description TEXT\|-] …` / `amy classified status LISTING active\|sold` | A new version of one of your listings: what you leave out, and every tag amy does not know, is kept. |
| `amy classified list [USER] [--status active\|sold]` / `amy classified show LISTING` | A user's listings, and one in full. |
| `amy market list [USER] [--type stall\|product\|auction\|market]` / `amy market bids AUCTION` | NIP-15 stalls, products, auctions and marketplaces, and an auction's bids with the seller's answers. Read only, as in the app. |
| `amy p2p list [--side buy\|sell] [--currency CODE] [--status pending\|…\|any] [--limit N]` | NIP-69 peer-to-peer orders (Mostro, RoboSats, …), open ones by default. Read only, as in the app. |
| `amy music publish --title T --artist A --audio URL [--cover URL] [--album A] [--duration SECS] [--format F] [--edit TRACK] [DESCRIPTION]` | A music track (kind:36787); `--edit` keeps the track's address and what you leave out. |
| `amy music list [USER]` / `amy music show TRACK\|PLAYLIST` | A user's tracks; one track, or a playlist with its tracks. |
| `amy music playlist create --title T [NOTES] [--description D] [--cover URL] [--track TRACK,…] [--private] [--collaborative]` | A playlist (kind:34139). |
| `amy music playlist edit PLAYLIST [--title T] [--notes TEXT] [--tracks A,B,C] [--public\|--private] [--[no-]collaborative] …` | Change one of yours; `--tracks` is the whole list in its new order. |
| `amy music playlist add\|remove PLAYLIST TRACK…` / `amy music playlist list [USER]` | Add tracks or take them out (`changed: false` when nothing did); a user's playlists. |
| `amy webbookmark save URL [DESCRIPTION] [--title T] [--topic A,B] [--from OLD-URL]` | A NIP-B0 kind:39701 web bookmark; saving a URL again edits it and keeps its first date. `--from` moves the bookmark of another URL to this one, and is refused (`already_exists`) when this one is bookmarked too. |
| `amy webbookmark list [USER] [--topic T]` / `amy webbookmark delete URL --yes` | A user's web bookmarks; delete yours of a page. |
| `amy llamagarden list [--all] [--search T]` / `requests` | llama.garden's model torrents (the catalog, or with `--all` the ones still waiting too) and the models people asked for. |
| `amy llamagarden request-model NAME [--link URL,…] [--type all\|base\|quant] [--vram GB]` / `add-torrent TORRENT-URL --name NAME …` / `request-seeders LISTING` / `approve\|reject LISTING` | What the app and the site write, mined to 20 bits as theirs are. A listing shows once a curator approves it. |
| `amy report EVENT\|USER TYPE [REASON] [--block] [--again]` | A NIP-56 kind:1984 report of a note or of a user (USER as npub, nprofile or NIP-05; a hex id names an event). TYPE: `illegal`, `spam`, `impersonation`, `nudity`, `profanity`, `malware`, `harassment`, `violence`, `other`. `--block` also mutes the author (`blocked`, `block_changed`). One of the same type you already sent is not sent again (`already_reported: true`, `changed: false`) without `--again`. Mined when your proof-of-work setting for reports is on. |
| `amy report list EVENT\|USER [--follows]` | Who reported it: `{target, count, reporter_count, followed_reporter_count, by_type, reports: [{event_id, reporter, npub, followed, type, reason, reported_event_id, created_at}]}`. Asked of your relays, the target's, and the ones your follows write to; `--follows` keeps only people you follow. |
| `amy label EVENT\|USER LABEL[,LABEL…] [--namespace NS] [--comment TEXT]` | A NIP-32 kind:1985 label: hashtags (`#t`) by default, another vocabulary with `--namespace`. |
| `amy label list EVENT\|USER [--follows]` / `amy label find HASHTAG` | The labels on something and who put them there; what the people you follow labeled with a hashtag. |
| `amy user-status show [USER] [--type T]` | The current NIP-38 statuses of USER (yours by default), one per type; blank and expired ones are left out. |
| `amy user-status set [TEXT] [--emoji :code:=URL] [--type general\|music] [--url URL] [--expiration UNIX\|30m\|12h\|7d]` / `amy user-status clear [--type T]` | Your NIP-38 kind:30315 status. `clear` publishes a blank one, then a deletion request for it, as the app does. |
| `amy edit EVENT TEXT\|- [--summary WHY]` / `amy edit list EVENT` / `amy edit accept PROPOSAL` | A NIP-41 kind:1010 edit of a note; on someone else's note it is a proposal that notifies the author. `list` prints the text as it reads now (`latest_text`), the author's `edits` and others' `proposals`; `accept` publishes a proposal on your note as your own edit. |
| `amy poll list [SCOPE] [--open\|--closed]` | Polls (kind:1068) and zap polls (kind:6969), newest first. |
| `amy poll vote POLL OPTION[,OPTION]` | A NIP-88 kind:1018 vote. `OPTION` is an option's code, its text or its place from 1. Refused before publishing when it would not count: `poll_closed`, `own_poll`, an unknown option, or two options on a single-choice poll. Sent to the poll's relays and your outbox. A zap poll is voted on with `amy zap event POLL SATS --poll-option N`. |
| `amy poll results POLL` | The count the app's poll card shows (works without an account): votes per option (share of voters), who voted, the leader, and the votes NIP-88 does not count (late, backdated, ignored). Read from the poll's relays, its author's inbox and your outbox. For a zap poll: sats, share and consensus per option, from receipts the Lightning provider signed. |
| `amy dvm list [--limit N] [--all]` | Content-discovery DVMs, newest announcement first: only those alive (a heartbeat in the last 15 minutes or a reply in the last hour) unless `--all`. |
| `amy dvm request DVM [--await] [--pay MAX_SATS [--wallet NAME]] [--timeout SECS]` | A NIP-90 kind:5300 content-discovery request, sent to the DVM's inbox (else where it was seen). `--await` waits for the answer; `--pay` also pays its invoice from a stored NWC wallet when the invoice is at most MAX_SATS (`over_limit` otherwise, nothing paid). A wallet that did not answer is `payment_unconfirmed` (exit 124): don't ask again, a new request gets a new invoice. |
| `amy dvm result REQUEST [--dvm DVM] [--timeout SECS]` | The DVM's answer: `results` (event ids and addresses), or `status` with `amount_msats` and `bolt11` when it wants paying. `dvm_error` when it failed, `timeout` when nothing came. |
| `amy dvm favorite list` / `add APP` / `remove APP` | Your favourite algo feeds (kind:10090); private entries are kept. |
| `amy app list [USER]` / `search [TEXT] [--kind K]` / `show APP` | The apps a user recommends and for which kinds; announced apps by name or kind; one app's kinds and links. |
| `amy app recommend\|unrecommend APP` | Add or drop an app in your NIP-89 kind:31989 recommendations for each kind it handles (`--platform web\|ios\|android`, default android). |
| `amy bookmark list [USER]` | Bookmarks (kind:10003), your encrypted ones too: `{pubkey, count, bookmarks: [{type, id\|address, naddr, relay, private}], event_id, created_at}`. |
| `amy bookmark add\|remove EVENT… [--private\|--public]` | Edit your bookmarks in one new version (an addressable event is bookmarked by address). A flag on `add` also moves one that is in the other half; on `remove` it limits the removal to that half. |
| `amy bookmark migrate` | Copy your old kind:30001 bookmarks into the list; the old one stays. |
| `amy bookmark group list\|show\|create\|edit\|add\|remove\|move\|clone\|delete …` | Bookmark groups (kind:30003): the verbs of `amy list`, plus `move GROUP EVENT… --to public\|private`. |
| `amy pin list [USER]` / `amy pin add\|remove EVENT…` | The pinned notes on a profile (kind:10001). |
| `amy list list [USER]` / `amy list show LIST` | People lists (kind:30000). A list is `{address, naddr, d, author, title, description, image, public_count, private_count, event_id, created_at}`; `show` adds `mine` and `people: [{pubkey, npub, relay, private}]`. Your private entries are decrypted, someone else's are only theirs (`private_count` null). LIST is your list's `d` tag or title, an naddr or a coordinate; the old block list is not one of them (`amy mute`). |
| `amy list create TITLE [USER…] [--description D] [--image URL] [--d DTAG] [--private]` / `amy list edit LIST [--title T] [--description D] [--image URL]` | A new list (`exists` when you already have that `d`), or new details for one; an empty value clears a field. |
| `amy list add\|remove LIST USER… [--private\|--public]` | Edit it in one new version: `users`, `changed_users`, `unchanged_users`, `based_on`; `no_change: true` when nothing changed. |
| `amy list clone LIST [--title T]` / `amy list delete LIST --yes` | A new list of yours with the same people (public ones only from someone else's); a NIP-09 deletion. |
| `amy list favorites [USER]` / `amy list favorite\|unfavorite LIST…` | The lists and packs you favorited (kind:10021). |
| `amy pack list\|show\|create\|edit\|add\|remove\|clone\|delete …` | Follow packs (kind:39089), with the verbs of `amy list`; everyone in a pack is public. |
| `amy pack follow PACK` | Follow everyone in a pack you do not follow yet, in one kind:3. |
| `amy interest list\|show\|create\|edit\|add\|remove\|move\|clone\|delete …` | Interest sets (kind:30015), named groups of hashtags, with the same verbs. |

### Static websites & napplets (NIP-5A / NIP-5D)

Sites and napplets are manifests on Nostr with content on Blossom; every
fetch is verified against the manifest's sha256 pins. `--identifier` is an
alias of `--d`; `--d` selects a named site/napplet, else the root one.

| Command | What it does |
|---|---|
| `amy nsite fetch AUTHOR [--d ID] [--path P] [--server URL[,URL]] [--relay URL[,URL]] [--out FILE] [--max-inline-bytes N] [--timeout SECS]` | Resolve one path over Nostr + Blossom and verify it against the manifest's sha256 pin (kind:15128 root, or kind:35128 named with `--d`; `--path` defaults to `/`). `--snapshot EVENT-ID` reads a pinned kind:5128. |
| `amy nsite show AUTHOR [--d ID]` | The manifest: every path and its sha256, the servers, title, icon and aggregate hash. |
| `amy nsite publish DIR [--server URL[,URL]] [--d ID] [--relay URL[,URL]] [--title T] [--description D] [--source URL] [--icon URL] [--dry-run] [--include-hidden]` | Upload a directory to Blossom (default: your kind:10063 servers) and broadcast its NIP-5A manifest, including the `x` aggregate hash so it is self-verifying. `--dry-run` hashes and sends nothing. Files and directories whose name starts with a dot (`.env`, `.git`), other than `.well-known`, are left out and listed in `skipped`; `--include-hidden` sends them. |
| `amy nsite unpublish [--d ID] [--delete-blobs] --yes` / `amy nsite snapshot [--d ID]` | Delete your site's manifest (and with `--delete-blobs`, once a relay took the deletion, the files no other site, napplet or snapshot of yours uses; `incomplete`, with nothing deleted, when a relay did not say what you have there); pin its current version (kind:5128). |
| `amy nsite serve AUTHOR [--d ID] [--port N] [--server URL[,URL]] [--relay URL[,URL]] [--timeout SECS]` | Fetch the manifest and serve it over a local HTTP server (sha256-verified per request) so you can open it in a browser. |
| `amy nsite list [AUTHOR] [--paths] [--relay URL[,URL]] [--timeout SECS]` / `amy nsite browse [--follows\|--global]` | Enumerate an author's sites, yours by default: the root and every named one, latest per identifier. `browse` lists the sites of the people you follow, or everyone's. |
| `amy napplet fetch AUTHOR [--d ID] [--path P] …` / `amy napplet show AUTHOR [--d ID]` | Verify the single `/index.html` artifact against the signed `x` hash and report required `R` and optional `O` domains; `show` prints the manifest. `--snapshot EVENT-ID` pins a kind:5129 immutable snapshot by event id. |
| `amy releases apps [SCOPE]` / `amy releases list APP` / `amy releases latest APP [--version V]` | Apps published on Nostr (NIP-82), an app's releases, and one release with its notes and files. Only releases signed by the publisher or someone the app credits count. |
| `amy releases download APP [--version V] [--asset ID\|FILENAME\|PLATFORM] [--out FILE\|DIR] [--force]` | The file for this machine, or the one named. Kept only when its SHA-256 is the signed one (`hash_mismatch` otherwise). |
| `amy releases publish DIR --version X.Y.Z [--only desktop\|android\|flatpak] [--listing] [--zapstore-yaml F] [--blossom URL] [--android-flavor googleplay\|fdroid] [--android-abis A[,A]\|all] [--notes-file F] [--url-base URL] [--relay URL[,URL]] [--dry-run] [--any-key]` | Publish a release on Nostr (NIP-82) for every app with files in DIR: the `amethyst-desktop-<version>-*` files for the desktop app's updater, and the APKs for Zapstore, tag for tag as `zsp` did (checked with apksig; `version_code`, SDK range, ABIs, `apk_certificate_hash`, `variant`, `supported_nip` from `zapstore.yaml`), and the `linux-*.flatpak` bundles for Orchard (0.2+), each checked by the ref in its header and named by URL and sha256. One signed kind:3063 asset per file and the kind:30063 release naming them; `--listing` adds the kind:32267 app; `--blossom` mirrors the APKs and the listing's images. Publishes to the signer's NIP-65 write relays (read fresh) plus the relay each store reads; `--relay` replaces both. Refuses any key but Amethyst's unless `--any-key`; `--dry-run` signs and prints, uploading nothing. |
| `amy chess list [--mine\|--following\|--global\|--author USER] [--open] [--my-turn]` | Games, latest move first (yours by default): who plays, whose turn, result. |
| `amy chess challenge [--opponent USER] [--color white\|black\|random] [--relay URL …]` | Open a Jester (kind:30) chess game, or challenge USER directly (filed under jesterui's private reference and `p`-tagged); prints `game_id`. |
| `amy chess show GAME_ID` | The game as the app sees it: `white`, `black`, `my_color`, `status` (`open`/`in_progress`/`finished`), `result`, `termination`, `to_move`, `your_turn`, `plies`, `moves`, `legal_moves`, `fen`, `last_activity`, `draw_offered_by` (the colour whose draw offer stands), `claimable_at` (when you may claim a game your opponent stopped playing). GAME_ID is a hex id, `note1…` or `nevent1…`. Works without an account. |
| `amy chess move GAME_ID FROM TO [--offer-draw]` / `amy chess resign GAME_ID` | Play a move (`e2 e4`; promote with `e7 e8q`), optionally offering a draw with it, or resign, built by the same commons code as the app's board. A move on an open seat takes it. |
| `amy chess accept-draw GAME_ID` / `amy chess claim GAME_ID` | Accept the opponent's standing draw offer (a move declines it), or claim the game once your opponent has been silent on their move for three days. |
| `amy chess await GAME_ID [--timeout SECS] [--poll-ms MS]` | Wait until it is your turn or the game is over, then print the game; exit 124 when neither comes in time (default 600 s). |
| `amy chess play GAME_ID [--engine random\|minimax] [--depth N] [--seed N] [--max-plies N] [--think-ms MS] [--timeout SECS]` | A bot plays your side to the end (or `--max-plies`), waiting for each of its moves to come back from the relays. For testing the app against: see `cli/tests/chess/`. |
| `amy napplet publish FILE-OR-DIR [--server URL[,URL]] [--dry-run] [--include-hidden] --description D [--requires identity,relay,…] [--optional theme,…] [--d ID] [--relay URL[,URL]] [--title T] [--source URL] [--icon HASH --icon-mime MIME]` | Upload one self-contained `index.html` and publish its artifact hash, plain-text description and `R`/`O` domains (kind:15129 root / 35129 named). A directory must contain only that root file, dot-files aside. |
| `amy napplet serve AUTHOR [--d ID] [--port N] …` | Fetch the manifest and serve its hash-verified HTML artifact over local HTTP. |
| `amy napplet list [AUTHOR] [--relay URL[,URL]] [--timeout SECS]` / `amy napplet browse [--follows\|--global]` | Enumerate an author's napplets (yours by default), latest per identifier; or the ones of the people you follow, or everyone's. |
| `amy napplet unpublish [--d ID] [--delete-blobs] --yes` / `amy napplet snapshot [--d ID]` | Delete your napplet's manifest, or pin its current version (kind:5129). |

NIP-5D migration: legacy path-aggregate manifests must be bundled into one `index.html` and republished with a nonempty description. `--icon` now takes an already uploaded SHA-256 plus `--icon-mime` (`image/png`, `image/jpeg`, or `image/webp`). Optional `--archetypes feed,…` and `--intents "napplet:feed/edit filters relays"` preserve discovery metadata.

**JSON contract change:** napplet list/fetch/publish use `artifact_sha256` instead of `aggregate_sha256`; fetch no longer emits `aggregate_verified` (the fetched bytes are still hash verified). `requires` contains `R` domains and `optional` contains `O` domains on list/fetch. A manifest that is not valid NIP-5D (not exactly one lowercase `x`, an empty description, a missing or empty `d` on 35129, a `d` on 15129/5129, or lineage outside a 5129) returns `invalid_manifest` instead of `aggregate_mismatch`, and `list` leaves it out. `publish` refuses flags that would build one (non-bare `--requires`/`--optional` domains, an empty `--d`, a non-origin `--server`, a bad `--icon` or `--source`) before uploading anything. NIP-5A output is unchanged.

### Blossom blobs (NIP-B7)

| Command | What it does |
|---|---|
| `amy blossom upload [--server URL] FILE [--mime-type M] [--mirror] [--keep-metadata] [--quality Q] [--alt TEXT]` | Upload a file (BUD-01, authed), to your first kind:10063 server without `--server`. Prints the blob URL + sha256 and a ready `imeta`. |
| `amy blossom media [--server URL] FILE …` | The same through BUD-05 `/media`, where the server may optimize the file. |
| `amy blossom download URL\|HASH [--server URL[,URL]] [--author USER] [--auth] [--out FILE]` | Download a blob: a `blossom:` URI, or a HASH from `--server` or the author's servers, checked against that hash (`hash_mismatch`); or a URL, saved as served, with `verified` saying whether it matches the hash in the address. |
| `amy blossom list --server URL [USER]` | List a user's blobs (BUD-02). USER defaults to the active account. |
| `amy blossom delete HASH[,HASH] --server URL[,URL]` (or `--all-servers --yes`) | Delete blobs you own (BUD-02). |
| `amy blossom check --server URL HASH[,HASH]` / `check --server URL --upload FILE` | HEAD-check the server has each blob (exit 1 if any is missing), or ask whether it would take a file (BUD-06). |
| `amy blossom mirror [--server URL] SOURCE-URL` | Ask the server (default: all of yours) to mirror a blob from SOURCE-URL (BUD-04). |
| `amy blossom files [--missing]` / `amy blossom sync [--dry-run]` | Which of your servers holds which of your blobs, and copy each to the servers that lack it. A server that can't be asked is in `unknown_on`, not `missing_on`, and gets no copies. |
| `amy blossom import --from URL[,URL] [--dry-run]` | Copy your blobs from other servers to your own. |
| `amy blossom servers [list [USER] [--health]]` / `servers add\|set\|remove URL…` / `servers add --defaults` / `servers clear --yes` | The kind:10063 server list, in the order uploads try them. |

**Every upload of a local file removes its metadata**: `blossom upload`, `media post`, `voice`, `--attach`,
`profile edit --picture`, `dm send-file`, and the files sent to Marmot, cordn, Concord and Buzz chats. A JPEG,
PNG, WebP, GIF, HEIC or AVIF keeps only the picture, its animation, its colour profile and its orientation, bit for
bit: EXIF (GPS position, time, device), XMP, IPTC, text, comments and anything after the image, such as a motion
photo's video, are dropped. A video or a recording is
copied by ffmpeg into a new file without its tags, a video into an MP4: the picture, every audio track and the
rotation go bit for bit, never re-encoded. Subtitles are left out, with a line on stderr, since cameras and drones
write positions there. A video MP4 cannot hold (VP8) is refused. So the uploaded hash is not the file's.
`metadata` in the output says what was done: `stripped`, `none_found`, `kept` (`--keep-metadata`), or `not_supported` for a format
sent as it is (TIFF, BMP, SVG), with a warning on stderr. A picture, video or recording whose metadata cannot
be removed, for one because ffmpeg is not installed, is not uploaded (`strip_failed`).

### Media posts, voice messages and gallery

| Command | What it does |
|---|---|
| `amy media post FILE… [--caption T] [--alt T[\|T…]] [--cw REASON] [--short\|--long] [--dim WxH]` | Upload and post, as the app's media composer: all pictures in one NIP-68 kind:20, each video as NIP-71 (kind:21, or 22 when it is taller than wide or `--short`), other files as NIP-94 kind:1063. Takes `blossom upload`'s flags. A video's size is read with ffprobe or given with `--dim`; without it the video is posted as a file. When a file fails to upload, nothing is posted and `files` lists the ones already up; when a relay refuses one of several posts, `posts` says which went out. |
| `amy media list [USER] [--type picture\|video\|file]` | A user's media posts. |
| `amy voice post FILE [--duration SECS]` / `amy voice reply EVENT FILE` / `amy voice list [USER]` | NIP-A0 voice messages (kind:1222, replies 1244) from a sound file, with length and waveform. WAV is read directly, other formats with ffmpeg. |
| `amy gallery add EVENT URL` / `amy gallery remove URL\|ENTRY --yes` / `amy gallery list [USER]` | The pictures and videos on a profile (kind:1163). URL must be one the post shows; private posts are refused. |

### Custom emoji packs (NIP-30)

Your kind:30030 emoji packs and kind:10030 emoji list, built by the same commons
`EmojiPackActions` the app's emoji-pack screens use. Every edit fetches the pack's
freshest version from your outbox first. PACK is your pack's `d` tag, or for the read
verbs and `use`/`unuse` any pack as `naddr1…` or `30030:<pubkey>:<d>`.

| Command | What it does |
|---|---|
| `amy emoji pack list [USER]` | A user's packs (default: yours) with title, counts, `naddr`. |
| `amy emoji pack show PACK` | One pack's metadata and emojis; your own private emojis are decrypted. |
| `amy emoji pack create --title T [--description D] [--image URL] [--d DTAG]` | Publish a new pack (`exists` if you already have that `d` tag). |
| `amy emoji pack edit PACK [--title T] [--description D] [--image URL]` | Change metadata; an empty value clears the field. |
| `amy emoji pack delete PACK` | NIP-09 deletion request for your pack. |
| `amy emoji add PACK SHORTCODE URL [--private] [--replace]` | Add one emoji (`--private`: NIP-44 encrypted in the content). A shortcode already there is skipped; `--replace` swaps its url. |
| `amy emoji remove PACK SHORTCODE[,SHORTCODE…] [--private]` | Remove emojis by shortcode. |
| `amy emoji import PACK SOURCE [--private] [--replace] [--server URL] [--dry-run]` | Bulk add in one new version of the pack. SOURCE is a folder of images (recursive), a `.zip` of images, one image, or a text list of `shortcode url` lines. Images upload to `--server` or the first server of your kind:10063 Blossom list and are named after the file (`party parrot.gif` → `party_parrot`, repeats get `_2`); shortcodes already in the pack are skipped before uploading. Uploads run four at a time; a failed one is reported under `failed` and doesn't stop the rest. Images over 10 MB are listed in `too_large`; a folder or `.zip` is read up to 2,000 images (256 MB of them), with `truncated: true` past that; a `.zip` over 128 MB is refused. |
| `amy emoji list` | The packs (and loose emojis) in your kind:10030 emoji list. |
| `amy emoji use PACK` / `amy emoji unuse PACK` | Add / remove a pack, yours or anyone's, to / from your emoji list. |

### Mutes (NIP-51)

Whom and what you hide, in your kind:10000 list. New entries are encrypted, as the app
writes them. An edit reads the newest list from your relays first and fails with
`no_relays` when none answers, so it never replaces a list it could not see.

| Command | What it does |
|---|---|
| `amy mute list [USER]` | `{pubkey, count, users, words, hashtags, threads, event_id, created_at, block_list_event_id}`; each entry says `private` and `block_list` (it comes from the old kind:30000 `mute` list, which clients still obey). Someone else's shows only their public entries. |
| `amy mute user USER…` / `word WORD[,WORD…]` / `hashtag TAG…` / `thread EVENT…` | Add entries in one new version: `{op, type, changed, changed_<type>s, unchanged_<type>s, based_on}`. A reply names its root; a NIP-22 comment names only itself, as in the app. |
| `amy unmute user\|word\|hashtag\|thread …` | Take them off, from the old block list too. |

### Mute sets (NIP-51)

Named public lists of words to hide that anyone can subscribe to, and your
subscription list: the sets whose words you apply on top of your own. Built by the
same commons `MuteSetActions` the app's Hidden Words Lists screens use, so the word
rules are the app's: a word is trimmed and lowercased, shorter than 3 characters is
refused, a set holds at most 1,000 words, and the sets you subscribe to apply at most
5,000 words together, in list order. Every edit fetches the newest version from your
relays first; amy keeps no saved copy. SET is your set's `d` tag, or any set as
`naddr1…` or `<kind>:<pubkey>:<d>`. Every verb takes `--timeout SECS` (default 8)
and refuses a flag given twice: several values go comma-separated in one.

| Command | What it does |
|---|---|
| `amy muteset list [USER]` | A user's sets (default: yours), in the app's order. `{pubkey, count, sets: [{d_tag, address, naddr, author, title, description, word_count, entry_count, event_id, created_at}]}`. |
| `amy muteset show SET` | One set: its summary plus `mine`, `subscribed` (null when your list could not be read), `words`, `users`, `hashtags` and `threads`. A set the relays do not hold is `not_found`. |
| `amy muteset create --title T [--description D] [--words W[,W…]] [--d DTAG] [--subscribe]` | Publish a new set (`exists` if you already have that `d` tag). Words are cleaned by the rules; the output repeats them under `words`. `--subscribe` subscribes too, with your first outbox relay as the hint: its result is under `subscription` (`{changed, based_on, event_id, published_to, rejected_by}`, or `{changed: false, error, detail}`). A failed subscription leaves the set published. |
| `amy muteset edit SET [--title T] [--description D]` | Rename; an empty `--description` clears it. `changed: false` when nothing would change. |
| `amy muteset add SET WORD[,WORD…]` | Add words in one new version (a `#hashtag`, `npub`/`nprofile` or `note`/`nevent` is added as that hashtag, person or thread): `{d_tag, changed, added, refused: [{word, reason}], word_count, entry_count, based_on}`, `reason` one of `too_short`, `already_there`, `list_full`. Exits 0 when the set was edited or every word was refused: a refusal is the rules' answer, not an error. |
| `amy muteset remove SET WORD[,WORD…]` | Remove words, matched exactly as the set holds them, or the entry a `#hashtag`, `npub`/`nprofile` or `note`/`nevent` names (a reply names its thread, as in `add`): `{d_tag, changed, removed, missing, word_count, entry_count, based_on}`. |
| `amy muteset delete SET` | NIP-09 deletion request for your set: `{d_tag, address, deleted_event_id, still_subscribed}`. It only deletes; `still_subscribed` says you still subscribe to it. |
| `amy muteset subscriptions` | Your subscriptions in list order (public entries, then private ones decrypted): `{pubkey, event_id, count, applied_word_count, word_limit, subscriptions: [{address, naddr, curator, d_tag, relay_hint, private, title, word_count, raw_word_count, state, created_at}]}`. `state` is `applied`, `over_limit` (the set that would pass the limit and every one after it) or `unavailable` (not on the relays). |
| `amy muteset subscribe SET [--relay URL]` | Add a private entry, encrypted to yourself (`--relay` is the hint; an `naddr`'s relay otherwise): `{address, naddr, title, found, changed, based_on}`. Already subscribed is `changed: false`. |
| `amy muteset unsubscribe SET` | Remove every entry for the set, public or private: `{address, naddr, changed, based_on}`. |

Writes add `event_id`, `created_at`, `published_to` and `rejected_by`. Subscribing
and unsubscribing need your list's current version: when no relay answers and the
local store has none, nothing is signed and the verb fails with `no_relay_served`
(exit 1), so a list amy could not see is never replaced by a new one. The list is read
from the write relays of your own relay list (looked up first on a fresh machine), not
from the default relays amy falls back to: a default relay's "none" proves nothing.

### Cashu wallet (NIP-60 / NIP-61)

A NIP-60 ecash wallet + NIP-61 nutzaps, driven by the **same** shared
`commons` `CashuWalletOps` / `CashuWalletReader` the Android wallet runs — so
amy's on-relay events match the app's. NUT-13 counters persist in
`~/.amy/<account>/cashu.json`. `mint ping`/`info` are stateless (no account).

| Command | What it does |
|---|---|
| `amy cashu wallet create [--mint URL] [--mints a,b] [--privkey HEX] [--relay r1,r2]` | Publish a kind:17375 wallet + kind:10019 nutzap info. Advertises your NIP-65 inbox (read) relays for nutzaps unless `--relay` overrides. Asks your relays first and fails `exists` when you have a wallet: a second one would replace its key. |
| `amy cashu wallet edit [--add-mint a,b] [--remove-mint a,b] [--relay r1,r2]` | Change the mints or the nutzap relays, keeping the key. The last mint can't be removed, and a wallet that takes no nutzaps stays so. |
| `amy cashu wallet show [--sync]` | P2PK pubkey, mints, nutzap relays, balance, per-mint balances, ecash at mints the wallet doesn't list, proof/history/pending counts. `--sync` pulls from the relays first. |
| `amy cashu wallet export-key` | Decrypt and print the wallet's P2PK private key. |
| `amy cashu wallet stop-nutzaps` / `start-nutzaps [--relay r1,r2]` | Withdraw the nutzap advertisement (wallet and ecash stay) / advertise it again. |
| `amy cashu wallet rotate-key [--privkey HEX] --yes` | A new or imported P2PK key, same mints. Claims pending nutzaps first and changes nothing when one could not be claimed, or when ecash a mint issued to this wallet, in this or an earlier run (a claim, a token received, the change of a `send` or `move`), was not saved (`nutzaps_unredeemed`; the detail lists the sats at each mint): only the current key restores that, so it refuses until `maintenance restore` has run for the mint. Nor does it change anything when a relay you take nutzaps on did not answer (`nutzaps_unknown`, with `unanswered_relays`), or when no relay took the new wallet (`rejected`/`timeout`). `old_key_advertised`: the key changed but no relay took the kind:10019, so run `start-nutzaps`. |
| `amy cashu wallet destroy --yes` | Withdraw the nutzap advertisement and NIP-09 delete the wallet (leaves token events — the ecash still lives at the mint). Refused like `rotate-key` while ecash is not saved (`nutzaps_unredeemed`). |
| `amy cashu sync [--scrub]` | Page every NIP-60/61 event off the relays (your own from the outbox, nutzaps from your NIP-65 read and DM relays and the ones your kind:10019 names) into the local store, then report the balance and the proof/history counts. Every other `cashu` read projects the store and never touches the network, so this is what fills it — run it first on a machine that didn't create the wallet. `--scrub` then drops the proofs their mint calls spent. |
| `amy cashu balance [--mint URL] [--sync]` | Spendable balance from the local store (optionally one mint). `--sync` pages from the relays first. |
| `amy cashu history [--limit N] [--since TS] [--until TS] [--sync]` | The kind:7376 records, newest first: direction, amount, unit, token references, nutzap senders. |
| `amy cashu nutzaps [--pending] [--limit N] [--sync]` | Nutzaps received: sender, claimed amount, mint, zapped event, message, and whether they were redeemed. |
| `amy cashu mint ping URL` / `info URL` | Stateless `/v1/info` probe (name/pubkey/version) / full DTO. |
| `amy cashu mint list [--search TEXT] [--limit N]` | Mints announced or recommended on nostr (NIP-87), in the app's order: recommended by people you follow, then by most. |
| `amy cashu receive ln SATS [--mint URL]` | Request a mint quote; prints the bolt11 + kind:7374 quote. |
| `amy cashu receive quotes [--sync]` | Invoices not completed yet, with what their mint says of each. |
| `amy cashu receive complete QUOTE_ID [--wait SECS]` | Once the invoice is settled, mint proofs (kind:7375 + kind:7376); `pending` otherwise. `--wait` polls and exits 124 when it was not paid. A quote the mint no longer knows is dropped (`mint_quote_gone`). (`resume` is a deprecated alias.) |
| `amy cashu receive cancel QUOTE_ID [--force]` | Drop an invoice nobody paid. Refused when it was paid (`already_paid`), or when its mint can't be asked and there is no `--force`. |
| `amy cashu receive token TOKEN` | Redeem a `cashuB…` token into the wallet. |
| `amy cashu receive nutzap-sweep [--mint URL]` | Redeem inbound NIP-61 nutzaps locked to your wallet key. |
| `amy cashu send ln INVOICE [--mint URL] [--dry-run]` | Melt proofs to pay a bolt11, through the app's `CashuSpender`: the mint that covers the invoice with fee slack unless `--mint` names one, the mint's spend lock (and the account's `cashu.lock`, so concurrent amy runs never pick the same proofs), stale proofs scrubbed first, and a melt quote refused (`payment_failed`, nothing spent) unless it matches the invoice and its fee fits the slack. `--dry-run` prints the amount and the most it can cost. No answer from the mint is `payment_unconfirmed` (exit 124). |
| `amy cashu send token SATS [--mint URL] [--memo S] [--dry-run]` | Export a `cashuB…` token of SATS (scrubbed first, under the mint's spend lock). |
| `amy cashu send nutzap USER SATS [--zapped EVENT] [--message S] [--mint URL] [--dry-run]` | Send a P2PK-locked nutzap to USER (resolves their kind:10019) from the shared mint, by exact URL, where you hold the most, as the app picks; published to your relays and the ones their kind:10019 names. `--mint` pays from that mint or fails `no_mint` when it is not yours or the recipient does not accept it; it is never swapped for another. A `--zapped` event that can't be found fails before anything is spent. `paid_undelivered` (exit 1) means the sats are spent but no relay took the event: send the same one again with `amy notes broadcast NUTZAP_EVENT_ID`, never another nutzap. |
| `amy cashu move SATS --from MINT --to MINT [--dry-run]` | Move ecash between mints: a melt at one pays an invoice of the other. `move_unfinished` means the first paid and `receive complete` finishes it; never move it again. |
| `amy cashu token show TOKEN [--check]` | Mint, amount, memo and P2PK lock of a cashuA/cashuB; `--check` asks the mint whether it was spent. No account needed. |
| `amy cashu token redeem TOKEN [--to LUD16] [--dry-run]` | Melt a token to a lightning address (your profile's by default), without a wallet. |
| `amy cashu maintenance scrub [--mint URL]` | NUT-07 + NIP-09 prune of spent proofs. |
| `amy cashu maintenance restore MINT_URL\|--all` | NUT-09 restore unspent proofs from the wallet seed; `--all` asks every mint the wallet lists, holds ecash at or ever used here. A scan that missed nothing, with no payment still pending at the mint, settles the unsaved ecash that holds back `rotate-key` and `destroy`. |
| `amy cashu maintenance migrate-keysets [--mint URL]` | Consolidate proofs onto each mint's active keyset. |
| `amy cashu mint-rec show [--author NPUB]` / `add URL [--dtag X] [--review T]` / `remove EVENT_ID\|URL` | NIP-87 mint recommendations (kind:38000), keyed by the mint's announcement when one is found. |

The maintenance verbs exit 1 with `mint_unreachable` when a mint could not be asked; the error
still lists what the others did.

### Relay management — admin (NIP-86)

Signs a NIP-98 request with the active account and POSTs it to the relay's
HTTP endpoint. Reuses quartz's `Nip86Client` and the shared `Nip86Retriever`
(the same path Amethyst's relay-management screen runs).

| Command | What it does |
|---|---|
| `amy admin RELAY supported-methods` | List the NIP-86 methods the relay implements. |
| `amy admin RELAY ban-pubkey USER [--reason R]` / `unban-pubkey USER` / `list-banned-pubkeys` | Pubkey ban list. |
| `amy admin RELAY allow-pubkey USER [--reason R]` / `unallow-pubkey USER` / `list-allowed-pubkeys` | Pubkey allow list. |
| `amy admin RELAY ban-event ID [--reason R]` / `unban-event ID` / `list-banned-events` | Event ban list. `ban-event` also drops the id from the allow list; `unban-event` does not allow-list it. |
| `amy admin RELAY allow-event ID [--reason R]` / `unallow-event ID` / `list-allowed-events` / `list-needing-moderation` | Event allow list (approve an event: it also lifts any ban) and the moderation queue. |
| `amy admin RELAY create-role ID [--label L] [--description D] [--color HUE] [--order N]` / `edit-role ID …` / `delete-role ID` | NIP-43 member roles (kind 33534); `--color` is a hue 0–360. |
| `amy admin RELAY assign-role USER ROLE` / `unassign-role USER ROLE` | Give / take a role. |
| `amy admin RELAY create-claim [CODE]` / `delete-claim CODE` / `list-claims` | NIP-43 invite codes for kind 28934 join requests; without CODE a random one, printed as `claim`. The role and claim methods only exist on relays that run NIP-43 (geode: `[membership] enabled = true`, which then publishes the 13534 / 33534 events); elsewhere they fail with `method not supported`. |
| `amy admin RELAY allow-kind N` / `disallow-kind N` / `list-allowed-kinds` / `list-disallowed-kinds` | Kind allow / deny lists. |
| `amy admin RELAY block-ip IP [--reason R]` / `unblock-ip IP` / `list-blocked-ips` | IP block list. |
| `amy admin RELAY change-name S` / `change-description S` / `change-icon URL` | Relay metadata. |

### Run a relay — serve

| Command | What it does |
|---|---|
| `amy serve [--host H] [--port N] [--path P] [--db FILE] [--admin NPUBS] [--buzz [--members NPUBS]] [--state-file FILE] [--membership] [--auth\|--optional-auth] [--no-search] [--info FILE]` | Run a Nostr relay by embedding **geode** (the standalone Ktor relay on quartz's relay-server code). In-memory by default; `--db FILE` for SQLite. What NIP-86 admins change (bans, allow lists, name, roles, invite codes) is kept in `--state-file`, `FILE.state.json` with `--db`. `--membership` turns on NIP-43: only members write, and the relay signs its member list with a key kept beside the state file. The active account is always an admin, so `amy admin ws://host:port …` works against it. `--buzz` makes it a **private Buzz workspace relay** (`BuzzMembershipPolicy`): NIP-42 required, and only members (admins + `--members`) or NIP-OA-attested agents may read/write — so a team can self-host the agent channel on one JVM process instead of Block's Rust `buzz-relay` + Postgres/Redis/MinIO. Blocks until interrupted. |

### Identity

| Command | What it does |
|---|---|
| `amy --account NAME init [--nsec NSEC]` | Create or import a bare keypair. No relay traffic. |
| `amy --account NAME create [--name X]` | Full Amethyst-style bootstrap: keypair, default relays, kind:0, kind:3, the works. |
| `amy login KEY [--password X] [--replace]` | Import an existing identity (`nsec`/`ncryptsec`/mnemonic/`npub`/`nprofile`/hex/NIP-05), read by the app's own parser (`LoginKeyParser`); a bare 64-hex key is a pubkey (read-only) unless `--private`. KEY or the password may be `-` (stdin). An account that already exists is refused; `--replace` changes how that same npub signs (a read-only one gets its key or bunker). Another npub needs another `--account`. |
| `amy whoami` | Print the active account's name, npub, signer kind and whether it can sign. |
| `amy key export --password X [--out FILE]` / `--plain [--out FILE]` | The active account's secret key as an `ncryptsec1…`, or with `--plain` the bare `nsec1…`, which gives the whole account to whoever reads it. `--out` writes a 0600 file and prints no key. |
| `amy account rename OLD NEW` | Rename an account's directory; the `current` pin follows. |
| `amy alias [list]` / `set NAME USER` / `remove NAME` | Names for people, usable wherever a USER is asked for. |
| `amy nip05 verify USER [ID]` | Whether the domain confirms USER's NIP-05 (the profile's own, or ID). |
| `amy vanish request --relay URL[,URL]\|--everywhere [--reason T] [--before TS] --yes` | NIP-62: ask relays to delete all you published there. Without `--yes`, prints what it would send and exits 2. |
| `amy vanish list` / `amy vanish check [EVENT] [--relay URL] [--timeout SECS]` | Your vanish requests, and whether the relays still serve what one (the newest by default) asked them to delete. |
| `amy use NAME` / `--clear` / no-arg | Pin / clear / inspect the active account. |
| `amy status` | Who is signed in and what each account has saved. Per account: the profile name/NIP-05 amy holds locally, the npub, how it signs (local key — keychain/passphrase/plaintext — NIP-46 bunker, or read-only), and its local footprint: follows, NIP-65 relays (with the read/write split) and NIP-17 DM inbox, own events in the store, contacts, Marmot groups + messages, a Marmot key package, Concord communities, a Cashu wallet, DM sync cursor. Warns up front when **no account is selected** (a stale `current` pin, or several accounts and no pin) — the state that makes every other command fail — and reports the machine-level GrapeRank operator key. Whatever an account doesn't have is left out, so a fresh one is four lines. Built for the returning user: no keychain prompt, no network. (Event-store size and backend: `amy store stat`.) |
| `amy settings` / `get KEY` / `set KEY VALUE [--timeout SECS]` | The account's settings, the apps' `AccountSettings`: `client-tag on\|off` (NIP-89 tag on what the account signs), `relay-auth-policy always\|never\|custom` (NIP-42), `nip17 on\|off` (NIP-17 DMs; off refuses `dm send` with `nip17_off`), `pow-difficulty 0..40` and `pow-categories ID,ID…\|none` (NIP-13 mining of what the account sends, per category: `short_notes`, `comments`, `reports`, `long_form`, `voice`, `reposts`, `reactions`, `public_chat`, `gift_wraps`, `other_public`), `max-hashtags 0..100` (Home hides notes with more hashtags), all synced through the NIP-78 blob (`set` reads the newest one from the outbox, changes the key and publishes: `event_id`, `based_on`, `published_to`), and the amy-only `relay-auth-ask allow\|deny` (the answer to a NIP-42 question a custom policy leaves open). |
| `amy settings set …` (more synced keys) | Content: `sensitive-content show\|hide\|warn`, `warn-reports`, `report-threshold 1..100`, `filter-spam`, `hide-fast-replies 0..60`, `min-trust-score 0..100`, `hide-community-violations`. Relay login under `relay-auth-policy custom`: `relay-auth-trust-my-relays`, `-read-follows`, `-message-follows`, `-message-strangers`. Posting: `signature TEXT`, `zap-type public\|private\|anonymous\|nonzap`, `zap-amounts SATS,…`, `reactions A,B,…`. Uploads: `upload-server URL`, `upload-strip-location`, `upload-mirror`, `upload-optimize`. Languages: `translate-to CODE`, `dont-translate CODE,…\|none`. Feeds and views: `chat-feeds CODE,…\|all\|none`, `home-tabs CODE,…\|all\|none`, `relay-group-view` and `concord-view inline\|grouped`, `calls`, `captions`. Keys without values listed take `on\|off`. |
| `amy logoff [--yes] [--keep-events] [--offline]` | Log off an account: delete its key + backend secret, the whole `~/.amy/<account>/` directory (run-state, aliases, cashu counters, Marmot state), the `current` pin if it points here, and the account's events (authored + `#p`-addressed) in the shared store, except what another local account wrote (all of them stay when another local account is the same user). `--keep-events` leaves the shared cache alone. A device linked into a Marmot device group first signs out through the account's other devices (`device_group_signed_out`). A NIP-46 bunker account first sends its signer `logout` (bounded to 15 s, best effort; `signer_notified` in the output, `notify_signer` in the dry run); `--offline` skips it, and a transport key that needs a passphrase with no TTY skips it with a warning. Destructive and irreversible — requires `--yes`; without it, prints a dry run and exits 2. |

### Social

| Command | What it does |
|---|---|
| `amy notes post TEXT [composer flags] [--relay URL]` | Publish a short note built by the app composer's `NotePostBuilder`. Composer flags (all optional): `--cw REASON` (NIP-36), `--expire WHEN` (NIP-40; unix seconds or `30m`/`12h`/`7d`), `--geohash HASH`, `--zap-split USER[:WEIGHT],…`, `--zapraiser SATS`, `--subject TEXT`, `--emoji CODE=URL,…` (tagged when the text uses `:CODE:`), `--imeta 'URL k=v …'\|…` (tagged when the text carries the URL), `--poll-option TEXT\|TEXT…` (2+ options make a NIP-88 kind:1068 poll; `--poll-closes WHEN`, default one day; `--poll-multi`), `--pow BITS [--pow-timeout SECS]` (NIP-13, all cores, blocks while mining; exit 124 on timeout with nothing published; without it, the proof-of-work settings the app syncs apply), `--poll-zap [--poll-min N] [--poll-max N] [--poll-consensus PCT]` (kind:6969), `--notify USER,…` / `--no-notify`, `--attach FILE\|… [--alt TEXT\|…] [--server URL] [--keep-metadata]` (upload to your Blossom servers and add the URL and its `imeta`; the file's metadata is removed first, and a file that can't be cleaned is not sent). `:code:`s from your emoji packs are tagged. How it goes out, at most one: `--private [--to USER,…]` (gift-wrapped), `--anonymous` (a throwaway key, with no relay of yours in its hints; a poll takes its votes on the relays new accounts start with; a relay that asks for NIP-42 AUTH can still see your account), `--at WHEN` (parked, see `notes scheduled`), `--draft [--draft-tag TAG]`. `--json` echoes `tags` and `pow`, `pow_target`, `pow_millis`. |
| `amy notes feed [--author USER \| --following \| --hashtag TAG \| --global \| --relay URL \| --geohash HASH \| --list LIST \| --community ADDR \| --private] [--type T,…] [--limit N] [--since TS] [--until TS]` | Read recent notes (yours, one user's from their write relays, your follow set, or anyone's under a hashtag). `--type` picks kinds by the names of the app's Home settings; `--following` and the five selections after `--hashtag` (the app's Home under another choice of its top bar; LIST is a follow set, starter pack, interest set, …) otherwise read the types your Home settings enable. `--following` is the app's Home (commons `HomeFeedLoader`) over the account's All Follows (kind 3, follow sets, starter packs, followed hashtags, geohashes and communities, refreshed from your outbox first): each follow asked on their own write relays with Home's filters, followed hashtags on those relays, `notes` = Home's new threads (every kind Home shows), `conversations` = its replies, without what your mute and block lists, the words of your subscribed mute sets and the synced `max-hashtags` hide; `--hashtag` also drops hidden authors. `--private` lists the notes gift-wrapped to you; `notes show`, `thread`, `reply --private`, `react` and `interactions` and `notes delete` take their ids too (a deletion then goes out gift-wrapped as well). Each note carries the shared renderer's `author_name`, `reply_to`, `root`, `mentions`, `quotes`, `hashtags`, `media`. |
| `amy notes show EVENT [--raw] [--refresh]` | Render one event of any kind through the shared commons renderer: author (with cached/fetched profile), body split into spans (text, link, image, hashtag, user/event mention, payment tokens), reply/root refs, mentions, quotes, media, content warning, and kind-specific `details` (profile, follows, reaction, repost + verified embedded copy, zap, relay list, deletion, long-form). EVENT is a 64-hex id, `note1`, `nevent1` or `naddr1`; cache-first. `--raw` adds the signed event JSON. |
| `amy notes thread EVENT [--limit N]` | The whole conversation EVENT belongs to: the root plus every NIP-10 reply and NIP-22 comment, loaded, ordered and indented by the app's own thread code (`depth`, `parent_ids`, `is_focus`; `missing` counts referenced notes no relay returned) and rendered. Notes your mute and block lists hide keep their slot as `{event_id, hidden: true}` (no author or text), as the app draws a hidden card; `hidden` counts them. |
| `amy notes reply EVENT TEXT [composer flags]` | Reply, built by the app's composer: a NIP-10 kind:1 to a kind:1 (marked `root`/`reply`, authors and relay hints repaired from what amy has seen, every member of the thread `p`-tagged: the parent's `p`s and the author of each note up the chain), a NIP-22 kind:1111 comment to any other kind and to a top-level kind:1 posted from Amethyst; a reply to NIP-29 group content keeps the group's `h` tag. Takes `notes post`'s composer flags except the poll ones. |
| `amy notes quote EVENT [TEXT] [composer flags]` | NIP-18 quote post: kind:1 ending in `nostr:nevent…` (`naddr…` for addressable events) with a `q` tag and the quoted author's `p`; like the app, 90% of its zaps split to the quoted author unless `--zap-split` says otherwise. Takes `notes post`'s composer flags. |
| `amy notes fork EVENT TEXT [composer flags]` | Your version of someone's note, marked `fork`, with the zap split the app's fork composer starts from. |
| `amy notes comment SUBJECT TEXT [composer flags]` / `amy notes comments SUBJECT [--limit N]` | NIP-22 comments on something outside nostr: `'#hashtag'`, `geo:HASH`, a web address or another NIP-73 id; and reading them. |
| `amy notes message USER[,USER] TEXT [composer flags]` | A NIP-A4 public message (kind:24). |
| `amy notes scheduled list\|cancel ID\|publish-now ID\|run-due` | Posts parked with `--at`, signed and routed when written. amy has no daemon: run `run-due` from cron to send the ones whose time came. Several amy processes can add and send at once. |
| `amy notes interactions EVENT [--limit N]` | Who reacted, reposted, zapped (receipts checked), replied to and quoted one event. |
| `amy notes broadcast EVENT [--relay URL]` | Send an event again, as it is; private events are refused. |
| `amy notes unreact EVENT [--content …]` / `amy notes unrepost EVENT` | Take your reactions or reposts back (kind:5; a private reaction's goes gift-wrapped). |
| `amy notes react EVENT [--content +\|-\|EMOJI\|:CODE:] [--pow BITS]` | NIP-25 reaction (default `+`). As in the app, a reaction you already sent is not sent again (`already_reacted`), and one to a private note or NIP-17 group message is gift-wrapped to its participants (`private: true`). |
| `amy notes repost EVENT [--pow BITS]` | NIP-18 repost: kind:6 for a kind:1, kind:16 for anything else; skipped (`already_reposted`) when you reposted it in the last 5 minutes, as in the app. |
| `amy delete EVENT…` (also `notes delete`) | NIP-09 deletion requests for your own events, any kind; sent to your outbox, every relay a target was seen on, and everywhere the target was routed when published (e.g. the inboxes a reply notified), the routing the app's delete uses. NIP-29 group content gets its own kind:5 per group, carrying the group's `h` tag and sent only to the group's host (pass `--relay HOST` when amy hasn't seen the host). Refuses events signed by someone else (`forbidden`). Over 200 targets are split into several kind:5s; all are published, and if only some are refused it exits 1 with `partial` and the per-event results. The interaction verbs and `delete` exit 1 with `read_only` up front on an npub-only account. |
| `amy notifications [--type reply,mention,reaction,repost,zap,…\|all] [--from USER] [--limit N] [--since TS] [--until TS]` | What others did that involves you, newest first, each with a `type` and the actor in `from` (the zapper for zaps). Zap receipts are checked as the app checks them (NIP-57 Appendix F, against your LNURL provider's `nostrPubkey`): a forged one is dropped, and `verified` says whether the provider vouched for the rest. Reactions and reposts count only when they target your own note. What your mute and block lists hide is left out. `--type` also takes `highlight`, `badge`, `article`, `picture`, `video`, `voice`, `message`, `poll`, `live`, `calendar`, `chess` and `git`; `all` reads everything. DMs are `amy dm list`. |
| `amy draft save TEXT [--tag TAG] [composer flags]` / `edit TAG [TEXT] [composer flags]` / `list` / `show TAG` / `publish TAG [--at WHEN]` / `delete TAG…\|--all --yes` | Your private NIP-37 drafts of any kind (the app's Drafts screen), on your private storage relays (kind:10013). A draft of NIP-29 group content needs `publish TAG --relay HOST`, so it never reaches another relay. `publish` sends one as it is, private or anonymous when it was drafted so, and removes the draft; `edit` keeps what the draft answers and the flags not given. |
| `amy ots stamp EVENT` / `list` / `upgrade` / `verify EVENT` | NIP-03 OpenTimestamps: commit an event's id through the public calendars, publish the kind:1040 once a block holds it (`upgrade`, hours later), and check when an event existed. Private events are refused. |
| `amy profile show [USER]` | Print kind:0 metadata. USER accepts npub/nprofile/hex/NIP-05; defaults to self. |
| `amy profile identities [USER]` | The NIP-39 linked accounts and whether each proof holds. |
| `amy profile edit --name … --about … --picture URL [--picture-meta 'dim=WxH m=…'] [--keep-metadata] [--github PROOF_URL] …` | The profile screen's edit (a local `--picture`/`--banner` file is uploaded without its metadata): patches your newest kind:0 (NIP-68 picture/banner metadata as `imeta`) and puts the NIP-39 identity proofs in kind:10011, both sent everywhere you are known. |
| `amy follow USER…` / `amy unfollow USER…` | Add/remove people from your kind:3 contact list, in one new version (fetches the freshest list first): `{changed, targets, changed_targets, unchanged_targets, follow_count, based_on}`. |
| `amy follow list [USER]` | Whom you (or USER) follow: `{pubkey, count, follows: [{pubkey, npub, relay, petname}]}`. |
| `amy follow quiet [--since DAYS]` | Your follows who signed nothing for that long (default six months), quietest first, with `last_event_at`; someone whose relays did not answer is under `unreachable`, never quiet. |
| `amy follow\|unfollow hashtag TAG…` / `geohash CELL…`, `amy follow hashtags\|geohashes [USER]` | Followed hashtags (kind:10015) and places (kind:10081), kept private as in the app unless `--public`. |
| `amy feed list\|show\|create\|edit\|delete …` | Your custom feeds (synced settings, the apps' Home menu): `amy feed create NAME --hashtag T,T --author USER --relay URL --kind N --exclude-author USER --exclude-word W --emoji E`. `edit` replaces only the filters you name. Reading one as a feed is not here yet. |
| `amy nickname set USER [NAME] [--summary TEXT]` / `show USER` / `clear USER` / `list` | A private name and note about someone, in your own encrypted kind:30382 card. What `set` does not name stays; an empty value clears it. |
| `amy graperank [OBSERVER] [--offline] [--min-rank N]` | Crawl + score: compute GrapeRank web-of-trust scores (0..1) over the follow/mute/report graph, then persist the result. Exhaustively crawls each user's kind:10002 outbox for their latest kind:3/10000/1984 until every discovered user is checked (no user cap), dropping reports the author retracted via NIP-09. **Every score run persists its result locally**: the cards (rank cutoff `--min-rank`, default 2) are reconciled into the shared store as NIP-85 kind:30382 cards signed by a per-observer **service key** — each carries `rank`, `followers` (trusted-follower count, cutoff `--followers-threshold`, default 0.02) and `hops` (follow distance from the observer); changed cards re-signed, unchanged skipped (no event-id churn), dropped targets retracted (kind:5). `--offline` skips the crawl. |
| `amy graperank crawl [OBSERVER] [--max-hops N] [--no-preconnect]` | Pipeline stage 1 — network only: crawl the follow/mute/report graph (kind 3/10000/1984/10002) into the local store, no scoring. Idempotent and cumulative: run it a few times to load everything, then `score`. |
| `amy graperank followers [OBSERVER] [--relay URL[,URL…]]` | The **reverse** crawl: find every user who *follows* the observer by asking as many relays as possible for kind:3 lists that `#p`-tag them (paged past each relay's cap). The outbox model can't find followers — you don't know one exists until you've seen their list — so this casts a wide net over the whole relay universe (reachability-cache live set + every kind:10002/30166 relay in the store + index/aggregator relays), skipping proven-dead relays. Persists each follower's list, enriching the graph a later `score` builds. Idempotent and cumulative. |
| `amy graperank score [OBSERVER]` | Pipeline stage 2 — local only: score from the store and persist the cards (identical to bare `--offline`; same scoring flags). No network, so re-run with different `--rigor`/`--attenuation`/`--min-rank` without re-crawling. |
| `amy graperank publish [OBSERVER] [--relay URL[,URL…]]` | Pipeline stage 3 — transport only: make the operator relay(s) converge to the locally persisted card set — one NIP-77 up-only reconcile per relay over the service key's kind:30382 + kind:5 (nothing is re-scored or re-signed; a relay that can't reconcile gets the full set published instead). Also refreshes the observer's kind:10040 pointer when we hold their key. |
| `amy graperank rank USER [--provider PUBKEY] [--refresh]` | The consumer side: read the kind:30382 cards about USER — one rank per provider, newest card each, with every number on it under `metrics`. Local store first; `--refresh` (or a miss) drains the operator relays, the relays your kind:10040 declares, and the bootstrap set. |
| `amy graperank refresh [--down] [--up]` | Refresh every locally-known author's WoT record kinds (0/3/10002/1984) from their own outbox: one NIP-77 negentropy reconcile per write relay scoped to its authors, so the next `score` runs on current data without a full re-crawl. (`update` is the pre-rename alias.) |
| `amy graperank status` | Read-only local inventory, no network, no signing: WoT record counts in the store (the "do I need to crawl again?" answer), reachability-cache size + age, operator/service-key state, and the persisted card + retraction counts per observer. |
| `amy graperank operator [status \| relay <url>… \| keys]` | Manage the machine's operator keys (independent of any account, under `~/.amy/operator/`). `relay` sets where `publish` sends cards + retractions; `status` shows the master pubkey and relays; `keys` lists the observer → service-pubkey map (`providers` is the pre-rename alias). |
| `amy graperank register [PROVIDER] [--service KIND:TAG] [--relay URL]` | Declare a NIP-85 provider in your kind:10040 so clients can discover it (default: self as the `30382:rank` provider). It is added after the ones you have, and clients use the first: `rank_provider_in_force` says which that is, and `amy trust provider set` replaces it. |
| `amy graperank unregister PROVIDER [--service KIND:TAG] [--relay URL]` | The inverse of `register`: remove matching entries (public + private) from your kind:10040 and re-publish it. `--service`/`--relay` narrow the match; without them every entry for that provider key is dropped. |
| `amy graperank providers [USER]` | List a user's declared NIP-85 trusted providers (public + your own private entries). |
| `amy trust sync [--update\|--full\|--redownload] [--observer USER] [--min-score N] [--timeout SECS]` | The consumer side of NIP-85, as the apps keep it: download your `30382:rank` provider's cards into a local index (`~/.amy/<account>/wot/`, the apps' file format), checking every signature. Without a flag it runs whatever is due: the first download, a small update, or the weekly NIP-77 full check. `--observer` syncs another user's network, read-only. `--min-score` is 0..100 (default: your account's own minimum score, 5 unless you changed it). With no kind:10040 of your own it syncs the view the apps show everyone without one (`house_default: true`). `--timeout` bounds the kind:10040 lookup, not the download. Progress on stderr; `entries`, `passing`, `received`, `invalid`, `elapsed_ms` on stdout. `undecryptable` when the private part of your list cannot be read. |
| `amy trust status [--observer USER] [--min-score N]` | The local index with no network: provider, entries, how many pass the minimum score, last update and full check, what is due (`due`: `update`, `full_check`, `download` or null), file sizes, load time. |
| `amy trust check USER… [--observer USER] [--min-score N] [--timeout SECS]` | Known or stranger, and why (`self`, `follow`, `trusted`, `below_min_score`, `not_in_network`, `no_network`): the rule behind the DM tabs, Curated notifications and collapsed replies, plus rank, followers and hops. |
| `amy trust setup brainstorm [--private] [--timeout SECS]` | Brainstorm's guided sign-up (challenge login, score request), then publishes the kind:10040 rows Brainstorm serves you with (`rows`: rank, followers, hops, …), replacing rows of the same names and keeping every other entry. `provider` is the service key, `onboarding` the provider id. Refuses (`timeout`) when no relay answers for your current list, rather than overwrite it. Your profile, follows, mutes and relay list go to Brainstorm's relays first (`graph_events_shared`), since it scores from them. Any other provider: `amy trust provider set`. |
| `amy trust provider set KEY --relay URL [--service T[,T]] [--private]` / `amy trust remove --yes` | Use any NIP-85 provider in place of the current one (`replaced`), or none. With no list of your own, `remove` publishes an empty one, which turns the default view off on every device. |
| `amy trust copy USER [--private] [--timeout SECS]` | Copies USER's public kind:10040 rows into yours (same-name rows and the old score provider replaced), so the network shows as USER sees it. `amy trust copy _@brainstorm.world` is Brainstorm's default view. |
| `amy fof get USER` | Follows-of-follows social proof: how many accounts you follow also follow USER. Single-hop, cheap — **not** the computed web of trust (that's `graperank`). Read from the local store; run `fof sync` first to freshen it. |
| `amy fof list [--threshold N] [--limit N]` | Rank accounts by that social-proof score — who's most-followed inside your network (discovery). Defaults: `--threshold 1`, `--limit 50`. |
| `amy fof sync [--timeout SECS]` | Pull your follows' latest kind:3 from the index relays so the next `get`/`list` is current. (`amy wot …` remains as a deprecation alias for all three.) |

#### GrapeRank scores are persisted locally, then published (NIP-85)

Ranks are signed as kind:30382 cards, but **not** under your account key. A
machine holds one **operator master** seed (`~/.amy/operator/`, stored via the
same `--secret-backend` as accounts, independent of any account). From it a
distinct, deterministic **service key** is derived per observer:

```
serviceKey(observer) = sha256(masterPriv ‖ "graperank-provider:" ‖ observerHex)
```

Because kind:30382 is addressable (`pubkey + d-tag`), the stable per-observer key
means re-signing **replaces** a target's card instead of orphaning it — and
losing everything but the master seed still re-derives every key.

**Every score run persists its cards.** After scoring, Amy reconciles the result
into the local store: new or changed cards (rank ≥ `--min-rank`, default 2) are
signed; unchanged cards are skipped (no new event id); and any card whose target
dropped out of the graph or fell below the cutoff is **retracted** with a kind:5
(the store applies it; the tombstone is kept). Each card carries three public
tags: `rank` (`round(score*100)`), `followers` — the number of the target's
followers whose own score clears `--followers-threshold` (default 0.02, matching
Brainstorm's trusted-follower cutoff) — and `hops`, the shortest follow-graph
distance from the observer (1 = a direct follow). A change to *any* of the three
re-signs the card. The local store is the source of truth — `graperank rank USER`
reads it offline, and `graperank publish` mirrors it out:

```bash
amy graperank operator relay wss://relay.example.com   # where all cards live
amy graperank <observer>                               # crawl + score + persist cards locally
amy graperank publish <observer>                       # make the operator relay match the local set
```

`publish` never re-scores or re-signs: it runs one NIP-77 up-only reconcile per
relay over the service key's kind:30382 + kind:5, so the relay converges to the
local card set (deletions included, lost cards restored); a relay that can't
negentropy-reconcile gets the full set published event-by-event instead. When
the observer is your own account (we hold the key), `publish` also writes their
kind:10040 pointing `30382:rank → serviceKey @ operator relay` to their outbox,
so clients can find the cards. For a third-party observer, `graperank operator
keys` prints the `observer → service-pubkey` mapping to wire their
kind:10040 out-of-band.

### Direct messages (NIP-17)

| Command | What it does |
|---|---|
| `amy dm send RECIPIENT[,RECIPIENT…] TEXT [--subject S] [--cw REASON] [--expire WHEN] [--pow BITS] [--geohash HASH] [--zapraiser SATS] [--zap-split USER[:W],…] [--emoji CODE=URL,…] [--strict]` | Gift-wrap a kind:14 to RECIPIENT (several make a group room), built and routed as the app's DM composer does: kind:10050, else the NIP-65 inbox or where they were seen. Refused (`nip17_off`) while the account's `nip17` setting is off; each wrap is mined at the account's PoW difficulty when `gift_wraps` is on (`--pow BITS` overrides, `--pow 0` sends unmined). `--strict`: kind:10050 only (`--allow-fallback`, the old opt-in, is now the default and still accepted). |
| `amy dm send [RECIPIENT…] TEXT --reply-to EVENT_ID [--timeout SECS]` | Reply in the room of a DM in your inbox (searched for up to `--timeout`, default 8 s). Recipients may be left out; any given must be in that room, or the command fails with `bad_args` rather than leave them out. |
| `amy dm react EVENT_ID EMOJI [--remove] [--strict]` | React (kind:7) to a DM in your inbox, wrapped to its room; `:shortcode:` takes one of your emoji packs. `--remove` takes it back. |
| `amy dm delete EVENT_ID [--strict]` | Delete one of your DMs or DM reactions as the app does: a kind:5 gift-wrapped to everyone the DM went to. |
| `amy dm send-file RECIPIENT[,…] --file PATH [--server URL] [--alt TEXT] [--cw REASON] [--keep-metadata] [--unencrypted]` | Encrypt a local file (metadata stripped unless `--keep-metadata`), upload to `--server` (default: the first of your kind:10063 list), publish the chat's kind:15 (alt, content warning, blurhash, thumbhash) to every recipient. Whether it can be sent (NIP-17 on, a relay for everyone) is checked before the upload. |
| `amy dm send-file RECIPIENT[,…] URL --key HEX --nonce HEX` | Reference-mode: file already uploaded; just publish the kind:15. |
| `amy dm list [USER] [--room R[,R…]] [--type text\|file\|reaction\|nip04] [--since WHEN] [--until WHEN] [--search TEXT] [--limit N] [--nip04]` | Decrypted messages, oldest first, the newest 50 unless `--limit` says otherwise. USER (or `--peer`) is every room that person is in; `--room` is that one only. Dates are the messages' own: unix seconds, or `7d` ago. Deleted and expired DMs are left out, as in the app. `--nip04` adds legacy kind:4 DMs. `stale: true` when no relay answered and the rows come from this machine. |
| `amy dm rooms [--known\|--requests] [--unread] [--limit N] [--nip04]` | Your conversations: members, subject, last message, `known` (the app's Known tab; the rest are requests), pinned, unread. |
| `amy dm show EVENT_ID` | One message, its raw event and its reactions. |
| `amy dm watch [USER] [--room R[,R…]] [--type T] [--timeout SECS]` | Print each message as it arrives, one JSON object per line. |
| `amy dm await [USER] [--match TEXT] [--from USER] [--type T] [--new] [--timeout SECS]` | Block until one arrives (exit 124 on timeout). `--new`, implied without `--match`, ignores what had already arrived. |
| `amy dm get-file EVENT_ID --out PATH` | Download a kind:15 file, check its hash and decrypt it. |
| `amy dm rename R[,R…] SUBJECT [--message TEXT]` | Name a group room: a message that carries the new subject. |
| `amy dm pin R[,R…] [on\|off]` | Pin a room, on every device. |
| `amy dm mark-read R[,R…]\|--all\|--known\|--requests` | Move the read marker, on this machine only. |
| `amy dm draft save R[,R…] TEXT [--tag TAG]` / `list` / `delete TAG` | Encrypted NIP-37 drafts, the ones the app shows in that room. |

### Groups (Marmot / MLS)

amy runs the post-quantum MLS ciphersuite `0x0020` (ML-KEM-768+X25519, ChaCha20-Poly1305,
SHA-384, ML-DSA-44) beside the classical `0x0001` by default, as the app does: a KeyPackage of each,
the `0x0020` one in its derived slot, both listed in its leaves, and device groups linked on
`0x0020` (`cli/tests/marmot/tests-pq-suite.sh`). `AMY_MARMOT_CIPHERSUITES` overrides the list;
`AMY_MARMOT_CIPHERSUITES=0x0001` plays a client without the post-quantum suite. `group create`
founds where the app does (`MarmotCiphersuites.foundingForNewChat`): a chat founded alone (or with
disappearing messages) on `0x0001`, so a classical-only invitee can still join; one founded with
linked devices that all run `0x0020` on `0x0020`. `--ciphersuite` overrides it for a test.

amy's Marmot choices are the app's own commons functions, not copies: KeyPackages go to
`MarmotKeyPackageRelays.choose` (NIP-65 write set, plus the kind:10013/10088 relays and any legacy
kind:10051, the app's defaults without a kind:10002), what is published and replaced is
`MarmotKeyPackageUpkeep`, a Welcome goes where `MarmotWelcomeRelays` says (the NIP-17 gift-wrap
route, our outbox and their DM inbox; no public default set for someone who advertised nothing),
and custom emoji in a message are attached encrypted by `MarmotCustomEmojiAttacher` (the account's
packs, uploaded to its first kind:10063 Blossom server). The group commit is published by the
manager once (publish-before-apply); `group add` sends only the Welcomes after it. Catch-up is
marmot-kmp's one-shot `MarmotSyncPolicy`, a drain per command; the app catches up through its live
subscriptions. Both feed the same `MarmotManager` ingest with the same 2-day gift-wrap lookback, and
a consumed KeyPackage is replaced on the same relays.

| Command | What it does |
|---|---|
| `amy marmot key-package publish` | Publish a fresh KeyPackage so others can invite you; also one per extra ciphersuite (`0x0020` by default, see above) in its derived slot (`ciphersuite_key_packages`). |
| `amy marmot key-package status` | Which device your invites go to: this one, another one, or none (nothing published). |
| `amy marmot key-package check NPUB [--ciphersuite 0x0020]` | Look up someone else's KeyPackage on relays (`0x0001` unless `--ciphersuite`); shows its `ciphersuite`, `slot` and the `leaf_ciphersuites` its leaf lists. |
| `amy marmot group create [--name X] [--description T] [--image FILE [--server URL]] [--media] [--invite NPUB[,NPUB]] [--ciphersuite 0x0020]` | New group with you as sole admin, on the suite the app would found it on (above) unless `--ciphersuite` names one this run runs. `--media` commits a media policy naming your Blossom servers; `--invite` adds people in the same run. |
| `amy marmot group list [--known\|--requests] [--unread]` | Groups you're a member of, with unread counts, the last message and this chat's settings. `--requests` are chats none of whose admins you follow. |
| `amy marmot group read GID\|--all` | Mark read, here and on your linked devices. |
| `amy marmot group pin / mute / archive GID [on\|off]` | This chat's settings, synced to your linked devices. |
| `amy marmot group show GID` | Members, admins, epoch, metadata. |
| `amy marmot group add GID NPUB [NPUB…]` | Fetch KeyPackages and invite: one commit (published by the manager; `commit_published`), then each device's Welcome to `welcome_targets`. |
| `amy marmot group rename GID NAME` | Commit a metadata change. |
| `amy marmot group set-description GID TEXT` | Commit a new group description; the name stays. `describe` is an alias. |
| `amy marmot group promote / demote / remove GID NPUB` | Admin verbs. |
| `amy marmot group set-retention GID SECS` | Disappearing messages, in seconds (`0` disables). Not retroactive: each message keeps the expiry pinned from the epoch that delivered it. |
| `amy marmot group leave GID` | Self-remove. |
| `amy marmot devices enable \| disable` | The device-group switch (off by default): this account's devices link into a hidden device group and are added to each other's chats. |
| `amy marmot devices list` | This account's linked devices (`this_slot`, `devices[]`, any link in progress, `remaining_chats`, `sign_ins`). |
| `amy marmot devices link --new \| --existing [--confirm yes\|no\|stdin] [--code-file PATH] [--label L] [--timeout SECS] [--settle SECS]` | Link with the seven-emoji comparison (`features/device-pairing.md`), as the new device or the one approving it. Prints the code on stderr (and to `--code-file` as JSON); `--confirm stdin` reads `yes`/`no` once the user compared. Pairing secrets live only in this run. |
| `amy marmot devices sync [--timeout SECS]` | One pass: own pairing gift wraps, the group catch-up and the device-group duties (heartbeat, private KeyPackages, adding siblings to chats). |
| `amy marmot devices remove SLOT` | Remove a linked device from the device group and its leaves from every chat; deletes its KeyPackage slot. |
| `amy marmot devices clear-work --yes` | When `list` shows `work_unreadable` (the device group's work record cannot be read), start that work over: the histories this device still owes its siblings and the deliveries it keeps are dropped. |
| `amy marmot group reset GID --yes` | The app's "reset this chat" for a group this device fell out of sync with: drop the local copy (nothing is published to the group), keep a KeyPackage out and wait for an admin's re-invite. Without `--yes`, a dry run (exit 2). |
| `amy marmot group disband GID --yes` | End the group for every member. Terminal and irreversible — a replacement conversation is a new group with a new id — so `--yes` is required. |
| `amy marmot message send GID TEXT` | Publish a kind:9 inner event into the group, as the app's composer builds it: `@npub…` become `nostr:` links with a `p`, and each `:shortcode:` of your emoji packs is attached encrypted (`emoji_not_attached` when one could not be). `reply` and `edit` do the same. |
| `amy marmot message list GID [--limit N] [--since T] [--before T] [--author USER] [--kind N[,N]]` | Decrypted inner events, oldest first. Default `--limit 50`. Each row carries `edited`, `deleted` and the pinned `expires_at`. |
| `amy marmot message show GID EVENT_ID` | One message with its edits, reactions, replies, reports and poll results. |
| `amy marmot message watch GID\|--all [--kind N[,N]] [--messages] [--timeout SECS]` | Print each new event as it arrives, one JSON object per line. Other amy commands of the same account can run meanwhile; a group this device falls out of sync with is reported on stderr. |
| `amy marmot message react GID EVENT_ID EMOJI` / `unreact GID EVENT_ID [EMOJI]` | Publish a kind:7 reaction (a `:shortcode:` of your emoji packs goes as an encrypted picture), or take yours back. Kept on this device only once a relay took it, so a failed one can simply be run again. |
| `amy marmot message delete GID EVENT_ID …` | Publish a kind:5 deletion. |
| `amy marmot message withdraw GID POLL_ID` | Take back your vote; refused (`poll_closed`) once the poll has closed. |
| `amy marmot message poll-results GID POLL_ID` | The counted votes, per option and per voter. |
| `amy marmot media enable GID` | Commit a media policy naming your own Blossom servers, which attachments need. |
| `amy marmot media send GID FILE [--caption T] [--server URL] [--keep-metadata]` | Encrypt, upload and post a file, its metadata removed unless `--keep-metadata`, as in the app. |

### Relay groups (NIP-29)

Relay-based groups (à la Armada / relay29). A group lives on one host relay,
addressed by `(relay, group id)`; every read and write is pinned there. Distinct
from Marmot/MLS above — these are the NIP-29 groups Amethyst's "Relay Groups"
screen speaks.

| Command | What it does |
|---|---|
| `amy relaygroup list` | Your joined groups, from your kind:10009 list (public + private); `up_to_date` is false when no relay answered and the stored copy is shown. |
| `amy relaygroup list add\|remove RELAY GID` | Put a group on that list or take it off, with no join (9021) or leave (9022): the app's "Add to / Remove from Messages". |
| `amy relaygroup browse RELAY` / `tree RELAY` | Every group a relay hosts (its 39000-39002 directory), with member count and whether you joined; `tree` nests them as subgroups. |
| `amy relaygroup discover [--relay R,R] [--hashtag T,T] [--geohash G,G] [--following]` | Groups across relays (default: yours and your groups'), by topic, place, or the people you follow in them. |
| `amy relaygroup info RELAY GID` | A group's metadata (`banner`, `hidden`, `restricted`, `archived`, `parent`, `children`, `topics`, `geohash`, `livekit`, …), `naddr`, admin/member roster, and your own `my_membership`, `can_post` and `listed`. On Buzz also `channel_type`, `join_role`, `admin_adds`, `labels`, a group's `handle` and `mentionable`, the `membership_authority` its 39000 names (NIP-MA; on a relay advertising `buzz-membership-authority`, `members` is then that key's well-formed 39002, not the relay's), and the `guests` and `writers` of its 39002. |
| `amy relaygroup create RELAY --name X [--about A] [--picture URL] [--banner URL] [--parent GID] [--private] [--closed] [--hidden] [--restricted] [--topics T,T] [--geohash G] [--forum\|--group] [--admin-adds] [--handle H] [--mentionable]` | Create a group (publishes 9007 + 9002, built as the app builds them); prints the new `group_id`. `--parent` nests it under a subgroup-capable relay's group. On a Buzz relay (its NIP-11 `software` is Buzz) the id is a UUID, the 9007 carries the name, visibility and channel type (`--forum`; `--group` for a Buzz group, a list of people that takes no posts, on relays advertising `buzz-groups`; else stream), and `--admin-adds` turns on admin-only adds (only owners and admins add people; relays advertising `buzz-admin-adds`). A group has admin-only adds on unless an edit turns them off; `--handle` sets the `@handle` people mention it by (else the relay derives one from the name) and `--mentionable` lets them (buzz #10472). A refused 9007 exits `rejected` with the relay's reason. |
| `amy relaygroup join RELAY GID [--code CODE]` | Request to join (9021) and add it to your kind:10009 list. `pending` is true when the relay stored it for the channel's membership authority to decide (NIP-MA's `pending:` OK); the same field is on `leave`, `put-user` and `remove-user`. |
| `amy relaygroup join naddr1…[?invite=CODE]` | Same, from NIP-29's shareable group identifier; the `?invite=` suffix becomes the join `code`. |
| `amy relaygroup leave RELAY GID` | Leave (9022) and drop it from your kind:10009 list. |
| `amy relaygroup share RELAY GID` | The group's `naddr` and the `nostr:` link others join from. |
| `amy relaygroup await message RELAY GID [--match TEXT]` / `await member RELAY GID [USER]` / `await metadata RELAY GID [--name N]` | Wait (`--timeout`, default 30 s; exit 124) for a message, for someone (default you) to be in the roster, or for the metadata to change. With `--match` a message already there counts. |
| `amy relaygroup message RELAY GID TEXT [--reply-to ID] [--cw REASON] [--expiration TS] [--imeta 'URL k=v'\|…] [--pow BITS [--pow-timeout SECS]] [--timeout S]` | Post a chat message as the app's composer does (`tagChannelMessage` + `channelMessageTemplate`): kind 9 with `h`, `previous` refs to the group's recent messages (read from the host), `p` for everyone cited, `q` for cited notes and the reply target, your selected packs' custom emoji; on a Buzz relay, Buzz's own kind 9. Prints the signed `tags` and `pow`; mined at the account's PoW difficulty when `public_chat` is on (`--pow` overrides, `0` for none). |
| `amy relaygroup messages RELAY GID [--limit N] [--until TS] [--timeout S]` | The group's newest messages, oldest first, read with the app's open-chat filters (timeline + `#h` deletions/reactions) into the app's channel model, paged past a relay's per-REQ cap; deleted ones are left out; each row has `author_name`, `media`, `mentions` and reaction counts (default `--limit 50`). Works without an account. |
| `amy relaygroup thread RELAY GID TEXT --title T [--cw REASON] [--expiration TS] [--geohash G] [--imeta 'URL k=v'\|…]` | Start a forum thread (kind:11) as the app's Threads tab does. Answer it with `amy notes reply EVENT TEXT --relay RELAY`. |
| `amy relaygroup threads RELAY GID [--limit N] [--until TS]` | The group's threads, newest first, with `title`, `reply_count` and reactions. |
| `amy relaygroup delete-event RELAY GID ID[,ID…]` | Remove messages (9005, moderator or the author; `relayGroupDeleteEventsTemplate`, as the app's moderation menu). |
| `amy relaygroup delete RELAY GID` | Delete the group for everyone (9008, owner/admin; `relayGroupDeleteTemplate`), then drop it from your kind:10009 list and remember the deletion on this device (`RelayGroupDeletions`), as the app does. |
| `amy relaygroup edit RELAY GID [--name X] [--about A] [--picture URL] [--banner URL] [--parent GID\|--root] [--private\|--public] [--closed\|--open] [--hidden\|--visible] [--restricted\|--unrestricted] [--topics T,T] [--geohash G] [--children GID,GID] [--admin-adds true\|false] [--unlisted true\|false] [--handle H] [--mentionable true\|false]` | Edit metadata (9002, admin only). Reads the current 39000 (only the relay's own; without one nothing is sent) and changes only what you pass: picture, banner, subgroup links, other flags and unknown tags are carried over. `--admin-adds` (Buzz only) turns admin-only adds on or off, a group's included; `--handle` and `--mentionable` change a group's mention settings. |
| `amy relaygroup invite RELAY GID [--code CODE]` | The `naddr` and `link` to invite with. A closed group (or `--code`) also mints a code (9009, moderator), carried by the link as `?invite=`. |
| `amy relaygroup put-user RELAY GID USER[,USER…] [--role admin\|moderator] [--buzz-role owner\|admin\|member\|guest\|bot\|writer]` | Add or promote users (9000, moderator). `writer` is Buzz's write-only role (posts, never reads). On Buzz, only `--buzz-role` sets a role (sent as the `role` tag with a bare `p`, since Buzz reads `p[2]` first and refuses NIP-29 roles there); without it an existing member keeps theirs. |
| `amy relaygroup remove-user RELAY GID USER[,USER…]` | Kick users (9001, moderator). |
| `amy relaygroup requests RELAY GID` | Join requests (9021) nobody answered yet: author, reason, code. `put-user` lets them in. |
| `amy relaygroup log RELAY GID [--limit N]` / `participants RELAY GID` | The moderation events (9000-9010); who the relay says is in the audio room (39004). |
| `amy relaygroup archive\|unarchive RELAY GID` | Buzz only: hide a channel, or bring it back. |
| `amy relaygroup moved [RELAY GID]` | The other relays where the group's admins or your follows list it now (`looks_like_move`), for one group or all of yours. `admins_known` is false when the relay neither answered nor says which key signs its admin lists: then only your follows count. |
| `amy relaygroup move RELAY GID NEW_RELAY [--force]` | Swap the relay in your kind:10009 list; refused when the new relay shows no such group, unless `--force`. |
| `amy relaygroup pin RELAY GID REF` / `unpin …` | Add/remove a pin (9010, moderator). REF is a note1/nevent1/hex id (`e`) or naddr1/`kind:pubkey:d` (`a`); the rest of the current 39005 list (signed by the relay's NIP-11 `self`) is kept; if that list cannot be read the command aborts (`timeout` → 124, `fetch_failed`/`no_relay_key` → 1) rather than overwrite it. |
| `amy relaygroup pin` / `unpin` on Buzz | Buzz pins are NIP-PM: one 40010 pin / 40011 unpin command naming the message (by id; no `a` pins), allowed to anyone who may post in the channel. The relay rewrites its relay-signed 30623 list, read back into `pins`. |
| `amy relaygroup pins RELAY GID [--timeout S]` | The pinned messages in display order: the 39005 (NIP-29, `#d`) or Buzz's 30623 (`#h`), only when signed by the relay's NIP-11 `self`; a relay with no `self` answers `verified: false` (any author's newest list). |

### Buzz workspaces (block/buzz — NIP-29 dialect)

[`block/buzz`](https://github.com/block/buzz) workspaces are NIP-29 groups on a Buzz
relay, so create/join/leave still use `amy relaygroup`. These verbs cover the Buzz-native
surface: the Buzz channel message (kind:9), the owner-attestation primitive (NIP-OA), and the
agent console (turn-metric aggregation + personas), all driving the same `quartz` models
and `commons` aggregator the app uses.

| Command | What it does |
| --- | --- |
| `amy buzz join URL [--accept-policy]` | Redeem a workspace invite link (HTTP claim, NIP-98). Also remembers the workspace (`workspaces`) and shares your profile with it (`profile_shared`), as the app does. |
| `amy buzz invite RELAY [--ttl SECS] [--max-uses N]` | Mint an invite link (owner or admin): `url`, `code`, `expires_at`. |
| `amy buzz invites RELAY` | The channels somebody added you to that you have not answered. |
| `amy buzz invites accept\|decline RELAY GID` | Accept puts the channel on your kind:10009 list (you are a member already, so the relay is asked nothing). Decline only stops showing it, on this device. |
| `amy buzz channels RELAY [--add-all]` | The channels and DMs you are in (from the relay's 44100/44101 notices), with `type` and whether your list has them; `--add-all` lists every channel that isn't. |
| `amy buzz workspaces [list\|add RELAY\|remove RELAY]` | The workspaces `console`, `personas`, `persona` and `dm list` read when no `--relays` is given. |
| `amy buzz profile-share RELAY` | Publish your profile (kind:0, dated now) to a workspace, whose members see no other relay's copy. |
| `amy buzz post RELAY GID <text> [--mention P,P] [--mention-group H,H] [--file PATH[,PATH] [--keep-metadata]] [--cw REASON] [--expiration UNIX]` | Post a channel message into a workspace: kind:9 in Buzz's tag shape, what Buzz's own clients write. `--mention-group` mentions mentionable groups by handle: a `g` tag per group and `@H` in the text where missing; refused (`unsupported`) on a relay without `buzz-mentionable-groups`, as Buzz's CLI refuses it. `--file` puts the files on the workspace's own media server (the only one whose links it accepts), which refuses JPEG and PNG metadata: those go without it even with `--keep-metadata`. An `npub` or `:emoji:` in the text is tagged as in the app. |
| `amy buzz reply RELAY GID MSG <text> [--broadcast] …` | Reply in MSG's thread, with `post`'s flags; `--broadcast` shows it in the channel too. |
| `amy buzz edit RELAY GID MSG <text> [--drop-attachments]` | Edit a message (kind:40003). Clients take attachments only from the edit, so the message's own are carried over (`attachments`), linked at the end when the new text leaves them out. |
| `amy buzz react RELAY GID MSG [EMOJI]` | React (kind:7, default `+`). |
| `amy buzz delete RELAY GID MSG [MSG…]` | Remove messages (kind:9005): yours, or anyone's as owner/admin. |
| `amy buzz read RELAY GID [--limit N] [--since T] [--until T] [--kinds K,K…] [--with-edits] [--timeout SECS]` | Read the human-visible timeline (kinds 9 / 40002 / 40099, or `--kinds`), newest first; `--until` pages back. `--with-edits` adds `edited_content`: the kind:40003 edit the app shows, made by the message's author or that author's verified owner. |
| `amy buzz thread RELAY GID MSG [--limit N]` | The whole thread MSG is in: `root` and `replies`, oldest first, each with its `parent` and `edited_content`. |
| `amy buzz mentions RELAY [--live SECS] [--since T] [--limit N] [--kinds K,K]` | My mentions (NIP-LM): history, then what arrives in the next SECS. |
| `amy buzz membership RELAY [--live SECS] [--since T]` | The raw 44100/44101 added/removed notices sent to me. |
| `amy buzz send-later schedule RELAY GID <text> (--in SECS\|--at UNIX) [--reply-to MSG [--broadcast]] [--force] …` | Hand the relay a signed message to post later (NIP-SL, kind:30360), with `post`'s flags. |
| `amy buzz send-later list RELAY` / `status RELAY SEND_ID [--wait SECS]` / `cancel RELAY SEND_ID` | My scheduled messages, what the relay reports on one (kind:30361), and calling one off. |
| `amy buzz report file RELAY (MSG\|--user PUBKEY) TYPE [NOTE] [--channel GID]` | Report a message or a person to the workspace's moderators (kind:1984). |
| `amy buzz report list RELAY [--status S] [--limit N]` / `report resolve RELAY REPORT --action delete\|dismiss\|escalate [--reason T]` | The moderation queue, and closing a report (owner/admin; kind:9044, plus a 9005 for `delete`). |
| `amy buzz huddle RELAY GID` | The voice huddles the relay says are live in a channel now (kind:48104). |
| `amy buzz forum post RELAY GID <text> [--mention P,P]` | Post a forum thread (kind:45001) in a Buzz forum channel. |
| `amy buzz forum comment RELAY GID ROOT <text> [--parent ID] [--mention P,P]` | Comment on a forum post (kind:45003; `--parent` for a reply to a comment, default the root). The author answered is notified. |
| `amy buzz forum vote RELAY GID TARGET up\|down` | Vote on a forum post or comment (kind:45002). |
| `amy buzz forum read RELAY GID [--root ID] [--limit N] [--timeout SECS]` | The channel's posts, or with `--root` one `post`, its comments and votes, and the `votes` tally per target. |
| `amy buzz canvas get RELAY GID` | The channel's canvas head (kind:40100): content, author, id. |
| `amy buzz canvas set RELAY GID <markdown> [--expected ID\|none]` | Write the canvas against an expected head (default: the head just fetched); Buzz refuses a stale one. |
| `amy buzz attest AGENT [--kind K] [--after UNIX] [--before UNIX]` | Sign a NIP-OA attestation authorizing AGENT (offline; needs a local key). Prints the `auth` tag to hand to the agent operator. |
| `amy buzz attest hold TAG_JSON` / `attest show` / `attest clear --yes` | The agent's side: keep the `auth_tag` an owner issued to this account. Every sign-in to a workspace named in a `buzz` verb then carries it, which lets the agent in while its owner is a member. |
| `amy buzz console [--relays R,R] [--timeout SECS]` | Fetch my kind:44200 turn metrics (`#p`=me), decrypt, and aggregate fleet + per-agent cost/tokens. |
| `amy buzz observe RELAY [--live SECS]` | My agents' telemetry (kind:24200, decrypted) as it arrives in the next SECS (30). Nothing is stored, so there is no history. |
| `amy buzz personas [--relays R,R] [--timeout SECS]` | List my kind:30175 persona definitions (newest per slug). |
| `amy buzz persona set SLUG --name N [--prompt T\|--prompt-file F] [--model M] [--runtime R] [--provider P] [--avatar URL] [--description T] [--shared\|--private] [--thread-sessions\|--channel-sessions] [--relays R,R]` | Create a persona, or change only the fields given. Your workspaces and outbox are read first; one that does not answer may hold a newer version, so the edit is refused (`incomplete_read`) unless `--relays` names the relays to use. |
| `amy buzz persona show SLUG` / `persona delete SLUG --yes` | The full definition, system prompt included; ask the relays to delete it (kind:5). |
| `amy buzz dm list [--relays R,R] [--hidden] [--limit N] [--timeout SECS]` | My DMs, latest activity first: the channels whose newest 44100/44101 notice adds me and that a kind:40099 `dm_created` marks as DMs. Each row has its `relay`, `participants`, `last_message_at` and whether I hid it. |
| `amy buzz dm open RELAY PUBKEY [PUBKEY…]` | Open (or re-surface) a DM (kind:41010): at most 9 people counting me, agents not counted (the relay enforces it). The relay assigns the channel id and returns it in its OK (`channel_id`). |
| `amy buzz dm hide RELAY CHANNEL` / `dm unhide RELAY CHANNEL` | Hide a DM from my sidebar (kind:41012), and show it again (a kind:41010 naming the same people). |
| `amy buzz dm add-member RELAY CHANNEL PUBKEY [--history ask\|include\|exclude\|agents]` | Add someone to a DM (kind:41011). The default, `ask` (as in the app), lets the relay decide where there is nothing to decide (a DM of one person forks a new DM without history; people who already share a DM land there) and otherwise fails with `needs_history_choice`: send again with `include` (the DM grows in place and PUBKEY sees its history) or `exclude` (no tag: the relay finds or creates the DM of this DM's people plus PUBKEY). `agents` (relays advertising `buzz-dm-agents`) adds an agent to this very DM with its history, and is refused for a person (`only agents join this DM in place`). `--include-history` is the old spelling of `--history include`. `channel_id` is the DM the conversation is in now. |
| `amy buzz job request RELAY <text> [--agent PUBKEY] [--channel GID]` | File an agent job (kind:43001): ask an agent to do a task, optionally targeting an agent (`p`) and/or scoping to a channel (`h`). |
| `amy buzz job list RELAY [--channel GID] [--mine\|--assigned] [--limit N] [--timeout SECS]` | List jobs and their folded state (REQUESTED/ACCEPTED/IN_PROGRESS/COMPLETED/FAILED/CANCELLED). `--mine` = jobs I requested; `--assigned` = jobs targeting me. |
| `amy buzz job show RELAY JOBID [--timeout SECS]` | Show one job's full lifecycle (request + every reply, folded). |
| `amy buzz job cancel RELAY JOBID [--reason R] [--channel GID]` | Cancel a job (kind:43005). |
| `amy buzz job upvote RELAY JOBID [--channel GID]` | Raise a job's priority (a kind:7 like in its channel); `agent serve` works the most upvoted first. |
| `amy buzz agent serve RELAY --exec CMD [--channel GID] [--accept-from npub,…] [--accept-from-channel] [--parallel N] [--worktree REPODIR] [--base-ref REF] [--branch-prefix P] [--claim-untargeted] [--poll SECS] [--exec-timeout SECS] [--no-progress] [--dry-run] [--once]` | Run a backlog **scheduler**. Watches a channel's REQUESTED jobs, orders them by the group's upvotes (kind-7 likes), and runs up to `--parallel N` at once — each in its own `git worktree`+branch (`--worktree REPODIR`, off `--base-ref`, named `<branch-prefix><jobid>`) so concurrent runs never collide. Per job: accept (43002) → progress (43003) → runs `sh -c CMD` inside the worktree (task text on stdin; `BUZZ_JOB_ID/REQUESTER/CHANNEL/RELAY/AGENT/UPVOTES/BRANCH/WORKTREE/BASE_REF` in env) → result (43004) or error (43006). Intake gate: `--accept-from` (explicit npubs) and/or `--accept-from-channel` (the channel's kind-39002 member roster). `--parallel > 1` requires `--worktree`. The exec commits/pushes its branch and opens the PR; **merge stays on GitHub, never here.** |
| `amy buzz agent up RELAY …` / `amy buzz agent doctor` | Start the gated workflow runner in one command; check the host first (gh token, branch protection). |
| `amy buzz agent grant\|retire\|grants …` | My agents' role grants to groups (kind:30181). |
| `amy buzz community members RELAY` | The community roster (kind:13534): each member's role and grants. |
| `amy buzz community add\|remove\|role\|grant RELAY PUBKEY …` | Add (`--role`), remove, change the role of, or appoint (`--revoke`) a member (9030, 9031, 9032, 9034). |
| `amy buzz community icon RELAY (URL\|--clear)` | The community's icon (9033). |
| `amy buzz community ban\|unban RELAY PUBKEY [--for SECS] [--reason T]` / `timeout RELAY PUBKEY --for SECS` / `untimeout RELAY PUBKEY` | Keep a person out, or stop them posting (9040-9043). |

> **Agent-job schema is provisional.** Kinds 43001-43006 are *reserved* in Buzz with no
> upstream builder; the tag layout (`e`/`h`/`p`/`status`) is a best-effort model and will be
> reconciled once Buzz implements the protocol. See
> [`cli/plans/2026-07-25-buzz-agent-support-channel.md`](plans/2026-07-25-buzz-agent-support-channel.md).

#### Buzz workflows (source-confirmed — the human-approval primitive)

Where agent-jobs are speculative, **workflows are Buzz's real structured-work primitive**: the
command kinds (30620 definition, 46020 trigger, 46030/46031 grant/deny) are pinned against
buzz-relay's Rust `command_executor.rs`. A run pauses on a **human-approval gate** and only ships
after someone grants it — exactly the "anyone can drive, but a human gates the merge" model.

On a real Buzz relay the *relay* parses the workflow YAML and executes it. Self-hosted on geode
there is no workflow engine, so **`amy` is the runner** and emits the lifecycle events itself — a
documented divergence. The **run id is the trigger's event id and doubles as the approval token**,
so a grant's `d` tag equals the run id (no separate token bookkeeping). Because quartz's event store
serves `#d` only for addressable kinds, decisions (regular kind 46030/46031) are fetched **by
author** — every 46010 gate names its approver in a `p` tag — and matched to their run by the token.

| Command | What it does |
| --- | --- |
| `amy buzz workflow trigger RELAY WFID --task TEXT --channel GID` | Trigger a run (kind:46020). Prints the `run_id` (= the trigger event id = the approval token). |
| `amy buzz workflow list RELAY --channel GID [--timeout SECS]` | List a channel's runs, folded to state (TRIGGERED/RUNNING/AWAITING_APPROVAL/APPROVED/COMPLETED/FAILED/DENIED), awaiting-approval first. |
| `amy buzz workflow show RELAY RUNID [--timeout SECS]` | Show one run's folded state + lifecycle (resolves the channel from the trigger, then folds it). |
| `amy buzz workflow def RELAY --channel GID --yaml TEXT [--name N] [--id WFID [--expected EVENT]]` | Publish a workflow definition (kind:30620; a random UUID by default). `--id` writes a new version of one; with `--expected` a Buzz relay refuses it when the head is no longer EVENT. |
| `amy buzz workflow defs RELAY --channel GID` / `workflow def show RELAY WFID` | The channel's definitions, newest version of each (`workflow_id`, `name`, `yaml`, `event_id`), or one. |
| `amy buzz workflow approve RELAY (RUNID \| --token UUID) [--note N]` | Grant a run's approval gate (kind:46030). `d` = the run id (amy's runner), or with `--token` the hex SHA-256 of a Buzz relay-issued approval token, which is what buzz-relay looks up. |
| `amy buzz workflow deny RELAY (RUNID \| --token UUID) [--note N]` | Deny a run's approval gate (kind:46031), `d` as for approve. The run is terminal (DENIED); the runner discards the unshipped work. |
| `amy buzz workflow run RELAY --exec CMD --channel GID --approver NPUB [--on-approve CMD] [--worktree REPODIR] [--base-ref REF] [--accept-from npub,…] [--poll SECS] [--exec-timeout SECS] [--once]` | Run the **runner**. A command still running after `--exec-timeout` (default 1800, 0 = none) is stopped with everything it started. Per new trigger: emits triggered (46001) → step-started (46002) → runs `sh -c CMD` inside a fresh `git worktree`+branch (task on stdin; `BUZZ_RUN/CHANNEL/RELAY/AGENT/REQUESTER/BRANCH/WORKTREE/BASE_REF` in env) → step-completed (46003) → posts the **approval gate** (46010, addressed to `--approver`). On a later poll, when the approver publishes a grant it runs `--on-approve CMD` (the push + open-PR step) and emits completed (46005, carrying the PR url); a deny discards the worktree. Restart-safe: runs still at the gate are rebuilt from the run id on startup. |

> **Permissions (same three-layer model as jobs).** Buzz gates *who can trigger/approve*
> (`--approver`, `--accept-from`); the exec credential bounds *what the agent can touch* (keep the
> git token PR-only); GitHub branch protection keeps *merge off the agent's path*. The approval gate
> adds a fourth: a human must grant before anything is pushed. See
> [`cli/plans/2026-07-25-buzz-agent-support-channel.md`](plans/2026-07-25-buzz-agent-support-channel.md).
>
> **Permissions.** Buzz scopes by identity, not capability flags. `--accept-from` is the
> intake gate; what the agent can do to a repo is bounded by the credentials you give
> `--exec` (keep its git token PR-only) and by branch-protecting `main` — not by Buzz.

### Concord Channels (encrypted communities)

Encrypted, serverless communities (the CORD specs). Community secrets
persist in `~/.amy/<account>/concord.json`; your joined-community list is
also carried on-relay as the encrypted, fragmented kind:33302 Community List
(CORD-02 §8; the retired kind:13302 is still read on import).

| Command | What it does |
|---|---|
| `amy concord create --name NAME [--about T] [--relay wss://a,wss://b] [--icon PATH [--server URL]] [--roles-v2]` | Create an encrypted Concord community. `--relay` is canonical; `--relays` is accepted as an alias. `--icon` seals the picture under its own key and uploads the ciphertext to `--server`, else the first server of your kind:10063. `--roles-v2` switches it to ranked Roles (CORD-04 §2). Fails (`rejected` / `timeout`) and keeps nothing when no relay took it. |
| `amy concord list` | List joined Concord communities, each with its `root_epoch`, whether this account is `staff` (holds the control write key) and the `private_channels` it holds keys for. |
| `amy concord import` | Fetch + decrypt this account's Community List — the kind:33302 fragments plus the retired kind:13302 (carries heldRoots, CORD-06). Merged with what is stored here: the later root and channel epochs win, older keys are kept for history. |
| `amy concord publish-list [COMMUNITY…] [--remove C[,C]]` | Write this account's Community List (kind:33302 fragments, CORD-02 §8): every stored community, or those named, merged with the List on the relays (the later root and channel epochs win), so another client on this key sees what amy joined. `--remove` drops and tombstones memberships instead. Refused (`list_unreadable`) when no relay answers, since the write would drop what it could not read. |
| `amy concord metadata COMMUNITY [--name N] [--description D] [--relay URL,…] [--icon PATH\|none] [--banner PATH\|none] [--server URL]` | Edit the community's metadata (MANAGE_METADATA, CORD-02 §6). What is not given stays, fields amy doesn't model included; `--relay` replaces the relay list, `none` clears a picture. |
| `amy concord members COMMUNITY` | The Guestbook (CORD-02 §5): `members` is who is in, `guestbook` each npub's latest Join, Leave or Kick, and `roster` everyone with a rank, a role or a ban (`owner`, `admin`, `rank`, `roles`, `banned`, `joined`). `timeouts` and `nicknames` are the ones in force now. |
| `amy concord channels COMMUNITY` | List a community's channels; `readable` is false for a private channel whose key this account does not hold (CORD-03 §1). |
| `amy concord channel create COMMUNITY NAME [--private [--role NAME]]` | Create a channel (MANAGE_CHANNELS). `--private` gives it its own independent key at channel epoch 0 (stored before anything publishes) plus a bit-less access Role scoped to it (CORD-04 §2, default name = the channel's); nobody holds that Role yet — `concord grant` it to let members read. |
| `amy concord channel rename COMMUNITY CHANNEL NAME` | Rename a channel (MANAGE_CHANNELS); every field amy doesn't model rides through the edit. |
| `amy concord channel delete COMMUNITY CHANNEL` | Delete a channel. Terminal (CORD-03 §2). |
| `amy concord channel move COMMUNITY CHANNEL CATEGORY\|none` | File a channel under a Category, or none (CORD-03 §4). |
| `amy concord category create COMMUNITY NAME [--position KEY]` / `category rename COMMUNITY CAT NAME` / `category delete COMMUNITY CAT` | Categories (MANAGE_CHANNELS, CORD-03 §4). CAT is a name, an id or an id prefix; KEY a rank key ordering them. Deleting one unfiles its channels. |
| `amy concord channel privatize COMMUNITY CHANNEL [--role NAME]` | Convert a Public channel to Private (CORD-03 §2): a fresh key at the next channel epoch — floored at the highest channel rotation found on the wire, refused (`inconclusive`) past 32 — plus an access Role, then the flag. Protects the future only. |
| `amy concord channel publicize COMMUNITY CHANNEL` | Convert a Private channel back to Public (flag only); the held key stays so the private era keeps reading. |
| `amy concord channel rekey COMMUNITY CHANNEL` | Rotate a Private channel's key (CORD-06 §1-2) to exactly the members its Roles entitle today plus us: 72-byte scope-bound blobs at the channel-rekey address, `vac` on every chunk. Needs MANAGE_CHANNELS or BAN (CORD-06 §3) and outranking every cut role holder; the key is reserved in `concord.json` so a re-run re-delivers the same one. |
| `amy concord send COMMUNITY CHANNEL TEXT [--file PATH[,PATH] [--server URL] [--mime TYPE] [--keep-metadata]] [--title T]` | Post a message (CHANNEL = `general`\|name\|id). A cited npub is mentioned and a `:shortcode:` of your emoji packs gets its NIP-30 tag, as in the app. `--file` attaches files, each sealed under its own key (CORD-03 §3) with the ciphertext uploaded to `--server`, else the first server of your kind:10063; TEXT is then optional. A private channel posts on its own key's plane; without a held key it fails with `no_channel_key` instead of falling back to the community-wide plane. `--title` is a forum post's title. Refused (`timed_out`) while you are timed out. |
| `amy concord read COMMUNITY CHANNEL [--limit N] [--epoch N] [--root HEX] [--history]` | Read a channel as every client shows it (default 50), through Quartz's chat fold: each message (kind 9) and thread reply (kind 1111, with `thread_root`) shows its author's newest edit (`edited`), rows their author deleted or a moderator hid (CORD-03 §3) are gone (counted in `removed`), and `reactions` tallies each display key once per reactor (`+` is 👍; `reaction_images` names custom-emoji pictures) and `reactors` says who reacted, with each reaction's own rumor id. `--epoch`/`--root` read a prior epoch's plane (public channels; a private channel reads its held key's plane). `--history` adds every earlier plane held or published. Banned members' messages are left out and counted in `hidden_banned`. |
| `amy concord media COMMUNITY CHANNEL RUMOR_ID [--index N] [--out PATH]` | Fetch a message's encrypted attachment, decrypt it under the key its `imeta` carries and check it against its `ox`; `--out` writes the file. |
| `amy concord edit COMMUNITY CHANNEL RUMOR_ID TEXT` | Edit one of your messages or thread replies (a kind-3302 edit on the channel's current plane, whichever epoch the message is from). Readers apply only the author's edits, newest first, so another's message is refused with `not_yours`. A disappearing message's edit keeps the message's own `expiration`. |
| `amy concord delete COMMUNITY CHANNEL RUMOR_ID[,…]` | Delete your own messages or reactions, from any epoch this account reads: an in-stream kind 5 (never a signed one) on the plane that carried each, and its wraps scrubbed off the relays. A pinned one leaves the Pin List too when you may write pins (`unpinned`). Someone else's rumor is refused with `not_yours`: a moderator hides it instead. |
| `amy concord react COMMUNITY CHANNEL RUMOR_ID [REACTION]` | React to a message: `+` by default, an emoji, or a `:shortcode:` of your emoji packs. |
| `amy concord unreact COMMUNITY CHANNEL RUMOR_ID [REACTION]` | Take back your reactions to a message, or only that one. |
| `amy concord reply COMMUNITY CHANNEL RUMOR_ID TEXT [--thread [--file PATH[,PATH]] [--server URL] [--mime TYPE] [--keep-metadata]]` | Reply as the app's composer does: an inline quote (a kind 9 with `q`), or with `--thread` a thread reply (kind 1111), which may carry attachments. |
| `amy concord hide COMMUNITY CHANNEL RUMOR_ID[,…]` | A moderator's hide of other members' messages for everyone (CORD-03 §3): the kind 5 plus the `vac` of the Grant giving MANAGE_MESSAGES. Refused with `not_allowed` unless every reader's fold honors it: the bit in that channel and a rank strictly above each author's. |
| `amy concord typing COMMUNITY CHANNEL` | One typing heartbeat (kind 23311 in an ephemeral wrap no relay stores). |
| `amy concord await message COMMUNITY CHANNEL --match TEXT` / `await member COMMUNITY USER` / `await invite [--from USER] [--community ID]` | Block until a message containing TEXT, USER's Join, or a Direct Invite arrives, then print it. `--timeout SECS` (default 30), exit 124 when it runs out. |
| `amy concord invite COMMUNITY [--base URL] [--label L] [--expires-in SECS]` | Mint + publish a shareable invite link on `--base` (default `https://amethyst.social`, as in the app; at most 3 bootstrap relays ride in the fragment, CORD-05 §3; the bundle names this account as creator), then publish this account's Invite Registry (`vsk 8`, CORD-05 §5) listing its live link signers — expired links pruned. Takes CREATE_INVITE and no ban (`forbidden`), the only check there is, since no fold sees a link's bundle. Output adds `registry_published`, `public` and `live_invite_links`. |
| `amy concord invite COMMUNITY --to USER [--expires-in SECS] [--channel C[,C]] [--relay URL,…]` | Send a Direct Invite (CORD-05 §6): the bundle giftwrapped as standard NIP-59 (kind-3313 rumor, `k=3313` wrap tag, NIP-40 expiration when `--expires-in` is set) to USER (npub, hex, nprofile or NIP-05) on their kind-10050 relays, else NIP-65 read relays, else the stock set. Carries only the private-channel keys USER's roles grant (`--channel` narrows that further); refused for a banned recipient. No registry entry, never flips the community Public, cannot be revoked. |
| `amy concord invites` | List Direct Invites waiting for this account (sender, community name/icon, expired, catch-up). Read-only: nothing joins or contacts the community's relays. Communities you already hold are hidden unless the invite carries new channel keys on the same base (a catch-up). |
| `amy concord links COMMUNITY` | The links this account minted and has not revoked, newest first (`url`, `token`, `label`, `expires_at`, `expired`), from its private Invite List (kind:13303). |
| `amy concord preview URL` | What a link opens, without joining: `status` (`live`, `expired`, `revoked`, `incompatible`), the community's name, icon, owner, relays, who minted it, and whether you are already in. |
| `amy concord accept WRAP-ID` | Accept a Direct Invite (full wrap id or a unique prefix): the same join path as a link (ban-gated, Guestbook Join attributed to the seal-verified sender); refused past `expires_at`. For a community you hold, only adopts newly granted private-channel keys on the same root/epoch/control_pk, never moving the base. |
| `amy concord decline WRAP-ID` | Discard a Direct Invite; its wrap id is remembered in `concord-invites.json` so it never resurfaces. |
| `amy concord block COMMUNITY` / `unblock COMMUNITY` | Leave the community if joined, and never list its Direct Invites. Local bookkeeping in `concord-invites.json`; name a community you are not in by its 64-hex id. |
| `amy concord revoke COMMUNITY TOKEN\|URL` | Retire a link you minted: publishes a `vsk=9` tombstone at its coordinate, records it in your Invite List, then republishes your Invite Registry without it. When it was the community's last live link the output carries `privatized: true` / `refound_required: true`: the community is Private now, and `concord refound COMMUNITY --privatize` rotates its keys (CORD-05 §2). |
| `amy concord join URL` | Redeem an invite link, save the community, and publish a Guestbook Join echoing the link's attribution (CORD-05 §1/§6). |
| `amy concord leave COMMUNITY` | Leave: a self-signed Guestbook LEAVE (CORD-02 §5), so members stop listing you and the next Refounding stops re-keying you, then the community is forgotten locally, and dropped and tombstoned in your Community List when it is on it (`list_tombstoned`, CORD-02 §8), so no other client on this key brings it back (`announced` says whether a relay took the LEAVE). |
| `amy concord rekey [COMMUNITY]` | Follow a Refounding we were re-keyed for. Honors only a BAN-holding rotator whose `vac` cites a Grant our fold has synced (the owner cites none); racing rotations converge on the lowest root (CORD-06 §3). Then follows every held private channel's own rotations (`channel_rekeys`): a complete, honored rotation off the key we hold is adopted; one from a rotator who outranks us that leaves us out drops the key and records the cut, so no older key comes back. |
| `amy concord recover [COMMUNITY] [--rejoin]` | Report whether a Refounding left us behind (our joined-through link resolves to a higher epoch). A bundle never moves the base on its own (CORD-06 §2); `--rejoin` explicitly re-accepts the link. Ban-gated, fails closed. |
| `amy concord refound COMMUNITY --remove U[,U…]` / `--privatize` | CORD-06 Refounding. Aborts unless the whole Control Plane folds; publishes the rekey chunks first (each confirmed), the compacted plane after, then rotates every held private channel to its entitled kept set, sealed under the prior root (`channels_rotated`); reserves its keys so a re-run resumes with the same root; refused for a dissolved community. `--privatize` removes nobody: it converts a Public community to Private (owed once its last live invite link is revoked). |
| `amy concord roles COMMUNITY` | List live roles + the current banlist (CORD-04), plus the community's mode from the folded Invite Registries (CORD-05 §5): `public` (true while any live invite link exists), `live_invite_links`, and `invite_registries` (links per creator). |
| `amy concord role COMMUNITY NAME POSITION PERM…` | Define a role (perms by name, e.g. `BAN KICK`; also `MANAGE_ROLES`, `MANAGE_CHANNELS`, `MANAGE_METADATA`, `MANAGE_MESSAGES`, `CREATE_INVITE`, `VIEW_AUDIT_LOG`, `MENTION_EVERYONE`, `PIN_MESSAGES`); an unknown one is `bad_args`. Takes MANAGE_ROLES, a rank above the role and every permission it carries (`forbidden`). |
| `amy concord role COMMUNITY --id ROLE-ID [NAME POSITION [PERM…\|none]] [--name N] [--position P] [--add-perm P,P] [--remove-perm P,P]` | Edit a role; what is not given stays. PERM words replace the whole set. |
| `amy concord role COMMUNITY --delete ROLE-ID` | Delete a role. Private channels an edit or a delete opens or closes are vended or rotated, as for a grant. |
| `amy concord grant COMMUNITY USER ROLE-ID[,…]\|none` | Set a member's whole role set (`none` strips it). Takes MANAGE_ROLES and a rank above the member and every role moved (`forbidden`); a role that isn't live is `not_found`. Private-channel keys follow the Grant (CORD-03/06): every channel it opens to a member is vended to them by Direct Invite carrying only those channels (`channel_keys_vended`); every channel it closes is rotated (`channels_rotated`, or `channels_not_rotated` with the reason). Only keys this account holds can move (`channels_not_held`). |
| `amy concord admin add COMMUNITY USER` / `admin remove COMMUNITY USER` | The app's "Make admin": give or take the community's Admin role (every permission, right under the owner), keeping the member's other roles. Owner only. |
| `amy concord ban COMMUNITY USER` / `unban COMMUNITY USER` | Ban / unban a member. Takes BAN and a rank above theirs, never the owner (`forbidden`). A ban strips the member's roles and rotates every private channel they could read, so they read nothing said there afterwards (CORD-04 §6): `channels_rotated`, or `channels_not_rotated` / `channels_not_held`, also warned about on stderr, for one this account may not rotate or holds no key for. A channel whose rotation failed is finished by running the ban again (or `concord channel rekey`). An unban hands back the keys of the private channels the member's roles still open (`channel_keys_vended`). Like `grant`, `role`, `kick`, `refound` and `channel rekey`, both first follow the rotations others published, and stop with `channel_keys_unread`, changing nothing, when no relay answers for them. It reports `public` and `refound_required`: a ban from a Private community also owes a Refounding (`concord refound COMMUNITY --remove USER`, CORD-06 §3), and until it runs they still read the public channels. |
| `amy concord kick COMMUNITY USER` | Cooperative Kick (CORD-04 §6): strips the member's roles first (when you may — MANAGE_ROLES + outrank), then publishes the Guestbook KICK (kind 3309) citing your Grant. Needs KICK and a strict outrank. Reports `roles_stripped`; the private channels the strip closes are rotated as for a grant, no other key changes — the member can rejoin, and a compliant client leaves on its own. |
| `amy concord timeout COMMUNITY USER --for SECS\|--lift` | Stop a member posting for that long (CORD-04 §8), or lift it. |
| `amy concord nick COMMUNITY NICK [--member USER]` | A nickname in this community (CORD-04 §10); `""` clears it. |
| `amy concord pins COMMUNITY CHANNEL [--settle]` | The channel's Pin List (CORD-04 §7), every entry verified from its proof bundle; entries the author deleted are listed under `deleted`, `edited`/`stale_edit` flag revisions, and `sealed_unavailable` means the list is sealed under a key this account never held (unreadable, not empty). `--settle` publishes the list without what its authors deleted and with their newest edits (PIN_MESSAGES). Expired (CORD-08) pinned messages are hidden like deleted ones. |
| `amy concord pin COMMUNITY CHANNEL RUMOR_ID [--force]` / `unpin COMMUNITY CHANNEL RUMOR_ID` | Pin / unpin a message (PIN_MESSAGES or owner, plus the control write key). A disappearing message (one carrying a CORD-08 `expiration`) is refused with `expiring_message` unless `--force`: the pin would keep its words past the timer. Pinning reopens the message's wrap to prove it with its original seal; a private channel's list is sealed under its current key. Refused (`list_unavailable`, `too_many_pins`, `too_large`, …) rather than published when the list is unreadable or a cap would break. |
| `amy concord dissolve COMMUNITY --yes` | Owner only, irreversible: publish the `eid`-bound dissolution tombstone that seals the community read-only (CORD-02 §9). |
| `amy concord timer COMMUNITY [off\|SECONDS\|1d\|1w\|30d\|90d\|1y]` | CORD-08 disappearing messages. No value: print the folded timer (`0` = off). With one: publish the metadata edition (MANAGE_METADATA) and a kind-1740 notice into every channel whose key we hold. While a timer is set, `send` signs a NIP-40 `expiration` into the rumor and repeats it on the wrap; `read` drops expired messages. |

### cordn (MLS over an MCP coordinator)

MLS group chat where delivery is one **coordinator** — an MCP server reached
over ContextVM — instead of relays. State lives under
`~/.amy/<account>/cordn/`, encrypted with a key at
`~/.amy/<account>/cordn/blob.key`; the coordinator list is encrypted beside it.

Two things shape every verb:

- **A `gid` is unique only within one coordinator** (`spec/00.md` §4), so
  `--coordinator` is part of a group's address. Every live verb takes
  `[--coordinator PK] [--relay URL[,URL…]]`, and you can leave them off only
  while exactly one coordinator is remembered. A coordinator has no address
  besides its pubkey (§8.5), which is why its relays have to be remembered
  rather than looked up.
- **Delivery is pulled, not pushed.** `amy cordn fetch` drains what the cursor
  has not seen and exits; `watch` holds a subscription for as long as you ask.
  Nothing arrives while amy is not running; the coordinator holds the ordered
  stream until asked. What was read is kept, encrypted, on this machine, and
  `amy cordn messages` shows it.

| Command | What it does |
|---|---|
| `amy cordn coordinator add --coordinator PK --relay URL[,URL…] [--label L]` | Remember a coordinator. Local only — nothing is announced to it. |
| `amy cordn coordinator discover [--relay URL[,URL…]] [--limit N]` | Coordinators announced on relays (kind 11316/11317), contacting none of them. |
| `amy cordn coordinator list` | Coordinators this account knows, with their relays. |
| `amy cordn coordinator info` | The MCP `initialize` handshake. Every field is a claim the coordinator signed with the key that was already answering (§8.5) — the pubkey is the identity, the name is what an operator typed. |
| `amy cordn coordinator forget --coordinator PK` | Drop it from the list. Local: the group state on disk is kept, and so is anything the coordinator holds. |
| `amy cordn coordinator relabel --coordinator PK [--label L]` | Change or clear the name you gave it. |
| `amy cordn coordinator purge --coordinator PK --yes` | Forget it and delete its groups and messages from this machine. |
| `amy cordn keypackage publish [--last-resort] [--count N]` | Publish KeyPackages. **Attributable** (§8.4): a signed, re-servable record that this npub uses cordn here. |
| `amy cordn keypackage list` | Ours on the coordinator, and whether this device holds the private half that could open the Welcome one produces. |
| `amy cordn keypackage check --pubkey PK[,PK…]` | Who can be invited, without spending one of their KeyPackages; exit 1 when someone cannot. |
| `amy cordn keypackage maintain [--count N]` | Top the pool up to N (5) and keep one last-resort package, as the app does. |
| `amy cordn keypackage withdraw --kp-ref REF[,REF…] \| --orphans \| --all` | Remove them; `--orphans` are the ones whose private half is not here. Does not undo the exposure — that already happened. |
| `amy cordn group create --name N [--about A] [--gid GID] [--admin PK[,PK…]] [--icon I] [--image URL] [--invite PK[,PK…]]` | Create a group. The `gid` is ours to choose and the coordinator never interprets it (§4); random unless given. No `--admin` means egalitarian **permanently** (`spec/01.md` §5.3). |
| `amy cordn group list [--all-coordinators]` | Groups stored here, with epoch, member count, unread count and newest message. |
| `amy cordn group info [--gid GID]` | Metadata, members, the shareable `cordn1…` ref, and what this coordinator learns about the group. `share_code` is the ref with `?m=` (name and icon, as Staircase and cordn-web share it); `confirmed` says, per member, whether all their leaves carry a valid account identity proof (component `0x8009`). |
| `amy cordn group edit [--gid GID] [--name N] [--about A] [--icon I] [--image URL] [--add-admin PK[,PK…]] [--remove-admin PK[,PK…]]` | Change the metadata; what you leave out stays. |
| `amy cordn group remove-member --pubkey PK [--gid GID] --yes` | Remove someone. |
| `amy cordn group forget --gid GID [--goodbye TEXT]` | Delete the group from this device, after an optional goodbye sent as a normal message. Nothing is committed: the account stays a member, as with Staircase's "delete from this device". |
| `amy cordn invite --pubkey PK[,PK…] [--gid GID] [--kp-ref REF]` | Take their KeyPackage, verify the publication payload binds it to that npub, commit, and leave a Welcome. |
| `amy cordn request --gid GID \| --ref cordn1… [--kp-ref REF]` | Ask to join. Publishes a fresh KeyPackage unless `--kp-ref` names one. A ref goes to the coordinator it names, which is remembered. Attributable (§8.1), and asking is not joining. |
| `amy cordn requests list [--all-coordinators]` | Who is asking to join a group we hold. |
| `amy cordn requests accept --pubkey PK \| --all` / `decline` | Answer them. Once a group names admins only they may (`not_admin`); in a group that names none, any member may (§5.3). |
| `amy cordn welcomes` | Open every pending invitation **without joining**: a Welcome is opaque until processed, so the gid, name and members can only be shown after opening it. |
| `amy cordn join --gid GID \| --all` / `decline` | Accept or refuse one. |
| `amy cordn send --text "…" [--gid GID]` | A kind-9 chat message. |
| `amy cordn send [--reply-to ID \| --react-to ID \| --edit ID \| --delete ID \| --pin ID \| --unpin ID]` | Annotate a message. An annotation names the target's author and kind too: they come from the message stored here; `--to-author PK [--to-kind N]` is only for one that is not. |
| `amy cordn send --attach FILE[,FILE…] --blossom URL [--keep-metadata]` | Encrypted attachments, their metadata removed unless `--keep-metadata`. |
| `amy cordn fetch [--all-coordinators]` | Drain the stream and print it: messages, epoch changes, echoes, and anything undecryptable (reported, not hidden — it is a gap in a conversation). |
| `amy cordn watch [--timeout SECS]` | The same over a live subscription, for that many seconds (15), printed at the end. It lets other `cordn` commands in every 20 seconds. |
| `amy cordn live [--gid GID] [--online] [--typing] [--hold MS]` | Say online or typing for `--hold` milliseconds (15000), then offline and stopped, and print who else was. Other `cordn` commands of the account wait until it ends. `live_signals: false` where the coordinator has none: nothing is sent or heard. |
| `amy cordn messages [--gid GID] [--limit N] [--since CURSOR] [--unread] [--raw]` | A room as it looks now, from what is stored here: edits applied, deletions gone, reactions and pins on their message. `--raw`: every envelope as it was sent. |
| `amy cordn read [--gid GID] [--cursor N] \| --all` | Mark read. |
| `amy cordn media get --id MSG --out PATH [--index N]` | Download and decrypt an attachment. |
| `amy cordn poll create --question Q --options A,B[,C…] [--multiple] [--ends WHEN]` / `poll show --id POLL` / `vote --id POLL --option ID[,ID…]` | Polls. A second vote replaces the first. |
| `amy cordn calendar list` / `rsvp --id EVENT --status accepted\|tentative\|declined` | Calendar events posted in the group and who is going. |
| `amy cordn backup export --out FILE --password-file FILE\|-` / `backup import FILE --password-file FILE\|- --yes` | This home's groups in one encrypted file. Import replaces what is here: only when the original home is gone, since two homes on one leaf break the group. |
| `amy cordn migrate export --relay URL --server URL` / `import --code cordndev1…` / `status` / `resume` | Hand this home's groups to another device; this one stands down (`handed_off`). |
| `amy cordn ref encode --gid GID [--coordinator PK] [--relay URL[,URL…]]` | Build a `cordn1…` group reference. |
| `amy cordn ref decode REF` | Read one back: a bare ref, a share code with `?m=` or a Staircase link, with the `name` and `icon` the link carries. |
| `amy cordn exposure --coordinator PK [--groups N] [--published]` | What a coordinator would learn, before joining anything (§8). |

> A group ref is a **locator, not an invitation**: holding one lets you ask to
> join, it does not make you a member, and nothing obliges anyone to answer.

Two live harnesses, neither wired into any build — read
[`tests/cordn/stack.sh`](tests/cordn/stack.sh) first, it boots an unlicensed
reference coordinator:

- [`tests/cordn/tier-b.sh`](tests/cordn/tier-b.sh) — amy against amy through
  the reference coordinator. Proves the transport and the coordinator client.
- [`tests/cordn/interop-client.sh`](tests/cordn/interop-client.sh) — amy and
  the reference client (`@cordn/cli`, MIT) in one group. Proves the MLS layer
  against a second implementation, in both directions, including a
  public-framed Commit of ours that their engine has to apply.

### Geochat (Bitchat geohash channels)

Bitchat-interoperable public location chat: ephemeral kind:20000 events
tagged `["g", geohash]`, signed with the account's per-cell **geohash identity**
and routed to the relays geographically nearest the cell. Relays broadcast
ephemeral events live but don't store them, so `listen` holds an open
subscription for a window.

The identity is the app's (`GeohashChatIdentityState`): a local-key account
derives each cell's key from its private key, a bunker account from a random
device seed kept in `~/.amy/<account>/geohash-identity.json` (0600, with the
location-chat nickname). The message is built and mined by the app's code too
(`channelMessageTemplate`, `prepareGeohashChatPost`: 8-bit PoW, at most 2 s).

| Command | What it does |
|---|---|
| `amy geochat listen GEOHASH [--seconds N] [--limit N] [--relay URL[,URL…]] [--no-fetch] [--include-hidden]` | Hold a live subscription to the cell and report messages + present pubkeys seen in the window (default `--seconds 30`, `--limit 50`), without what you hide. |
| `amy geochat send GEOHASH MESSAGE [--nick NAME] [--teleport] [--as-self] [--reply-to ID] [--pow BITS] [--pow-timeout SECS] [--seed HEX] [--relay URL[,URL…]] [--no-fetch]` | Post as the app does: your per-cell identity (`--as-self`: your account), `--pow` default 8 bits for at most `--pow-timeout` (default 2 s), the stored nickname unless `--nick`. `--seed` signs with that seed's cell key instead; with no account and no `--seed`, a random identity for this run. `identity` in the output says which (`account_cell`, `account`, `seed`, `ephemeral`). |
| `amy geochat react GEOHASH EVENT [REACTION] [--as-self] [--undo]` | React (default `+`) under your per-cell identity to a message `listen` heard in the last day, or take the reaction back. |
| `amy geochat presence GEOHASH [--nick NAME] [--as-self]` | Announce you are in the cell (kind:20001), which `listen` counts. |
| `amy geochat join GEOHASH` / `leave …` / `joined` | Your location channels (kind:10081), the same list as followed geohashes. |
| `amy geochat relays GEOHASH` / `amy geochat cells LAT,LON` | The relays a cell's messages go to; the cells at a place, from continent to building. |
| `amy geochat keys GEOHASH [--seed HEX]` | Your pubkey in that cell (or the one `--seed` derives). |
| `amy geochat nick [NAME]` | Show or set the location-chat nickname (`""` clears it). |

`--no-fetch` skips the geo-relay directory refresh.

### Public chats (NIP-28, ephemeral rooms, live-activity chat)

The app's other public chats, on its own code: the chat composer's template
(`tagChannelMessage` + `channelMessageTemplate`), its channel filters
(`filterMessagesToPublicChat`, `…EphemeralChat`, `…LiveActivities`) and its
channel model. CHANNEL is a NIP-28 channel (its kind-40 `nevent1…`/`note1…`/hex
id), an ephemeral room `ROOM@wss://relay`, or a live stream or audio room
(`naddr1…`, `30311:<pubkey>:<d>` or `30312:<pubkey>:<d>`).

| Command | What it does |
|---|---|
| `amy chat send CHANNEL TEXT [--reply-to ID] [--cw REASON] [--expiration TS] [--geohash HASH] [--imeta 'URL k=v'\|…] [--pow BITS [--pow-timeout SECS]] [--relay URL[,URL…]] [--timeout S]` | Post a kind 42 / 23333 / 1311 as the composer does (mentions, `q`, custom emoji, the kind's reply shape) to the channel's relays, else the app's routing for it, mined at the account's PoW difficulty when `public_chat` is on (`--pow` overrides, `0` for none; exit 124 on `--pow-timeout`). `--relay` adds where to look for the channel. |
| `amy chat list CHANNEL [--limit N] [--since TS] [--until TS] [--activity] [--include-hidden] [--relay URL[,URL…]] [--timeout S]` | The newest messages, oldest first (default `--limit 50`), paged past a relay's per-REQ cap, without what you hide (`hidden_count`). Works without an account. |
| `amy chat listen CHANNEL [--seconds N] [--limit N] [--include-hidden]` | What arrives while listening (default 30 s). Relays don't store an ephemeral room's messages (kind:23333): amy keeps what it hears for a day, so `list` and `--reply-to` can use it. |
| `amy chat show CHANNEL` | Name, about, picture, creator, relays, link, `joined`, `muted`. |
| `amy chat browse [--following\|--hashtag T] [--limit N]` | NIP-28 channels, most recently active first. |
| `amy chat create --name N [--about A] [--picture URL] [--channel-relays URL,URL] [--no-join]` | A new NIP-28 channel (kind:40), which you also join. |
| `amy chat edit CHANNEL [--name N] [--about A] [--picture URL] [--channel-relays URL,URL]` | Your channel's metadata (kind:41); what you leave out stays, an empty value clears it. |
| `amy chat join CHANNEL` / `leave …` / `joined` | Your joined channels (kind:10005) and ephemeral rooms (kind:10023). |
| `amy chat mute CHANNEL` / `unmute …` | No notifications from a NIP-28 channel: the app's synced setting. |
| `amy chat hide-message CHANNEL ID[,ID…] [--reason R]` / `mute-user CHANNEL USER[,USER…] [--reason R]` | NIP-28 kinds 43 and 44. |

### Which chat system?

Five group-chat surfaces coexist — pick by threat model and topology:

| Verb | Protocol | Encryption | Where it lives | Use when |
|---|---|---|---|---|
| `marmot` | Marmot / MLS | E2EE (MLS) with forward secrecy | Gift-wrapped events on ordinary relays | Private groups; strongest crypto; membership managed by commits. |
| `relaygroup` | NIP-29 | None (relay-enforced access) | One **host relay** per group, which moderates | Public/moderated communities à la Armada/relay29. |
| `concord` | Concord (CORD) | Encrypted, serverless | Ordinary relays; secrets in `concord.json` | Encrypted communities with channels + roles, no host relay to trust. |
| `geochat` | Bitchat geohash | None (public, per-cell identity) | Ephemeral kind:20000 on geo-nearest relays | Location-based public chat; Bitchat interop. |
| `chat` | NIP-28 / ephemeral rooms / NIP-53 | None (public) | The channel's relays | Public channels, relay rooms and live-stream chat. |

### AI agent keys (NIP-FA)

The user's keys to OpenAI-compatible AI providers, kind 12000, NIP-44 encrypted to themselves:
the same list the app's "AI agent keys" settings edit. Every edit reads the newest list from
your NIP-65 write relays first and keeps every tag it doesn't change (commons
`model/nipFAAgentKeys/AgentKeyEdits.kt`, the app's path); nothing is written unless more than
half of them answered (`no_quorum`, with `asked` and `answered`). With no relay list on this
machine, amy looks for yours on the bootstrap relays first (`AMY_BOOTSTRAP_RELAYS=wss://a,wss://b`
replaces those, for an offline setup). **A key never goes on the command line** (it would show
in `ps` and shell history): `--key-file PATH` or `--key-stdin`. **amy never prints a key**, nor
anything typed where a key may have landed by mistake (a URL, a path): `key_masked` is
`AgentProviderPresets.maskKey` (a provider prefix and the last 4, at most a third of the key),
`--json` included.

| Command | What it does |
|---|---|
| `amy agent show` | The keys in order: `keys[{url, provider, key_masked, has_key, default, local, usable}]`, `count`, `event_id`. `usable: false` is a key NIP-FA's readers ignore (plain `http` to another machine): listed, never the `default`, which is the first usable key. |
| `amy agent set URL (--key-file PATH \| --key-stdin \| --no-key) [--default]` | Add the key for URL, or replace it where it stood; a new key goes last unless `--default`. Exactly one key flag: `--no-key` for an endpoint that takes none (a local runner); a bare `--key-file`, an empty key file or stdin, or `--key-stdin=x` is `bad_args`. NIP-FA's rule is checked first: `https`, or `http` only to a loopback host or with no key; a preset that needs a key (OpenRouter, OpenAI, …) needs one. Prints `changed`, the new `keys` and the publish result. |
| `amy agent test [URL]` | One free GET against the default (first usable) key's provider (or URL's): the preset's `keyCheckPath`, else `/models`. `result: ok` (exit 0, with `model_count`, `key_checked`); `key_rejected` (401/403, or a 400 that blames the key), `http_error`, `provider_unreachable` exit 1 with the same fields in the error. |
| `amy agent models [URL]` | The chat models the default key (or URL's) can use, the app's preference order first: `models[{id, name, prompt_per_token, completion_per_token, prompt_sats_per_token, …}]`. |
| `amy agent default URL` | Make URL's key the default. |
| `amy agent remove URL` | Drop URL's key (`not_found` when there is none). |
| `amy agent clear` | Drop every key; other private and public tags stay. |

### Scheduled tasks (NIP-FB)

A user's recurring jobs, kind 34817 under a `d` (`observer` is the morning front page), with
every tag but `d` encrypted. amy **edits settings only: it never claims or runs a task**. Every
read and write goes to your NIP-65 write relays, nothing else, and more than half of them must
answer the read and accept the write (`no_quorum` otherwise); a NIP-09 deletion any of them
holds deletes the task, and a task set again right after is newer than it. Writes go out
through amy's publish (NIP-42 auth, `published_to`, `rejected_by`); each edit is the app's quorum'd
read-modify-write (commons `model/nipFBScheduledTasks/ScheduledTaskRelays.kt`), keeping every
other tag on its side, public or private.

| Command | What it does |
|---|---|
| `amy schedule list` | Every task, the newest event per `d`, decrypted: `tasks[{d, event_id, created_at, readable, task, cron, tz, cron_readable, set_at, paused, claim{due, id, by, at, finished}, ran, next_run, missed, runners, runner_conflict, runs_on_devices, params[{name, values}]}]`, `count`, `quorum`. A task this signer can't read is listed with `readable: false` and nothing else. |
| `amy schedule show [D]` | One task (D defaults to `observer`), the same fields plus `quorum`. |
| `amy schedule set [D] --cron EXPR [--tz ZONE] [--task NAME] [--paused]` | Set when D runs: five POSIX cron fields in NIP-FB's subset, read in ZONE, an IANA name (offsets such as `+05:00` are refused). ZONE defaults to the task's own zone, or this machine's for a new task, which runs NAME (default D). `--paused` pauses it, new or existing (it takes no value, so `--paused D` is the flag and then D). A changed `cron` sets its set-at time to now; the same `cron` and zone write nothing (`changed: false`). |
| `amy schedule pause [D]` / `resume [D]` | Add or remove `paused`; resuming restarts the schedule from now. |
| `amy schedule param set NAME VALUE… [--task D]` / `add` / `remove NAME` | A task's options. On `observer`: `model ID`, `key URL [LAST4]`, `effort deep`, `publish yes\|no`, `place NAME LAT LON [us\|metric]`; anything else is refused, since a device never runs a task with an option it doesn't know. With no schedule yet, `observer`'s options are kept in a task that never runs, as the app does. |
| `amy schedule runner clear [D]` | Take the task back from the runner it names: `runners` shows it, and while there is one your own devices don't run the task. |
| `amy schedule delete [D]` | NIP-09 deletion of the task's address (`a`) and newest event (`e`), sent to the write relays. |

```bash
amy agent set https://openrouter.ai/api/v1 --key-file ~/.config/openrouter.key --default
amy agent test
amy schedule set --cron "0 7 * * 1-5" --tz America/New_York
amy schedule list
```

### Zaps (NIP-57)

`amy zap` runs the app's own zap path (`commons/service/zaps/ZapPlanner` over a
`OneShotZapContext`): the same recipients (zap-split tags, including splits that
name only a Lightning address; a live activity's hosts; an app's `lud16`; else
the author), the same shares, the same `amount` and `lnurl` tags, and the same
receipt relays: your NIP-65 **inbox** (or a NIP-29 room's host relays for group
content) plus the recipients' and author's inboxes. The invoice comes from the
recipient's LNURL service through the app's `LightningInvoiceResolver`.
`zap_request_id` is reported only when that service accepted the request (it
advertises `allowsNostr`); `zap_request_sent: false` means no receipt will come.

No payment by default: paste the invoice into a wallet. `--with` settles each
invoice through a CLINK debit pointer (`NDEBIT`, or one stored with `amy debit
add` as `debit[:NAME]`), a wallet stored with `amy nwc add` (`nwc[:WALLET]`, with
NWC-06 metadata naming the payee) or the Cashu wallet (`cashu[:MINT]`). With an
NWC wallet that pays offers (`pay`) and a recipient who publishes a BOLT12
offer, the zap goes over BOLT12 first, as in the app, and falls back to BOLT11
when the wallet refuses the offer before paying. A podcast's value-for-value
block is its split; the shares that name a Lightning node are paid with keysend,
which only an NWC wallet can do. The output then reports `paid` + `preimage` (or
`bolt12_zap_id`) + fees per recipient. The exit code is 1 with `payment_failed`
when a recipient was not paid, and 124 with `payment_unconfirmed` when a wallet
did not answer (`pay_unconfirmed: true` on that recipient): it may still pay, so
do not zap again.

| Command | What it does |
|---|---|
| `amy zap user USER SATS [--comment X] [--anon\|--private\|--nonzap] [--with WALLET] [--dry-run] [--timeout SECS]` | Profile zap: sign the zap request and fetch (and with `--with`, pay) a BOLT11 from USER's LN service. `--nonzap` pays without a zap request, so no receipt is published. `--dry-run` shows who would get how much, and signs nothing. |
| `amy zap event EVENT SATS [--poll-option N] [...]` | Same for an event: hex, `note1`, `nevent1` or `naddr1`, from the store or fetched. Zap splits are honored, one invoice per recipient, and one that fails (`invoice_error` or `pay_error`) doesn't stop the others; `unpayable` lists recipients with no Lightning address. `--poll-option N` votes in a zap poll. |
| `amy zap list EVENT [--limit N] [--relay R] [--explorer URL]` | Who zapped an event, over Lightning, nutzaps, BOLT12 and on-chain, each checked as the app checks it, with the counted total and its zapraiser's progress. |
| `amy zap received [USER] [--limit N] [--since TS] [--until TS] [...]` | The zaps a user (you) got, checked, with the total and who sent most. |
| `amy zap verify EVENT` | Judge one zap event. |

### Nostr Wallet Connect (NIP-47)

The Wallet screen's `NwcWalletService`: the same requests, NIP-44/NIP-04
negotiation from the wallet's kind:13194 info, metadata dropped unless the
wallet advertises NWC-06, and the same reading of the answers. Connection
secrets are stored where the account key is (`nwc.json` keeps only the public
parts).

| Command | What it does |
|---|---|
| `amy nwc add URI [--name N]` | Store a `nostr+walletconnect://` connection, checked as the app's add-wallet screen checks it (a valid wallet pubkey, a relay and a 64-hex secret); a bad one exits 2 with `bad_args`. |
| `amy nwc list` / `amy nwc remove WALLET` | Stored wallets (no secrets) / forget one and its secret. |
| `amy nwc export WALLET` | Print its connection string, which is a spending secret. |
| `amy nwc info [--wallet W]` | `get_info` (alias, network, the methods this connection may use) beside what the wallet's kind:13194 publishes. |
| `amy nwc balance [--wallet W] [--timeout SECS]` / `amy nwc budget [--wallet W]` | `get_balance` / `get_budget`, in sats. |
| `amy nwc history [--wallet W] [--offset N] [--limit N] [--type incoming\|outgoing] [--since TS] [--until TS] [--unpaid] [--zaps-only]` | `list_transactions`, a page at a time, with `has_more`, and the counterparty and comment the Wallet screen shows. `--zaps-only` filters the page it got. |
| `amy nwc lookup INVOICE\|PAYMENT_HASH [--await] [--timeout SECS]` | `lookup_invoice`: whether it settled. `--await` polls until it settles or fails, and exits 124 when it did neither. |
| `amy nwc pay BOLT11\|LNADDRESS [--sats N] [--wallet W] [--dry-run]` | `pay_invoice`; a lightning address is resolved to an invoice of `--sats` first, and an invoice that names no amount needs it. An expired invoice is refused. A timeout exits 124 with `payment_unconfirmed`; a wallet relay that is blocked or not dialable fails `relay_unreachable` before anything is sent (safe to retry). |
| `amy nwc keysend NODE_PUBKEY SATS [--tlv TYPE=HEX,…] [--wallet W] [--dry-run]` | `pay_keysend`: pay a node with no invoice. |
| `amy nwc invoice SATS [--description S] [--expiry SECS] [--wallet W]` | `make_invoice`, with the `payment_hash` that `lookup` takes. |
| `amy nwc listen [--wallet W] [--since TS] [--timeout SECS]` | The wallet's payment notifications as they come, one JSON object per line, until `--timeout` or Ctrl-C. |
| `amy nwc backup status` / `publish [--replace]` / `restore [--dry-run]` / `delete --yes` | The encrypted kind:30078 backup the app keeps, shared with Wisp, Sidecar and zap.cooking. `publish` refuses (`would_drop`) when the backup has wallets this machine lacks. |

WALLET is a stored wallet's name or id; the first stored wallet when omitted.

### BOLT12 zaps (NIP-B1)

BOLT12 zaps (kinds 9736/9737, offers in kind:10058). `amy zap --with nwc` sends
one end to end when the wallet can pay offers. Without such a wallet, sending is
a **two-step, out-of-band** flow: `bolt12 intent` signs the kind:9737 and prints
its `payer_note`; you pay the offer elsewhere putting that note in the invoice
request's `invreq_payer_note`; then `bolt12 zap` wraps the same signed intent
and the settled `lnp` proof into a kind:9736 (validated before publishing, and
published where the app publishes one). `--anon` signs with a throwaway key,
as the app's anonymous zap does.

| Command | What it does |
|---|---|
| `amy bolt12 decode LNO1\|LNP1` | Decode a BOLT12 offer or payer proof to its fields (offline). |
| `amy bolt12 verify EVENT` | Validate a kind:9736 zap (id, `note1`, `nevent1`), fetched when it isn't stored — reports `valid`, `crypto_verified`, recipient, amount, payment hash. |
| `amy bolt12 offer get [USER] [--timeout SECS]` | Fetch + show a user's kind:10058 BOLT12 offers (yours by default). |
| `amy bolt12 offer set LNO1 [LNO1 …]` / `add` / `remove` / `clear --yes` | Edit your own kind:10058 offer list: the newest one your relays hold, its other tags kept. An edit that changes nothing publishes nothing. |
| `amy bolt12 intent [event] TARGET SATS --offer LNO1 [--comment X] [--anon]` | Sign a kind:9737 intent for a user (or an event: hex, `note1`, `nevent1`, `naddr1`); prints its `intent_id`, `payer_note`, `intent_json` and, with `--anon`, the throwaway `anon_key`. |
| `amy bolt12 zap --intent JSON --proof LNP1 [--anon-key HEX]` | Wrap a signed intent + settled payer proof into a kind:9736, validate, and publish. |

### On-chain wallet and zaps (NIP-BC)

Every account has a Taproot address of its own key. The explorer is the app's default unless
`--explorer` names an Esplora API (a regtest one for tests).

| Command | What it does |
|---|---|
| `amy onchain balance` | Your address, its confirmed and unconfirmed sats, and the most one payment can send after fees. |
| `amy onchain address [USER]` | The Taproot address to fund (offline). |
| `amy onchain history [--limit N] [--after TXID] [--zaps-only\|--non-zaps]` | Transactions, newest first, each with the zap it paid. |
| `amy onchain fees` | The explorer's fee rates in sat/vB. |
| `amy onchain send ADDRESS SATS\|--max [--fee-rate SAT/VB] [--max-fee SATS] [--dry-run]` | Pay a Bitcoin address, a `bitcoin:` URI or an `sp1…` silent payment address. |
| `amy onchain zap user\|event TARGET SATS [--fee-rate SAT/VB] [--max-fee SATS] [--comment X] [--dry-run]` | The app's `OnchainZapSender`: pay the recipient's Taproot address from yours (an event's zap splits in the same transaction), broadcast, and publish the kind:8333 receipt where the app would. |

`--dry-run` shows the amount and the fee and signs nothing. A failure after broadcast is
`paid_unrecorded`. A broadcast the explorer did not answer, and that it can't find either, is
`payment_unconfirmed` (exit 124) with the `txid`: it may be in the network, so don't send again.

### Payment targets (NIP-A3)

| Command | What it does |
|---|---|
| `amy payment-targets list [USER]` | A user's kind:10133 payment targets (yours by default). |
| `amy payment-targets add TYPE AUTHORITY` / `remove TYPE AUTHORITY` | Edit yours with the Payment Targets screen's rules (canonical types such as `btc`→`bitcoin`, trimmed, no duplicates, other tags kept) and publish. |

### CLINK Offers

| Command | What it does |
|---|---|
| `amy offer info NOFFER` | Decode a `noffer1…` pointer (pubkey, relays, price type/amount). Local, no network. |
| `amy offer discover NIP05` | Resolve a profile's advertised offer from its NIP-05 `.well-known` (e.g. `bob@example.com`). |
| `amy offer request NOFFER [--amount SATS] [--timeout SECS] [--follow] [--payer-data K=V,…]` | kind:21001 round-trip through the app's `ClinkOfferFlow`: publish the request, signed with a throwaway key as the app does, to the pointer's relays and print the returned BOLT11 and its `amount_check`. `--amount` is required for spontaneous offers; fixed offers default to the pointer's price. `--follow` chases an "Expired or Moved" (code 3) reply to the `latest` pointer. `--payer-data` attaches payer fields (e.g. `email=a@b.c`) for offers that require them — Lightning.Pub answers "Invalid Offer" (code 1) when they are missing. |
| `amy offer pay NOFFER --with WALLET [--amount SATS] [--max-amount SATS] [--timeout SECS] [--dry-run]` | Fetch the invoice and settle it end-to-end with a CLINK debit pointer (`NDEBIT`, `debit[:NAME]`), an NWC wallet (`nwc[:WALLET]`) or the Cashu wallet (`cashu[:MINT]`). `--dry-run` fetches the invoice and stops. Pays only an invoice for the amount asked for (`--amount`, or a fixed offer's price), else exits 1 with `wrong_amount`. A variable-price offer, which the service prices at request time, pays an invoice of up to `--max-amount` sats; without it, or above it, it exits 1 with `needs_approval` and the service's price in `invoice_sats`. A payment nobody answered for is `payment_unconfirmed` (exit 124). Only a reply signed by the offer's key is accepted; a moved offer is followed once, as in the app. |

### CLINK Debits

| Command | What it does |
|---|---|
| `amy debit info NDEBIT` | Decode an `ndebit1…` pointer (pubkey, relays, pointer id, session flag). Local, no network. |
| `amy debit add NDEBIT [--name N]` / `list` / `remove DEBIT` | Pointers kept for `--with debit[:NAME]`, in `~/.amy/<account>/debits.json`. |
| `amy debit pay NDEBIT\|DEBIT BOLT11 [--amount SATS] [--timeout SECS] [--dry-run]` | kind:21002 round-trip: ask the pointed-to wallet to pay the invoice; print the preimage or the service's GFY error. No answer is `payment_unconfirmed` (exit 124): it may still pay. |
| `amy debit budget NDEBIT\|DEBIT --amount SATS [--frequency day\|week\|month] [--timeout SECS]` | Authorize a spending budget; omit `--frequency` for a one-time budget. |

### Wait-for-condition (`await`)

Every `await` verb blocks until the condition holds, then prints the
matching event/state. All accept `--timeout SECS` (default 30); on
timeout the exit code is **124** so scripts can tell "didn't happen"
from "command crashed".

| Command | Blocks until… |
|---|---|
| `amy marmot await key-package NPUB` | NPUB has a KeyPackage discoverable on their advertised relays. |
| `amy marmot await group --name X` | You've been added to a group with that name. |
| `amy marmot await member GID NPUB` | NPUB is in GID's member set. |
| `amy marmot await admin GID NPUB` | NPUB is an admin of GID. |
| `amy marmot await message GID [--match TEXT] [--author USER] [--kind N] [--after EVENT_ID] [--since T]` | A message matching every filter given lands in GID. |
| `amy marmot await reaction / edit / delete / vote GID EVENT_ID` | That message is reacted to, edited, retracted or voted on. |
| `amy marmot await removed GID [NPUB]` / `disbanded GID` / `retention GID SECS` | Someone (default: you) is out, the group ended, or its message expiry is SECS. |
| `amy marmot await rename GID --name X` | GID's name matches X. |
| `amy marmot await epoch GID --min N` | GID's MLS epoch reaches N. |
| `amy dm await [USER] [--match TEXT] [--from USER]` | A matching DM arrives. |

### Relays

amy mirrors Amethyst's relay-settings screen with one **noun** per relay-list
kind, followed by `add`/`remove`/`set`/`clear` (a bare noun lists it) — the same
noun-first shape as `marmot group …` / `cashu mint …`:

| Noun | Kind | Notes |
|---|---|---|
| `outbox` / `inbox` / `nip65` | 10002 | NIP-65. `outbox` = write relays, `inbox` = read relays; `nip65` shows the combined read/write view. |
| `dm` | 10050 | NIP-17 DM inbox. |
| `key-package` | 10051 | MIP-00 MLS KeyPackage relays. |
| `search` | 10007 | NIP-50 search relays. |
| `private` | 10013 | NIP-37 private outbox (encrypted). |
| `blocked` `trusted` `proxy` `indexer` `broadcast` `feeds` | 10006 / 10089 / 10087 / 10086 / 10088 / 10012 | NIP-51 lists, stored NIP-44-encrypted exactly like the app. |
| `app-catalog` | 10067 | NIP-82 app catalog relays. New relays are public and unmarked; the ones that stay keep their marker and their privacy. |

Local relays (a device-only preference, no Nostr event) and named relay sets
(kind 30002) are out of scope. Edits are local-first: they build, sign, and
store the new list event but do not broadcast — run `relay publish-lists`. An edit of a list your
signer can't decrypt right now fails instead of saving it without its private relays.

**NIP-65 markers.** `outbox`/`inbox` edit the one kind:10002 event and merge per
the spec: `outbox add R` on a read-only R promotes it to **both**; `outbox
remove R` on a both-R demotes it to **read** (keeps it in the inbox); dropping
the last facet removes R entirely.

| Command | What it does |
|---|---|
| `amy relay outbox add URL` / `inbox add URL` | Add URL as a write / read relay (merging to `both` if the other marker is already set). |
| `amy relay outbox remove URL` / `inbox remove URL` | Drop the write / read marker (demoting `both` to the other, or removing R). |
| `amy relay outbox set URL…` / `inbox set URL…` | Make exactly these the write / read relays. |
| `amy relay nip65 [list]` | Show the combined read/write/all view. `nip65 remove URL` drops R entirely; `nip65 clear` wipes kind:10002. |
| `amy relay <noun> add\|remove URL` | For the flat buckets (`dm`, `search`, `blocked`, …): append / drop URL. |
| `amy relay <noun> set URL…` / `clear` | Replace a bucket's whole list, or empty it. `set` needs ≥1 URL; use `clear` to empty. |
| `amy relay <noun>` | List that bucket. |
| `amy relay add URL` / `remove URL` | Fan-out to the transport lists (nip65 `both` + `dm` + `key-package`). |
| `amy relay replace NOUN OLD NEW` | NEW takes OLD's place in the list. |
| `amy relay list` | Print every configured relay bucket, and which hold an unpublished edit (`unpublished`). |
| `amy relay defaults [NOUN]` | The relays the apps start a list with. |
| `amy relay refresh [NOUN…] [--theirs]` | Read the published lists back; per list `status` is `published`, `unpublished`, `conflict`, `not_on_relays` or `missing`. `--theirs` drops an edit that conflicts with the published list. |
| `amy relay publish-lists [NOUN…] [--relay URL[,URL]] [--force]` | Broadcast the relay lists, all at once, to the union of your relays (or `--relay`); the NIP-65, DM and KeyPackage lists also go to the relays the published version named and to where such lists are looked up, so nobody keeps reading an old copy. Refuses with `unmerged_list` when the relays hold a list yours was not made on, and with `newer_list` when a newer one replaced your edit (printed under `replaced`, to make again); `--force` overwrites either. Exits non-zero when a list reached no relay. A relay new to your outbox also gets your profile, follows and settings lists. |
| `amy relay auth [list]` / `allow URL` / `deny URL` / `forget URL` | This account's per-relay NIP-42 login exceptions, which outrank `relay-auth-policy`. |
| `amy relay local [list\|add\|remove\|set\|clear]` / `amy relay local sync` | Relays on this machine or network that keep a copy of your data (a local setting, never published), and the copy itself. |
| `amy relay gather [--from URL[,URL]] [--since TS] [--until TS] [--kind K,…] [--negentropy] [--resume]` | The app's Relay Sync: copies your events to your outbox, mentions of you to your inbox and DMs to your DM relays, from the relays you list or `--from`. A copy that was cut short goes on with `--resume`. |
| `amy relay move --to URL [--from URL] [--roles R,…] [--keep-old]` | The app's Move: tests URL, copies what `--from`'s lists hold there, verifies, then puts it in `--from`'s place in the list as published now; the relays that left hear of the new list too. Lists stay as they are when the copy is incomplete, or without `--from`. |
| `amy relay checkup URL [--roles R,…]` | Tests one relay for a job, listed or not. |
| `amy relay checkup --send-lists` / `--remove-dead --yes` / `--dry-run` | The report's two fixes: republish your lists where they are old or missing, and drop relays that never answered from your lists, as published now (a relay added elsewhere stays). |
| `amy relay checkup [--roles outbox,inbox,dm,key-package,private,indexer,search,broadcast,proxy,feeds,trusted] [--timeout SECS]` | The app's Relay Checkup (commons `RelayCheckup`) over the account's relay lists as the local store holds them: per relay, the connection, NIP-11, the user's own ephemeral write (roles the user writes to), a stranger's write (inbox: a tagged 20166; DM inbox: an empty, expiring 1059, both from a throwaway key), the role's events compared with the role's other relays, an anonymous read (DM and private relays must refuse it, outbox and key package relays must serve it), and a NIP-50 search. Prints `roles` (count advice), `findability` (0/3/10002/10050/10051 on indexers + outboxes), `relays` (verdict per role, every check, raw `evidence`) and `problem_count`. `--timeout` (default 180 s) stops the run and reports what finished, exiting 124. Exits 1 when the run could not check (`failure`: no relays, offline, signer). |
| `amy relay probe [--timeout SECS] [--concurrency N] [--file PATH]` | The relay census: mass-connect every relay the local store knows (all stored kind:10002 relays + the reachability cache) in parallel waves and record live/dead + measured `rtt-open` into the NIP-66 reachability cache (kind:30166). Reachability-aware commands (`graperank crawl`/`refresh`) read it to skip dead relays and pre-connect live ones. (`amy graperank probe` remains as an alias.) |

### Local store maintenance

The shared store lives under `~/.amy/shared/` — a SQLite `events.db` by
default, or the `events-store/` file tree when `AMY_STORE=fs` (see
[DEVELOPMENT.md](./DEVELOPMENT.md)).

| Command | What it does |
|---|---|
| `amy store stat` | Event count, kind histogram (`by_kind`) + disk usage (mtime range on the fs backend). |
| `amy store sweep-expired` | Delete events past their NIP-40 expiration (`swept`: how many). |
| `amy store scrub` | fs: rebuild `idx/` from canonical events; sqlite: no-op. |
| `amy store compact` | fs: drop dangling index entries; sqlite: `VACUUM`. |
| `amy store reindex-fts` | Rebuild the NIP-50 search index (after a searchable-kinds change). |
| `amy store query [filter flags] [--count\|--ids]` | The stored events a filter matches, newest first (`--limit` 100 by default, 0 for all). |
| `amy store import FILE\|- [--no-verify]` / `export [filter flags] [--out FILE]` | Load or write events one JSON per line, gzipped for `.gz`. |
| `amy store delete <filter flags> --yes` | Drop matching events from this store only (no filter at all needs `--all`). |
| `amy store missing-outbox` | Authors with stored events but no kind:10002. |

---

## Output: text by default, JSON on demand

By default amy writes a YAML-ish, colored, human-readable result to
stdout. Pass `--json` and stdout becomes a single-line JSON object —
same data, stable snake_case keys, ready for `jq`:

```bash
$ amy --json whoami
{"name":"alice","npub":"npub1th9z…","hex":"5dca27ae…","data_dir":"/home/me/.amy/alice"}

$ amy --json marmot group create --name "Lunch" | jq -r .group_id
ab12cd34…
```

Errors mirror the same rule. Default:

```text
$ amy marmot group show abc123
error: not_member: abc123        # exit 1
```

Under `--json` the error goes to stderr as `{"error":"not_member","detail":"abc123"}`.

Color auto-disables when stdout is a pipe; force it with `CLICOLOR_FORCE=1`,
turn it off entirely with `NO_COLOR=1`.

**Exit codes** — the real signal for scripts. The error **code string picks
the exit code**: `bad_args` → 2, `timeout` → 124, every other code → 1.

| Code | Meaning |
|---|---|
| 0 | success |
| 1 | runtime error (network, permission, `rejected`, `not_member`, …) |
| 2 | bad arguments — **any** `bad_args`, including unknown flags and malformed values |
| 124 | timed out — `await` verbs, `pow mine`, offer/debit round-trips; and `payment_unconfirmed`, a payment that may still go through: never pay again |

Notable error codes (the full canonical list is in
[DEVELOPMENT.md](./DEVELOPMENT.md)):

- **`no_relay_served`** (exit 1) — `amy fetch` got nothing because every
  queried relay `CLOSED` the request, refused it for auth, could not be
  reached, or stayed silent past `--timeout`. The payload's `relay_errors` maps each relay to `{reason, message}`,
  the relay's own words — so an empty result is never mistaken for an empty
  relay. With some relays serving, the fetch succeeds and still reports the
  refusers under `relay_errors`. A plain fetch reports a relay that never sent
  EOSE within `--timeout` the same way, with reason `timeout`.
- **`incomplete`** (exit 1) — an `amy fetch --paginate` walk delivered events
  and then gave up (refused, unreachable, or silent past its re-asks). What
  arrived is still written (stdout, or `--out`); the error carries `count`,
  `out`, `incomplete_relays` (relay → events it delivered) and `relay_errors`,
  so a script never mistakes a partial export for a full one.
- **`rejected`** (exit 1) — a publish was refused by **every** targeted
  relay **and at least one relay actually answered `OK false`**; the payload
  carries `event_id` + `rejected_by`. When every failure is transport-level
  (unreachable, dropped, silent past the window) the code is `timeout`
  (exit 124) instead — retry a flaky network, don't give up on a rejection
  no relay voiced. Partial acceptance still exits 0 and reports
  `published_to` / `rejected_by`. `rejected_by`
  is a list of `{relay, reason}` objects — the reason is the relay's own
  NIP-01 OK message (`blocked: …`, `rate-limited: …`), a connect error, or
  `no response within timeout`, so "why didn't it post?" answers itself:

  ```text
  $ amy notes post "hi"
  …
  rejected_by:
    - relay:  wss://nostr.wine/
      reason: blocked: not on the allowlist
  ```
- **`bad_args`** (exit 2) — also raised for **unknown flags** (`--limt 5`
  fails instead of silently no-oping) and malformed numeric / relay-URL /
  `--author` / `--id` values.
- **`timeout`** (exit 124) — every timeout error, not just `await`.

**Argument-parsing conveniences:**

- `amy <cmd> --help` prints that command group's usage (and an unknown
  sub-verb echoes the expected verb list). An unknown top-level verb prints
  a one-screen verb list; `amy --help` remains the full reference.
- A literal `--` ends flag parsing — everything after it is positional even
  if it starts with `--` (`amy notes post -- "--good morning"`).

---

## Multi-account workflows

`amy` is built to host more than one identity per machine. The layout
matches that:

```
~/.amy/
├── current                    # marker: which account `amy use NAME` pinned
├── operator/                  # machine-level GrapeRank operator keys (no account)
├── shared/
│   ├── events.db              # the shared event store — SQLite, the default
│   └── events-store/          # …or this file tree instead, when AMY_STORE=fs
├── alice/
│   ├── identity.json          # keypair (or reference to keychain entry)
│   ├── state.json             # sync cursors
│   ├── marmot.lock            # one amy at a time in the Marmot groups (cordn.lock: in cordn's);
│   │                          # the others wait up to 2 minutes, then fail with `busy`
│   ├── aliases.json           # local name → npub map
│   ├── relay-list-misses.json # follows with no relay list, not asked again for 24 h
│   ├── cashu.json             # NIP-60 NUT-13 counters
│   ├── cashu-unsaved.json     # ecash a mint may have issued that was not saved
│   ├── concord.json           # Concord community secrets
│   ├── concord-invites.json   # declined Concord Direct Invite wrap ids
│   └── marmot/                # MLS state per group
└── bob/
    └── …
```

A `concord.json` or `concord-invites.json` that is there but does not read stops the command with
`unreadable_file` and is left as it is, since the next save would replace the keys in it.
The same goes for `cashu.json`, `cashu-unsaved.json`, `nwc.json` and `debits.json`: read as empty,
the first would have the wallet use its secrets twice.

**Account selection** when you don't pass `--account`:

1. If `~/.amy/current` is set, use it.
2. Else if exactly one account exists, use it (silent auto-pick).
3. Else — for a **read-only** verb, run **anonymously**; for a **signing**
   verb, error and list the candidates so you can disambiguate.

**No account? Reads still work.** Verbs that only query relays or the shared
event store — `fetch`, `subscribe`, `count`, `publish` (broadcasts a
pre-signed event), `outbox`, `search`, `sync`, `store …`, the read halves of
`profile`/`notes`/`git`/`podcast`/`podcast20`, `nsite`/`napplet` fetch/serve/
list, `blossom download`/`check`, `offer`/`debit info`, and every stateless
primitive — run against an empty `~/.amy/` with a throwaway key. They read
fine; they just can't authenticate. Only verbs that **sign or encrypt with
your key** (post, edit, follow, dm, marmot, zap, relay-list edits, blossom
upload/list/delete, cashu, …) require an account — and say so.

`amy use NAME` writes `~/.amy/current`; `amy use --clear` removes it.
For one-off override, prepend `--account NAME` to any command.

`init` and `create` write a self-entry into `aliases.json` so you can
refer to your own account by name in future commands. Aliases **resolve in
every user slot**: anywhere a command takes a USER (`amy dm send bob "hi"`,
`amy follow bob`, `amy profile show bob`, …) the input is checked against
`aliases.json` first, then parsed as npub/nprofile/hex/NIP-05.

For the deeper layout (events-store internals, relay-routing rules, the
public-contract guarantees) see [DEVELOPMENT.md](./DEVELOPMENT.md).

---

## For agents and scripts

Three contracts keep amy machine-safe:

1. **One JSON object per success on stdout** under `--json`. Stable
   snake_case keys; keys never disappear silently.
2. **Errors as JSON on stderr** under `--json`: `{"error":"...","detail":"..."}`.
3. **Exit codes mean specific things** (table above) — `124` for a
   timeout in particular lets you distinguish "condition never
   happened" from "the command itself crashed", and `rejected` (exit 1)
   means no targeted relay accepted a publish.

### Recipes

```bash
# Capture a fresh group's id.
GID=$(amy --json marmot group create --name "ops" | jq -r .group_id)

# Add several members at once and report which KeyPackages were missing.
amy --json marmot group add "$GID" npub1aaa npub1bbb npub1ccc \
  | jq -r '.added[] | select(.status != "ok") | "missing: \(.pubkey)"'

# Wait up to 5 minutes for a particular message and capture its event id.
EVT=$(amy --json marmot await message "$GID" --match "deploy starting" --timeout 300 \
       | jq -r .event_id)

# Run a command per follow.
amy --json notes feed --following --limit 50 \
  | jq -r '.notes[].author' \
  | sort -u \
  | while read -r author; do
      amy --json profile show "$author" | jq -r '.metadata.name // "?"'
    done
```

### Test isolation

amy reads `$HOME` directly to find `~/.amy/`, so harnesses isolate the
exact same way `git`, `gpg`, `npm`, and `ssh` do — by overriding `$HOME`
for the subprocess:

```bash
HOME=$(mktemp -d) amy --account alice init
HOME=$(mktemp -d) amy --account alice marmot group create --name "scratch"
```

Inside the amy process there's no test mode — it just sees a fresh
`~/.amy/` and behaves like a brand-new install.

---

## Troubleshooting

- **`no account configured` / `multiple accounts in ~/.amy (alice, bob)`** —
  only **signing** verbs raise these; reads run anonymously instead (see
  "No account? Reads still work" above). Create one with
  `amy --account NAME init` (bare keypair) or `amy --account NAME create`
  (full Amethyst-style bootstrap), or pin/select one with `amy use NAME` /
  `--account NAME`.
- **`current pins 'X' but ~/.amy/X doesn't exist`** — the active-account
  marker is stale. Rewrite with `amy use OTHER` or `amy use --clear`.
- **`no_dm_relays`** — nowhere to deliver a gift wrap: the recipient (or you,
  for your own copy) has no kind:10050, no NIP-65 inbox and no relay it was
  seen on; or, with `--strict`, no kind:10050. Nothing was sent.
- **`nip17_off`** — the account's NIP-17 DMs are switched off (in the app or
  with `amy settings set nip17 off`); nothing was sent. `amy settings set
  nip17 on` turns them back on, on every device.
- **`not_member`** — the group GID is unknown to this account. Run
  `amy marmot group list` to see what you're in, or `await group --name X`
  to wait for an invite.
- **A network verb hangs** — every network verb has a relay timeout. A relay
  that let one wait it out, or could not be connected to, gets only 2 s (3 s
  for a publish) in the rest of that run, for up to a minute at a time; it is
  still asked, and still reported as not answering.
  Inspect what amy is connecting to with `amy relay list`. Wrap any
  command in `timeout(1)` if you're scripting and want a hard ceiling.
- **Nothing seems to publish** — stderr carries `[cli] …` traces with
  per-relay `OK` / `REJECT`. Capture with `2> /tmp/amy.log` and grep.

---

## Where to go next

- **[RECIPES.md](./RECIPES.md)** — task-shaped walkthroughs: run a
  relay, bunker, marmot, cashu, nsite, graperank.
- **[DEVELOPMENT.md](./DEVELOPMENT.md)** — design principles,
  architecture, the public contract, the local event store, relay
  routing, full on-disk layout, how to extend amy without breaking it.
- **[ROADMAP.md](./ROADMAP.md)** — north-star goal and the parity matrix
  tracking what's left to extract from the Android app.
- **[`plans/`](./plans/)** — design docs for cross-cutting work
  (CLI distribution, file-backed event store, NIP-17 DMs, …).
- **[Nostr NIPs](https://github.com/nostr-protocol/nips)** — the
  protocol amy speaks.
