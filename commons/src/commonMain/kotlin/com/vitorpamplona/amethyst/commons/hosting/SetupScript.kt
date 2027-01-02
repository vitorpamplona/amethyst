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

/**
 * The script a new machine runs once at first boot (cloud-init `user_data`), the same on every
 * host, and over SSH on a server the user brings. It:
 *
 *  - finds the machine's public IPv4 address, which becomes the server's address;
 *  - adds 1 GB of swap, turns on unattended OS security updates (rebooting at 04:00 UTC when one
 *    needs it), caps Docker's logs, and a firewall that lets in only 80 and 443 (SSH stays closed
 *    unless the owner gave a key, [SshPublicKey]);
 *  - runs the recipe's image with its data on a Docker volume that outlives the container (on
 *    the host's storage volume when it attached one, [DATA_DISK]), and
 *    the memory settings that keep geode inside 512 MB (`MALLOC_ARENA_MAX=2`,
 *    `MaxRAMPercentage=50`);
 *  - runs a Tor onion service for the relay ([TORRC]): geode answers at its `.onion` too, over
 *    plain `ws://` (the address is the service's key and Tor encrypts end to end, so it needs no
 *    certificate and no open port), and its clearnet answers carry `Onion-Location` for browsers;
 *  - puts Caddy in front for HTTPS, with a Let's Encrypt certificate for the address itself
 *    (the short-lived profile, the one that covers IP addresses; Caddy renews it), and one for the
 *    owner's own domain, on demand, once they set one;
 *  - installs the update unit: geode's owner-only `update` method writes a wanted digest to
 *    `/opt/amethyst/update`, and a systemd path unit runs [UPDATE_SCRIPT], which pulls that digest
 *    of the recipe's repository (never another), backs up the databases, restarts geode, and
 *    restores both the image and the databases if the relay doesn't answer within two minutes;
 *  - installs the report timer: every five minutes [REPORT_SCRIPT] writes what the owner needs to
 *    see the machine's health into the same folder, which geode's owner-only `logs` returns;
 *  - says how far it got at `http://<address>/amethyst-setup` ([SetupReport]): a small server
 *    (Python's, which cloud-init itself runs on) serves it until Caddy takes port 80 over and keeps
 *    serving it; after a failure it holds the stage and the log's last lines, so the app shows why
 *    instead of waiting for an address that will never answer;
 *  - waits for the relay to answer over HTTPS with its certificate, which is when the setup is done.
 *
 * Settings are checked by [PersonalServerSettings], and every file is written through a quoted
 * heredoc, so nothing in them is read by the shell. Output goes to `/var/log/amethyst-setup.log`.
 */
object SetupScript {
    const val LOG_FILE = "/var/log/amethyst-setup.log"

    /** Where the address goes in the config files; the script swaps it for the one it finds. */
    private const val ADDRESS = "@ADDRESS@"

    /** Where the onion name goes in geode's config; the script swaps it for the one Tor made, or drops the line. */
    private const val ONION = "@ONION@"

    /** Tor's folder for the relay's onion service: its keys and `hostname`. */
    const val ONION_DIR = "/var/lib/tor/amethyst"

