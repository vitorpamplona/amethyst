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

import okhttp3.MediaType
import okhttp3.ResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.ForwardingSource
import okio.IOException
import okio.Source
import okio.buffer

/** A response body larger than the [maxBytes] its reader allows. An [IOException], so callers treat it as a failed fetch. */
class ResponseTooLargeException(
    val maxBytes: Long,
) : IOException("Response body is larger than $maxBytes bytes")

/**
 * The whole body, refusing it when it holds more than [maxBytes]. Never buffers more than
 * [maxBytes] + 1 bytes: a declared length over the cap is refused unread, and a chunked or lying
 * body stops at one byte past it. OkHttp un-gzips transparently, so this caps the inflated size.
 *
 * @throws ResponseTooLargeException past [maxBytes]
 */
fun ResponseBody.bytesAtMost(maxBytes: Long): ByteArray {
    require(maxBytes in 0 until Long.MAX_VALUE) { "maxBytes out of range: $maxBytes" }
    if (contentLength() > maxBytes) throw ResponseTooLargeException(maxBytes)
    val source = source()
    if (source.request(maxBytes + 1)) throw ResponseTooLargeException(maxBytes)
    return source.buffer.readByteArray()
}

/**
 * The body as text in its declared charset (UTF-8 when none), read with [bytesAtMost].
 *
 * @throws ResponseTooLargeException past [maxBytes]
 */
fun ResponseBody.stringAtMost(maxBytes: Long): String {
    val charset = contentType()?.charset() ?: Charsets.UTF_8
    return String(bytesAtMost(maxBytes), charset)
}

/**
 * This body, streamed, failing with [ResponseTooLargeException] once more than [maxBytes] have
 * been read. For bodies a library reads itself (Coil copies them to its disk cache), where
 * [bytesAtMost] can't be used. Never hands out more than [maxBytes] + 1 bytes.
 */
fun ResponseBody.capped(maxBytes: Long): ResponseBody = CappedResponseBody(this, maxBytes)

private class CappedResponseBody(
    private val delegate: ResponseBody,
    private val maxBytes: Long,
) : ResponseBody() {
    private val capped: BufferedSource by lazy { CappedSource(delegate.source(), maxBytes).buffer() }

    override fun contentType(): MediaType? = delegate.contentType()

    override fun contentLength(): Long = delegate.contentLength()

    override fun source(): BufferedSource = capped

    override fun close() = delegate.close()
}

private class CappedSource(
    delegate: Source,
    private val maxBytes: Long,
) : ForwardingSource(delegate) {
    private var total = 0L

    override fun read(
        sink: Buffer,
        byteCount: Long,
    ): Long {
        if (total > maxBytes) throw ResponseTooLargeException(maxBytes)
        // One byte past the cap is enough to know it was crossed.
        val read = super.read(sink, minOf(byteCount, maxBytes - total + 1))
        if (read > 0) {
            total += read
            if (total > maxBytes) throw ResponseTooLargeException(maxBytes)
        }
        return read
    }
}
