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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.coroutines.executeAsync

/** The OkHttp [Nip11HttpTransport]: the client picked per relay, so a Tor-routed relay asks through Tor. */
class OkHttpNip11Transport(
    private val okHttpClient: (NormalizedRelayUrl) -> OkHttpClient,
) : Nip11HttpTransport {
    override suspend fun get(
        relay: NormalizedRelayUrl,
        url: String,
        accept: String,
    ): Nip11HttpResponse {
        val request =
            try {
                Request
                    .Builder()
                    .header("Accept", accept)
                    .url(url)
                    .build()
            } catch (e: IllegalArgumentException) {
                throw Nip11InvalidUrlException(e.message, e)
            }

        return withContext(Dispatchers.IO) {
            okHttpClient(relay).newCall(request).executeAsync().use { response ->
                Nip11HttpResponse(response.code, response.body.string())
            }
        }
    }
}

/** A [Nip11CachedRetriever] over OkHttp, the client picked per relay. */
fun Nip11CachedRetriever(okHttpClient: (NormalizedRelayUrl) -> OkHttpClient): Nip11CachedRetriever = Nip11CachedRetriever(HttpNip11Fetcher(OkHttpNip11Transport(okHttpClient)))
