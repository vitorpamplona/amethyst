# The assistant talks Nostr and Blossom directly

The assistant's tools were all purpose-built (post, react, read a feed, test relays). Anything they
didn't cover, such as an arbitrary filter, an event kind the app has no tool for, an AUTH-gated
relay, or a blob on someone else's server, was out of reach: it runs with no shell and no network
of its own. Two tool servers in `:features:assistant` now give it the protocol itself, at two levels each.

## `amethyst-relays` (`RelayToolServer`)

High level, on the account's own relay pool, so the user's NIP-42 policy, Tor routing and the
outbox's retries apply as they do for the app:

| Tool | Does | Asks |
|---|---|---|
| `fetch_events` | Any NIP-01 filters from any relays (`fetchAllWithHooks`, or `fetchAllPagesFromPoolWithHooks` with `all_pages`). Verifies signatures, reports each relay's outcome, stores into `LocalCache` unless `store: false`. npub/note/nevent in `authors`/`ids`/`#p`/`#e` become hex. | no |
| `count_events` | NIP-45 per relay | no |
| `sign_event` | Signs a template, returns it unpublished | every time |
| `publish_event` | Signs a template (or takes a signed event) and publishes through AUTH (`publishAwaitingOkThroughAuth`), per-relay OK. Default relays: `computeRelayListToBroadcast`. | every time |

Low level, raw sockets like the Relay Console (`RelaySession`, at most 6, built on the app's
`WebsocketBuilder`); nothing on them is automatic:

| Tool | Does | Asks |
|---|---|---|
| `relay_open` / `relay_close` / `relay_sessions` | Socket lifecycle; open returns the relay's first frames (an AUTH challenge) | no |
| `relay_send` | Any frame but EVENT and AUTH; waits for that subscription's EOSE/CLOSED/COUNT/NEG answer | no |
| `relay_read` | Frames since the last read, waiting for one | no |
| `relay_auth` | Signs the session's last challenge (kind 22242) and returns the OK | once |
| `relay_publish` | EVENT on the session, signed here if a template | every time |

## `amethyst-blossom` (`BlossomToolServer`)

High level on `AppServices.blossomClient` (BUD-01/02/04): `blossom_list`, `blossom_check`,
`blossom_download` (verifies the sha256; text shown, images handed to the model as pictures) run
without asking; `blossom_upload` (exact bytes, no re-encoding, to all of the user's servers by
default) and `blossom_delete` ask every time; `blossom_mirror` asks once.

Low level on the app's OkHttp clients (`IRoleBasedHttpClientBuilder`): `blossom_get` (GET/HEAD, may
sign a `get`/`list` token) runs without asking; `blossom_http` (any method, headers, body from a
file or text, any signed kind 24242 verb; hash and size default to the body's) asks every time.
An `Authorization` header can only come from `auth`, which signs it with the user's key.

## Approvals

The line is "does it act as the user?" Reading, counting, raw REQs and opening sockets don't.
Signing does, and a signed event outlives the call (anyone holding it can publish it), so
`sign_event` asks as often as publishing does. Cards (`CardKey.EVENT_*`, `RELAY_AUTH`,
`BLOSSOM_*`) name the kind, the content, the tags and where it goes, and warn when a replaceable
or addressable event of the user's would replace the current one (kind 3 wiping a follow list).

## Tests

`RawNostrToolsTest` (argument parsing, frames, sessions on a fake socket);
`RelayToolServerLiveTest` (a real `Account` and `NostrClient` against in-process `NostrServer`s, one
behind `FullAuthPolicy`); `BlossomToolServerLiveTest` (the app's `BlossomClient` against a
MockWebServer Blossom stand-in that checks each signed token).

## Open

- Sessions belong to the assistant screen (`AssistantExtraTools`): they survive a nav change and
  close when the screen leaves composition or the account changes. At most 6 are open at once.
- `fetch_events` stops collecting at 5,000 events; `blossom_upload` still reads the whole file
  (up to 100 MB) into memory before hashing.
- `blossom_download` and `blossom_get` reach any http(s) address without asking, the local network
  included (the app's own local Blossom cache is one such address).
- No NIP-44/NIP-04 encrypt or decrypt tool yet; `read_private` covers the user's own private data.
