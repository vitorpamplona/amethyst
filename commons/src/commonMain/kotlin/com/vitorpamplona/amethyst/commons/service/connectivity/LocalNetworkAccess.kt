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
package com.vitorpamplona.amethyst.commons.service.connectivity

import com.vitorpamplona.quartz.utils.Rfc3986
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlin.concurrent.Volatile

/**
 * The hosts on the user's own network that the OS refused to let the app reach.
 *
 * Android 17 (API 37) Local Network Protection silently drops every connection to an address
 * on the device's Wi-Fi or Ethernet link until the user grants `ACCESS_LOCAL_NETWORK`: the
 * connect just times out, exactly like a relay that is switched off. Whatever opens the
 * connection reports the failure here (`LocalNetworkRelayWatcher` for relay sockets and the
 * OkHttp event listeners for everything else, both in `service.http`), and the shell asks
 * for the permission when one of the hosts is a relay or media server the user configured.
 *
 * The decision is made on the resolved address, not on the URL: a relay named
 * `relay.example.com` that the home DNS answers with `10.0.0.5` is blocked like a literal
 * `ws://10.0.0.5`, and only the connection knows.
 */
object LocalNetworkAccess {
    private const val MAX_HOSTS = 32

    /**
     * True while the OS drops connections to the local network. The Android app sets it to
     * "Android 17 or newer and the permission is not granted"; every other front end keeps
     * the default, which turns the whole thing off.
     */
    @Volatile
    var isBlockedByPlatform: () -> Boolean = { false }

    private val hosts = MutableStateFlow<Set<String>>(emptySet())

    /** Lowercase hosts, as OkHttp names them: no port and no brackets around an IPv6 literal. */
    val blockedHosts: StateFlow<Set<String>> = hosts

    /**
     * Records [host] and returns true if it was not known yet. Capped, because the hosts also
     * come from URLs in other people's events, and the oldest goes first: a feed of images at
     * LAN addresses must not fill the set and keep the user's own relay out of it.
     */
    fun report(host: String): Boolean {
        val before =
            hosts.getAndUpdate { known ->
                when {
                    host in known -> known

                    known.size < MAX_HOSTS -> known + host

                    // Sets built with `+` keep insertion order, so the first is the oldest.
                    else -> known.drop(1).toSet() + host
                }
            }
        return host !in before
    }

    /** Call once the permission is granted: nothing recorded before is blocked anymore. */
    fun clear() {
        hosts.value = emptySet()
    }
}

/**
 * The first of [urls] whose host is in [blocked], or null.
 *
 * [urls] must be the relays and servers the user picked, never URLs found in events: a note
 * with an image at `http://192.168.1.1/` fails the same way and must not raise a permission
 * prompt.
 */
fun firstBlockedHost(
    blocked: Set<String>,
    urls: Iterable<String>,
): String? = urls.firstNotNullOfOrNull { url -> urlHostOrNull(url)?.takeIf { it in blocked } }

/** The host as [LocalNetworkAccess.blockedHosts] names it, or null if [url] has none. */
internal fun urlHostOrNull(url: String): String? =
    try {
        Rfc3986
            .host(url)
            .removePrefix("[")
            .removeSuffix("]")
            .lowercase()
    } catch (_: Exception) {
        null
    }
