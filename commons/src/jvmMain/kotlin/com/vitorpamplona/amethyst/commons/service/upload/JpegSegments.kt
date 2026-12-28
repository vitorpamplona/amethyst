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

import java.io.ByteArrayOutputStream

/** One marker segment of a JPEG header: [start] is its first 0xFF, [end] is one past its last byte. */
internal class JpegSegment(
    val marker: Int,
    val start: Int,
    val payload: Int,
    val end: Int,
)

/** Reads the marker segments that precede a JPEG's image data, with every length bounds-checked. */
internal object JpegSegments {
    private const val SOS = 0xDA
    private const val EOI = 0xD9
    private const val SOI = 0xD8
    private const val COM = 0xFE
    private const val TEM = 0x01
    private val RESTARTS = 0xD0..0xD7
    private const val APP0 = 0xE0
    private const val APP1 = 0xE1
    private const val APP2 = 0xE2
    private const val APP14 = 0xEE
    private const val APP15 = 0xEF

    private val EXIF_HEADER = byteArrayOf('E'.code.toByte(), 'x'.code.toByte(), 'i'.code.toByte(), 'f'.code.toByte(), 0, 0)

    private val JFIF_HEADER = "JFIF\u0000".encodeToByteArray()
    private val ICC_HEADER = "ICC_PROFILE\u0000".encodeToByteArray()
    private val ADOBE_HEADER = "Adobe".encodeToByteArray()

    /** A JFIF payload with no thumbnail after it. */
    private const val JFIF_SIZE = 14

    /** Where the image data starts and the segments before it, or null when [b] is not a well-formed JPEG header. */
    fun header(b: ByteArray): Pair<List<JpegSegment>, Int>? {
        val segments = mutableListOf<JpegSegment>()
        val scan = walk(b, segments)
        return if (scan >= 0) segments to scan else null
    }

    /** The whole segments at the start of [b], which may be a file prefix that ends mid-header. */
    fun leadingSegments(b: ByteArray): List<JpegSegment> = mutableListOf<JpegSegment>().also { walk(b, it) }

    /** Adds each segment to [into] and returns where the image data starts, or -1 where the header breaks off. */
    private fun walk(
        b: ByteArray,
        into: MutableList<JpegSegment>,
    ): Int {
        val n = b.size
        if (n < 4 || u8(b, 0) != 0xFF || u8(b, 1) != 0xD8) return -1

        var i = 2
        while (true) {
            if (i >= n || u8(b, i) != 0xFF) return -1
            val start = i
            // A marker may be padded with any number of 0xFF fill bytes.
            while (i < n && u8(b, i) == 0xFF) i++
            if (i >= n) return -1
            val marker = u8(b, i++)
            // Start of scan or end of image: no metadata after this.
            if (marker == SOS || marker == EOI) return start
            // Markers without a length.
            if (marker == 0x01 || marker in 0xD0..0xD7) continue

            if (i + 2 > n) return -1
            val length = (u8(b, i) shl 8) or u8(b, i + 1)
            if (length < 2 || i + length > n) return -1
            into += JpegSegment(marker, start, i + 2, i + length)
            i += length
        }
    }

    /** Whether [segment] is an Exif block: an APP1 whose payload starts with "Exif\0\0". */
    fun isExif(
        b: ByteArray,
        segment: JpegSegment,
    ): Boolean =
        segment.marker == APP1 &&
            segment.end - segment.payload > EXIF_HEADER.size &&
            EXIF_HEADER.indices.all { b[segment.payload + it] == EXIF_HEADER[it] }

    /** Where the TIFF structure of an Exif [segment] starts. */
    fun tiffStart(segment: JpegSegment): Int = segment.payload + EXIF_HEADER.size

    /**
     * [b] with nothing in it but the picture and what a viewer needs to draw it, or null when it
     * can't be read as a JPEG. Kept as they are: the JFIF header (less its thumbnail), the ICC
     * profile, Adobe's colour marker, the tables and the scans. Dropped: Exif, XMP, IPTC, comments
     * and every other application segment, between scans too, and whatever follows the end of the
     * image, such as a motion photo's video. Same length as [b] when there was nothing to drop.
     */
    fun withoutMetadata(b: ByteArray): ByteArray? {
        val n = b.size
        if (n < 4 || u8(b, 0) != 0xFF || u8(b, 1) != SOI) return null
        val out = ByteArrayOutputStream(n)
        out.write(b, 0, 2)
        var hasScan = false
        var start = 2
        while (true) {
            if (start < n && u8(b, start) != 0xFF) return null
            // A marker may be padded with any number of 0xFF fill bytes.
            var at = start
            while (at < n && u8(b, at) == 0xFF) at++
            // A photo cut short in its scans still shows what it has.
            if (at >= n) return if (hasScan) out.toByteArray() else null
            val marker = u8(b, at++)
            if (marker == SOI) return null
            if (marker == EOI) {
                out.write(b, start, at - start)
                return out.toByteArray()
            }
            if (marker == TEM || marker in RESTARTS) {
                out.write(b, start, at - start)
                start = at
                continue
            }

            val length = if (at + 2 > n) 0 else (u8(b, at) shl 8) or u8(b, at + 1)
            if (length < 2 || at + length > n) return if (hasScan) out.toByteArray() else null
            val segment = JpegSegment(marker, start, at + 2, at + length)
            if (hasJfifThumbnail(b, segment)) {
                // JFIF\0, version, units and densities, then a thumbnail of 0 by 0.
                out.write(byteArrayOf(0xFF.toByte(), APP0.toByte(), 0, 16))
                out.write(b, segment.payload, 12)
                out.write(byteArrayOf(0, 0))
            } else if (drawsThePicture(b, segment)) {
                out.write(b, start, segment.end - start)
            }
            start = segment.end
            if (marker == SOS) {
                hasScan = true
                val scanEnd = endOfScan(b, start)
                out.write(b, start, scanEnd - start)
                start = scanEnd
            }
        }
    }

    /** Where the image data from [from] ends: at the next marker that is neither a stuffed byte (FF 00) nor a restart. */
    private fun endOfScan(
        b: ByteArray,
        from: Int,
    ): Int {
        for (i in from until b.size - 1) {
            if (u8(b, i) != 0xFF) continue
            val next = u8(b, i + 1)
            if (next != 0x00 && next != 0xFF && next !in RESTARTS) return i
        }
        return b.size
    }

    /** False for the segments that only say something about the picture. */
    private fun drawsThePicture(
        b: ByteArray,
        segment: JpegSegment,
    ): Boolean =
        when (segment.marker) {
            APP0 -> startsWith(b, segment, JFIF_HEADER)
            APP2 -> startsWith(b, segment, ICC_HEADER)
            APP14 -> startsWith(b, segment, ADOBE_HEADER)
            in APP0..APP15, COM -> false
            else -> true
        }

    private fun hasJfifThumbnail(
        b: ByteArray,
        segment: JpegSegment,
    ): Boolean = segment.marker == APP0 && segment.end - segment.payload > JFIF_SIZE && startsWith(b, segment, JFIF_HEADER)

    private fun startsWith(
        b: ByteArray,
        segment: JpegSegment,
        header: ByteArray,
    ): Boolean = segment.end - segment.payload >= header.size && header.indices.all { b[segment.payload + it] == header[it] }

    private fun u8(
        b: ByteArray,
        at: Int,
    ) = b[at].toInt() and 0xFF
}
