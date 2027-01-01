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
package com.vitorpamplona.geode.server

import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.isOnion
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.toHttp
import io.ktor.server.application.createApplicationPlugin
import io.ktor.server.request.host
import io.ktor.server.request.uri

/**
 * Tor Browser's `Onion-Location` header: on every answer to a request that reached the relay by
 * its clearnet name, the same path and query at its `.onion`, so a browser user is offered the
 * onion service instead. Tor Browser acts on it only for a page served over HTTPS (the proxy in
 * front does that) and ignores it on an onion, where the relay doesn't send it anyway.
 *
 * The onion takes plain `http://`: the address is the service's key and Tor encrypts end to end,
 * so it needs no certificate.
 */
object OnionLocation {
    const val HEADER = "Onion-Location"

    /** `http://<name>.onion[:port]` of the first onion among [urls] (a `wss://` one as https), or null. */
    fun rootOf(urls: Collection<NormalizedRelayUrl>): String? =
        urls.firstOrNull { it.isOnion() }?.let { onion ->
            // The server's root at that address: alternates name it, whatever path they carry.
            val http = onion.toHttp()
            val authority = http.substringAfter("://").substringBefore('/')
            http.substringBefore("://") + "://" + authority.lowercase()
        }

    /** The header for a request to [requestHost] for [uri] (path and query), or null when it came over an onion already. */
    fun valueFor(
        root: String,
        requestHost: String,
        uri: String,
    ): String? {
        if (requestHost.lowercase().removeSuffix(".").endsWith(".onion")) return null
        // Only an origin-form target of printable ASCII is copied, as a header value must be;
        // anything else (absolute-form, `*`, raw bytes) becomes the root.
        val target = uri.takeIf { it.startsWith("/") && it.all { c -> c.code in 0x21..0x7e } } ?: "/"
        return root + target
    }

    /** Adds the header to every answer when [root] is set; see [valueFor]. */
    fun plugin(root: String) =
        createApplicationPlugin(name = "OnionLocation") {
            onCall { call ->
                valueFor(root, call.request.host(), call.request.uri)?.let { call.response.headers.append(HEADER, it) }
            }
        }
}
