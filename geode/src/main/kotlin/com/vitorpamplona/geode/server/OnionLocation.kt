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
import io.ktor.server.application.createApplicationPlugin
import io.ktor.server.request.host
import io.ktor.server.request.uri
import java.net.URI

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
        urls.firstNotNullOfOrNull { relay ->
            val uri = runCatching { URI(relay.url) }.getOrNull() ?: return@firstNotNullOfOrNull null
            val host = uri.host?.lowercase() ?: return@firstNotNullOfOrNull null
            if (!isOnion(host)) return@firstNotNullOfOrNull null
            val scheme = if (uri.scheme == "wss") "https" else "http"
            "$scheme://${uri.rawAuthority.lowercase()}"
        }

    /** The header for a request to [requestHost] for [uri] (path and query), or null when it came over an onion already. */
    fun valueFor(
        root: String,
        requestHost: String,
        uri: String,
    ): String? {
        if (isOnion(requestHost.lowercase().removeSuffix("."))) return null
        // Only a path-and-query target is copied: an absolute-form or `*` target becomes the root.
        val target = uri.takeIf { it.startsWith("/") && it.none { c -> c.code < 0x21 || c.code == 0x7f } } ?: "/"
        return root + target
    }

    private fun isOnion(host: String) = host.endsWith(".onion")

    /** Adds the header to every answer when [root] is set; see [valueFor]. */
    fun plugin(root: String) =
        createApplicationPlugin(name = "OnionLocation") {
            onCall { call ->
                valueFor(root, call.request.host(), call.request.uri)?.let { call.response.headers.append(HEADER, it) }
            }
        }
}
