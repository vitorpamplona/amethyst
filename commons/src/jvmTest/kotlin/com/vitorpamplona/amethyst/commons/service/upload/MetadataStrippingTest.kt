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

import kotlinx.coroutines.runBlocking
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MetadataStrippingTest {
    private val secret = "SECRET-GPS"

    private fun jpegWithExif(): ByteArray {
        val jpeg = ByteArrayOutputStream().also { ImageIO.write(BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB), "jpg", it) }.toByteArray()
        val exif = byteArrayOf(0x45, 0x78, 0x69, 0x66, 0, 0) + secret.encodeToByteArray()
        val size = exif.size + 2
        return jpeg.copyOfRange(0, 2) + byteArrayOf(0xFF.toByte(), 0xE1.toByte(), (size shr 8).toByte(), size.toByte()) + exif + jpeg.copyOfRange(2, jpeg.size)
    }

    private fun temp(
        name: String,
        bytes: ByteArray,
    ) = File.createTempFile("strip", name).apply {
        writeBytes(bytes)
        deleteOnExit()
    }

    private fun File.holdsSecret() = secret in readBytes().decodeToString()

    @Test
    fun aPhotoGoesOutWithoutItsExifAndTheCopyIsRemoved() =
        runBlocking<Unit> {
            val photo = temp(".jpg", jpegWithExif())
            assertTrue(photo.holdsSecret())
            var sent: File? = null
            MetadataStripping.withStripped(photo, "image/jpeg") {
                sent = it
                assertFalse(it.holdsSecret())
            }
            assertTrue(photo.holdsSecret(), "the original stays as it is")
            assertFalse(sent!!.exists())
        }

    @Test
    fun aVideoThatCannotBeCleanedIsNotSent() =
        runBlocking<Unit> {
            val video = temp(".mp4", "not a video".encodeToByteArray())
            var sent = false
            assertFailsWith<StrippingFailedException> { MetadataStripping.withStripped(video, "video/mp4") { sent = true } }
            assertFalse(sent)
        }

    @Test
    fun aFileWithNothingToRemoveGoesAsItIs() =
        runBlocking<Unit> {
            val text = temp(".txt", "hello".encodeToByteArray())
            assertEquals(text, MetadataStripping.withStripped(text, "text/plain") { it })
            assertTrue(text.exists())
        }
}
