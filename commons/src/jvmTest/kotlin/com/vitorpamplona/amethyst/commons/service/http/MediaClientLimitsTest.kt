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

import com.vitorpamplona.amethyst.commons.service.http.TinyHttpServer.Companion.endless
import com.vitorpamplona.amethyst.commons.service.http.TinyHttpServer.Companion.endlessGzip
import com.vitorpamplona.amethyst.commons.service.http.TinyHttpServer.Companion.head
import com.vitorpamplona.amethyst.commons.tor.TorSettingsFlow
import com.vitorpamplona.amethyst.commons.tor.TorType
import com.vitorpamplona.quartz.nip01Core.relay.sockets.okhttp.SurgeDns
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.util.zip.GZIPOutputStream
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * Feed images are fetched from hosts anyone names, on their own. The image client must not let one
 * of them fill the disk cache: it asks for the body uncompressed (a gzip bomb inflates a thousand
 * times), stops past [MediaClientLimits.MAX_IMAGE_BYTES] and bounds the whole call in time. Videos
 * stream, so they keep no cap.
 */
class MediaClientLimitsTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val servers = mutableListOf<TinyHttpServer>()

    @AfterTest
    fun tearDown() {
        servers.forEach { it.close() }
        scope.cancel()
    }

    private val builder =
        RoleBasedHttpClientBuilder(
            DualHttpClientManager(
                userAgent = "test",
                proxyPortProvider = MutableStateFlow(null),
                isMobileDataProvider = MutableStateFlow(false),
                keyCache = EncryptionKeyCache(),
                scope = scope,
                dns = SurgeDns(),
                onionCache = OnionLocationCache(),
            ),
            TorSettingsFlow(torType = MutableStateFlow(TorType.OFF)),
        )

    private val over = MediaClientLimits.MAX_IMAGE_BYTES + 20L * 1024 * 1024

    private fun server(handler: (TinyHttpServer.TinyRequest, OutputStream) -> Unit) = TinyHttpServer(handler).also { servers.add(it) }

    /** Reads the whole body, returning how many bytes came out. */
    private fun drain(
        client: OkHttpClient,
        url: String,
    ): Long =
        client.newCall(Request.Builder().url(url).build()).execute().use { response ->
            val source = response.body.source()
            val sink = Buffer()
            var total = 0L
            while (true) {
                val read = source.read(sink, 64 * 1024)
                if (read == -1L) break
                total += read
                sink.clear()
            }
            total
        }

    // Answers gzip to a client that asks for it, as servers do, and plain bytes otherwise.
    private val bombServer =
        { request: TinyHttpServer.TinyRequest, out: OutputStream ->
            if (request.header("Accept-Encoding")?.contains("gzip") == true) {
                out.head("200 OK", "Content-Type" to "image/png", "Content-Encoding" to "gzip")
                out.endlessGzip(over)
            } else {
                out.head("200 OK", "Content-Type" to "image/png")
                out.endless(over)
            }
        }

    @Test
    fun imageDownloadAsksForIdentityAndStopsAtTheCap() {
        val server = server(bombServer)
        val url = server.url("/bomb.png")

        assertFailsWith<ResponseTooLargeException> { drain(builder.okHttpClientForImage(url), url) }
        assertEquals("identity", server.requests.single().header("Accept-Encoding"))
    }

    @Test
    fun aServerThatGzipsAnywayStillGivesTheImageAndStaysCapped() {
        val image = ByteArray(200_000) { (it % 251).toByte() }
        val gzipped = ByteArrayOutputStream().also { bytes -> GZIPOutputStream(bytes).use { it.write(image) } }.toByteArray()
        val small =
            server { _, out ->
                out.head("200 OK", "Content-Type" to "image/png", "Content-Encoding" to "gzip", "Content-Length" to gzipped.size.toString())
                out.write(gzipped)
            }
        val url = small.url("/always-gzip.png")
        val body =
            builder
                .okHttpClientForImage(url)
                .newCall(Request.Builder().url(url).build())
                .execute()
                .use { it.body.bytes() }
        assertTrue(image.contentEquals(body), "decompressed like any gzip answer")

        val bomb =
            server { _, out ->
                out.head("200 OK", "Content-Type" to "image/png", "Content-Encoding" to "gzip")
                out.endlessGzip(over)
            }
        val bombUrl = bomb.url("/bomb.png")
        assertFailsWith<ResponseTooLargeException> { drain(builder.okHttpClientForImage(bombUrl), bombUrl) }
    }

    @Test
    fun aDeclaredLengthOverTheCapIsRefusedUnread() {
        val server =
            server { _, out ->
                out.head("200 OK", "Content-Type" to "image/png", "Content-Length" to over.toString())
                out.endless(over)
            }
        val url = server.url("/big.png")

        val e =
            assertFailsWith<IOException> {
                builder
                    .okHttpClientForImage(url)
                    .newCall(Request.Builder().url(url).build())
                    .execute()
                    .close()
            }
        assertTrue(e is ResponseTooLargeException, "was $e")
    }

    @Test
    fun imageDownloadHasACallTimeout() {
        assertEquals(MediaClientLimits.IMAGE_CALL_TIMEOUT.toMillis(), builder.okHttpClientForImage("https://example.com/a.png").callTimeoutMillis.toLong())
        // Stable per base client, so the wrapper isn't rebuilt on every image.
        assertTrue(builder.okHttpClientForImage("https://example.com/a.png") === builder.okHttpClientForImage("https://example.com/b.png"))
    }

    @Test
    fun videoDownloadsStreamPastTheImageCap() {
        val server = server(bombServer)
        val url = server.url("/movie.mp4")

        val video = builder.okHttpClientForVideo(url)
        assertEquals(0, video.callTimeoutMillis, "a video plays for longer than any call timeout")
        assertTrue(drain(video, url) >= over)
        assertEquals("identity", server.requests.single().header("Accept-Encoding"))
    }

    @Test
    fun cappedBodyHandsOutAtMostOneBytePastTheCap() {
        val body = ByteArray(1000).toResponseBody(null).capped(100)
        val sink = Buffer()
        assertFailsWith<ResponseTooLargeException> { while (body.source().read(sink, 8192) != -1L) Unit }
        assertTrue(sink.size <= 101, "read ${sink.size}")
    }

    @Test
    fun aHeadProbeOfALargeImageStillReportsItsSize() {
        val server = server { _, out -> out.head("200 OK", "Content-Type" to "image/png", "Content-Length" to over.toString()) }
        val url = server.url("/big.png")

        val length =
            builder
                .okHttpClientForImage(url)
                .newCall(
                    Request
                        .Builder()
                        .url(url)
                        .head()
                        .build(),
                ).execute()
                .use { it.header("Content-Length") }
        assertEquals(over.toString(), length)
    }
}
