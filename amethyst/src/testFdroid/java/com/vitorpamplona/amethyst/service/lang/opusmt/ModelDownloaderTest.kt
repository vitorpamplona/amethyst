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
package com.vitorpamplona.amethyst.service.lang.opusmt

import com.vitorpamplona.amethyst.service.lang.TranslationModelUnavailableException
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest
import kotlin.random.Random

class ModelDownloaderTest {
    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var server: MockWebServer
    private val client = OkHttpClient()
    private val downloader = ModelDownloader({ client }, attempts = 3)

    private val content = Random(548).nextBytes(100_000)
    private val other = Random(549).nextBytes(100_000)
    private val spec = OpusMtCatalog.ModelFile("onnx/model.onnx", content.size.toLong(), sha256(content))

    @Before
    fun start() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun stop() {
        server.close()
    }

    private fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun body(bytes: ByteArray) = Buffer().write(bytes)

    private fun full(bytes: ByteArray = content) =
        MockResponse
            .Builder()
            .code(200)
            .body(body(bytes))
            .build()

    private fun range(
        from: Int,
        bytes: ByteArray = content,
        header: String = "bytes $from-${bytes.size - 1}/${bytes.size}",
    ) = MockResponse
        .Builder()
        .code(206)
        .addHeader("Content-Range", header)
        .body(body(bytes.copyOfRange(from, bytes.size)))
        .build()

    private fun download(dest: File) = downloader.download(server.url("/model.onnx").toString(), dest, spec) { true }

    private fun part(dest: File) = File(dest.parentFile, dest.name + ".part")

    @Test
    fun `keeps a file whose size and SHA-256 match`() {
        server.enqueue(full())
        val dest = File(temp.root, "model.onnx")
        download(dest)
        assertArrayEquals(content, dest.readBytes())
        assertFalse(part(dest).exists())
    }

    @Test
    fun `rejects a body larger than the pinned size`() {
        // Chunked, so there is no Content-Length to reject it up front: the stream is cut off.
        server.enqueue(
            MockResponse
                .Builder()
                .code(200)
                .chunkedBody(body(content + other), 8192)
                .build(),
        )
        val dest = File(temp.root, "model.onnx")
        assertThrows(ModelVerificationException::class.java) { download(dest) }
        assertFalse(dest.exists())
        assertFalse(part(dest).exists())
    }

    @Test
    fun `rejects a declared length that differs from the pinned size`() {
        server.enqueue(full(content + other))
        val dest = File(temp.root, "model.onnx")
        assertThrows(ModelVerificationException::class.java) { download(dest) }
        assertFalse(dest.exists())
        assertFalse(part(dest).exists())
    }

    @Test
    fun `resumes from a range that continues the part file`() {
        val dest = File(temp.root, "model.onnx")
        part(dest).writeBytes(content.copyOfRange(0, 40_000))
        server.enqueue(range(40_000))
        download(dest)
        assertEquals("bytes=40000-", server.takeRequest().headers["Range"])
        assertArrayEquals(content, dest.readBytes())
    }

    @Test
    fun `starts over when the range does not start where the part file ends`() {
        val dest = File(temp.root, "model.onnx")
        part(dest).writeBytes(content.copyOfRange(0, 40_000))
        // Starts 10 kB early: appending it would make a 110 kB file.
        server.enqueue(range(30_000))
        server.enqueue(full())
        download(dest)
        assertEquals("bytes=40000-", server.takeRequest().headers["Range"])
        assertNull(server.takeRequest().headers["Range"])
        assertArrayEquals(content, dest.readBytes())
    }

    @Test
    fun `starts over when the range total is not the pinned size`() {
        val dest = File(temp.root, "model.onnx")
        part(dest).writeBytes(content.copyOfRange(0, 40_000))
        server.enqueue(range(40_000, header = "bytes 40000-99999/150000"))
        server.enqueue(full())
        download(dest)
        assertArrayEquals(content, dest.readBytes())
    }

    @Test
    fun `a full response to a range request replaces the part file`() {
        val dest = File(temp.root, "model.onnx")
        part(dest).writeBytes(other.copyOfRange(0, 40_000))
        server.enqueue(full())
        download(dest)
        assertArrayEquals(content, dest.readBytes())
    }

    @Test
    fun `rejects a file stitched from two versions`() {
        // The first half came from a version that changed before the retry.
        val dest = File(temp.root, "model.onnx")
        part(dest).writeBytes(other.copyOfRange(0, 50_000))
        server.enqueue(range(50_000))
        assertThrows(ModelVerificationException::class.java) { download(dest) }
        assertFalse(dest.exists())
        assertFalse(part(dest).exists())
    }

    @Test
    fun `stops and keeps the part file when downloads are no longer allowed`() {
        server.enqueue(
            MockResponse
                .Builder()
                .code(200)
                .chunkedBody(body(content), 4096)
                .build(),
        )
        val dest = File(temp.root, "model.onnx")
        var reads = 0
        assertThrows(TranslationModelUnavailableException::class.java) {
            downloader.download(server.url("/model.onnx").toString(), dest, spec) { reads++ < 3 }
        }
        assertFalse(dest.exists())
        assertTrue(part(dest).exists())
    }

    @Test
    fun `content range parsing is strict`() {
        assertTrue(ModelDownloader.rangeContinues("bytes 10-99/100", 10, 100))
        assertFalse(ModelDownloader.rangeContinues("bytes 0-99/100", 10, 100))
        assertFalse(ModelDownloader.rangeContinues("bytes 10-98/100", 10, 100))
        assertFalse(ModelDownloader.rangeContinues("bytes 10-99/*", 10, 100))
        assertFalse(ModelDownloader.rangeContinues(null, 10, 100))
    }

