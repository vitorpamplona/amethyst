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
package com.vitorpamplona.amethyst.commons.service.http

import com.vitorpamplona.quartz.utils.Rfc3986
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlin.concurrent.Volatile

/**
 * The hosts on the user's own network that the OS refused to let the app reach.
 *
 * Android 17 (API 37) Local Network Protection silently drops every connection to an address
 * on the device's Wi-Fi or Ethernet link until the user grants `ACCESS_LOCAL_NETWORK`: the
 * connect just times out, exactly like a relay that is switched off. The OkHttp event
 * listeners report those failures here (`onConnectFailed`, JVM and Android), and the shell
 * asks for the permission when one of them is a relay or media server the user configured.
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

    /** Capped, because the hosts come from URLs in other people's events. */
    fun report(host: String) {
        hosts.update { if (host in it || it.size >= MAX_HOSTS) it else it + host }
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
): String? {
    if (blocked.isEmpty()) return null
    for (url in urls) {
        val host = hostOrNull(url) ?: continue
        if (host in blocked) return host
    }
    return null
}

private fun hostOrNull(url: String): String? =
    try {
        Rfc3986
            .host(url)
            .removePrefix("[")
            .removeSuffix("]")
            .lowercase()
    } catch (_: Exception) {
        null
    }
