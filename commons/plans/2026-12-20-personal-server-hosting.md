# Deploy and run your own relays and Blossom server from Amethyst

**Date:** 2026-12-20
**Status:** Proposed, not started
**Modules:** commons (hosting, DM deletion), commonsUI (screens), assistant (tools), quartz (`DeletionIndex`)
**Companion:** [`geode/plans/2026-12-20-personal-relay.md`](../../geode/plans/2026-12-20-personal-relay.md)
(the server being deployed)

## Goal

The user picks a hosting provider, signs in, and Amethyst creates their server, adds it to their
relay and media lists, and keeps it updated. Every user has their own account with the provider,
and pays the provider directly. Amethyst holds no account, takes no payment and runs no backend.
Most users won't have an account yet, so the app guides them through creating one.

The model is [Shakespeare](https://gitlab.com/soapbox-pub/shakespeare)'s: one adapter per
provider, calling its API straight from the app. It is AGPL-3.0 and Amethyst is MIT, so **take the
design, never the code**. Two things differ: it ships OAuth client secrets inside the app, which
we must not, and it only pushes a build, while a relay holds data that has to survive updates.

## Part A: delete spam DMs

Useful on any DM relay that honors recipient deletions, so it ships on its own. The personal
relay depends on it: `/dm` accepts every sender.

**What works.** Quartz's stores treat a wrap's recipient as its owner (`Event.owner()`), so a kind
5 signed by the user removes the wrap and blocks it from being stored again.

**What's missing.**

- `Account.delete` keeps only notes the user wrote, so nothing can delete a received DM.
- `DeletionIndex.hasBeenDeleted` checks `event.pubKey`, the throwaway key, so a deleted wrap comes
  back from another relay or on another device. Already noted in quartz's
  `plans/2026-06-12-giftwrap-deletion-requests.md`; use `owner()` there and finish that plan.

**Build.**

1. The `DeletionIndex` fix in quartz, then its live cascade in `EventCache`.
2. `Account.deleteReceived(notes)`: kind 5 for each `rumorHost` wrap id, at most
   `DeletionActions.MAX_TARGETS_PER_EVENT` per event. Never e-tag the message's own id, which is
   private. Send it only to the user's DM relays and the relays the wrap was seen on, not through
   `computeDeletionRelays`, which adds the public outbox.
3. UI: delete on one conversation, and "Delete all from outside my network" in New Requests,
   confirmed with the number of people and messages.

**Safety.** Deleting can't be undone. The bulk action takes only rooms where
`isKnownChatroom` is false (not followed, not in the network, never written to, not pinned), and
is off unless a trust network is active and fully loaded. Wraps that fail to decrypt are never
included: it may be the signer that failed, or another protocol's wrap. Automatic deletion is a
later opt-in.

## Part B: hosting

### Pieces, in `commons/hosting/`

- **`HostingProvider`**, one per host: sign in, list regions and sizes with prices, create, status,
  logs, update, back up, restore, resize, destroy. Every step can be resumed, because a phone can
  die halfway; a failed create cleans up or says what is left and still billed.
- **`ServerRecipe`**: a server the app knows how to run. Image pinned by **digest**, version,
  settings form, variables, ports, volume, minimum memory, the roles each address serves and how to
  check health. The first is geode in personal mode. The catalog ships with the app; publishing it
  as signed events, and adding other relays and Blossom servers, comes later.
- **`Deployment`**: provider, resource ids, recipe version, settings, addresses. Saved as an
  encrypted app-data event, so another device can sign in and take over.
- **Provider tokens** stay in the device's secure storage. They are never synced, logged, or shown
  to the assistant. The user's nsec never reaches the server.

### Providers

Checked 2026-12-20.

| | Sign-in | Image and update | Disk | Cost |
|---|---|---|---|---|
| **Railway** | OAuth with PKCE, no secret | `serviceCreate` and `serviceInstanceUpdate` both take `source.image` (read from its live schema) | 5 GB on Hobby, 50 GB on Pro (up to 1 TB) | From $5/month, $5 usage included; RAM $10/GB |
| **Fly.io** | Pasted token; no OAuth found | Documented REST for both | Priced per GB ($0.15/month) | 512 MB $3.69/month |
| **DigitalOcean** (later) | OAuth with PKCE, no secret | A bare server: we would own OS updates, TLS and the hostname | | Not checked |

**Which goes first is decided by a trial**, not here. Railway has the easier sign-in but its 5 GB
plan works against "no storage limits". Fly.io has the disk but its docs only show tokens created
from a command line, which a phone user doesn't have. The trial must answer, for each:

- Sign-in: does Railway's OAuth redirect back to a mobile app, and may it create projects? Can a
  Fly.io token be made on its website?
- Do WebSockets and HTTPS work on the generated hostname?
- Does an image update keep the volume, and how long is the server down?
- Can it pull `ghcr.io/vitorpamplona/geode` by digest?
- What does sign-up ask for (email, card, phone, ID check), and does any of it need a desktop
  browser?
- Can the smallest plan that fits the server be chosen during sign-up, or only afterwards?

The trial is run by a person on a fresh account, created by following the app's own sign-up guide
(below). That tests the guide at the same time. An agent can't sign up or enter payment details.

### Creating the provider account

Each `HostingProvider` comes with a guide, as data beside the adapter, so it can be updated
without new code:

- **Before**: what the user will need (an email, a payment card, any phone or ID check), the
  plan to choose and its monthly price, and what the free allowance covers. Prices carry the date
  they were last checked.
- **Sign-up**: opens the provider's sign-up page in the system browser (Custom Tabs, the iOS auth
  session, the desktop's default browser), never in an in-app WebView, which providers block for
  sign-in and which would let the app see the password.
- **Back in the app**: the app notices the return (the OAuth redirect, or the app regaining focus
  for a pasted token) and continues where it stopped. Leaving halfway loses nothing.
- **Tokens, where there is no OAuth**: numbered steps to the page that makes one, which scopes to
  pick, and a paste field that checks the token with one read call before going on.
- **Billing**: the guide names the provider's own spending-limit or alert setting and asks the
  user to set one. The bill comes from the provider, not from Amethyst.
- **Already have an account**: skip straight to sign-in.

Every step, link and price in a guide is re-checked against the provider before each release
that changes it.

Every guide string is in `commonsUI` and translated into every locale like any other string.

### Setup

1. Pick a provider, create an account with the guide if needed, and sign in.
2. Pick a size and region, with the monthly price shown.
3. Confirm the settings the app already knows: owner, trust provider, minimum score. With no
   provider, run the existing Brainstorm onboarding first.
4. Create, wait until healthy, run the Relay Checkup on each address.
5. Offer to add the addresses to the Home, Inbox, DM, Private and Blossom lists, keeping the
   existing relays, and to import old posts.

The Checkup sends a stranger's reaction and expects an inbox to take it
(`RoleExpectations.strangerWrite`). On a WoT relay the refusal is the right answer, so it needs to
know which addresses are WoT-gated.

### Updates

Amethyst offers the version in its catalog and the user confirms. Back up, change the image, wait
for health, run the Checkup. If it fails, restore the previous image, and the backup too if the
database was migrated. Security updates are flagged.

### Moving and leaving

Changing provider changes the hostname. Create the new server, copy with NIP-77, swap the lists
with the existing relay Move tool, then destroy the old one. Destroy asks twice, names what is
lost and offers an export. A custom domain, optional, makes a move invisible.

### The assistant

Deploying and updating are ordinary code that works without an AI key. The assistant gets tools
over the same actions: read status and logs, explain a failure, propose a fix. Anything that costs
money, restarts the server or deletes data shows an approval card every time.

## Order

1. Part A.
2. The server: steps 1 to 5 of the geode plan, ending with the memory test. Can run beside Part A.
3. Blossom server (geode plan, step 6).
4. The provider trial, on a fresh account made with the sign-up guide, which is written first.
5. First adapter, then setup, status and update screens, checked on Android, iOS and Desktop.
6. Second adapter, then the assistant's tools.