    @Test
    fun `a bad SHA-256 deletes the model folder and never marks it complete`() {
        val good = Random(1).nextBytes(1000)
        val pin =
            OpusMtCatalog.Pin(
                "0123456789abcdef0123456789abcdef01234567",
                listOf(
                    OpusMtCatalog.ModelFile("source.spm", good.size.toLong(), sha256(good)),
                    OpusMtCatalog.ModelFile("onnx/model.onnx", content.size.toLong(), sha256(other)),
                ),
            )
        val model = OpusMtCatalog.Model("Xenova/opus-mt-test")
        val store = ModelStore(temp.root, downloader, server.url("").toString().trimEnd('/')) { pin }
        server.enqueue(full(good))
        server.enqueue(full(content))

        assertThrows(ModelVerificationException::class.java) { store.install(model) { true } }
        assertFalse(store.dir(model).exists())
        assertFalse(store.isInstalled(model))
        assertEquals("/Xenova/opus-mt-test/resolve/${pin.commit}/source.spm", server.takeRequest().target)
    }

    @Test
    fun `a verified install is marked with its pin`() {
        val pin = OpusMtCatalog.Pin("0123456789abcdef0123456789abcdef01234567", listOf(spec))
        val model = OpusMtCatalog.Model("Xenova/opus-mt-test")
        val store = ModelStore(temp.root, downloader, server.url("").toString().trimEnd('/')) { pin }
        server.enqueue(full())
        store.install(model) { true }
        assertTrue(store.isInstalled(model))
        assertEquals(pin.marker, File(store.dir(model), ModelStore.COMPLETE_MARKER).readText())

        // A folder installed from another commit is not trusted.
        val newer = ModelStore(temp.root, downloader, server.url("").toString().trimEnd('/')) { pin.copy(commit = "f".repeat(40)) }
        assertFalse(newer.isInstalled(model))

        // Nor one installed with other files from the same commit.
        val otherFiles = ModelStore(temp.root, downloader, server.url("").toString().trimEnd('/')) { pin.copy(files = listOf(spec.copy(path = "onnx/other.onnx"))) }
        assertFalse(otherFiles.isInstalled(model))
    }

    @Test
    fun `an upgrade that swaps one file downloads only that file and drops the old one`() {
        val commit = "0123456789abcdef0123456789abcdef01234567"
        val kept = OpusMtCatalog.ModelFile("source.spm", other.size.toLong(), sha256(other))
        val dir = File(temp.root, "opus-mt-test")
        val oldDecoder = File(dir, "decoder_model_quantized.onnx")
        val model = OpusMtCatalog.Model("Xenova/opus-mt-test")

        // What the previous build left: the marker held only the commit, next to the old decoder.
        assertTrue(dir.mkdirs())
        File(dir, "source.spm").writeBytes(other)
        oldDecoder.writeBytes(other)
        File(dir, ModelStore.COMPLETE_MARKER).writeText(commit)

        val pin = OpusMtCatalog.Pin(commit, listOf(kept, spec.copy(path = "onnx/decoder_model_merged_quantized.onnx")))
        val store = ModelStore(temp.root, downloader, server.url("").toString().trimEnd('/')) { pin }
        assertFalse(store.isInstalled(model))

        server.enqueue(full())
        store.install(model) { true }

        assertEquals(1, server.requestCount)
        assertEquals("/Xenova/opus-mt-test/resolve/$commit/onnx/decoder_model_merged_quantized.onnx", server.takeRequest().target)
        assertFalse(oldDecoder.exists())
        assertArrayEquals(content, File(store.dir(model), "decoder_model_merged_quantized.onnx").readBytes())
        assertTrue(store.isInstalled(model))
    }

    @Test
    fun `files an interrupted older install left behind are removed, parts of pinned files stay`() {
        val pin = OpusMtCatalog.Pin("0123456789abcdef0123456789abcdef01234567", listOf(spec))
        val model = OpusMtCatalog.Model("Xenova/opus-mt-test")
        val store = ModelStore(temp.root, downloader, server.url("").toString().trimEnd('/')) { pin }
        val dir = store.dir(model)
        assertTrue(dir.mkdirs())
        File(dir, "decoder_model_quantized.onnx").writeBytes(other)
        File(dir, "decoder_model_quantized.onnx.part").writeBytes(other)
        File(dir, "model.onnx.part").writeBytes(content.copyOfRange(0, 40_000))

        server.enqueue(range(40_000))
        store.install(model) { true }

        assertEquals("bytes=40000-", server.takeRequest().headers["Range"])
        assertEquals(setOf("model.onnx", ModelStore.COMPLETE_MARKER), dir.list()!!.toSet())
        assertArrayEquals(content, File(dir, "model.onnx").readBytes())
    }

    @Test
    fun `a file already in place is downloaded again unless its SHA-256 matches`() {
        val pin = OpusMtCatalog.Pin("0123456789abcdef0123456789abcdef01234567", listOf(spec))
        val model = OpusMtCatalog.Model("Xenova/opus-mt-test")
        val store = ModelStore(temp.root, downloader, server.url("").toString().trimEnd('/')) { pin }

        // Same size, other bytes: what an unverified download from another revision leaves.
        store.dir(model).mkdirs()
        File(store.dir(model), "model.onnx").writeBytes(other)
        server.enqueue(full())
        store.install(model) { true }
        assertArrayEquals(content, File(store.dir(model), "model.onnx").readBytes())
        assertEquals(1, server.requestCount)

        // A matching file is kept without a request.
        File(store.dir(model), ModelStore.COMPLETE_MARKER).delete()
        store.install(model) { true }
        assertEquals(1, server.requestCount)
        assertTrue(store.isInstalled(model))
    }
}