    /**
     * The setup for [recipe] with [settings]. [dataDevice] is the block device of a storage volume
     * the host attaches ([HostingProvider.volumeDevice]): the data goes there instead of the
     * machine's own disk, so it can grow without a restart and outlive the machine. With [sshKey]
     * the owner can sign in as root over SSH with that key ([SSH]); without one port 22 stays closed.
     */
    fun render(
        recipe: ServerRecipe,
        settings: PersonalServerSettings,
        dataDevice: String? = null,
        sshKey: SshPublicKey? = null,
    ): String {
        require(dataDevice == null || DEVICE.matches(dataDevice)) { "not a device path: $dataDevice" }
        // The template writes the shell's dollar sign as § so Kotlin leaves it alone.
        return TEMPLATE
            .replace("@DATA_DISK@", dataDevice?.let { DATA_DISK.replace("@DEVICE@", it) } ?: "")
            .replace("@RECIPE@", "${recipe.id} ${recipe.version}")
            .replace("@UPDATE_SH@", UPDATE_SCRIPT)
            .replace("@RUN_GEODE_SH@", RUN_GEODE)
            .replace("@REPOSITORY@", recipe.imageRepository)
            .replace("@IMAGE@", recipe.image)
            .replace("@PROXY_IMAGE@", recipe.proxyImage)
            .replace("@GEODE_TOML@", geodeToml(settings))
            .replace("@CADDYFILE@", CADDYFILE)
            .replace("@TORRC@", TORRC)
            .replace("@TOR_LIMITS@", TOR_LIMITS)
            .replace("@UPDATE_UNITS@", UPDATE_UNITS)
            .replace("@REPORT_SH@", REPORT_SCRIPT)
            .replace("@REPORT_UNITS@", REPORT_UNITS)
            .replace('§', '$')
            // Last: the key is checked ASCII, and no placeholder in it may be read as one.
            .replace("@SSH@\n", sshKey?.let { SSH.replace("@KEY@", it.line) + "\n" } ?: "")
    }

    /**
     * Lets the owner's key sign in as root, and nothing else: no passwords, no keyboard-interactive
     * sign-in (the drop-in sorts before cloud-init's, and sshd keeps the first value it reads).
     */
    private val SSH =
        """
        mkdir -p /root/.ssh && chmod 700 /root/.ssh
        cat >> /root/.ssh/authorized_keys <<'AMETHYST_EOF'
        @KEY@
        AMETHYST_EOF
        chmod 600 /root/.ssh/authorized_keys
        printf 'PasswordAuthentication no\nKbdInteractiveAuthentication no\nPermitRootLogin prohibit-password\n' > /etc/ssh/sshd_config.d/10-amethyst.conf
        systemctl reload ssh || systemctl reload sshd || true
        ufw allow 22/tcp
        """.trimIndent()

    /** What a host's volume device path may look like: nothing the shell could read as more than a path. */
    private val DEVICE = Regex("^/dev/[A-Za-z0-9_./-]+$")

    /** Where a storage volume is mounted; its label, which a new machine finds it by. */
    const val DATA_MOUNT = "/mnt/amethyst-data"
    const val DATA_LABEL = "amethyst-data"

    /**
     * Puts geode's data on the host's volume at @DEVICE@: formats it only when it holds no file
     * system (a volume moved from another machine keeps its data), mounts it by label at
     * [DATA_MOUNT], and makes `geode-data` a bind of a folder there, owned by geode's user.
     */
    private val DATA_DISK =
        """
        stage storage
        DEV=@DEVICE@
        for _ in §(seq 1 60); do [ -b "§DEV" ] && break; sleep 2; done
        if [ ! -b "§DEV" ]; then
          echo "setup: failed, the storage volume §DEV never appeared"
          exit 1
        fi
        blkid "§DEV" >>$QUIET 2>&1 || mkfs.ext4 -q -L $DATA_LABEL "§DEV"
        mkdir -p $DATA_MOUNT
        grep -q " $DATA_MOUNT " /etc/fstab || echo "LABEL=$DATA_LABEL $DATA_MOUNT ext4 defaults,nofail,discard 0 2" >> /etc/fstab
        mountpoint -q $DATA_MOUNT || mount $DATA_MOUNT
        mkdir -p $DATA_MOUNT/geode
        chown "§(docker run --rm --entrypoint id @IMAGE@ -u)" $DATA_MOUNT/geode
        docker volume inspect geode-data >>$QUIET 2>&1 || docker volume create geode-data --opt type=none --opt o=bind --opt device=$DATA_MOUNT/geode >>$QUIET
        """.trimIndent()

