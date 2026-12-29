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
package com.vitorpamplona.geode.blossom

import com.vitorpamplona.geode.server.PublicOnlyDns
import com.vitorpamplona.geode.server.publicOnly
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.net.Proxy
import java.util.concurrent.TimeUnit

/**
 * Fetches a blob for a mirror request (BUD-04, BUD-13) from the public internet only. Every
 * address a name resolves to, redirects included, must be public: loopback, private, link-local,
 * CGNAT, multicast and unique-local are refused, so a mirror request can't reach the machine's own
 * services or its provider's metadata endpoint ([PublicOnlyDns]).
 */
class BlobFetcher(
    allowPrivate: Boolean = false,
) {
    private val client =
        OkHttpClient
            .Builder()
            .proxy(Proxy.NO_PROXY)
            .let { if (allowPrivate) it.dns(Dns.SYSTEM) else it.publicOnly() }
            .followRedirects(true)
            .followSslRedirects(true)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()

    sealed interface Result {
        class Failed(
            val reason: String,
        ) : Result

        class Body(
            val stream: InputStream,
            val type: String?,
            private val response: Response,
        ) : Result,
            Closeable {
            override fun close() = response.close()
        }
    }

    /** Blocking: call it on an IO dispatcher. */
    fun fetch(url: String): Result {
        if (!url.startsWith("https://") && !url.startsWith("http://")) return Result.Failed("only http and https sources")
        val request =
            try {
                Request
                    .Builder()
                    .url(url)
                    .get()
                    .build()
            } catch (_: IllegalArgumentException) {
                return Result.Failed("$url is not a URL")
            }
        val response =
            try {
                client.newCall(request).execute()
            } catch (e: IOException) {
                return Result.Failed("$url: ${e.message ?: e::class.simpleName}")
            }
        if (!response.isSuccessful) {
            response.close()
            return Result.Failed("$url answered ${response.code}")
        }
        return Result.Body(response.body.byteStream(), response.header("Content-Type"), response)
    }
}
