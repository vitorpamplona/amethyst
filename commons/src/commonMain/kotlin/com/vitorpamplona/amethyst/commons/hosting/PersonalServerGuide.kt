/*
 * Copyright (c) 2025 Vitor Pamplona
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy of
 * this software and associated documentation files (the "Software"), to deal in
 * the Software without restriction, including without limitation the rights to use,
 * copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the
 * Software, and to permit persons to whom the Software is furnished to do so,
 * subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS
 * FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR
 * COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN
 * AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION
 * WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
 */
package com.vitorpamplona.amethyst.commons.hosting

import com.vitorpamplona.amethyst.commons.hosting.digitalocean.DigitalOceanProvider
import com.vitorpamplona.amethyst.commons.hosting.hetzner.HetznerProvider
import com.vitorpamplona.amethyst.commons.hosting.lunanode.LunaNodeProvider
import com.vitorpamplona.amethyst.commons.hosting.sovereignhybrid.SovereignHybridProvider

/**
 * "Running it without Amethyst": everything the owner, or an AI assistant they hand it to, needs
 * to reach, update, export or move their server with no app at all, filled in for this machine.
 *
 * It is a technical document, kept in English like the shell commands it is made of, and it
 * holds no secret: the host's token stays on the device, and SSH works only with a key the owner
 * already has. Nothing in it lets anyone in who couldn't get in before.
 */
