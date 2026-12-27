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

import com.vitorpamplona.amethyst.commons.service.upload.video.FfmpegLocator
import com.vitorpamplona.amethyst.commons.service.upload.video.FfmpegVideoCompressor
import kotlinx.coroutines.runBlocking
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import javax.imageio.stream.ImageOutputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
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
                sent = it.file
                assertFalse(it.file.holdsSecret())
                assertEquals(MetadataOutcome.STRIPPED, it.outcome)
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
            assertEquals(text, MetadataStripping.withStripped(text, "text/plain") { it.file })
            assertTrue(text.exists())
        }

    /** One JPEG segment: a marker, its length and [payload]. */
    private fun segment(
        marker: Int,
        payload: ByteArray,
    ): ByteArray {
        val size = payload.size + 2
        return byteArrayOf(0xFF.toByte(), marker.toByte(), (size shr 8).toByte(), size.toByte()) + payload
    }

    private fun picture(progressive: Boolean = false): ByteArray {
        val image = BufferedImage(32, 24, BufferedImage.TYPE_INT_RGB)
        for (x in 0 until 32) for (y in 0 until 24) image.setRGB(x, y, (x * 8 shl 16) or (y * 10 shl 8))
        val out = ByteArrayOutputStream()
        val writer = ImageIO.getImageWritersByFormatName("jpg").next()
        writer.output = ImageIO.createImageOutputStream(out)
        val param = writer.defaultWriteParam
        if (progressive) param.progressiveMode = ImageWriteParam.MODE_DEFAULT
        writer.write(null, IIOImage(image, null, null), param)
        (writer.output as ImageOutputStream).close()
        writer.dispose()
        return out.toByteArray()
    }

    private fun pixels(bytes: ByteArray) = ImageIO.read(ByteArrayInputStream(bytes)).let { it.getRGB(0, 0, it.width, it.height, null, 0, it.width).toList() }

    private fun strip(bytes: ByteArray): ByteArray = assertNotNull(JpegSegments.withoutMetadata(bytes))

    @Test
    fun everythingButThePictureIsRemovedAndItStillDecodes() {
        for (progressive in listOf(false, true)) {
            val plain = picture(progressive)
            val icc = segment(0xE2, "ICC_PROFILE\u0000".encodeToByteArray() + byteArrayOf(1, 1) + ByteArray(40) { it.toByte() })
            val private = secret.encodeToByteArray()
            val loaded =
                plain.copyOfRange(0, 2) +
                    segment(0xE1, "Exif\u0000\u0000".encodeToByteArray() + private) +
                    segment(0xE1, "http://ns.adobe.com/xap/1.0/\u0000".encodeToByteArray() + private) +
                    icc +
                    segment(0xE2, "MPF\u0000".encodeToByteArray() + private) +
                    segment(0xE0, "JFXX\u0000".encodeToByteArray() + private) +
                    segment(0xED, "Photoshop 3.0\u0000".encodeToByteArray() + private) +
                    segment(0xFE, private) +
                    plain.copyOfRange(2, plain.size) +
                    // A motion photo's video, after the end of the picture.
                    private
            val clean = strip(loaded)
            assertFalse(secret in clean.decodeToString())
            assertTrue(clean.decodeToString().contains("ICC_PROFILE"), "the colours need the profile")
            assertEquals(pixels(plain), pixels(clean))
            assertEquals(plain.size + icc.size, clean.size)
        }
    }

    @Test
    fun aPlainPictureIsLeftByteForByte() {
        val plain = picture()
        assertContentEquals(plain, strip(plain))
        assertEquals(ImageFileStrip.Clean, MediaCompressor.stripImage(temp(".jpg", plain)))
    }

    @Test
    fun aPhotoWithOnlyXmpIsNotCalledClean() =
        runBlocking<Unit> {
            val plain = picture()
            val photo = temp(".jpg", plain.copyOfRange(0, 2) + segment(0xE1, "http://ns.adobe.com/xap/1.0/\u0000$secret".encodeToByteArray()) + plain.copyOfRange(2, plain.size))
            MetadataStripping.withStripped(photo) {
                assertEquals(MetadataOutcome.STRIPPED, it.outcome)
                assertFalse(it.file.holdsSecret())
            }
        }

    @Test
    fun aDamagedPhotoIsNotSentAsItIs() =
        runBlocking<Unit> {
            val photo = temp(".jpg", jpegWithExif().copyOfRange(0, 12))
            assertFailsWith<StrippingFailedException> { MetadataStripping.withStripped(photo, "image/jpeg") { error("sent") } }
            MetadataStripping.withStripped(photo, "image/jpeg", keepMetadata = true) { assertEquals(MetadataOutcome.KEPT, it.outcome) }
        }

    @Test
    fun aFormatThatCannotBeCleanedSaysSo() =
        runBlocking<Unit> {
            val bitmap = temp(".bmp", "BM".encodeToByteArray() + ByteArray(20))
            MetadataStripping.withStripped(bitmap) {
                assertEquals("image/bmp", it.mimeType)
                assertEquals(MetadataOutcome.NOT_SUPPORTED, it.outcome)
                assertTrue(it.mayCarryMetadata)
            }
        }

    @Test
    fun aPictureWithTextInItIsCleanedWhateverItsNameSays() =
        runBlocking<Unit> {
            val png = ByteArrayOutputStream().also { ImageIO.write(BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB), "png", it) }.toByteArray()
            val text = byteArrayOf(0, 0, 0, secret.length.toByte()) + "tEXt$secret".encodeToByteArray() + ByteArray(4)
            // The signature and IHDR are 33 bytes.
            val loaded = png.copyOfRange(0, 33) + text + png.copyOfRange(33, png.size)
            for ((name, type) in listOf(".png" to "image/png", ".bin" to "image/png", ".heic" to "image/heic")) {
                MetadataStripping.withStripped(temp(name, loaded)) {
                    assertEquals(MetadataOutcome.STRIPPED, it.outcome)
                    assertEquals(type, it.mimeType)
                    assertContentEquals(png, it.file.readBytes())
                }
            }
            MetadataStripping.withStripped(temp(".png", png)) { assertEquals(MetadataOutcome.NONE_FOUND, it.outcome) }
        }

    @Test
    fun aDamagedPictureOfAKnownFormatIsNotSent() =
        runBlocking<Unit> {
            val heic = temp(".heic", "\u0000\u0000\u0000\u0018ftypheic".encodeToByteArray())
            assertFailsWith<StrippingFailedException> { MetadataStripping.withStripped(heic) { error("sent") } }
        }

    @Test
    fun aRecordingWithOnlySoundNeedsNoFfmpeg() =
        runBlocking<Unit> {
            val none = FfmpegVideoCompressor(FfmpegLocator(disabled = true))
            val sound = "fmt ".encodeToByteArray() + byteArrayOf(2, 0, 0, 0, 1, 0) + "data".encodeToByteArray() + byteArrayOf(3, 0, 0, 0, 1, 2, 3, 0)
            val plain = temp(".wav", "RIFF0000WAVE".encodeToByteArray() + sound)
            MetadataStripping.withStripped(plain, "audio/wav", video = none) { assertEquals(MetadataOutcome.NONE_FOUND, it.outcome) }
            val tagged = temp(".wav", "RIFF0000WAVE".encodeToByteArray() + sound + "LIST".encodeToByteArray() + byteArrayOf(2, 0, 0, 0, 1, 1))
            listOf(tagged to "audio/wav", temp(".mp4", byteArrayOf(1)) to "video/mp4").forEach { (file, type) ->
                val refused = assertFailsWith<StrippingFailedException> { MetadataStripping.withStripped(file, type, video = none) { error("sent") } }
                assertTrue("needs ffmpeg, which is not installed" in refused.message.orEmpty(), refused.message)
            }
        }

    @Test
    fun theTypeComesFromTheNameThenTheBytes() {
        assertEquals("video/x-m4v", MediaMetadataReader.typeOf(temp(".m4v", byteArrayOf(1))))
        assertEquals("audio/mp4", MediaMetadataReader.typeOf(temp(".m4a", byteArrayOf(1))))
        assertEquals("image/heic", MediaMetadataReader.typeOf(temp(".heic", byteArrayOf(1))))
        assertEquals("image/jpeg", MediaMetadataReader.typeOf(temp("", picture())))
    }
}
