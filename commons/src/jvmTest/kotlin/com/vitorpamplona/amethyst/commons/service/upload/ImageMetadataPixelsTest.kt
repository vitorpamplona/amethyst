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
import com.vitorpamplona.amethyst.commons.service.uploads.metadata.ImageMetadataStripper
import com.vitorpamplona.amethyst.commons.service.uploads.metadata.ImageStrip
import org.junit.Assume.assumeTrue
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Real pictures (`resources/metadata`), each written with a GPS position, XMP, text or a motion
 * photo's video in it: gone afterwards, with every frame decoding to the same pixels. Pillow wrote
 * all but `a.heic`, an x265 frame in boxes written by hand: no HEIC encoder was at hand.
 */
class ImageMetadataPixelsTest {
    private val names = listOf("a.png", "anim.png", "ll.webp", "lossy.webp", "anim.webp", "a.avif", "anim.avif", "anim.gif", "a.heic")
    private val planted = listOf("GPSMARK", "XMPMARK", "TXTMARK", "MOTIONMARK", "GPSLat")

    private fun original(name: String) = assertNotNull(javaClass.getResource("/metadata/$name")).readBytes()

    private fun stripped(name: String) = assertIs<ImageStrip.Stripped>(ImageMetadataStripper.strip(original(name)), name).bytes

    private fun ByteArray.text() = toString(Charsets.ISO_8859_1)

    @Test
    fun whatWasPlantedIsGone() {
        for (name in names) {
            assertTrue(planted.any { it in original(name).text() }, name)
            val clean = stripped(name)
            assertEquals(emptyList(), planted.filter { it in clean.text() }, name)
            assertEquals(ImageStrip.Clean, ImageMetadataStripper.strip(clean), name)
        }
    }

    @Test
    fun theColourProfileStays() {
        // The profile's own signature, or in a PNG, where it is compressed, its chunk.
        for (name in names - "a.heic" - "anim.gif") assertTrue((if (name.endsWith(".png")) "iCCP" else "acsp") in stripped(name).text(), name)
    }

    @Test
    fun theHeicsPictureStaysWhereItWas() {
        val source = original("a.heic")
        val clean = stripped("a.heic")
        assertFalse("mpvd" in clean.text())
        val changed = clean.indices.filter { clean[it] != source[it] }
        // Nothing but its XMP, in the `idat` box, and its Exif, on both sides of the picture.
        val xmp = source.text().indexOf("idat") + 4
        val exif = source.text().indexOf("mdat") + 4
        val afterPicture = source.text().indexOf("GPSMARK") - 60
        assertTrue(changed.isNotEmpty())
        assertTrue(changed.all { it in xmp until exif - 8 || it in exif until exif + 40 || it > afterPicture })
        val picture = exif + 40..afterPicture
        assertTrue(picture.count() > 100)
        assertContentEquals(source.sliceArray(picture), clean.sliceArray(picture))
    }

    private fun frames(bytes: ByteArray): List<List<Int>> {
        val reader = ImageIO.getImageReaders(ImageIO.createImageInputStream(ByteArrayInputStream(bytes))).next()
        reader.input = ImageIO.createImageInputStream(ByteArrayInputStream(bytes))
        return try {
            List(reader.getNumImages(true)) { reader.read(it).pixels() }
        } finally {
            reader.dispose()
        }
    }

    private fun BufferedImage.pixels() = getRGB(0, 0, width, height, null, 0, width).toList()

    @Test
    fun whatJavaDecodesLooksTheSame() {
        for ((name, count) in listOf("a.png" to 1, "anim.png" to 1, "anim.gif" to 3)) {
            val before = frames(original(name))
            assertEquals(count, before.size)
            assertEquals(before, frames(stripped(name)), name)
        }
    }

    private fun framesByFfmpeg(
        ffmpeg: String,
        bytes: ByteArray,
        extension: String,
    ): String {
        val file = File.createTempFile("pixels", ".$extension").apply { writeBytes(bytes) }
        try {
            val process = ProcessBuilder(ffmpeg, "-v", "error", "-i", file.path, "-f", "framemd5", "-").redirectError(ProcessBuilder.Redirect.DISCARD).start()
            val out = process.inputStream.bufferedReader().readText()
            assertEquals(0, process.waitFor(), extension)
            return out
        } finally {
            file.delete()
        }
    }

    @Test
    fun whatFfmpegDecodesLooksTheSame() {
        val ffmpeg = FfmpegLocator.default.ffmpeg
        assumeTrue("ffmpeg is not installed", ffmpeg != null)
        // ffmpeg reads neither a moving WebP nor, before version 7, a HEIC.
        for (name in names - "anim.webp" - "a.heic") {
            val extension = name.substringAfter('.')
            val before = framesByFfmpeg(ffmpeg!!, original(name), extension)
            assertTrue(before.lines().any { it.startsWith("0,") }, name)
            assertEquals(before, framesByFfmpeg(ffmpeg, stripped(name), extension), name)
        }
    }
}