    /** geode's config for [settings], with [ADDRESS] for the address. */
    fun geodeToml(settings: PersonalServerSettings): String =
        buildString {
            appendLine("[info]")
            appendLine("relay_url = \"wss://$ADDRESS/\"")
            appendLine()
            appendLine("[network]")
            appendLine("host = \"0.0.0.0\"")
            appendLine("port = 7447")
            appendLine()
            appendLine("[personal]")
            appendLine("owner = \"${settings.owner}\"")
            appendLine("data_dir = \"/var/lib/geode\"")
            appendLine("update_dir = \"$UPDATE_MOUNT\"")
            appendLine("domain_ask_port = $ASK_PORT")
            settings.trustProvider?.let { appendLine("trust_provider = \"$it\"") }
            settings.trustRelay?.let { appendLine("trust_relay = \"$it\"") }
            appendLine("min_rank = ${settings.minRank}")
            appendLine()
            appendLine("[http]")
            append("alternate_urls = [\"ws://$ONION/\"]")
        }

    /**
     * The relay's onion service: Tor hands its port 80 to geode's loopback port, the one
     * [RUN_GEODE] publishes for the update's health check. Replaces Ubuntu's torrc, which sets
     * nothing. Tor only dials out, so the firewall stays as it is.
     */
    private val TORRC =
        """
        HiddenServiceDir $ONION_DIR/
        HiddenServicePort 80 127.0.0.1:7447
        """.trimIndent()

    /**
     * Tor's share of the machine. It settles near 60 MB once it serves the onion; a flood of onion
     * clients can grow it, and geode must keep its memory. Past the cap the kernel stops Tor, not
     * geode, and systemd starts it again: the onion blinks, the relay doesn't.
     */
    private val TOR_LIMITS =
        """
        [Service]
        MemoryMax=128M
        Restart=on-failure
        RestartSec=10
        """.trimIndent()

    /** Where geode answers Caddy's on-demand `ask` for the owner's domain: on the Docker network only, never published. */
    private const val ASK_PORT = 7448

    /**
     * Where the setup sends the output nobody reads. Not `/dev/null`, nor anything under `/run` or
     * `/proc`: Sovereign Hybrid's cloud-init policy (`host_escape`) refuses those paths.
     */
    private const val QUIET = "/var/log/q"

    /** Where Caddy answers its own `ask`, on its loopback, before it asks geode (see [CADDYFILE]). */
    private const val CADDY_ASK_PORT = 7449

    /** The folder the host shares with geode: update wishes and results, and the host's reports. */
    private const val SHARED = "/opt/amethyst/update"

    /** Where the shared folder sits inside geode's container. */
    private const val UPDATE_MOUNT = "/var/lib/amethyst-update"

    /**
     * Starts geode on the image it is given, replacing the running one. Shared by the setup and
     * [UPDATE_SCRIPT], so an update runs the server exactly as the setup did. geode's port is
     * published on loopback only, for the update's health check; Caddy is the way in.
     */
    private val RUN_GEODE =
        """
        #!/bin/bash
        set -euo pipefail
        IMAGE="§1"
        mkdir -p /opt/amethyst/update
        chown "§(docker run --rm --entrypoint id "§IMAGE" -u)" /opt/amethyst/update
        docker rm -f geode >>$QUIET 2>&1 || true
        docker run -d --name geode --restart unless-stopped --network personal --stop-timeout 30 \
          -e MALLOC_ARENA_MAX=2 -e JAVA_OPTS=-XX:MaxRAMPercentage=50 \
          -p 127.0.0.1:7447:7447 \
          -v geode-data:/var/lib/geode \
          -v amethyst-update:$UPDATE_MOUNT \
          -v amethyst-geode:/etc/geode:ro \
          "§IMAGE" --config /etc/geode/geode.toml
        """.trimIndent()

