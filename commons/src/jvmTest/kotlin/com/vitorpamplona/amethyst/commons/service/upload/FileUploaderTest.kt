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
package com.vitorpamplona.amethyst.commons.service.upload

import com.vitorpamplona.amethyst.commons.notices.UploadNotice
import com.vitorpamplona.amethyst.commons.service.http.HttpBody
import com.vitorpamplona.amethyst.commons.service.http.OkHttpPort
import com.vitorpamplona.amethyst.commons.service.uploads.UploadFailedException
import com.vitorpamplona.crypto.aes.AESGCM
import com.vitorpamplona.crypto.sha2.sha256
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nipB7Blossom.BlossomServerUrl
import com.vitorpamplona.quartz.nipB7Blossom.BlossomUploadResult
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okio.buffer
import okio.use
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * [FileUploader]: a JVM file prepared, then sent
 * through the shared ServerUploader to fake Blossom servers.
 */
class FileUploaderTest {
    private val createdFiles = mutableListOf<File>()
    private val signer = NostrSignerInternal(KeyPair())

    @AfterTest fun cleanup() {
        createdFiles.forEach { if (!it.delete() && it.exists()) println("could not delete $it") }
    }

    /** A Blossom server that stores what it is sent, or refuses with [fail]; it may already [hold] blobs. */
    private class FakeServer(
        val base: String,
        private val fail: String? = null,
    ) : BlossomClient(OkHttpPort { OkHttpClient() }) {
        val blobs = mutableMapOf<String, ByteArray>()
        val sent = mutableListOf<ByteArray>()
        val types = mutableListOf<String?>()

        fun hold(bytes: ByteArray) {
            blobs[sha256(bytes).toHexKey()] = bytes
        }

        override suspend fun upload(
            body: HttpBody,
            serverBaseUrl: String,
            authHeader: String?,
            sha256: HexKey?,
            contentDigest: Boolean,
        ): BlossomUploadResult {
            val bytes = body.openCounting().buffer().use { it.readByteArray() }
            sent += bytes
            types += body.contentType
            if (fail != null) throw RuntimeException(fail)
            val hash = sha256(bytes).toHexKey()
            blobs[hash] = bytes
            return BlossomUploadResult(url = BlossomServerUrl.blob(base, hash), sha256 = hash, size = bytes.size.toLong(), type = body.contentType)
        }

        override suspend fun has(
            hash: String,
            serverBaseUrl: String,
        ) = hash in blobs

        override suspend fun head(url: String): ServedHead = blobs[url.substringAfterLast('/').substringBefore('.')]?.let { ServedHead.Served(it.size.toLong(), null) } ?: ServedHead.Missing
    }

    private fun uploader(vararg servers: FakeServer) = FileUploader(blossomFor = { url -> servers.first { url.startsWith(it.base) } }, servedAttempts = 1, servedRetryMs = 0)

    private fun tempFiles() =
        AmethystTempDir
            .rootDir()
            // A test of the cropper may run in another process, over the same folder.
            .listFiles { file -> !file.name.startsWith("amethyst_crop_") }
            .orEmpty()
            .toSet()

    /** Another test process's files in the same folder go away in a moment; one left behind here stays. */
    private fun assertNoneLeft(
        before: Set<File>,
        message: String,
    ) {
        val left = tempFiles() - before
        val end = System.nanoTime() + 10_000_000_000
        while (left.any { it.exists() } && System.nanoTime() < end) Thread.sleep(20)
        assertEquals(emptyList(), left.filter { it.exists() }, message)
    }

    @Test
    fun aReencodedJpegGoesUpAndItsMetadataDescribesTheSentBytes() =
        runTest {
            val src = makeJpeg(2000, 1500)
            val server = FakeServer("https://a.test")
            val before = tempFiles()
            val result = uploader(server).upload(src, "test", server.base, signer, quality = CompressionQuality.MEDIUM)

            val sent = server.sent.single()
            assertTrue(sent.size < src.length(), "compressed bytes should be smaller than the source")
            assertEquals("image/jpeg", result.metadata.mimeType)
            assertEquals(sha256(sent).toHexKey(), result.metadata.sha256)
            assertEquals(BlossomServerUrl.blob(server.base, result.metadata.sha256), result.blossom.url)
            assertEquals(server.base, result.server)
            assertNoneLeft(before, "the re-encoded temp is deleted afterwards")
        }

    @Test
    fun anAnimatedGifGoesUpUnchanged() =
        runTest {
            val src = writeBytes("gif", "GIF89a".toByteArray() + ByteArray(50) + "NETSCAPE2.0".toByteArray() + ByteArray(20))
            val server = FakeServer("https://a.test")
            val result = uploader(server).upload(src, null, server.base, signer, quality = CompressionQuality.MEDIUM)
            assertContentEquals(src.readBytes(), server.sent.single())
            assertEquals("image/gif", result.metadata.mimeType)
        }

    @Test
    fun aFormatTheReencoderRefusesNeverGoesUp() =
        runTest {
            val src = writeBytes("avif", byteArrayOf(0x00, 0x00, 0x00, 0x20) + "ftyp".toByteArray() + "avif".toByteArray() + ByteArray(32))
            val server = FakeServer("https://a.test")
            assertFailsWith<CompressionException.UnsupportedFormat> {
                uploader(server).upload(src, null, server.base, signer, quality = CompressionQuality.MEDIUM)
            }
            assertTrue(server.sent.isEmpty())
        }

