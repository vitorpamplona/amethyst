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
package com.vitorpamplona.amethyst.commons.service.image

/**
 * Reads the `have_animation` flag of a JPEG XL file from its first bytes, without a decoder: the
 * codestream's SizeHeader and the start of its ImageMetadata (ISO/IEC 18181-1), found either at the
 * start of the file or in the container's first `jxlc` or `jxlp` box. A dozen bytes of the
 * codestream are enough, but a container may put metadata boxes (Exif, XMP) before it.
 */
internal object JxlHeader {
    private const val CONTAINER_SIGNATURE_BYTES = 12

    /** True when [header] (the start of the file) is a JPEG XL animation; false for a still or when it can't tell. */
    fun isAnimated(header: ByteArray): Boolean {
        val codestream = codestreamStart(header) ?: return false
        return try {
            readHaveAnimation(BitReader(header, codestream))
        } catch (e: IndexOutOfBoundsException) {
            // The header was cut before the flag.
            false
        }
    }

    private fun codestreamStart(header: ByteArray): Int? {
        if (header.size >= 2 && header[0] == 0xFF.toByte() && header[1] == 0x0A.toByte()) return 2
        if (!isContainer(header)) return null
        var box = CONTAINER_SIGNATURE_BYTES
        while (box + 8 <= header.size) {
            val size = header.uInt32(box)
            val type = header.decodeToString(box + 4, box + 8)
            val headerBytes = if (size == 1L) 16 else 8
            val content = box + headerBytes
            when (type) {
                "jxlc" -> return codestreamAt(header, content)

                // A partial codestream: a 4-byte index, then the bytes; the first part opens it.
                "jxlp" -> return codestreamAt(header, content + 4)
            }
            val length =
                when (size) {
                    0L -> return null

                    // runs to the end of the file, and isn't the codestream
                    1L -> if (box + 16 <= header.size) header.uInt64(box + 8) else return null

                    else -> size
                }
            if (length < headerBytes) return null
            if (length > header.size - box) return null
            box += length.toInt()
        }
        return null
    }

    private fun codestreamAt(
        header: ByteArray,
        offset: Int,
    ): Int? = if (offset + 2 <= header.size && header[offset] == 0xFF.toByte() && header[offset + 1] == 0x0A.toByte()) offset + 2 else null

    private fun isContainer(header: ByteArray): Boolean {
        val signature = byteArrayOf(0x00, 0x00, 0x00, 0x0C, 0x4A, 0x58, 0x4C, 0x20, 0x0D, 0x0A, 0x87.toByte(), 0x0A)
        if (header.size < signature.size) return false
        for (i in signature.indices) if (header[i] != signature[i]) return false
        return true
    }

    private fun readHaveAnimation(bits: BitReader): Boolean {
        skipSizeHeader(bits)
        // ImageMetadata
        val allDefault = bits.bool()
        if (allDefault) return false
        val extraFields = bits.bool()
        if (!extraFields) return false
        bits.skip(3) // orientation - 1
        if (bits.bool()) skipSizeHeader(bits) // intrinsic size
        if (bits.bool()) skipPreviewHeader(bits)
        return bits.bool()
    }

    private fun skipSizeHeader(bits: BitReader) {
        val small = bits.bool()
        if (small) {
            bits.skip(5) // ysize_div8 - 1
            if (bits.read(3) == 0) bits.skip(5) // xsize_div8 - 1, when there is no fixed ratio
        } else {
            skipSizeU32(bits)
            if (bits.read(3) == 0) skipSizeU32(bits)
        }
    }

    // U32(1 + u(9), 1 + u(13), 1 + u(18), 1 + u(30)).
    private fun skipSizeU32(bits: BitReader) = bits.skip(intArrayOf(9, 13, 18, 30)[bits.read(2)])

    private fun skipPreviewHeader(bits: BitReader) {
        val div8 = bits.bool()
        // div8: U32(16, 32, 1 + u(5), 33 + u(9)); else U32(1 + u(6), 65 + u(8), 321 + u(10), 1345 + u(12)).
        val widths = if (div8) intArrayOf(0, 0, 5, 9) else intArrayOf(6, 8, 10, 12)
        bits.skip(widths[bits.read(2)])
        if (bits.read(3) == 0) bits.skip(widths[bits.read(2)])
    }

    /** JPEG XL's bit order: each byte from its least significant bit. */
    private class BitReader(
        private val bytes: ByteArray,
        start: Int,
    ) {
        private var position = start * 8L

        fun read(count: Int): Int {
            var value = 0
            for (i in 0 until count) {
                val byte = bytes[(position ushr 3).toInt()].toInt()
                value = value or (((byte ushr (position and 7).toInt()) and 1) shl i)
                position++
            }
            return value
        }

        fun bool() = read(1) == 1

        fun skip(count: Int) {
            position += count
            if ((position - 1) ushr 3 >= bytes.size) throw IndexOutOfBoundsException()
        }
    }

    private fun ByteArray.uInt32(at: Int): Long =
        ((this[at].toLong() and 0xFF) shl 24) or ((this[at + 1].toLong() and 0xFF) shl 16) or
            ((this[at + 2].toLong() and 0xFF) shl 8) or (this[at + 3].toLong() and 0xFF)

    private fun ByteArray.uInt64(at: Int): Long = (uInt32(at) shl 32) or uInt32(at + 4)
}
