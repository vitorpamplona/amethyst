# Deploy and run your own relays and Blossom server from Amethyst

**Date:** 2026-12-20
**Status:** In progress. Part A done; Part B built except OAuth (2026-12-22): the setup script with
its update unit, the DigitalOcean adapter with a pasted token, setup, status, lists, connect and
update screens, DigitalOcean and Hetzner, maintenance (logs, restart, snapshots, resize) and the
assistant's server tools. LunaNode as the bitcoin host. Not yet: OAuth, the real-account test, LNVPS (see "Built so far")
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

The servers are plain VPSes, not container platforms: the app rents a small Linux machine on the
user's account and the machine runs a setup script the app writes. So the work splits in two:

- **`HostingProvider`**, one small adapter per host, because no two hosts share an API and no
  multi-cloud library runs on a phone: sign in, list regions and sizes with prices, create a
  machine with a setup script (cloud-init `user_data`), status, resize, snapshot, firewall,
  destroy, and where the bill is. Every step can be resumed, because a phone can die halfway; a
  failed create cleans up or says what is left and still billed.
- **Everything inside the machine is shared** by every host: the setup script, updates, health,
  backups, logs, the Checkup and moving. It talks to the server, not the host, so a new host costs
  one adapter and a sign-up guide.
- **`ServerRecipe`**: a server the app knows how to run. Image pinned by **digest**, version,
  settings form, variables, ports, volume, minimum memory, the roles each address serves and how to
  check health. The first is geode in personal mode. The catalog ships with the app; publishing it
  as signed events, and adding other relays and Blossom servers, comes later.
- **`Deployment`**: provider, resource ids, recipe version, settings, addresses. Saved as an
  encrypted app-data event, so another device can sign in and take over.
- **Provider tokens** stay in the device's secure storage. They are never synced, logged, or shown
  to the assistant. The user's nsec never reaches the server.

### The machine

The setup script installs Docker, runs the recipe's image by digest with its data on a volume,
turns on unattended OS security updates and the firewall (80, 443, SSH from nowhere by default),
and gets a certificate. The server's own management endpoint (geode plan, step 8), signed with
the owner's key over NIP-98, is how the app reads health and logs and changes the image later, so
updates need no SSH and no provider token.

HTTPS needs a name or an address:

- **By default, a Let's Encrypt certificate for the machine's IP address** (generally available
  since 2026-01-15; short-lived, about 6 days, renewed by the server). No domain, nothing to buy.
- **The host's own hostname where it is usable**: Linode's `*.ip.linodeusercontent.com` and
  Scaleway's `*.pub.instances.scw.cloud` resolve and are on the Public Suffix List, so each user
  gets their own certificate limit. Hetzner's and Vultr's are not usable (not on the list, or
  resolving to 127.0.0.1). sslip.io and nip.io are not on the list, so every user would share one
  limit: not used.
- **An optional custom domain**, the user's, pointed at the address. It also makes a move between
  hosts invisible.

### Providers

Checked 2026-12-20. Monthly prices for a 1 GB size. The memory test (geode plan, "Memory") shows
512 MB is enough, so where a host sells a 512 MB size the app can offer it too; check those
prices before the guide quotes them.

| | Sign-in | Price | Why |
|---|---|---|---|
| **DigitalOcean** (first) | OAuth with PKCE for public clients, scoped tokens | $6, 25 GB, 1 TB traffic | Best sign-in, worldwide regions |
| **Hetzner** (second) | One pasted token per project | €5.49, 20 GB, 20 TB; arm64 4 GB €6.49 | Cheapest real capacity; may ask for ID; was out of stock in some regions |
| **LunaNode** (bitcoin, built) | Pasted API ID and key | $3.50, 1 GB, 15 GB | Prepaid credit by card or bitcoin, added in its panel; Toronto only |
| **Sovereign Hybrid Compute** (bitcoin, built) | Pasted Full-scope API key, up to 730 days | $7.32, 4 GB, 8 GB | Bitcoin and Lightning only, no ID; Texas and Kansas; each order is an invoice; its status page showed poor uptime in Dec 2026 |
| **LNVPS** (Lightning, later) | NIP-98, the user's Nostr key | Custom plans, priced by a call | Its VPSes take no setup script (it writes its own cloud-init): needs the SSH path. Its managed apps need none: geode has an image and a catalog entry for them (`geode/packaging/lnvps/`), not yet published there or orderable from the app |
| **Linode**, **Vultr** (later) | Linode: scoped pasted token (its public OAuth gives 2-hour tokens with no refresh). Vultr: one unscoped key | $5 | Linode's hostname works; Vultr has 33 regions and BitPay |
| **Bring your own server** | SSH key the app makes | The user's | For any host without a create API: the app runs the same setup script over SSH |