    /**
     * Runs when geode writes `/opt/amethyst/update/wanted`. Takes only a `sha256:` digest, of
     * [ServerRecipe.imageRepository] only. Leaves `current` and `result` for geode's `stats`.
     * The data is the volume's bind folder or the docker volume's own; the backup goes on the
     * storage volume when there is one, which grows, and only once there is room for the copy.
     * (No comments in the shell: they would cost bytes of SHC's cloud-init cap.)
     */
    private val UPDATE_SCRIPT =
        """
        #!/bin/bash
        set -uo pipefail
        REPO="@REPOSITORY@"
        DIR=/opt/amethyst/update
        BACKUP=/opt/amethyst/backup
        exec >> "§DIR/update.log" 2>&1
        result() {
          echo "§1 §2 §(date +%s) §{3:-}" > "§DIR/result.tmp" && mv "§DIR/result.tmp" "§DIR/result"
          echo "update: §1 §2 §{3:-} §(date -u +%FT%TZ)"
        }
        WANT="§(head -c 100 "§DIR/wanted" 2>>$QUIET | tr -d '[:space:]')"
        if ! [[ "§WANT" =~ ^sha256:[0-9a-f]{64}§ ]]; then
          echo "update: ignored a wish that is not a digest"
          exit 0
        fi
        if [ "§WANT" = "§(cat "§DIR/current" 2>>$QUIET)" ]; then exit 0; fi
        PREV="§(docker inspect geode --format '{{.Config.Image}}')"
        if [ -z "§PREV" ]; then
          result failed "§WANT" "geode is not running"
          exit 0
        fi
        if ! docker pull "§REPO@§WANT"; then
          result failed "§WANT" "the image could not be downloaded"
          exit 0
        fi
        DATA="§(docker volume inspect geode-data --format '{{or .Options.device .Mountpoint}}')"
        if mountpoint -q $DATA_MOUNT; then BACKUP=$DATA_MOUNT/backup; fi
        NEED="§(find "§DATA" -maxdepth 1 -type f -printf '%s\n' | awk '{ s += §1 } END { print s + 0 }')"
        FREE="§(df -B1 --output=avail "§(dirname "§BACKUP")" | tail -1 | tr -d ' ')"
        if [ "§FREE" -lt §((NEED + 268435456)) ]; then
          result failed "§WANT" "not enough disk to back up the databases first"
          exit 0
        fi
        docker stop geode >>$QUIET
        rm -rf "§BACKUP" && mkdir -p "§BACKUP"
        find "§DATA" -maxdepth 1 -type f -exec cp -a {} "§BACKUP"/ \;
        /opt/amethyst/start-geode.sh "§REPO@§WANT"
        for _ in §(seq 1 60); do
          if curl -fsS -m 5 -H 'Accept: application/nostr+json' http://127.0.0.1:7447/ >>$QUIET; then
            echo "§WANT" > "§DIR/current"
            result ok "§WANT"
            exit 0
          fi
          sleep 2
        done
        docker stop geode >>$QUIET || true
        find "§DATA" -maxdepth 1 -type f -delete
        cp -a "§BACKUP"/. "§DATA"/
        /opt/amethyst/start-geode.sh "§PREV"
        result rolledback "§WANT" "the relay did not answer"
        """.trimIndent()

    private val UPDATE_UNITS =
        """
        cat > /etc/systemd/system/amethyst-update.path <<'AMETHYST_EOF'
        [Unit]
        Description=Switch geode's image when its owner asks
        [Path]
        PathChanged=/opt/amethyst/update/wanted
        [Install]
        WantedBy=multi-user.target
        AMETHYST_EOF
        cat > /etc/systemd/system/amethyst-update.service <<'AMETHYST_EOF'
        [Unit]
        Description=Switch geode's image
        [Service]
        Type=oneshot
        ExecStart=/opt/amethyst/update.sh
        AMETHYST_EOF
        systemctl daemon-reload
        systemctl enable --now amethyst-update.path
        """.trimIndent()

