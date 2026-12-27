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
package com.vitorpamplona.amethyst.commons.service.uploads.metadata

/** The one Exif field a viewer needs: which way up a picture stored sideways goes. */
object TiffOrientation {
    const val NORMAL = 1

    private const val ORIENTATION_TAG = 0x0112
    private const val TYPE_SHORT = 3
    private const val EXIF_PREFIX = "Exif\u0000\u0000"

    /** The Orientation tag of IFD0 in the TIFF structure at [start] until [end], or null when there is none. */
    fun read(
        b: ByteArray,
        start: Int,
        end: Int,
    ): Int? {
        if (start < 0 || end > b.size || end - start < 8) return null
        val r = ByteReader(b)
        val littleEndian =
            when {
                r.matches(start, "II") -> true
                r.matches(start, "MM") -> false
                else -> return null
            }

        fun u16(at: Int) = if (littleEndian) r.u16le(at) else r.u16be(at)

        fun u32(at: Int) = if (littleEndian) r.u32le(at) else r.u32be(at)

        if (u16(start + 2) != 42) return null
        val ifdOffset = u32(start + 4)
        if (ifdOffset > end - start - 2) return null
        val ifd = start + ifdOffset.toInt()
        for (k in 0 until u16(ifd)) {
            val entry = ifd + 2 + 12 * k
            if (entry + 12 > end) return null
            if (u16(entry) == ORIENTATION_TAG) {
                // A SHORT holding one value, stored in the entry itself.
                return if (u16(entry + 2) == TYPE_SHORT && u32(entry + 4) >= 1) u16(entry + 8) else null
            }
        }
        return null
    }

    /** [read] for an Exif chunk, some of whose writers put JPEG's `Exif\0\0` first. [NORMAL] when it says nothing usable. */
    internal fun ofExif(
        b: ByteArray,
        start: Int,
        end: Int,
    ): Int {
        val tiff = if (ByteReader(b).matches(start, EXIF_PREFIX)) start + EXIF_PREFIX.length else start
        return read(b, tiff, end)?.takeIf { it in 1..8 } ?: NORMAL
    }

    /** A TIFF structure that holds the [orientation] and nothing else. */
    internal fun tiffWith(orientation: Int): ByteArray = byteArrayOf('M'.code.toByte(), 'M'.code.toByte(), 0, 42, 0, 0, 0, 8, 0, 1, 0x01, 0x12, 0, TYPE_SHORT.toByte(), 0, 0, 0, 1, 0, orientation.toByte(), 0, 0, 0, 0, 0, 0)
}
