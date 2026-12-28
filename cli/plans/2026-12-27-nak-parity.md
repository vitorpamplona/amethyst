# nak parity review

_2026-12-27. nak v0.23.0+1 (`36ae98e`) against amy at `8c8139ea`._

Goal: amy can do everything [`nak`](https://github.com/fiatjaf/nak) does. This is the review of how
far off it is. The 215 work items and the open decisions are in
[2026-12-27-nak-parity-backlog.md](2026-12-27-nak-parity-backlog.md).

## Result

amy is not close yet. The old ROADMAP tally ("24 of 34 full") was wrong: nak has 36 commands, 7 have
no amy equivalent, 1 exists only for Amethyst's own releases, and most of the rest do less than nak.

The biggest problem is not a missing command. **amy ignores input it does not understand and exits
0.** nak-style calls therefore look as if they worked:

| You type | amy does |
|---|---|
| `amy filter --kind 1 --kind 7` | keeps only kind 7 |
| `amy fetch -k 1 -a HEX` | drops both flags and queries for everything |
| `amy fetch typo --relay R` | returns whatever the relay has |
| `echo '{"kinds":[7]}' \| amy fetch --relay R` | ignores the filter |
| `amy event --kind 1 -c hello wss://R` | signs an empty note and publishes nothing |
| `amy event --created-at garbage` | signs with the current time |
| `amy count` with no relay reachable | reports `total: 0` |

All seven were run on 2026-12-27. Fixing them in the parser comes before any new verb, because every
new verb inherits them.

## Coverage by command

"Partial" means the main case works and the listed parts do not.

| nak | amy | Status | Main gaps |
|---|---|---|---|
| `event` | `event` | partial | piped events, tag shortcuts, `--pow`, `--sec`, bare output; adds a `client` tag nobody asked for |
| `req` | `fetch`, `subscribe` | partial | piped filters, repeated flags, dates, `--outbox`, `--ids-only`, `--only-missing`, `--jq`, NDJSON output |
| `filter` | none (`amy filter` only prints a filter) | missing behaviour | match events against a filter |
| `fetch` | `fetch CODE` | partial | ignores `--relay` and filter flags; one code only; no web addresses |
| `count` | `count` | partial | merged HyperLogLog estimate, failure exit code, piped filters |
| `decode`, `encode` | same | partial | lists, stdin, NIP-05, encoding from JSON; `encode` ignores bad values |
| `key` | `key` | partial | `combine` (MuSig2), `expand`, `default`, `--logn`; `validate` accepts keys off the curve |
| `kind` | `kind` | partial | registry schema, 52 kinds, fuzzy names, names in `--kind` |
| `verify` | `verify` | partial | many events, exit code when one is invalid |
| `relay` | `relay info`, `relay probe` | partial | many relays, unknown NIP-11 fields, NIP-66 event for a chosen relay |
| `admin` | `admin` | partial | `stats`, admin grants, method grants, npub inputs |
| `bunker` | `bunker` | partial | exclusive relays, authorized keys, one-time secrets, client list, QR, hand-off to a running bunker |
| `serve` | `serve` | partial | `--auth`, `--events`, `--blossom`, request log, running without an account |
| `blossom` | `blossom` | partial | many files, stdin and stdout, list to mirror pipe; `--json blossom list` fails on a non-empty list |
| `dekey` | none | **missing** | NIP-4E keys (kinds 10044, 4454, 4455) |
| `encrypt`, `decrypt` | same | partial | `encrypt` trims the text; per-call key |
| `gift` | `gift` | partial | unsigned events, streams, NIP-4E keys |
| `outbox`, `relays` | `outbox` | partial | relay-hints database, many users |
| `mcp` | none | **missing** | six tools over stdio |
| `curl` | none | **missing** | NIP-98 signed requests |
| `fs` | none | **missing** | FUSE mount, reading and writing |
| `publish` | `notes post`, `notes reply` | partial | stdin, extra tags, date, forced comment |
| `nsite` | `nsite` | partial | whole-site download, author's relays and servers; publish skips every server after the first |
| `git` | `git` | partial | `clone`, `fetch`, `pull`, `push`, `sync`, `status`, `pr pull`; verbs that read the checkout |
| `software` | `releases` | Amethyst only | publish any app, `apps`, `releases` |
| `group` | `relaygroup` | partial | forum, live chat, LiveKit, several settings, one-string addresses |
| `podcast` | `podcast` | partial | `play`, finding shows by their human author |
| `nip` | `nip` | partial | structured list, `open`, bad-number errors |
| `sync` | `sync` | partial | direct relay-to-relay sync |
| `spell` | none | **missing** | run, create and list saved queries (kind 777) |
| `profile` | `profile show` | partial | reads the user's own relays, many users, one summary |
| `validate` | none | **missing** | check events against the registry of kinds |
| `pakrr` | none | **missing** | NIP-0A write relays over the DHT or gateways |

Global options missing everywhere: `--sec` and an environment variable for a one-call key,
`--force-pre-auth`, `--connect-as`, `--nip07`, `--jq`, natural-language dates, petname paths.
Around the binary: install script, man page, shell completion, Docker, proxy variables, system CAs.

## Fix first: bugs that lose data or mislead

Found while comparing; most have nothing to do with nak. "Run" means reproduced against a live
binary, "read" means found in the code.

| Bug | Checked |
|---|---|
| `git state --branch x=…` deletes every other branch, tag and HEAD from the signed state | run |
| Re-running `git init` drops the description, servers and maintainers | run |
| `releases publish --listing` drops co-publishers (`p`) and older platforms from the listing | run |
| `relaygroup edit` publishes a partial replacement when it cannot read the current metadata | run on a group without metadata; the wipe itself is read |
| `nsite publish --server A,B` uploads to A only, then lists B as a server in the signed manifest | run |
| `~npub1…/friend` resolves to the npub, not the friend, and any argument containing an npub does the same. `dm`, `zap` and `follow` use the same resolver | run for `outbox`; the rest read |
| `relay-auth-policy never` is ignored by `fetch`, `subscribe`, `count`, `publish` and `event`, which sign the relay's challenge anyway | run |
| Gift-wrap seals carry `["client","Amethyst"]`; NIP-59 says a seal's tags must be empty. Quartz's NIP-17 path passes the same signer | run for `gift`; NIP-17 read |
| A typo in `--account` leaves an empty account that blocks every later command | run |
| The release launcher breaks through a symlink and corrupts non-ASCII text when no locale is set | run |
| The Windows arm64 zip has no native crypto or SQLite library | simulated, not run on Windows arm64 |

## Order of work

1. **Parser** (`args/*`): one lossless `Args` that fails on anything it did not use. Existing calls
   that dropped input start exiting 2, so it needs a release note.
2. **The bugs above.**
3. **Pipes** (`pipes/*`): one input reader and `--jsonl`, then the verbs adopt them. The `--json`
   envelopes stay as they are.
4. **Per-call keys** (`keys-signers/per-call-key`), which most nak scripts need.
5. **Daily gaps (P1)**: outbox routing, relay-to-relay sync, git working copy, `curl`, `mcp`,
   Blossom pipes, `serve` options.
6. **P2, then P3**: `fs`, `dekey`, MuSig2, the DHT half of `pakrr`, NIP-07.

## Design choices already settled

- **Git working copy**: run the user's `git`, as nak does, and keep quartz's reader for browsing
  without a checkout. No new dependency.
- **MCP**: hand-written stdio server over the existing verbs' actions. Tools that sign, decrypt or
  upload need their own opt-in.
- **Piped input**: a verb reads stdin when it was given nothing else to work on, or when asked with `-`.
  Reading it whenever it is piped, as nak does, hangs under agents and CI.
- **Dates, completion, suggestions**: in-house, no new dependency.

## How this was checked

21 reviewers each took one area or one cross-cutting angle and compared source and running binaries
over local relays. A second reviewer then tried to refute each area, and three more looked for
misses. That gave 540 findings, 513 of them run rather than only read. No claim was refuted, though
72 were corrected. The findings merge into the backlog's items. The seven calls in the first table,
the typo'd account, the petname, the seal tag and the AUTH reply were then reproduced a second time.

Not tested: a real browser extension, Windows, macOS, a LiveKit server, FUSE on the JVM, and most
behaviour that needs public relays.
