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
package com.vitorpamplona.amethyst.ios

import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.ElectrumXRoute
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.ElectrumXRouteProvider
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.ElectrumxServer

/** Applies Amethyst's current NIP-05/Tor settings independently to every ElectrumX connection. */
internal class IosNamecoinRoutePolicy(
    private val useTor: (ElectrumxServer) -> Boolean,
    private val socksPort: () -> Int?,
    private val sessionBypass: () -> Boolean,
) : ElectrumXRouteProvider {
    override fun routeFor(server: ElectrumxServer): ElectrumXRoute {
        // A custom onion server must never become a clearnet DNS/TCP lookup merely because the
        // ordinary NIP-05 role is direct. Unlike a clearnet role, an onion has no meaningful
        // "use a regular connection" bypass either: without Tor there is no permitted route.
        val onion =
            server.host
                .trim()
                .trimEnd('.')
                .endsWith(ONION_SUFFIX, ignoreCase = true)
        if (!onion && !useTor(server)) return ElectrumXRoute.Direct

        val port = socksPort()
        if (port != null && port in MIN_PORT..MAX_PORT) {
            return ElectrumXRoute.Socks5(LOOPBACK_HOST, port)
        }

        return if (!onion && sessionBypass()) ElectrumXRoute.Direct else ElectrumXRoute.Unavailable
    }

    private companion object {
        const val ONION_SUFFIX = ".onion"
        const val LOOPBACK_HOST = "127.0.0.1"
        const val MIN_PORT = 1
        const val MAX_PORT = 65535
    }
}