    @Test
    fun aRefusedUploadFallsBackToTheNextServerAndSaysSo() =
        runTest {
            val down = FakeServer("https://down.test", fail = "nope")
            val up = FakeServer("https://up.test")
            val before = tempFiles()
            val result = uploader(down, up).upload(makeJpeg(40, 30), "test", down.base, signer, quality = CompressionQuality.MEDIUM, fallbackServerBaseUrls = listOf(up.base))
            assertTrue(result.blossom.url!!.startsWith("https://up.test/"), "landed on the fallback: ${result.blossom.url}")
            assertEquals(up.base, result.server)
            assertEquals("up.test", assertIs<UploadNotice.UploadedToAnotherServer>(result.notices.single()).usedServer)
            assertNoneLeft(before, "the re-encoded temp is deleted after a fallback too")
        }

    @Test
    fun aRefusedUploadTheServerAlreadyHoldsStaysThere() =
        runTest {
            val src = makeJpeg(40, 30)
            val picked = FakeServer("https://picked.test", fail = "already have it")
            picked.hold(src.readBytes())
            val other = FakeServer("https://other.test")
            val result = uploader(picked, other).upload(src, "test", picked.base, signer, stripExif = false, fallbackServerBaseUrls = listOf(other.base))
            assertEquals(BlossomServerUrl.blob(picked.base, result.metadata.sha256), result.blossom.url)
            assertTrue(other.sent.isEmpty())
        }

    @Test
    fun whenEveryServerFailsTheChosenServersErrorIsThrown() =
        runTest {
            val a = FakeServer("https://a.test", fail = "refused by a")
            val b = FakeServer("https://b.test", fail = "refused by b")
            val error =
                assertFailsWith<UploadFailedException> {
                    uploader(a, b).upload(writeBytes("txt", "content".toByteArray()), null, a.base, signer, stripExif = false, fallbackServerBaseUrls = listOf(b.base))
                }
            assertTrue(error.params.single().contains("refused by a"), error.params.toString())
            val before = tempFiles()
            assertFailsWith<UploadFailedException> { uploader(a).upload(makeJpeg(800, 600), null, a.base, signer, quality = CompressionQuality.MEDIUM) }
            assertNoneLeft(before, "the re-encoded temp is deleted when the upload fails")
        }

    @Test
    fun anEncryptedUploadFallsBackWithTheSameCiphertextAsAnOpaqueBlob() =
        runTest {
            val plain = ByteArray(64) { it.toByte() }
            val strict = FakeServer("https://strict.test", fail = "Unsupported Media Type")
            val open = FakeServer("https://open.test")
            val cipher = AESGCM()
            val result = uploader(strict, open).uploadEncrypted(writeBytes("bin", plain), cipher, strict.base, signer, fallbackServerBaseUrls = listOf(open.base))

            assertContentEquals(strict.sent.single(), open.sent.single())
            assertEquals(listOf<String?>("application/octet-stream"), open.types)
            assertEquals(sha256(open.sent.single()).toHexKey(), result.encryptedHash)
            assertEquals(sha256(plain).toHexKey(), result.metadata.sha256)
            assertContentEquals(plain, cipher.decrypt(open.sent.single()))
            assertEquals(open.base, result.server)
        }

    @Test
    fun thePreparedFileIsTheReencodedOneAndIsDeletedAfterwards() =
        runTest {
            val src = makeJpeg(2000, 1500)
            var preparedPath: String? = null
            withPreparedMediaFile(src, stripExif = true, quality = CompressionQuality.MEDIUM) { prepared, metadata ->
                preparedPath = prepared.canonicalPath
                assertTrue(prepared.canonicalPath != src.canonicalPath, "MEDIUM must hand over a re-encoded copy")
                assertEquals(sha256(prepared.readBytes()).toHexKey(), metadata.sha256, "metadata must describe the prepared bytes")
            }
            assertFalse(File(preparedPath!!).exists(), "the prepared temp must be deleted once the block returns")
            assertTrue(src.exists(), "the source file is never deleted")
        }

    @Test
    fun thePreparedFileWithoutQualityIsTheSourceItself() =
        runTest {
            val src = writeBytes("bin", byteArrayOf(1, 2, 3, 4))
            withPreparedMediaFile(src, stripExif = false, quality = null) { prepared, metadata ->
                assertEquals(src.canonicalPath, prepared.canonicalPath)
                assertEquals(sha256(byteArrayOf(1, 2, 3, 4)).toHexKey(), metadata.sha256)
            }
            assertTrue(src.exists())
        }

    private fun makeJpeg(
        width: Int,
        height: Int,
    ): File {
        val img = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        try {
            for (y in 0 until height step 8) {
                for (x in 0 until width step 8) {
                    g.color = Color((x * 255 / width).coerceIn(0, 255), (y * 255 / height).coerceIn(0, 255), ((x + y) * 255 / (width + height)).coerceIn(0, 255))
                    g.fillRect(x, y, 8, 8)
                }
            }
        } finally {
            g.dispose()
        }
        val out = File.createTempFile("file_uploader_src_", ".jpg")
        createdFiles += out
        ImageIO.write(img, "jpg", out)
        return out
    }

    private fun writeBytes(
        ext: String,
        bytes: ByteArray,
    ): File {
        val out = File.createTempFile("file_uploader_src_", ".$ext")
        createdFiles += out
        out.writeBytes(bytes)
        return out
    }
}
