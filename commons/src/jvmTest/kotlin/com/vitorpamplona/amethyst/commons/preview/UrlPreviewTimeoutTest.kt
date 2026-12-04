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

import com.vitorpamplona.amethyst.commons.service.http.TinyHttpServer
import com.vitorpamplona.amethyst.commons.service.http.TinyHttpServer.Companion.head
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Test
import java.io.IOException
import java.time.Duration
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * A link's host can answer a byte at a time, each one inside the read timeout, and keep a preview
 * fetch (and its thread) busy for as long as it likes. The whole call is bounded.
 */
class UrlPreviewTimeoutTest {
    private val server =
        TinyHttpServer { _, out ->
            out.head("200 OK", "Content-Type" to "text/html")
            out.write("<html><head>".toByteArray())
            out.flush()
            repeat(10_000) {
                Thread.sleep(100)
                out.write(' '.code)
                out.flush()
            }
        }

    @After
    fun tearDown() = server.close()

    @Test(timeout = 30_000)
    fun aDrippingHostIsCutOffByTheCallTimeout() {
        val transport = OkHttpUrlPreviewTransport(callTimeout = Duration.ofSeconds(2)) { OkHttpClient() }
        val started = System.nanoTime()

        assertFailsWith<IOException> { runBlocking { UrlPreview().getDocument(server.url("/slow"), transport) } }

        val seconds = (System.nanoTime() - started) / 1_000_000_000.0
        assertTrue(seconds < 10, "took $seconds s")
    }

    @Test
    fun previewsHaveACallTimeoutByDefault() {
        assertTrue(OkHttpUrlPreviewTransport.CALL_TIMEOUT <= Duration.ofMinutes(1))
    }
}