    /**
     * The machine's health, for the owner: what an operator would look at first. Rewritten every
     * five minutes (and two after boot) into the shared folder; geode only reads it. On a storage
     * volume it also runs `resize2fs`: a volume the owner grew is bigger than its file system
     * until that catches up, online.
     */
    private val REPORT_SCRIPT =
        """
        #!/bin/bash
        set -uo pipefail
        OUT=$SHARED/host.log
        {
          echo "at §(date -u +%FT%TZ)"
          uptime -p
          echo "kernel §(uname -r)"
          if needrestart -b -k 2>>$QUIET | grep -q 'KSTA: 3'; then
            echo "reboot required: yes, for a new kernel (automatic at 04:00 UTC)"
          else
            echo "reboot required: no"
          fi
          echo "load §(uptime | sed 's/.*load average: //; s/,//g')"
          free -m | awk '/^Mem:/ { print "memory used " §3 " of " §2 " MB" } /^Swap:/ { print "swap used " §3 " of " §2 " MB" }'
          df -h / | awk 'NR == 2 { print "disk used " §3 " of " §2 " (" §5 ")" }'
          if mountpoint -q $DATA_MOUNT; then
            resize2fs "§(findfs LABEL=$DATA_LABEL)" >>$QUIET 2>&1 || true
            df -h $DATA_MOUNT | awk 'NR == 2 { print "data disk used " §3 " of " §2 " (" §5 ")" }'
          fi
          echo "containers:"
          docker ps -a --format '  {{.Names}} {{.Status}} {{.Image}}'
          echo "security updates:"
          tail -n 8 /var/log/unattended-upgrades/unattended-upgrades.log 2>>$QUIET | sed 's/^/  /'
          echo "caddy:"
          docker logs --tail 20 caddy 2>&1 | sed 's/^/  /'
          echo "geode output:"
          docker logs --tail 20 geode 2>&1 | sed 's/^/  /'
        } > "§OUT.tmp" 2>&1 && mv "§OUT.tmp" "§OUT"
        """.trimIndent()

    private val REPORT_UNITS =
        """
        cat > /etc/systemd/system/amethyst-report.service <<'AMETHYST_EOF'
        [Unit]
        Description=Write the machine's health for its owner
        [Service]
        Type=oneshot
        ExecStart=/opt/amethyst/report.sh
        AMETHYST_EOF
        cat > /etc/systemd/system/amethyst-report.timer <<'AMETHYST_EOF'
        [Unit]
        Description=Write the machine's health for its owner every five minutes
        [Timer]
        OnBootSec=2min
        OnUnitActiveSec=5min
        [Install]
        WantedBy=timers.target
        AMETHYST_EOF
        cat > /etc/systemd/system/amethyst-reboot.service <<'AMETHYST_EOF'
        [Service]
        ExecStart=-/bin/sh -c 'needrestart -b -k | grep -q "KSTA: 3" && reboot'
        AMETHYST_EOF
        cat > /etc/systemd/system/amethyst-reboot.timer <<'AMETHYST_EOF'
        [Timer]
        OnCalendar=*-*-* 04:00:00 UTC
        [Install]
        WantedBy=timers.target
        AMETHYST_EOF
        systemctl daemon-reload
        systemctl enable --now amethyst-report.timer amethyst-reboot.timer
        """.trimIndent()

    /** The setup's report, served at [SetupReport.PATH]. */
    private const val STATUS = "/opt/amethyst/status"

