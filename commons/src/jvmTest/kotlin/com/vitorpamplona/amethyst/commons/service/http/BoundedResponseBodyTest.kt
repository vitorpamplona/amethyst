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

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.ForwardingSource
import okio.Source
import okio.Timeout
import okio.buffer
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** The one bounded read every auto-triggered fetch shares: never more than the cap in memory. */
class BoundedResponseBodyTest {
    @Test
    fun aBodyUnderTheCapIsReadWhole() {
        val bytes = ByteArray(1000) { it.toByte() }
        assertContentEquals(bytes, bytes.toResponseBody(null).bytesAtMost(1000))
    }

    @Test
    fun aDeclaredLengthOverTheCapIsRefusedUnread() {
        var pulled = 0L
        val source = CountingSource(Buffer().write(ByteArray(2000))) { pulled += it }.buffer()
        val body = source.asBody(contentLength = 2000)

        assertFailsWith<ResponseTooLargeException> { body.bytesAtMost(1000) }
        assertEquals(0, pulled)
    }

    @Test
    fun aChunkedBodyStopsOneBytePastTheCap() {
        var pulled = 0L
        // An endless body with no declared length.
        val endless =
            object : Source {
                override fun read(
                    sink: Buffer,
                    byteCount: Long,
                ): Long {
                    sink.write(ByteArray(byteCount.toInt()))
                    return byteCount
                }

                override fun timeout() = Timeout.NONE

                override fun close() = Unit
            }
        val body = CountingSource(endless) { pulled += it }.buffer().asBody(contentLength = -1)

        assertFailsWith<ResponseTooLargeException> { body.bytesAtMost(100_000) }
        assertTrue(pulled < 100_000 + 64 * 1024, "pulled $pulled")
    }

    @Test
    fun textUsesTheDeclaredCharset() {
        val body = "héllo".toByteArray(Charsets.ISO_8859_1).toResponseBody("text/plain; charset=iso-8859-1".toMediaType())
        assertEquals("héllo", body.stringAtMost(100))
        assertEquals("héllo", "héllo".toResponseBody(null).stringAtMost(100))
    }

    private class CountingSource(
        delegate: Source,
        val onRead: (Long) -> Unit,
    ) : ForwardingSource(delegate) {
        override fun read(
            sink: Buffer,
            byteCount: Long,
        ): Long = super.read(sink, byteCount).also { if (it > 0) onRead(it) }
    }

    private fun BufferedSource.asBody(contentLength: Long) =
        object : ResponseBody() {
            override fun contentType() = null

            override fun contentLength() = contentLength

            override fun source() = this@asBody
        }
}
