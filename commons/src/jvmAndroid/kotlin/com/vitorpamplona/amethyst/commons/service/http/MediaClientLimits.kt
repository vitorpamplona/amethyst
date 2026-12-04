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

import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.GzipSource
import okio.buffer
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap

/**
 * Limits on what a media download may cost, applied to the image and video roles' clients.
 *
 * Feed media is fetched on its own (the prefetcher loads notes around the viewport), from hosts
 * anyone can name, so each download needs a ceiling:
 * - `Accept-Encoding: identity`, so OkHttp doesn't ask for gzip and inflate it: media is already
 *   compressed, and a few MB of gzip can inflate to gigabytes in the disk cache.
 * - For images, at most [MAX_IMAGE_BYTES] of body ([ResponseTooLargeException] past it) and a
 *   [IMAGE_CALL_TIMEOUT] for the whole call, so a host that drips bytes can't hold a download open.
 * - Videos stream through ranges and may legitimately run to gigabytes over a long playback, so
 *   they get neither a byte cap nor a call timeout, only the encoding.
 */
class MediaClientLimits {
    private val images = ConcurrentHashMap<OkHttpClient, OkHttpClient>()
    private val videos = ConcurrentHashMap<OkHttpClient, OkHttpClient>()

    /** [base] with the image limits; the same client for the same [base]. */
    fun forImages(base: OkHttpClient): OkHttpClient =
        cached(images, base) {
            it
                .newBuilder()
                .addInterceptor(MediaBodyLimitInterceptor(MAX_IMAGE_BYTES))
                .callTimeout(IMAGE_CALL_TIMEOUT)
                .build()
        }

    /** [base] with the video limits; the same client for the same [base]. */
    fun forVideos(base: OkHttpClient): OkHttpClient =
        cached(videos, base) {
            it
                .newBuilder()
                .addInterceptor(MediaBodyLimitInterceptor(maxBytes = null))
                .build()
        }

    private fun cached(
        map: ConcurrentHashMap<OkHttpClient, OkHttpClient>,
        base: OkHttpClient,
        wrap: (OkHttpClient) -> OkHttpClient,
    ): OkHttpClient {
        // Base clients are rebuilt on proxy / network changes: drop the stale ones now and then.
        if (map.size > MAX_CACHED) map.clear()
        return map.getOrPut(base) { wrap(base) }
    }

    companion object {
        /** Larger than any photo a phone takes or a GIF a feed shows; smaller than a full disk. */
        const val MAX_IMAGE_BYTES = 50L * 1024 * 1024

        /** Enough for [MAX_IMAGE_BYTES] over a slow mobile link or Tor. */
        val IMAGE_CALL_TIMEOUT: Duration = Duration.ofMinutes(5)

        private const val MAX_CACHED = 16
    }
}

/**
 * Asks for the body as-is (`Accept-Encoding: identity`, unless the caller chose an encoding) and,
 * given [maxBytes], refuses a body larger than that: a declared length up front, a chunked or
 * lying one as soon as the reader crosses it. An application interceptor, so it counts the bytes
 * the caller gets, after any decoding.
 */
class MediaBodyLimitInterceptor(
    private val maxBytes: Long?,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val askedForIdentity = request.header(ACCEPT_ENCODING) == null
        val sent = if (askedForIdentity) request.newBuilder().header(ACCEPT_ENCODING, IDENTITY).build() else request
        val answer = chain.proceed(sent)
        // Setting the header turns off OkHttp's own gunzip, so a server that compresses anyway is
        // decoded here, where the cap below then counts the inflated bytes.
        val response = if (askedForIdentity && sent.method != "HEAD") answer.gunzipped() else answer

        // A HEAD (the size probes) reports the length of a body it doesn't carry.
        val max = maxBytes?.takeIf { sent.method != "HEAD" } ?: return response
        if (response.body.contentLength() > max) {
            response.close()
            throw ResponseTooLargeException(max)
        }
        return response.newBuilder().body(response.body.capped(max)).build()
    }

    private fun Response.gunzipped(): Response {
        if (!header(CONTENT_ENCODING).equals(GZIP, ignoreCase = true)) return this
        val compressed = body
        return newBuilder()
            .removeHeader(CONTENT_ENCODING)
            .removeHeader("Content-Length")
            .body(GzipSource(compressed.source()).buffer().asResponseBody(compressed.contentType(), -1L))
            .build()
    }

    companion object {
        const val CONTENT_ENCODING = "Content-Encoding"
        const val GZIP = "gzip"
        const val ACCEPT_ENCODING = "Accept-Encoding"
        const val IDENTITY = "identity"
    }
}