object PersonalServerGuide {
    fun render(
        deployment: Deployment,
        ownerNpub: String,
        providerName: String?,
        status: PersonalServerStatus? = null,
        recipe: ServerRecipe = ServerRecipes.GEODE_PERSONAL,
    ): String {
        val ip = deployment.host ?: "<the server's IP>"
        val at = deployment.addresses ?: PersonalServerAddresses(ip)
        val domain = deployment.domain
        val onVolume = deployment.volumeId != null
        val data = if (onVolume) "${SetupScript.DATA_MOUNT}/geode" else "/var/lib/docker/volumes/geode-data/_data"
        val host = providerName ?: if (deployment.isManaged) deployment.providerId else "your own machine"
        return buildString {
            appendLine("# My Nostr server: running it without Amethyst")
            appendLine()
            appendLine("This is a personal Nostr server (relays and a Blossom file server) that the Amethyst app set up on a machine rented at $host, on my account there. Nothing about it depends on Amethyst: it is open-source software (geode, a Nostr relay, behind the Caddy web server) in Docker containers on an ordinary Ubuntu machine. This document says how to reach it, update it, export its data and move it to another machine, for me or for an AI assistant helping me.")
            appendLine()
            appendLine("## What it is")
            appendLine()
            appendLine("| | |")
            appendLine("|---|---|")
            appendLine("| Owner | `$ownerNpub` |")
            appendLine("| Host | $host${deployment.machineId.takeIf { it.isNotEmpty() }?.let { ", machine id `$it`" } ?: ""} |")
            appendLine("| IP address | `$ip` |")
            if (domain != null) appendLine("| Domain | `$domain` (an A record pointing at the IP) |")
            appendLine("| Inbox and outbox relay | `${at.inbox.url}` |")
            appendLine("| DM relay (NIP-17, only the owner reads) | `${at.dm.url}` |")
            appendLine("| Private relay (only the owner reads and writes) | `${at.private.url}` |")
            appendLine("| Blossom file server | `${at.blossom}` |")
            status?.self?.let { appendLine("| The server's own key (NIP-11 `self`) | `$it` |") }
            status?.version?.let { appendLine("| geode version | $it |") }
            appendLine("| Image | `${recipe.imageRepository}` |")
            appendLine()
            appendLine("Anyone can read the inbox. The owner writes to it; others write there only events that tag the owner, and only people in the owner's web of trust (their follows plus a NIP-85 trust provider's ranking). HTTPS certificates come from Let's Encrypt, for the IP itself${if (domain != null) " and for the domain" else ""}, and Caddy renews them.")
            appendLine()
            appendLine("## Reaching the machine")
            appendLine()
            if (deployment.sshKey != null) {
                val type = deployment.sshKey.substringBefore(' ')
                appendLine("SSH is open for one key, given when the server was created (`$type`, the one whose private half I keep). Passwords are off.")
                appendLine()
                appendLine("```")
                appendLine("ssh root@$ip")
                appendLine("```")
            } else {
                appendLine("SSH is closed: the firewall (ufw) lets in only ports 80 and 443, and no key was added. To get a shell, use the host's own console:")
                appendLine()
                appendLine(recovery(deployment.providerId))
                appendLine()
                appendLine("Once at a root prompt, SSH can be opened for a key:")
                appendLine()
                appendLine("```")
                appendLine("mkdir -p /root/.ssh && chmod 700 /root/.ssh")
                appendLine("echo 'ssh-ed25519 AAAA... me@laptop' >> /root/.ssh/authorized_keys")
                appendLine("chmod 600 /root/.ssh/authorized_keys")
                appendLine("printf 'PasswordAuthentication no\\nPermitRootLogin prohibit-password\\n' > /etc/ssh/sshd_config.d/10-amethyst.conf")
                appendLine("systemctl reload ssh; ufw allow 22/tcp")
                appendLine("```")
                appendLine()
                appendLine("Or move the server to a new machine from the app and give it an SSH key then.")
            }
            appendLine()
            appendLine("The owner's Nostr key also manages the server without a shell, over NIP-86 (signed HTTP POSTs to `${at.blossom}`, `Content-Type: application/nostr+json+rpc`, a NIP-98 `Authorization` header). Besides the standard methods (`banpubkey`, `banevent`, `listbannedevents`, ...), these are the owner's alone:")
            appendLine()
            appendLine("| Method | Params | What it does |")
            appendLine("|---|---|---|")
            appendLine("| `stats` | `[]` | version, disk, store sizes, trust network, updates, health |")
            appendLine("| `logs` | `[lines]` | geode's recent log, the setup's log, the machine's report |")
            appendLine("| `health` | `[]` | memory, disk and restarts over time |")
            appendLine("| `update` | `[\"sha256:<digest>\"]` | switch to another release of `${recipe.imageRepository}` |")
            appendLine("| `setdomain` | `[\"name\"]` or `[null]` | answer at the owner's domain too |")
            appendLine("| `grantread` / `revokeread` / `listreadgrants` | `[pubkey]` | let another server's key read the DM and private relays (for a move) |")
            appendLine("| `importfrom` / `importstatus` | `[\"wss://old/\"]` | copy another server into this one |")
            appendLine()
            appendLine("The Nostr key never gives a shell: the most it can change on the machine itself is which release of the same image runs.")
            appendLine()
            appendLine("## Files on the machine")
            appendLine()
            appendLine("| Path | What |")
            appendLine("|---|---|")
            appendLine("| `/opt/amethyst/geode/geode.toml` | geode's settings (owner, web of trust) |")
            appendLine("| `/opt/amethyst/caddy/Caddyfile` | the HTTPS front |")
            appendLine("| `/opt/amethyst/start-geode.sh <image>` | (re)starts geode on an image (`run-geode.sh` on servers set up before 2026-12-25) |")
            appendLine("| `/opt/amethyst/update.sh` | the update unit's script (backup, switch, roll back) |")
            appendLine("| `/opt/amethyst/report.sh` | the health report, every five minutes |")
            appendLine("| `/opt/amethyst/update/` | shared with geode: `wanted`, `current`, `result`, logs |")
            appendLine("| `$data` | the data${if (onVolume) ", on the host's storage volume" else ""} |")
            appendLine("| `/var/log/amethyst-setup.log` | how the setup went |")
            appendLine()
            appendLine("In the data folder: `inbox.sqlite`, `dm.sqlite`, `private.sqlite` (one SQLite database per relay), `*.state.json` (bans and removed events), `blobs/` (the Blossom files), `relay.key` (the server's own key, which moves keep), `read-grants`, `domain`, `pull.state`.")
            appendLine()
            appendLine("Containers: `geode` (port 7447, on loopback only) and `caddy` (80 and 443), on the Docker network `personal`. `docker ps`, `docker logs geode`, `docker restart geode`.")
            appendLine()
            appendLine("## Updating")
            appendLine()
            appendLine("The machine installs Ubuntu's security updates by itself and reboots at 04:00 UTC when one needs it. For geode, pick a release of `${recipe.imageRepository}` and use its digest:")
            appendLine()
            appendLine("```")
            appendLine("docker pull ${recipe.imageRepository}:<version>")
            appendLine("docker image inspect ${recipe.imageRepository}:<version> --format '{{index .RepoDigests 0}}'")
            appendLine("echo sha256:<digest> > /opt/amethyst/update/wanted   # the update unit backs up, switches and rolls back if it fails")
            appendLine("cat /opt/amethyst/update/result")
            appendLine("```")
            appendLine()
            appendLine("Without a shell, the owner-only `update` method does the same. Caddy updates with `docker pull caddy:2` and recreating the `caddy` container with the same flags (see `docker inspect caddy`).")
            appendLine()
            appendLine("## Exporting the data")
            appendLine()
            appendLine("- **Events, while it runs:** any Nostr client can read the inbox; the DM and private relays answer only the owner signed in with NIP-42. A REQ for everything (`{}`) on each relay, signed in as the owner, is a full export.")
            appendLine("- **Files, with geode stopped:** `docker stop geode`, copy the data folder (`tar czf /root/geode-data.tgz -C $data .`), `docker start geode`. That holds every event, every file and the server's key.")
            appendLine("- **One relay as NDJSON:** `docker stop geode; docker run --rm -v geode-data:/var/lib/geode --entrypoint /opt/geode/bin/geode ${recipe.imageRepository}@<digest> export --db /var/lib/geode/inbox.sqlite > inbox.ndjson; docker start geode`.")
            appendLine()
            appendLine("## Moving to another machine")
            appendLine()
            appendLine("1. Set up the new machine: Ubuntu with Docker (`apt-get install docker.io`), `/opt/amethyst/` copied over with the old IP replaced by the new one in `geode.toml` and the `Caddyfile`, `docker network create personal`, then `/opt/amethyst/start-geode.sh ${recipe.imageRepository}@<digest>` and the `caddy` container with the flags `docker inspect caddy` shows on the old machine. Open ports 80 and 443.")
            appendLine("2. Bring the data: either copy the data folder over with geode stopped on both, or let the new server copy the old one while both run: on the old one call `grantread [\"<new server's self key>\"]`, on the new one `importfrom [\"${at.inbox.url}\"]`, and watch `importstatus`.")
            if (domain != null) {
                appendLine("3. Point `$domain`'s A record at the new IP, and call `setdomain [\"$domain\"]` on the new server. Everyone's apps follow the domain: nothing else changes.")
            } else {
                appendLine("3. Update the relay lists (kinds 10002, 10050 and the private relay list) and the Blossom server list (kind 10063) to the new address. With a domain, this step is only a DNS change.")
            }
            appendLine("4. Keep the old machine until the new one has everything, then delete it at the host, with its storage volume if it has one.")
            appendLine()
            appendLine("## For an AI assistant")
            appendLine()
            appendLine("You are helping the owner of this server. Ask before anything that deletes data, stops the server for long, or costs money (a bigger machine, a new one). The owner's Nostr private key must never be pasted into a chat or a file on the machine: NIP-86 calls are signed on the owner's own device. Prefer the owner-only methods above over a shell; with a shell, read `/var/log/amethyst-setup.log` and `/opt/amethyst/update/` first, keep geode's data folder and `relay.key` intact, and back up the data folder before changing anything in it.")
        }
    }

    /** How to get a shell on [providerId]'s machine without SSH, as far as each host documents it. */
    private fun recovery(providerId: String): String =
        when (providerId) {
            DigitalOceanProvider.ID -> {
                "- **DigitalOcean:** the droplet's page, Access, \"Launch Recovery Console\": it works with SSH closed. \"Reset root password\" on the same page sets a temporary password for it."
            }

            HetznerProvider.ID -> {
                "- **Hetzner:** the server's page in the Cloud Console, Rescue: enable the rescue system and reboot. The machine starts a rescue Linux you reach over SSH with the password Hetzner shows, and the server's disk can be mounted there (usually `mount /dev/sda1 /mnt`); its data volume is `/dev/disk/by-label/${SetupScript.DATA_LABEL}`."
            }

            LunaNodeProvider.ID -> {
                "- **LunaNode:** the VM's page in the panel has a VNC console. It asks for a password the setup never set, so ask LunaNode's support to help you in, or move the server to a new machine with an SSH key."
            }

            SovereignHybridProvider.ID -> {
                "- **Sovereign Hybrid Compute:** no console is documented. Ask their support, or move the server to a new machine with an SSH key."
            }

            Deployment.EXISTING -> {
                "- **Your own machine:** however you reached it when you set it up."
            }

            else -> {
                "- Use the host's web console or rescue system."
            }
        }
}
