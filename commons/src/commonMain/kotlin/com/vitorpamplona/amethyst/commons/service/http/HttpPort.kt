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

import okio.Buffer
import okio.ForwardingSource
import okio.Source

/**
 * One HTTP request on the platform's client: OkHttp on JVM and Android ([OkHttpPort]), Ktor on
 * iOS ([KtorHttpPort]). Protocol clients (Blossom, NIP-96) are written once against it, so Tor
 * routing, pooling and the role clients stay the platform's and the protocol rules are shared.
 *
 * A status is returned, never thrown; a transport failure (DNS, refused, timeout) throws.
 * [read] runs while the response is open: the body can only be read inside it.
 */
interface HttpPort {
    suspend fun <T> execute(
        request: HttpRequest,
        read: suspend (HttpResponse) -> T,
    ): T
}

class HttpRequest(
    val method: String,
    val url: String,
    val headers: List<Pair<String, String>> = emptyList(),
    val body: HttpBody? = null,
) {
    companion object {
        fun get(
            url: String,
            headers: List<Pair<String, String>> = emptyList(),
        ) = HttpRequest("GET", url, headers)

        fun head(
            url: String,
            headers: List<Pair<String, String>> = emptyList(),
        ) = HttpRequest("HEAD", url, headers)

        fun delete(
            url: String,
            headers: List<Pair<String, String>> = emptyList(),
        ) = HttpRequest("DELETE", url, headers)

        fun put(
            url: String,
            body: HttpBody,
            headers: List<Pair<String, String>> = emptyList(),
        ) = HttpRequest("PUT", url, headers, body)

        fun post(
            url: String,
            body: HttpBody,
            headers: List<Pair<String, String>> = emptyList(),
        ) = HttpRequest("POST", url, headers, body)
    }
}

/**
 * A request body of a known [length], streamed from [open]. [open] is called once per attempt (a
 * client may retry and write the body again), so it must start from the first byte each time.
 * [onProgress] follows the bytes read from it, restarting from zero on a retry.
 */
class HttpBody(
    val contentType: String?,
    val length: Long,
    val onProgress: ((bytesWritten: Long, totalBytes: Long) -> Unit)? = null,
    val open: () -> Source,
) {
    fun withProgress(onProgress: ((bytesWritten: Long, totalBytes: Long) -> Unit)?) = if (onProgress == null) this else HttpBody(contentType, length, onProgress, open)

    /** [open], counting the bytes read into [onProgress]. Closing it closes the opened source. */
    fun openCounting(): Source {
        val source = open()
        val progress = onProgress ?: return source
        return object : ForwardingSource(source) {
            var totalRead = 0L

            override fun read(
                sink: Buffer,
                byteCount: Long,
            ): Long {
                val n = super.read(sink, byteCount)
                if (n > 0) {
                    totalRead += n
                    progress(totalRead, length)
                }
                return n
            }
        }
    }

    companion object {
        fun of(
            bytes: ByteArray,
            contentType: String?,
            onProgress: ((bytesWritten: Long, totalBytes: Long) -> Unit)? = null,
        ) = HttpBody(contentType, bytes.size.toLong(), onProgress) { Buffer().write(bytes) }

        fun json(text: String) = of(text.encodeToByteArray(), "application/json")
    }
}

/** What a response body offers [HttpPort.execute]'s reader; a platform adapts its own body to it. */
interface HttpResponseBody {
    /** The whole body. */
    suspend fun bytes(): ByteArray

    /** The body in chunks, never held whole; [onChunk] gets a buffer and how many of its bytes are new. Returns the total. */
    suspend fun readChunks(onChunk: (buffer: ByteArray, count: Int) -> Unit): Long
}

class HttpResponse(
    val status: Int,
    private val headerOf: (String) -> String?,
    private val body: HttpResponseBody,
) {
    val isSuccessful get() = status in 200..299

    fun header(name: String): String? = headerOf(name)

    suspend fun bytes(): ByteArray = body.bytes()

    suspend fun text(): String = bytes().decodeToString()

    suspend fun readChunks(onChunk: (buffer: ByteArray, count: Int) -> Unit): Long = body.readChunks(onChunk)
}
