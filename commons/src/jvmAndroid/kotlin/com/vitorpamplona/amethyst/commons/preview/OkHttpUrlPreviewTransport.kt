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
package com.vitorpamplona.amethyst.commons.preview

import com.vitorpamplona.amethyst.commons.service.http.IRoleBasedHttpClientBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.coroutines.executeAsync
import java.time.Duration

/**
 * [UrlPreviewTransport] on OkHttp: [okHttpClient] picks the client for each URL (Tor or not).
 *
 * The link is anyone's: a host can answer slowly forever, a byte per read timeout. The whole call,
 * body included, is bounded by [callTimeout], since a read blocked on the socket doesn't notice
 * its coroutine being cancelled.
 */
class OkHttpUrlPreviewTransport(
    private val callTimeout: Duration = CALL_TIMEOUT,
    // Last, so callers can pass it as a trailing lambda.
    private val okHttpClient: (String) -> OkHttpClient,
) : UrlPreviewTransport {
    companion object {
        val CALL_TIMEOUT: Duration = Duration.ofSeconds(30)
    }

    override suspend fun <T> get(
        url: String,
        read: suspend (UrlPreviewResponse) -> T,
    ): T {
        val request =
            Request
                .Builder()
                .url(url)
                .get()
                .build()

        val client = okHttpClient(url).newBuilder().callTimeout(callTimeout).build()
        return client.newCall(request).executeAsync().use { response ->
            response.body.source().use { source ->
                val body = UrlPreviewBody { buffer, offset, length -> withContext(Dispatchers.IO) { source.read(buffer, offset, length) } }
                read(UrlPreviewResponse(response.code, response.headers["Content-Type"], body))
            }
        }
    }
}

actual fun IRoleBasedHttpClientBuilder.urlPreviewTransport(): UrlPreviewTransport = OkHttpUrlPreviewTransport(okHttpClient = ::okHttpClientForPreview)