Ruled out: netcup, 1984, Njalla, IONOS's consumer VPS, Bluehost and VPSDime (no API to create a
machine, or every order reviewed by hand); Netlify and Heroku (no long-running server or no disk
that survives); Contabo, OVHcloud, AWS Lightsail, IONOS Cloud (password grants, app secrets, IAM,
or business-only sale). Oracle's free tier reclaims idle machines.

The first adapter is tested by a person on a fresh account, created by following the app's own
sign-up guide (below), which tests the guide at the same time. An agent can't sign up or pay. The
test answers: what sign-up asks for (email, card, phone, ID), whether any of it needs a desktop
browser, whether OAuth returns to the mobile app, how long create takes until the certificate is
issued, and whether an image update keeps the volume.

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

Amethyst offers the version in its catalog and the user confirms. Take a provider snapshot, tell
the server to switch image (management endpoint), wait for health, run the Checkup. If it fails, restore the previous image, and the backup too if the
database was migrated. Security updates are flagged.

### Moving and leaving

Changing provider changes the address, unless the user has a domain. Create the new server, copy with NIP-77, swap the lists
with the existing relay Move tool, then destroy the old one (built: see "A move to a new server" below). Destroy asks twice, names what is
lost and offers an export. A custom domain, optional, makes a move invisible.

### The assistant

Deploying and updating are ordinary code that works without an AI key. The assistant gets tools
over the same actions: read status and logs, explain a failure, propose a fix. Anything that costs
money, restarts the server or deletes data shows an approval card every time.

## Built so far (2026-12-21)

In `commons/hosting/` unless noted:

