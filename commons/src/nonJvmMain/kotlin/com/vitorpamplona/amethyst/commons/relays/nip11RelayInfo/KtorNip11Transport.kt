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
package com.vitorpamplona.amethyst.commons.relays.nip11RelayInfo

import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.Url
import kotlin.coroutines.cancellation.CancellationException

/**
 * The Ktor [Nip11HttpTransport], the counterpart of `OkHttpNip11Transport`: the client picked per
 * relay, so a Tor-routed relay asks through Tor.
 */
class KtorNip11Transport(
    private val client: (NormalizedRelayUrl) -> HttpClient,
) : Nip11HttpTransport {
    override suspend fun get(
        relay: NormalizedRelayUrl,
        url: String,
        accept: String,
    ): Nip11HttpResponse {
        val parsed =
            try {
                Url(url)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                throw Nip11InvalidUrlException(e.message, e)
            }
        // Refuse what OkHttp's builder would refuse, so the relay screens show the same error on
        // every platform.
        if (!hasHttpSchemeAndHost(url) || url.any { it.isWhitespace() }) {
            throw Nip11InvalidUrlException("Not an http(s) URL with a host: $url")
        }
        val response = client(relay).get(parsed) { header(HttpHeaders.Accept, accept) }
        return Nip11HttpResponse(response.status.value, response.bodyAsText())
    }
}

/**
 * Whether [url] itself starts with an http(s) scheme and names a host where OkHttp looks for
 * one: after any extra slashes, past the userinfo, before the port. Only those two are checked.
 * The parsed [Url] cannot tell, because Ktor fills in what is missing: it reads
 * `relay.example.com` as a path on `http://localhost`, and gives `https://:443/` the host
 * `localhost`.
 */
private fun hasHttpSchemeAndHost(url: String): Boolean {
    val scheme = HTTP_SCHEME_PREFIXES.firstOrNull { url.startsWith(it, ignoreCase = true) } ?: return false
    val authority = url.drop(scheme.length).trimStart('/').takeWhile { it !in "/?#" }
    val hostAndPort = authority.substringAfterLast('@')
    return hostAndPort.isNotEmpty() && !hostAndPort.startsWith(':')
}

private val HTTP_SCHEME_PREFIXES = listOf("http://", "https://")

/** A [Nip11CachedRetriever] over Ktor, the client picked per relay. */
fun Nip11CachedRetriever(client: (NormalizedRelayUrl) -> HttpClient): Nip11CachedRetriever = Nip11CachedRetriever(HttpNip11Fetcher(KtorNip11Transport(client)))
