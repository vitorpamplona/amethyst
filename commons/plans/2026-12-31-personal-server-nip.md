# Personal servers as a NIP: any client can deploy and control them

**Date:** 2026-12-31
**Status:** Proposal, nothing built. Draft text: [`2026-12-31-nip-personal-servers-draft.md`](2026-12-31-nip-personal-servers-draft.md)
**Modules:** quartz (event kinds, methods), geode (methods, CORS), commons (`hosting/`)
**Builds on:** [`2026-12-20-personal-server-hosting.md`](2026-12-20-personal-server-hosting.md),
[`geode/plans/2026-12-20-personal-relay.md`](../../geode/plans/2026-12-20-personal-relay.md)

## What is already open, and what isn't

| Step | Today | For another client |
|---|---|---|
| Control the server | NIP-86 methods signed by the owner (NIP-98) | Works now, but undocumented |
| Find the server | NIP-78 event `AmethystPersonalServer`, our own JSON | Closed: NIP-78 says it isn't for interop |
| Install one | `SetupScript`, compiled into the app | Closed |
| Rent, reboot, resize, snapshot, destroy | Each host's own API, with a token kept on the device | Can't be a NIP; every client writes its own adapters |

So the NIP covers the first three. A client with no host adapters can still find, watch and update a
server. The host token is never shared: a second client asks the user to sign in to the host.

## What must change here

Found by reading the code on 2026-12-31:

1. **`stats` is taken.** go-nostr's `nip86` package and khatru already have a `stats` method with no
   fixed result, so a client can't tell ours from theirs. The draft uses `serverstatus`,
   `serverhealth`, `serverlogs`, `serverupdate`. geode answers both names; the app moves once
   released servers have the new ones.
2. **`stats` doesn't say where things are.** `PersonalServerAddresses` hardcodes `/dm` and
   `/private`, though geode's paths are configurable. The draft puts them in the status and record.
3. **Our record drops unknown fields.** `HostingSecrets.decodeRecord` uses `ignoreUnknownKeys` and
   `PersonalServerHosting.keep` rewrites the whole record. With two clients writing, that can erase
   the only note of a machine still billed (`movingFrom`). It must round-trip what it doesn't know.
4. **Nothing stops two clients working at once.** `resume` picks up an unfinished setup on any
   device that gets the record. The draft adds `operation`, which is advice, not a lock.
5. **One server per account.** The record is one event; the draft has one per server.
6. **No CORS on NIP-86 answers** (`Nip86HttpRoute`), so web clients can't call geode.
7. **Images aren't always pinned.** Caddy is `caddy:2.11`, and a release's geode digest is looked
   up from its tag at setup. A recipe must name digests.
8. **Which build is newest** comes from the app's own version (`ServerRecipes.geodePersonal`). With
   several clients it must come from the recipe event, or they would argue over the version.

Not checked: whether the hosts' APIs answer browsers (CORS). The setup's progress page is plain
HTTP, which an HTTPS web page can't read.

## Order

Each step is useful alone.

1. **Methods**: geode aliases, the new status fields, CORS; then the app. Nothing breaks.
2. **Record**: the kind in quartz. The app reads the old event, writes the new one, and writes both
   until older versions are rare.
3. **Recipe**: `SetupScript` with `{{name}}` parameters, published by the release under the geode
   maintainers' key, with a copy in the app for when it can't be fetched.
4. **Proof**: `amy server status|update|import` on the same `commons` actions, and one client that
   isn't ours, before the NIP is proposed as final.

## Decisions for the maintainer

- **One NIP or three?** The draft is one document. The methods could go to NIP-86 on their own,
  which is the easiest part to agree on.
- **Which key signs recipes?** It can make every new server run what it says, as root, so it should be
  a release key, not a personal one.
- **Kinds** `30786` and `30787` are placeholders. Neither was in `nostr-protocol/registry-of-kinds`
  on 2026-12-31.
- **Should a signer see which method it signs?** NIP-86's event holds only the body's hash, so a
  bunker can't tell `serverstatus` from `grantread`. A tag with the method name would fix it, in
  NIP-86 itself.
