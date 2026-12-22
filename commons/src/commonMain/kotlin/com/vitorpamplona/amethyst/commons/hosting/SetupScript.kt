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
 *  - adds 1 GB of swap, turns on unattended OS security updates, and a firewall that lets in only
 *    80 and 443 (SSH stays closed);
 *  - runs the recipe's image with its data on a Docker volume that outlives the container, and
 *    the memory settings that keep geode inside 512 MB (`MALLOC_ARENA_MAX=2`,
 *    `MaxRAMPercentage=50`);
 *  - puts Caddy in front for HTTPS, with a Let's Encrypt certificate for the address itself
 *    (the short-lived profile, the one that covers IP addresses; Caddy renews it).
 *
 * Settings are checked by [PersonalServerSettings], and every file is written through a quoted
 * heredoc, so nothing in them is read by the shell. Output goes to `/var/log/amethyst-setup.log`.
 */
object SetupScript {
    const val LOG_FILE = "/var/log/amethyst-setup.log"

    /** Where the address goes in the config files; the script swaps it for the one it finds. */
    private const val ADDRESS = "@ADDRESS@"

    fun render(
        recipe: ServerRecipe,
        settings: PersonalServerSettings,
    ): String =
        // The template writes the shell's dollar sign as § so Kotlin leaves it alone.
        TEMPLATE
            .replace("@RECIPE@", "${recipe.id} ${recipe.version}")
            .replace("@IMAGE@", recipe.image)
            .replace("@PROXY_IMAGE@", recipe.proxyImage)
            .replace("@GEODE_TOML@", geodeToml(settings))
            .replace("@CADDYFILE@", CADDYFILE)
            .replace('§', '$')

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
            settings.trustProvider?.let { appendLine("trust_provider = \"$it\"") }
            settings.trustRelay?.let { appendLine("trust_relay = \"$it\"") }
            append("min_rank = ${settings.minRank}")
        }

    private val CADDYFILE =
        """
        $ADDRESS {
        	tls {
        		issuer acme {
        			dir https://acme-v02.api.letsencrypt.org/directory
        			profile shortlived
        		}
        	}
        	reverse_proxy geode:7447
        }
        """.trimIndent()

    private val TEMPLATE =
        """
        #!/bin/bash
        # Amethyst personal server setup, recipe @RECIPE@
        set -euo pipefail
        export DEBIAN_FRONTEND=noninteractive
        exec > >(tee -a $LOG_FILE) 2>&1
        echo "setup: start §(date -u +%FT%TZ)"

        ADDR="§(ip -4 route get 1.1.1.1 | awk '{for (i = 1; i < NF; i++) if (§i == "src") { print §(i + 1); exit }}')"
        if ! [[ "§ADDR" =~ ^[0-9]{1,3}(\.[0-9]{1,3}){3}§ ]]; then
          echo "setup: failed, no IPv4 address"
          exit 1
        fi
        echo "setup: address §ADDR"

        # Swap is a cushion, not a requirement: a host that refuses it still gets a server.
        if [ ! -f /swapfile ]; then
          {
            { fallocate -l 1G /swapfile || dd if=/dev/zero of=/swapfile bs=1M count=1024; } &&
              chmod 600 /swapfile && mkswap /swapfile && swapon /swapfile &&
              echo '/swapfile none swap sw 0 0' >> /etc/fstab
          } || echo "setup: no swap"
        fi

        apt-get update -q
        apt-get install -y -q docker.io unattended-upgrades ufw
        cat > /etc/apt/apt.conf.d/20auto-upgrades <<'AMETHYST_EOF'
        APT::Periodic::Update-Package-Lists "1";
        APT::Periodic::Unattended-Upgrade "1";
        AMETHYST_EOF
        systemctl enable --now docker

        ufw default deny incoming
        ufw default allow outgoing
        ufw allow 80/tcp
        ufw allow 443/tcp
        ufw allow 443/udp
        ufw --force enable

        mkdir -p /opt/amethyst
        cat > /opt/amethyst/geode.toml <<'AMETHYST_EOF'
        @GEODE_TOML@
        AMETHYST_EOF
        cat > /opt/amethyst/Caddyfile <<'AMETHYST_EOF'
        @CADDYFILE@
        AMETHYST_EOF
        sed -i "s/$ADDRESS/§ADDR/g" /opt/amethyst/geode.toml /opt/amethyst/Caddyfile
        chmod 644 /opt/amethyst/geode.toml /opt/amethyst/Caddyfile

        docker network inspect personal >/dev/null 2>&1 || docker network create personal
        docker pull @IMAGE@
        docker pull @PROXY_IMAGE@
        docker rm -f geode caddy >/dev/null 2>&1 || true
        docker run -d --name geode --restart unless-stopped --network personal \
          -e MALLOC_ARENA_MAX=2 -e JAVA_OPTS=-XX:MaxRAMPercentage=50 \
          -v geode-data:/var/lib/geode \
          -v /opt/amethyst/geode.toml:/etc/geode/geode.toml:ro \
          @IMAGE@ --config /etc/geode/geode.toml
        docker run -d --name caddy --restart unless-stopped --network personal \
          -p 80:80 -p 443:443 -p 443:443/udp \
          -v /opt/amethyst/Caddyfile:/etc/caddy/Caddyfile:ro \
          -v caddy-data:/data -v caddy-config:/config \
          @PROXY_IMAGE@

        echo "@RECIPE@" > /opt/amethyst/recipe
        echo "setup: done §(date -u +%FT%TZ)"
        """.trimIndent()
}
