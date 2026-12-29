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
package com.vitorpamplona.amethyst.commons.service.uploads

import com.vitorpamplona.amethyst.commons.service.http.HttpPort
import com.vitorpamplona.amethyst.commons.service.http.HttpRequest
import com.vitorpamplona.amethyst.commons.service.http.HttpResponse
import com.vitorpamplona.amethyst.commons.service.upload.BlossomClient
import com.vitorpamplona.amethyst.commons.service.uploads.nip96.HttpPortNip96
import kotlinx.coroutines.test.runTest
import okio.Path.Companion.toOkioPath
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StillImageMediaUploaderTest {
    private val folder = createTempDirectory("uploader").toFile()

    private val noNetwork =
        object : HttpPort {
            override suspend fun <T> execute(
                request: HttpRequest,
                read: suspend (HttpResponse) -> T,
            ): T = error("no network")
        }
    private val uploader =
        StillImageMediaUploader(
            blossom = BlossomClient(noNetwork),
            nip96 = HttpPortNip96(noNetwork),
            tempDir = folder.toOkioPath() / "tmp",
            transcoder = SkiaImageTranscoder,
        )

    @AfterTest
    fun cleanUp() = assertTrue(folder.deleteRecursively())

    @Test
    fun asksAboutWhatMayStillSayWhereItWasTaken() {
        for (type in listOf("image/tiff", "video/mp4", "audio/mp4")) assertFalse(uploader.canStripMetadata(type), type)
        for (type in listOf("image/jpeg", "image/png", "image/webp", "image/gif", "image/heic", "image/heif", "image/avif", "application/pdf")) assertTrue(uploader.canStripMetadata(type), type)
    }

    @Test
    fun aWebpLosesItsLocationAndKeepsItsPixels() =
        runTest {
            fun chunk(
                name: String,
                vararg data: Byte,
            ) = name.encodeToByteArray() + byteArrayOf(data.size.toByte(), 0, 0, 0) + data

            fun webp(chunks: ByteArray) = "RIFF".encodeToByteArray() + byteArrayOf((chunks.size + 4).toByte(), 0, 0, 0) + "WEBP".encodeToByteArray() + chunks

            val pixels = chunk("VP8 ", 1, 2)
            val picked = File(folder, "photo.webp").apply { writeBytes(webp(pixels + chunk("EXIF", 3, 4))) }
            val uri = mediaUriOfFile(picked.toOkioPath())

            val sent = uploader.stripMetadata(uri, "image/webp")

            assertContentEquals(webp(pixels), uploader.readBytes(sent))
            uploader.discardTempFile(sent)
            uploader.discardTempFile(uri)
            assertEquals(listOf(picked), folder.walk().filter { it.isFile }.toList())
        }

    @Test
    fun aPictureThatCannotBeCleanedIsNotPassedOffAsClean() =
        runTest {
            val picked = File(folder, "cut.webp").apply { writeBytes("RIFF".encodeToByteArray() + byteArrayOf(40, 0, 0, 0) + "WEBPEXIF".encodeToByteArray() + byteArrayOf(20, 0, 0, 0, 1)) }

            assertFailsWith<IllegalStateException> { uploader.stripMetadata(mediaUriOfFile(picked.toOkioPath()), "image/webp") }
        }
}
