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

import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** The orientation in a WebP's `EXIF` chunk, which follows the image data. */
class ExifOrientationWebpTest {
    private val createdFiles = mutableListOf<File>()

    @AfterTest
    fun cleanup() {
        createdFiles.forEach { it.delete() }
    }

    @Test
    fun readsTheChunkWithoutExifPrefix() {
        assertEquals(6, ExifOrientation.read(webp(orientation = 6, exifPrefix = false)))
    }

    @Test
    fun readsTheChunkAfterAnExifPrefix() {
        assertEquals(8, ExifOrientation.read(webp(orientation = 8, exifPrefix = true)))
    }

    @Test
    fun readsTheChunkPastTheFirstMegabyteOfAFile() {
        // A 2 MB image chunk before the EXIF one: past what a scan of the file's head reads.
        val bytes = webp(orientation = 3, exifPrefix = false, imageBytes = 2 shl 20)
        val file = File.createTempFile("exif_webp_", ".webp").also { createdFiles += it }
        file.writeBytes(bytes)
        assertEquals(3, ExifOrientation.read(file))
    }

    @Test
    fun aWebpWithoutTheChunkIsNormal() {
        val noExif = webp(orientation = null, exifPrefix = false)
        assertEquals(ExifOrientation.NORMAL, ExifOrientation.read(noExif))
    }

    /** RIFF/WEBP with a stand-in image chunk of [imageBytes], then an EXIF chunk when [orientation] is set. */
    private fun webp(
        orientation: Int?,
        exifPrefix: Boolean,
        imageBytes: Int = 9,
    ): ByteArray {
        val image = chunk("VP8L", ByteArray(imageBytes))
        val exif =
            orientation?.let {
                // Little-endian TIFF: header, IFD0 with one entry, Orientation (0x0112) SHORT x1.
                val tiff = "II".toByteArray() + le16(42) + le32(8) + le16(1) + le16(0x0112) + le16(3) + le32(1) + le16(it) + le16(0) + le32(0)
                chunk("EXIF", if (exifPrefix) "Exif".toByteArray() + byteArrayOf(0, 0) + tiff else tiff)
            } ?: ByteArray(0)
        val body = "WEBP".toByteArray() + image + exif
        return "RIFF".toByteArray() + le32(body.size) + body
    }

    private fun chunk(
        fourCc: String,
        data: ByteArray,
    ): ByteArray = fourCc.toByteArray() + le32(data.size) + data + (if (data.size % 2 == 1) byteArrayOf(0) else ByteArray(0))

    private fun le16(v: Int) = byteArrayOf(v.toByte(), (v shr 8).toByte())

    private fun le32(v: Int) = byteArrayOf(v.toByte(), (v shr 8).toByte(), (v shr 16).toByte(), (v shr 24).toByte())
}