- `HostingHttp` (OkHttp on Android and Desktop, Ktor on iOS) and `HostingSecrets` (the token and
  the `Deployment` in each platform's `SecureKeyStorage`), both on `AppServices`.
- `ServerRecipes.GEODE_PERSONAL`. Its image is a tag until the first geode release with
  `[personal]` is out; then pin its digest. Caddy (`caddy:2.11`) is the TLS front.
- `SetupScript`: the cloud-init script. It finds the address, adds swap (best effort), turns on
  unattended upgrades and a firewall that allows only 80 and 443, writes `geode.toml` and the
  Caddyfile through quoted heredocs, and runs both containers. geode runs with
  `MALLOC_ARENA_MAX=2` and `MaxRAMPercentage=50`, its data on a Docker volume. Caddy gets a Let's
  Encrypt certificate for the bare IP (`profile shortlived`). `PersonalServerSettings` lets only
  hex keys, a plain relay address and a number into it.
  Checked:
  - shellcheck passes.
  - The script ran in Ubuntu 24.04 with apt, docker and ufw stubbed, and wrote the files
    intended.
  - `caddy validate` accepts the Caddyfile.
  - geode boots in personal mode from the generated `geode.toml`.
- No setup fails silently (added 2026-12-22, after the first live DigitalOcean run waited 20
  minutes on a droplet whose setup had stopped at `docker pull`: `geode:1.23.0` isn't published).
  - Before renting anything, `create()` asks each image's registry for its manifest
    (`ImageRegistry`, anonymous, through the registry's `Bearer` challenge). A registry that says
    404 stops it with the image's name; one that can't be asked doesn't.
  - The script names each stage and writes it to `http://<address>/amethyst-setup`
    (`SetupReport`): `running <stage>`, `failed <stage>` plus the log's last 30 lines, or `done`.
    Python's `http.server` serves it from the first second (cloud-init runs on Python, so every
    image has it); Caddy takes port 80 over and serves the same file from an `http://` site that
    sends everything else to HTTPS. A failure anywhere writes the report from the `EXIT` trap.
    The setup now ends when the relay answers over HTTPS on its certificate, or fails after 10
    minutes with Caddy's and geode's last lines.
  - While it waits, the screen shows the address and the stage; a failed report ends the wait
    at once, with the stage and the log. The report is public: stage names, package and image
    names, the address.
  - Checked: shellcheck; the script in Ubuntu 24.04 with the geode pull failing as on the
    droplet, which served `failed images` and the daemon's "manifest unknown" on port 80;
    `caddy:2.11` serving the report and redirecting the rest.
- DigitalOcean files each droplet under a "Personal Relays" project, made the first time, instead
  of the account's default one. Best effort: a token without the project scopes leaves it there.
- The app suggests the size and the place (added 2026-12-23). The plan step opens on one card,
  the suggestion, with "Change" for the full grid.
  - Size: the recipe's floor is 1 GB (`minMemoryMb`). On 512 MB a fresh geode, idle with its
    trust list loaded, used 300 of 458 MB and 400 MB of swap. The suggestion is the cheapest plan
    worth offering in the chosen region.
  - Place: the device's IANA time zone (`LocalClock.zoneId()`) mapped to coordinates through the
    tz database's `zone.tab` (public domain, `ZoneCoordinates`), then the nearest region
    (`RegionCoordinates`: a table per host, or the coordinates Hetzner's `/locations` sends).
    Regions within 500 km of the nearest count as near, and among those the lower price wins,
    then the nearer place, then the newest data center (`nyc3` over `nyc1`). Nearness beats
    price across an ocean: a US user gets Hetzner's US locations though Europe is cheaper.
  - No network call and nothing leaves the device. Measuring latency to each region would be
    more accurate but sends the user's IP to every region; left for an opt-in later.
  - A zone with no place (`UTC`) falls back to the cheapest plan's first region and says "the
    lowest price" instead of "near you".
- A new server joins the account on its own (added 2026-12-23). The first time a server this
  device created answers (`Deployment.joinOnFirstAnswer`, cleared and synced once done), the app
  adds it to every list that lacks it and makes its Blossom the default file server, so post media
  and encrypted DM files go there. A banner offers Undo, which removes exactly what was added and
  puts back the previous file server. A server connected by address is never joined on its own.
  Destroying asks to remove it from the lists too (on by default); if it was still the default
  file server, the first other server of the user's Blossom list takes over, else the app's default.
- `HostingProvider`, and `DigitalOceanProvider`: account check, sizes with regions and prices,
  droplet create with `user_data`, status, destroy.
- `PersonalServerHosting`: the steps (pick host, sign in, pick plan, creating, running, failed).
  It saves the `Deployment` the moment the host returns a machine and resumes from it. It
  waits for NIP-11 over HTTPS, then reads `stats` (`PersonalServerStatus`, NIP-86 + NIP-98
  through the existing `Nip86Executor`). The low-disk warning shows under 10% or 2 GB free.
- `commonsUI` `settings/hosting/PersonalServerScreen` at `Route.PersonalServer`, listed in
  Settings as "Your own server". Strings are in every locale.

Added 2026-12-22:

- **Setup step 5** (`PersonalServerLists`): "Use your server" adds the addresses to Home, Inbox,
  DMs, Private and the Blossom list, keeping what is there, each through its list's own save
  (Home and Inbox in one NIP-65 event). "Bring your history" opens the Relay Move tool in copy
  mode for each address now in a list.
- **Connect a server you already have**: the deployment lives in one device's secure storage, so
  a second device (or a server set up by hand) connects by address. The app proves it is the
  owner's by reading `stats`, which only the owner's NIP-98 passes, and keeps it as
  `Deployment.EXISTING`: it can be forgotten on this device, never destroyed from it.
- **Updates.** geode's owner-only `update` method (`PersonalUpdate`) takes only a `sha256:` digest
  and writes it to `/opt/amethyst/update`, shared with the host. The setup script's
  `amethyst-update.path` unit runs `update.sh`: pull that digest of the recipe's repository, back
  up the databases (not the blobs), restart geode through the same `start-geode.sh` the setup used,
  wait two minutes for NIP-11 on loopback, and on failure restore the databases and the previous
  image. `stats` reports `current`, `wanted` and the last result; the app offers "Update" when
  the recipe's digest differs and shows the reason of a rollback. Nothing is offered while the
  recipe is on a tag. Checked: shellcheck; `update.sh` in Ubuntu 24.04 with Docker stubbed (an
  update, a rollback that restores the migrated database, a refused wish, a no-op, a failed
  pull); `systemd-analyze verify` on both units; the image's user writes the shared folder once
  `start-geode.sh` chowns it to the uid it reads from the image. Not checked: the path unit firing
  on a real machine, and a real two-release switch. A provider snapshot before an update is left
  for later; the database backup covers the migration case.
- **Hetzner** (`HetznerProvider`): a project token pasted like DigitalOcean's (Hetzner has no
  OAuth); servers on `ubuntu-24.04`, picked by the API for the type's architecture, so Arm types
  run the arm64 image. Prices differ by location, so a type becomes one plan per price, with
  the locations where it is orderable now (`locations[].available`). Prices are net, and the
  primary IPv4 is billed apart, about €0.50 a month. Its API (`api.hetzner.cloud`) and console
  don't answer from the network this was built on, so the adapter follows hcloud-go's `schema`
  package and is tested on scripted answers only; the console links (`/projects`, `/invoice`,
  `/signUp`) need checking in the real-account test.
- **The Checkup** needed no change: geode's refusal, `restricted: not in the owner's web of
  trust`, is already `RESTRICTED`, which an inbox rates `TRUSTED_ONLY` (good). A test pins it.

- **The server follows the user to every device** (`DeploymentSync`, `AccountDeploymentSync`).
  The record (`DeploymentRecord`: the deployment or none, and when it was set) goes out as a
  NIP-78 app-data event, `d` = `AmethystPersonalServer`, NIP-44 encrypted to the user's own key,
  on the outbox and private storage relays, on every change: made, addressed, updated,
  destroyed or forgotten. The host token never goes. It loads with Amethyst's synced settings:
  the account's startup subscription asks for both `d` tags in one filter, so the record is in
  the cache before the screen opens, and the screen makes no request of its own. The newer of
  the device's copy and the cache's wins, also when one arrives while the screen is open
  (`PersonalServerHosting.run`), except while the user is in a step (signing in, picking a plan,
  connecting): the next open picks it up. An older copy from the relays gets this device's; none
  at all is left alone, since the relays' copy may still be on its way. A device with the record
  but no token shows the server, adds it to lists and updates it (the owner's key is enough for
  those), and asks for a host sign-in only to destroy it. Checked: the reconciling in
  `DeploymentSyncTest` on a fake sync, and `AccountDeploymentSyncTest` on a real `Account`
  (the startup filter asks for the record; a publish is encrypted with `created_at` moving
  forward; a record arriving in the cache is read and emitted; another key's is not). Not
  checked: two real devices on real relays.

- **Maintenance, on the screen and for the assistant** (added 2026-12-22,
  `PersonalServerMaintenance`, one class behind both). Reading: the status, and the logs through
  geode's owner-only `logs` method (geode plan, step 11): the relay's own lines from memory and
  what the machine writes to the shared folder (a report every five minutes: uptime, a reboot
  waiting on a security update, memory, disk, containers, the TLS proxy's and the relay's
  output; the update log; the first boot's log). Acting, through the host's API with the token
  on this device: restart (graceful), snapshots (take, list this server's, delete one) and
  resize to a size in the same region with a disk at least as big, the disk left alone so it
  can come back down; the new size and price are saved and synced. The machine also looks after
  itself: unattended-upgrades restarts it at 04:00 when an update needs it, and Docker's logs
  are capped at 3 × 10 MB. The assistant's `amethyst-server` tools (`ServerToolServer`) read
  without asking and show a card for the rest (update, restart, snapshot, delete a snapshot,
  resize, add to lists, delete strangers' messages); destroying stays on the screen. Logs the
  assistant reads go to its model. The API calls follow godo, hcloud-go and both hosts' OpenAPI
  specs: DigitalOcean's droplet actions (`reboot`, `shutdown`, `power_off`, `power_on`,
  `snapshot`, `resize` with `disk:false`, the droplet off) polled at `/v2/actions/{id}`;
  Hetzner's server actions (`reboot`, `shutdown`, `poweroff`, `poweron`, `create_image` with a
  label, `change_type` with `upgrade_disk:false`) polled at `/actions/{id}`, snapshots found by
  `label_selector`. A shutdown that hangs for two minutes is followed by a power cut. Checked:
  `MaintenanceTest` (both hosts on fakes that need the machine off to resize), `HostingTest`
  (the setup script's reboot, log cap, report timer and logs), `PersonalLogsTest` in geode,
  `ServerToolServerTest`; the scripts with shellcheck, `report.sh` in Ubuntu 24.04 with Docker
  stubbed, the units with `systemd-analyze verify`. Not checked: any of it against a real
  account; whether DigitalOcean powers a droplet on by itself after a resize (we power it on if
  not); Hetzner's snapshot price (the screen shows none); a snapshot of a running machine is
  crash-consistent, like pulling its plug, which SQLite's journal survives.

- **LunaNode, the bitcoin host** (added 2026-12-22, `LunaNodeProvider`). LNVPS was first in line
  but its API takes no setup script: `CreateVmRequest` is template, image, SSH key and a referral
  code, and the server writes the cloud-init itself (LNVPS/api, `lnvps_api/src/api/model.rs`,
  `lnvps_api_common/src/host/cloud_init.rs`); it waits for the SSH path. LunaNode, from its API
  pages and its own clients (`lndynamic-api`, `launchbtcpay`): a form POST of the JSON parameters,
  signed with HMAC-SHA512 over `handler|req|nonce` with the whole 128-character key; the screen
  asks for the API ID and the key and keeps them as one token. The setup script goes in as a
  startup script (`script/create`, then `vm/create … scripts=`, then `script/delete`, as
  `launchbtcpay` does). Ubuntu 24.04 is found by name in `image/list`. The user adds credit in
  LunaNode's panel; an account with none can't create. Snapshots are images, named with the VM's
  tag since LunaNode links no image to its VM, at $0.03 per GB a month (the first 20 GB free).
  Its resize grows the disk with the plan, so a move up can't be undone (`resizeKeepsDisk`); the
  screen and the assistant say so. Its VMs sit behind NAT (floating IPs), so the setup script now
  asks the cloud's metadata service (`169.254.169.254/latest/meta-data/public-ipv4`, OpenStack's)
  for the public address when the machine's own is private, and fails in its log if there is
  none. Checked: `LunaNodeTest` on a fake that verifies every signature with the JVM's HMAC, the
  signature against Python's `hmac`, and the address block in Ubuntu 24.04 with `ip` and `curl`
  stubbed. Not checked: a real account; that LunaNode's metadata service answers `public-ipv4`;
  the status names beyond `active` (we read OpenStack's: `build`, `shutoff`); whether its resize
  turns the VM off (we start it if it is); the script size limit; the nonce window.

- **Sovereign Hybrid Compute** (added 2026-12-23, `SovereignHybridProvider`), from its OpenAPI
  (`user-api/openapi.json`, v2.5.0; the REST is marked a legacy transport beside its MCP server,
  and its responses carry `Sunset`). A Wyoming LLC on Blesta and Proxmox; KVM in Texas and Kansas;
  bitcoin on-chain and Lightning through BTCPay; no ID. Different from the others in four ways:
  - **An order is an invoice.** `POST /ordering/submit` makes the order and its invoice; the VM is
    provisioned once it is paid. The app opens a BTCPay checkout (`/payment/{invoice}/checkout`,
    paid at once from account credit when there is enough) and the creating screen shows "Pay
    invoice" until the host provisions (`Machine.Status.AWAITING_PAYMENT`, `paymentUrl`).
  - **No startup script with the order.** The setup goes on after, as `#cloud-config`
    (`SetupScript.cloudConfig`: the bash script in `write_files`, run by `runcmd`), through
    `/virtual-machines/{id}/cloud-init` (validate, then apply), then a stop and a reinstall so it
    runs as the first boot of a clean disk. `HostingProvider.installsAfterCreate` and `install`
    carry it; `Deployment.installPending` holds the address back until it's on, so a stop halfway
    installs again. The cap is 12,288 bytes, ASCII, after a lint; ours is just under, with a
    three-space indent (`SovereignHybridTest` pins it).
  - **A confirmation gate.** Every spend and destructive call answers 409 `confirmation_required`
    with a single-use id; the same request again with `X-User-Api-Confirm` runs it. The app sends
    it right after the button that names the action (create with its price, destroy, delete a
    snapshot, resize), which is the user's yes.
  - **A resize is an invoice too**, applied by the host's cron once paid; from credit the app
    waits for it, otherwise it stops with the checkout to pay.
  The key must have the Full scope (an Operate key can't order or pay) and is made in the client
  area; keys last at most 730 days. Checked: `SovereignHybridTest` on a fake of the API that
  enforces the gate (an order through payment, the seed and the reinstall, to the server
  answering and its destroy; the lint's refusal; snapshots). Not checked, needing a real account:
  whether the reinstall keeps the applied seed (if not, a restart may be what runs it); the
  catalog's `config_options` shape (the spec describes it but has no schema; the parser also
  takes the `template` name); whether its lint passes our setup (ufw, the image pulls); which
  site a plan's module groups name; whether the provisioning watcher minds SSH closed.

- **Room to grow (2026-12-23).** On DigitalOcean and Hetzner the data lives on its own volume
  (`HostingProvider.volumes`, 10 GB to start, made in the machine's region before it and attached
  at create; DigitalOcean formats it with the label `amethyst-data`, the setup formats Hetzner's
  only when `blkid` finds no file system). The setup mounts it at `/mnt/amethyst-data` and binds
  geode's docker volume there; the report timer runs `resize2fs` every 5 minutes, so "Add storage"
  (`PersonalServerMaintenance.growStorage`, grow only, up to 1000 GB) needs no restart. The
  volume is deleted with its machine (Hetzner: once detached). The update's backup goes on the
  volume and first checks there is room for it, or stops with "not enough disk". The disk-low
  banner names the way out: add storage, a bigger size where the disk grows with the size
  (`resizeKeepsDisk == false`), or a move. Not checked live: DigitalOcean's docs say to unmount
  before `resize2fs`; ext4 grows online, but a real resize is still to see.
- **A move to a new server (2026-12-23).** The copy is geode's, so any two geodes can use it: the
  server has its own key (`relay.key`, NIP-11 `self`); the old one lets that key read for 7 days
  (`grantread`), and the new one copies inbox, DMs, private notes and files signed in as itself
  (`importfrom`, NIP-77 down with a paged fallback, then each blob by hash from a BUD-11 list;
  `importstatus` and `stats.import` report it). The app (`PersonalServerMove`) grants, copies the
  bans, starts the copy and follows it; then switches the account's lists and default file
  server (`movePersonalServer`), copies again what arrived meanwhile, and leaves the old server
  running, billed, until the user destroys or keeps it. `Deployment.movingFrom`/`moveStage` keep
  the move across restarts; cancel destroys the new machine and goes back. An old server whose
  geode has no `grantread` is updated first from the move screen. Checked: geode's
  `PersonalTransferTest` (two real servers in-process), `PersonalServerMoveTest` on a fake
  DigitalOcean. Not checked live: it needs a geode release with the transfer.

- **Health checks and alerts (2026-12-23).** geode keeps a week of health in `data_dir/health.log`
  (`PersonalHealth`): every 5 minutes the machine's memory and swap (`/proc/meminfo`) and load
  (`/proc/loadavg`, the host's, read from the container), geode's heap and garbage-collection
  time, the data's disk; and the events between, `started` and `died` (a run that ended without
  its shutdown hook, dated by its last heartbeat: the out-of-memory killer, a crash). The
  owner-only `health [since]` returns them, a long look merged to 300 samples that keep the
  peaks; `stats.health` is the latest sample. geode only records. The app judges
  (`ServerHealthRules`): memory under 10% available or over 10% of the time collecting garbage
  for 15 minutes, a load over 1.5 times the processors for 30, any death, a full disk, a failed
  update, and two failed looks 10 minutes apart while the device reaches other relays (not
  in the first 30 minutes of a new server). `PersonalServerWatch` looks a minute after the app
  starts and every 30 minutes (every 5 while the server doesn't answer), reading the log since
  its last look less an hour, so whatever happened while the app was closed shows. Alerts sit
  on top of the notifications (`PersonalServerAlertCards`) and on the server screen until they
  clear (disk, unreachable) or the owner dismisses them; a new incident of a dismissed kind is
  news again, and a size change clears memory, load and crashes. Any device of the owner's
  looks: it needs the account's key, not the host's token. Not built: a system notification
  while the app is closed (needs Android background work and the desktop tray), and the
  host-side signals only `docker inspect` has (a restart count, `OOMKilled`), which would grow
  the setup past Sovereign Hybrid Compute's cloud-init cap.

- **Data transfer (2026-12-24).** Only the host's own count, never one geode makes: the host
  bills what it counts (`HostingProvider.transfer`, a `TransferUsage`). The plan picker shows
  each size's monthly allowance; the status card shows "used of included" on a device signed
  in to the host. Per host, from its API reference:
  - Hetzner: the server's `outgoing_traffic` against `included_traffic`, "for the current
    billing period" (calendar months, its billing FAQ), and the type's `price_per_tb_traffic`
    at the server's location. Its TB is 1024⁴ bytes, so `formatTransfer` shows its "20 TB".
  - DigitalOcean: `GET /v2/billing/my/bandwidth_usage`, the account's pooled `usage_gb`
    against `projected_quota_gb` for the `YYYY-MM` period; a token without the billing scope
    reads as not reported. The card says it is the whole account.
  - LunaNode: `vm/usage` (`key=bandwidth`) from the first of the month, `total` bytes against
    the plan's `bandwidth` GB. Its API doesn't say which direction counts or when the count
    starts over, so both directions count and the month is the calendar month.
  - Sovereign Hybrid Compute: `GET /vm/{id}/bandwidth`, `used_bytes` against `limit_gb`. Its API
    doesn't say when the count starts over, so it gets the 80% alert and no pace.

  `TransferRules`: an alert (`ServerAlert.Kind.TRANSFER`, a condition) at 80% of the allowance,
  or when the pace after the first three days of a known period runs past it. Its card offers a
  bigger size; the text names a move to a host that includes more. Hosts never throttle; past
  the allowance they bill, so the app never throttles either. The watch reads the count only
  on a device holding the host's token; when the host can't be asked, the last look's alert
  (or its dismissal) holds.

- **Without Amethyst (2026-12-24).** Three things so the server stays the owner's if the app
  goes away. (1) *Their own domain*: Access, Your own domain, asks for a name, sends it to the
  server (`setdomain`, at the IP), shows the A record to create, and waits until
  `https://<name>/` answers with the server's own `self`; only then do the lists and the file
  server move to it (`movePersonalServer`) and `Deployment.domain` is kept, so a typo or a record
  still on its way never points anyone at nothing. "Stop using it" moves the lists back first.
  Caddy gets the certificate on demand after geode's ask listener says yes (geode plan, step 14);
  servers set up before recipe 2 have no listener and are told to move. (2) *An SSH key*,
  optional, when a server is created or moved: written to root's `authorized_keys`, password
  sign-in off, port 22 opened. Without one SSH stays closed, and the owner's Nostr key never
  grants a shell. No host lets a portal add a key to a running machine; DigitalOcean's recovery
  console and reset root password, Hetzner's rescue system and LunaNode's VNC console are the
  ways in without it (`PersonalServerGuide.recovery`). (3) *The guide*, Running it without
  Amethyst: a markdown document filled in for this machine (addresses, files, owner-only
  methods, updating by digest, exporting, moving with or without the app, and rules for an AI
  assistant), copied with one button. It stays in English, as the commands it is made of; the
  screen around it is translated. To make room under SHC's cap the setup's shell comments moved
  to `SetupScript`'s KDoc. Tests: `OwnAccessTest`.

- **The assistant as the operator (2026-12-24).** Most owners will ask the assistant when
  something goes wrong, so `ServerToolServer` grew five tools on `PersonalServerMaintenance`:
  `server_checkup` (read-only: status, the week's health, the host's transfer count, a pending
  restart, whether the address answers over HTTPS from outside and a domain not yet in use,
  judged by the alert card's own `ServerHealthRules` and `TransferRules`, each finding with its
  fix); `server_runbook` (read-only: the guide above plus a troubleshooting table); and three
  that ask on a card every time: `server_grow_storage` (priced first through
  `server_sizes storage_gb`), `server_domain` (`set`, `use`, `remove`, the screen's rules: the
  lists move only once the name answers as the server) and `server_dismiss_alert` (the watch's
  own `dismiss`). The brief says: checkup first, runbook when the cause isn't obvious, one fix
  at a time. **No shell, by design:** a command tool through geode would make the owner's Nostr
  key a root password and let a prompt injection in a note or DM the assistant reads run
  commands on the machine. An owner who wants that adds an SSH key and uses their own tools.
  Tests: `ServerToolServerTest`.

Open:

- **OAuth.** It needs an OAuth app registered for Amethyst at DigitalOcean (the maintainer's
  account). Check that it takes PKCE without a client secret. Until then the user makes and
  pastes a token.
- **The real-account test** by a person (below).

## Order

1. Part A.
2. The server: steps 1 to 5 of the geode plan, ending with the memory test. Can run beside Part A.
3. Blossom server (geode plan, step 6).
4. The setup script, tested on a bare VPS over SSH (it is also the bring-your-own-server path).
5. DigitalOcean's adapter and sign-up guide, tested on a fresh account; then setup, status and
   update screens, checked on Android, iOS and Desktop.
6. Hetzner, then the Bitcoin host, then the assistant's tools.
