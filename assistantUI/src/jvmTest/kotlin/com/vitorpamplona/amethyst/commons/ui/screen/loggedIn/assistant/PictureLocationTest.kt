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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.assistant

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** [carriesLocation] in each container the endpoints take, on hand-built EXIF blocks. */
class PictureLocationTest {
    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    private fun le16(v: Int) = bytes(v and 0xFF, (v shr 8) and 0xFF)

    private fun le32(v: Int) = bytes(v and 0xFF, (v shr 8) and 0xFF, (v shr 16) and 0xFF, (v ushr 24) and 0xFF)

    private fun be16(v: Int) = bytes((v shr 8) and 0xFF, v and 0xFF)

    private fun be32(v: Int) = bytes((v ushr 24) and 0xFF, (v shr 16) and 0xFF, (v shr 8) and 0xFF, v and 0xFF)

    private fun entry(
        tag: Int,
        type: Int,
        count: Int,
        value: Int,
    ) = le16(tag) + le16(type) + le32(count) + le32(value)

    /** A little-endian TIFF block: IFD0 with [ifd0Tags], and a GPS IFD holding [gpsTags] when there are any. */
    private fun tiff(
        ifd0Tags: List<Int> = emptyList(),
        gpsTags: List<Int>? = null,
    ): ByteArray {
        val ifd0Count = ifd0Tags.size + (if (gpsTags != null) 1 else 0)
        val gpsAt = 8 + 2 + ifd0Count * 12 + 4
        var out = bytes(0x49, 0x49, 0x2A, 0x00) + le32(8) + le16(ifd0Count)
        ifd0Tags.forEach { out += entry(it, 3, 1, 1) }
        if (gpsTags != null) out += entry(0x8825, 4, 1, gpsAt)
        out += le32(0)
        if (gpsTags != null) {
            out += le16(gpsTags.size)
            gpsTags.forEach { out += entry(it, 5, 3, 0) }
            out += le32(0)
        }
        return out
    }

    private val position = listOf(0x0000, 0x0001, 0x0002, 0x0003, 0x0004)

    private fun jpeg(tiff: ByteArray): ByteArray {
        val app1 = "Exif".encodeToByteArray() + bytes(0, 0) + tiff
        return bytes(0xFF, 0xD8, 0xFF, 0xE1) + be16(app1.size + 2) + app1 + bytes(0xFF, 0xDA, 0, 2, 0x11, 0x22, 0xFF, 0xD9)
    }

    private fun pngChunk(
        type: String,
        data: ByteArray,
    ) = be32(data.size) + type.encodeToByteArray() + data + be32(0)

    private fun png(tiff: ByteArray) = bytes(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) + pngChunk("IHDR", ByteArray(13)) + pngChunk("eXIf", tiff) + pngChunk("IDAT", bytes(1, 2, 3))

    private fun webpChunk(
        type: String,
        data: ByteArray,
    ) = type.encodeToByteArray() + le32(data.size) + data + (if (data.size % 2 == 1) bytes(0) else ByteArray(0))

    private fun webp(exif: ByteArray): ByteArray {
        val body = "WEBP".encodeToByteArray() + webpChunk("VP8X", ByteArray(10)) + webpChunk("VP8 ", bytes(1, 2, 3)) + webpChunk("EXIF", exif)
        return "RIFF".encodeToByteArray() + le32(body.size) + body
    }

    @Test
    fun findsAGpsBlockInEachContainer() {
        val gps = tiff(listOf(0x0112), position)
        assertTrue(carriesLocation(jpeg(gps)))
        assertTrue(carriesLocation(png(gps)))
        assertTrue(carriesLocation(webp(gps)))
        // A WebP writer that kept the JPEG-style header in front of the block.
        assertTrue(carriesLocation(webp("Exif".encodeToByteArray() + bytes(0, 0) + gps)))
    }

    @Test
    fun readsABigEndianBlock() {
        // MM, IFD0 at 8 with one entry: the GPS pointer to 26; the GPS IFD holds GPSLatitude.
        val tiff =
            bytes(0x4D, 0x4D, 0x00, 0x2A) + be32(8) + be16(1) + be16(0x8825) + be16(4) + be32(1) + be32(26) + be32(0) +
                be16(1) + be16(0x0002) + be16(5) + be32(3) + be32(0) + be32(0)
        assertTrue(carriesLocation(jpeg(tiff)))
    }

    @Test
    fun findsAnXmpPosition() {
        val xmp = "<x:xmpmeta><rdf:Description exif:GPSLatitude=\"42,21.5N\"/></x:xmpmeta>".encodeToByteArray()
        assertTrue(carriesLocation(bytes(0x47, 0x49, 0x46, 0x38, 0x39, 0x61) + xmp))
    }

    @Test
    fun passesPicturesThatPlaceNothing() {
        // What a stripper keeps (the orientation), a GPS IFD with only its version, and no EXIF at all.
        assertFalse(carriesLocation(jpeg(tiff(listOf(0x0112)))))
        assertFalse(carriesLocation(jpeg(tiff(listOf(0x0112), listOf(0x0000)))))
        assertFalse(carriesLocation(png(tiff(listOf(0x0112)))))
        assertFalse(carriesLocation(webp(tiff(listOf(0x0112)))))
        assertFalse(carriesLocation(bytes(0xFF, 0xD8, 0xFF, 0xDA, 0, 2, 0xFF, 0xD9)))
    }

    @Test
    fun survivesTruncatedAndLyingBlocks() {
        val gps = jpeg(tiff(listOf(0x0112), position))
        // Cut short anywhere, or with a GPS pointer past the end: never a crash.
        for (size in gps.indices) carriesLocation(gps.copyOf(size))
        val lying = tiff(listOf(0x0112)).copyOf().also { it[8] = 0x7F }
        assertFalse(carriesLocation(jpeg(lying)))
        // An IFD0 offset near Int.MAX_VALUE: added to the block's start it would wrap negative.
        val huge =
            tiff(listOf(0x0112)).copyOf().also {
                it[4] = 0xF8.toByte()
                it[5] = 0xFF.toByte()
                it[6] = 0xFF.toByte()
                it[7] = 0x7F
            }
        assertFalse(carriesLocation(jpeg(huge)))
        // The same for the GPS pointer.
        val gpsPointer = tiff(listOf(0x0112), position)
        val at = 8 + 2 + 2 * 12 - 4 // the second entry's value: the GPS IFD's offset
        gpsPointer[at] = 0xF8.toByte()
        gpsPointer[at + 1] = 0xFF.toByte()
        gpsPointer[at + 2] = 0xFF.toByte()
        gpsPointer[at + 3] = 0x7F
        assertFalse(carriesLocation(jpeg(gpsPointer)))
    }
}