    // The http:// site only serves the setup's report; everything else on it goes to HTTPS, as
    // Caddy would do by itself, and Caddy still answers the certificate's ACME challenges on it.
    // A client sends no SNI for an IP address (RFC 6066), and Caddy, in its container, sees its
    // private address, not the public one: without default_sni the handshake finds no certificate
    // and fails with an internal-error alert.
    // Any other name is the owner's domain ([PersonalServerDomain]): Caddy gets its certificate on
    // the first request for it, once geode's ask listener says it is the one the owner set.
    // A handshake with no SNI matches only the catch-all's connection policy, so Caddy runs the
    // on-demand ask for the default_sni address too, and geode says no to anything but the domain.
    // Caddy answers the ask itself on loopback: yes for the address, whose certificate its own
    // site keeps, and geode's answer for every other name.
    private val CADDYFILE =
        """
        {
        	default_sni $ADDRESS
        	on_demand_tls {
        		ask http://127.0.0.1:$CADDY_ASK_PORT/
        	}
        }

        https:// {
        	tls {
        		on_demand
        	}
        	reverse_proxy geode:7447
        }

        $ADDRESS {
        	tls {
        		issuer acme {
        			dir https://acme-v02.api.letsencrypt.org/directory
        			profile shortlived
        		}
        	}
        	reverse_proxy geode:7447
        }

        http://127.0.0.1:$CADDY_ASK_PORT {
        	bind 127.0.0.1
        	@address query domain=$ADDRESS
        	respond @address 200
        	reverse_proxy geode:$ASK_PORT
        }

        http://$ADDRESS {
        	handle ${SetupReport.PATH} {
        		root * /srv/status
        		file_server
        	}
        	handle {
        		redir https://{host}{uri} permanent
        	}
        }
        """.trimIndent()

