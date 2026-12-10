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

/**
 * Whether a picture still says where it was taken: an EXIF GPS block (JPEG APP1, PNG `eXIf`, WebP
 * `EXIF`) with any position tag in it, or an XMP `GPSLatitude`. Read from the bytes themselves, so
 * it holds whatever the platform's compressor or stripper did, and whether either ran at all.
 */
internal fun carriesLocation(bytes: ByteArray): Boolean = exifBlocks(bytes).any { hasGpsTags(bytes, it) } || contains(bytes, XMP_GPS)

private val XMP_GPS = "GPSLatitude".encodeToByteArray()
private val EXIF_HEADER = "Exif".encodeToByteArray() + byteArrayOf(0, 0)

private fun u8(
    b: ByteArray,
    i: Int,
) = b[i].toInt() and 0xFF

private fun fourCC(
    b: ByteArray,
    i: Int,
    tag: String,
) = i + 4 <= b.size && (0 until 4).all { b[i + it].toInt() == tag[it].code }

private fun contains(
    b: ByteArray,
    needle: ByteArray,
): Boolean {
    outer@ for (i in 0..b.size - needle.size) {
        for (j in needle.indices) if (b[i + j] != needle[j]) continue@outer
        return true
    }
    return false
}

/** Where each EXIF TIFF block starts and ends, by the container's own structure. */
private fun exifBlocks(b: ByteArray): List<IntRange> {
    val found = mutableListOf<IntRange>()
    when (pictureType(b)) {
        "image/jpeg" -> {
            var i = 2
            while (i + 4 <= b.size && u8(b, i) == 0xFF) {
                val marker = u8(b, i + 1)
                if (marker == 0xDA || marker == 0xD9) break // the image data starts: no more metadata segments
                val length = (u8(b, i + 2) shl 8) or u8(b, i + 3)
                val end = minOf(b.size, i + 2 + length)
                if (marker == 0xE1 && startsWith(b, i + 4, EXIF_HEADER)) found += (i + 4 + EXIF_HEADER.size) until end
                if (length < 2) break
                i += 2 + length
            }
        }

        "image/png" -> {
            var i = 8
            while (i + 8 <= b.size) {
                val length = be32(b, i)
                if (length < 0) break
                val start = i + 8
                val end = minOf(b.size.toLong(), start.toLong() + length).toInt()
                if (fourCC(b, i + 4, "eXIf")) found += start until end
                if (fourCC(b, i + 4, "IDAT")) break
                i = end + 4 // past the CRC
            }
        }

        "image/webp" -> {
            var i = 12
            while (i + 8 <= b.size) {
                val length = le32(b, i + 4)
                if (length < 0) break
                val start = i + 8
                val end = minOf(b.size.toLong(), start.toLong() + length).toInt()
                if (fourCC(b, i, "EXIF")) {
                    // Some writers keep the JPEG-style "Exif\0\0" in front of the TIFF block.
                    found += (if (startsWith(b, start, EXIF_HEADER)) start + EXIF_HEADER.size else start) until end
                }
                i = end + (length and 1) // chunks are padded to an even size
            }
        }
    }
    return found
}

private fun startsWith(
    b: ByteArray,
    at: Int,
    prefix: ByteArray,
) = at + prefix.size <= b.size && prefix.indices.all { b[at + it] == prefix[it] }

private fun be32(
    b: ByteArray,
    i: Int,
) = (u8(b, i) shl 24) or (u8(b, i + 1) shl 16) or (u8(b, i + 2) shl 8) or u8(b, i + 3)

private fun le32(
    b: ByteArray,
    i: Int,
) = (u8(b, i + 3) shl 24) or (u8(b, i + 2) shl 16) or (u8(b, i + 1) shl 8) or u8(b, i)

/**
 * Whether the TIFF block at [tiff] points IFD0 at a GPS IFD (tag 0x8825) holding any tag besides
 * GPSVersionID: a version alone places nothing.
 */
private fun hasGpsTags(
    b: ByteArray,
    tiff: IntRange,
): Boolean {
    val base = tiff.first
    val end = tiff.last + 1
    if (base + 8 > end) return false
    val little =
        when {
            u8(b, base) == 0x49 && u8(b, base + 1) == 0x49 -> true
            u8(b, base) == 0x4D && u8(b, base + 1) == 0x4D -> false
            else -> return false
        }

    fun u16(at: Int) = if (little) u8(b, at) or (u8(b, at + 1) shl 8) else (u8(b, at) shl 8) or u8(b, at + 1)

    fun u32(at: Int) = if (little) le32(b, at) else be32(b, at)

    fun entries(ifd: Int): IntProgression? {
        // Checked before adding: a huge offset would wrap base + ifd round to a negative index.
        if (ifd < 0 || ifd > end - base - 2) return null
        val at = base + ifd
        val count = u16(at)
        val last = at + 2 + count * 12
        return if (last > end) null else (at + 2) until last step 12
    }

    val ifd0 = entries(u32(base + 4)) ?: return false
    val gps = ifd0.firstOrNull { u16(it) == 0x8825 }?.let { entries(u32(it + 8)) } ?: return false
    return gps.any { u16(it) != 0x0000 }
}
