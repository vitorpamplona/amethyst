# Deployments as a NIP: any client can find and manage the user's machines

**Date:** 2026-12-31
**Status:** Proposal, nothing built. Draft text: [`2026-12-31-nip-deployments-draft.md`](2026-12-31-nip-deployments-draft.md)
**Modules:** quartz (the kind), commons (`hosting/`)
**Builds on:** [`2026-12-20-personal-server-hosting.md`](2026-12-20-personal-server-hosting.md)

## Scope

One event kind: a private record of a machine the user rents, whatever runs on it. It replaces our
NIP-78 `AmethystPersonalServer` event, which NIP-78 says isn't for sharing between apps.

Left out on purpose:

- **Hosts' APIs.** Each company has its own, and every client needs its own adapters. The token
  stays on the device, so a second client asks the user to sign in to the host.
- **Managing the software.** geode's `stats`, `health`, `logs`, `update` and the rest are NIP-86
  methods; if others want them, that is a change to NIP-86.
- **Setup scripts.** Each app deploys its own way.

## What must change here

1. **Unknown fields.** `HostingSecrets.decodeRecord` ignores them and `PersonalServerHosting.keep`
   rewrites the whole record, so we would erase what another client wrote.
2. **One event per machine.** Today there is one record per account. A move, now nested in
   `movingFrom`, becomes two events; our own move and setup state stays in a field of ours.
3. **`resume`** continues an unfinished setup from any device's record. It must not do that for one
   another client started.
4. **Deployments that aren't geode.** The screen needs a plain view for them: name, cost, links and
   the host's actions.
5. **Migration.** Read the old event, write the new one, and write both until older versions are rare.

The kind `30786` is a placeholder. It was not in `nostr-protocol/registry-of-kinds` on 2026-12-31.