    /**
     * The setup itself. Why each step is the way it is (kept here, not in the shell, whose every
     * byte counts against SHC's cloud-init cap):
     *
     *  - Until the relay answers, the app reads how far the setup got at
     *    `http://<address>/amethyst-setup`. After a failure Caddy serves the report once it runs;
     *    before that, or when it didn't start, the small Python server does. The owner also reads
     *    how the setup went through geode's `logs`, when geode runs.
     *  - Swap is a cushion, not a requirement: a host that refuses it still gets a server.
     *  - Containers log to disk forever by default; a full disk stops the relay, so logs are capped.
     *  - Behind a host's NAT (LunaNode's floating IPs, OpenStack) the machine only sees a private
     *    address; the cloud's own metadata service, on the link-local address, knows the public one.
     *  - A kernel fix only counts once the machine restarts: a timer of ours reboots at 04:00 UTC
     *    when Ubuntu's `needrestart` sees a newer kernel installed than the one running. Security updates go on through the package's own debconf
     *    switch. Neither writes under /etc/apt, and nothing names a `/dev/` path ([QUIET]):
     *    Sovereign Hybrid's cloud-init policy refuses both (`off_net_package_source`, `host_escape`),
     *    and `host_escape` also caught the line with `command -v`, so python3 is found by its path,
     *    and any `/run` followed by a word break (`/var/run/reboot-required`, `/opt/amethyst/run-geode.sh`), so the
     *    reboot check asks `needrestart` and geode starts from `start-geode.sh`.
     *  - Tor writes the onion's `hostname` as it starts, before it reaches the network, so the
     *    setup waits for the file, not for Tor to connect. A machine where Tor doesn't install or
     *    never writes it still gets its relay, at the IP address only: the onion is a second door,
     *    not the way in. So Tor installs on its own, allowed to fail, and its steps run inside the
     *    firewall stage: a stage of its own would be one the app's [SetupReport.Stage] doesn't know.
     *  - Caddy takes port 80 over from the small server, and serves the report from then on.
     *  - The update script backs up the databases, not the files: a newer geode may migrate them,
     *    and an older one can't read that.
     *  - It is done when the relay answers over HTTPS, with the certificate Let's Encrypt issued for
     *    the address.
     */
    private val TEMPLATE =
        """
        #!/bin/bash
        # Amethyst personal server setup, recipe @RECIPE@
        set -euo pipefail
        export DEBIAN_FRONTEND=noninteractive
        exec > >(tee -a $LOG_FILE) 2>&1
        echo "setup: start §(date -u +%FT%TZ)"

        STAGE=start
        mkdir -p $STATUS
        R=$STATUS/amethyst-setup
        report() { printf '%s\n' "§@" > §R.tmp && mv -f §R.tmp §R; }
        stage() { STAGE="§1"; echo "setup: stage §1"; report "running §1"; }
        serve_status() {
          [ -x /usr/bin/python3 ] || return 0
          systemctl stop amethyst-setup-status >>$QUIET 2>&1 || true
          systemctl reset-failed amethyst-setup-status >>$QUIET 2>&1 || true
          systemd-run --quiet --unit=amethyst-setup-status python3 -m http.server 80 --bind 0.0.0.0 --directory $STATUS >>$QUIET 2>&1 || true
        }
        finish() {
          local code=§?
          if [ "§code" -ne 0 ]; then
            echo "setup: failed at §STAGE (exit §code)"
            sleep 1
            { echo "failed §STAGE"; tail -n ${SetupReport.MAX_LOG_LINES} $LOG_FILE; } > §R.tmp && mv -f §R.tmp §R || true
            if ! grep -qx caddy <<< "§(docker ps --format '{{.Names}}' 2>>$QUIET || true)"; then serve_status; fi
          fi
          mkdir -p $SHARED && cp -f $LOG_FILE $SHARED/setup.log || true
        }
        trap finish EXIT
        stage start
        serve_status

        ADDR="§(ip -4 route get 1.1.1.1 | awk '{for (i = 1; i < NF; i++) if (§i == "src") { print §(i + 1); exit }}')"
        if ! [[ "§ADDR" =~ ^[0-9]{1,3}(\.[0-9]{1,3}){3}§ ]]; then
          echo "setup: failed, no IPv4 address"
          exit 1
        fi
        echo "setup: address §ADDR"

        if [ ! -f /swapfile ]; then
          {
            fallocate -l 1G /swapfile &&
              chmod 600 /swapfile && mkswap /swapfile && swapon /swapfile &&
              echo '/swapfile none swap sw 0 0' >> /etc/fstab
          } || echo "setup: no swap"
        fi

        mkdir -p /etc/docker
        cat > /etc/docker/daemon.json <<'AMETHYST_EOF'
        {"log-driver": "json-file", "log-opts": {"max-size": "10m", "max-file": "3"}}
        AMETHYST_EOF
        stage packages
        apt-get update -q
        apt-get install -y -q docker.io unattended-upgrades ufw curl

        if [[ "§ADDR" =~ ^(10\.|172\.(1[6-9]|2[0-9]|3[01])\.|192\.168\.|100\.(6[4-9]|[7-9][0-9]|1[01][0-9]|12[0-7])\.) ]]; then
          PUBLIC="§(curl -fs --max-time 10 http://169.254.169.254/latest/meta-data/public-ipv4 || true)"
          if [[ "§PUBLIC" =~ ^[0-9]{1,3}(\.[0-9]{1,3}){3}§ ]]; then
            echo "setup: §ADDR is private, the public address is §PUBLIC"
            ADDR="§PUBLIC"
          else
            echo "setup: failed, §ADDR is private and the host's metadata has no public address"
            exit 1
          fi
        fi

        echo 'unattended-upgrades unattended-upgrades/enable_auto_updates boolean true' | debconf-set-selections
        dpkg-reconfigure -f noninteractive unattended-upgrades
        systemctl enable --now docker

        stage firewall
        ufw default deny incoming
        ufw default allow outgoing
        ufw allow 80/tcp
        ufw allow 443/tcp
        ufw allow 443/udp
        @SSH@
        ufw --force enable

        mkdir -p /opt/amethyst/{update,geode,caddy,status}
        cat > /opt/amethyst/geode/geode.toml <<'AMETHYST_EOF'
        @GEODE_TOML@
        AMETHYST_EOF
        cat > /opt/amethyst/caddy/Caddyfile <<'AMETHYST_EOF'
        @CADDYFILE@
        AMETHYST_EOF
        sed -i "s/$ADDRESS/§ADDR/g" /opt/amethyst/geode/geode.toml /opt/amethyst/caddy/Caddyfile

        ONION=
        if apt-get install -y -q tor; then
          cat > /etc/tor/torrc <<'AMETHYST_EOF'
        @TORRC@
        AMETHYST_EOF
          mkdir -p /etc/systemd/system/tor@default.service.d
          cat > /etc/systemd/system/tor@default.service.d/amethyst.conf <<'AMETHYST_EOF'
        @TOR_LIMITS@
        AMETHYST_EOF
          systemctl daemon-reload || true
          systemctl restart tor || true
          for _ in §(seq 1 30); do
            ONION="§(cat $ONION_DIR/hostname 2>>$QUIET || true)"
            [[ "§ONION" =~ ^[a-z2-7]{56}\.onion§ ]] && break
            ONION=
            sleep 2
          done
        fi
        if [ -n "§ONION" ]; then
          echo "setup: onion §ONION"
          sed -i "s/$ONION/§ONION/g" /opt/amethyst/geode/geode.toml
        else
          echo "setup: no onion address, the relay answers at §ADDR only"
          sed -i "/$ONION/d" /opt/amethyst/geode/geode.toml
        fi
        chmod 644 /opt/amethyst/geode/geode.toml /opt/amethyst/caddy/Caddyfile

        stage images
        docker network inspect personal >>$QUIET 2>&1 || docker network create personal
        for v in update geode caddy status; do
          docker volume inspect amethyst-§v >>$QUIET 2>&1 || docker volume create amethyst-§v -o type=none -o o=bind -o device=/opt/amethyst/§v >>$QUIET
        done
        IMG=@IMAGE@
        docker pull §IMG
        docker pull @PROXY_IMAGE@
        @DATA_DISK@
        cat > /opt/amethyst/start-geode.sh <<'AMETHYST_EOF'
        @RUN_GEODE_SH@
        AMETHYST_EOF
        cat > /opt/amethyst/update.sh <<'AMETHYST_EOF'
        @UPDATE_SH@
        AMETHYST_EOF
        cat > /opt/amethyst/report.sh <<'AMETHYST_EOF'
        @REPORT_SH@
        AMETHYST_EOF
        chmod 755 /opt/amethyst/start-geode.sh /opt/amethyst/update.sh /opt/amethyst/report.sh

        stage starting
        docker rm -f caddy >>$QUIET 2>&1 || true
        /opt/amethyst/start-geode.sh "§IMG"
        docker image inspect "§IMG" --format '{{index .RepoDigests 0}}' | sed 's/.*@//' > /opt/amethyst/update/current || true
        systemctl stop amethyst-setup-status >>$QUIET 2>&1 || true
        docker run -d --name caddy --restart unless-stopped --network personal \
          -p 80:80 -p 443:443 -p 443:443/udp \
          -v amethyst-caddy:/etc/caddy:ro \
          -v amethyst-status:/srv/status:ro \
          -v caddy-data:/data -v caddy-config:/config \
          @PROXY_IMAGE@

        @UPDATE_UNITS@
        @REPORT_UNITS@

        echo "@RECIPE@" > /opt/amethyst/recipe

        stage certificate
        ANSWERED=no
        for _ in §(seq 1 60); do
          if curl -fs -m 10 -o /opt/amethyst/probe.out -H 'Accept: application/nostr+json' "https://§ADDR/"; then
            ANSWERED=yes
            break
          fi
          sleep 10
        done
        if [ "§ANSWERED" != yes ]; then
          docker logs --tail 15 caddy 2>&1 | sed 's/^/caddy: /' || true
          docker logs --tail 10 geode 2>&1 | sed 's/^/geode: /' || true
          echo "setup: failed, the relay did not answer at https://§ADDR/"
          exit 1
        fi
        report "done"
        echo "setup: done §(date -u +%FT%TZ)"
        """.trimIndent()
}
