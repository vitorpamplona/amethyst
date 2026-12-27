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

/** GIF: keeps the frames, their timing, the loop count and the colour profile, drops comments, XMP and unknown extensions. */
internal object GifMetadata {
    private const val EXTENSION = 0x21
    private const val IMAGE = 0x2C
    private const val TRAILER = 0x3B

    private const val PLAIN_TEXT = 0x01
    private const val GRAPHIC_CONTROL = 0xF9
    private const val APPLICATION = 0xFF

    private const val COLOUR_TABLE_FLAG = 0x80

    private val KEPT_APPLICATIONS = listOf("NETSCAPE2.0", "ANIMEXTS1.0", "ICCRGBG1012")

    fun matches(b: ByteArray) = ByteReader(b).run { matches(0, "GIF87a") || matches(0, "GIF89a") }

    fun strip(b: ByteArray): ByteArray {
        val r = ByteReader(b)
        val out = ByteCollector(b.size)
        var at = 13 + colourTable(r.u8(10))
        if (at > b.size) malformed("cut short")
        out.write(b, 0, at)
        var pictures = 0
        while (true) {
            // Some writers leave the trailer out.
            if (at == b.size && pictures > 0) return out.toByteArray()
            val start = at
            when (r.u8(at)) {
                EXTENSION -> {
                    val label = r.u8(at + 1)
                    at = endOfBlocks(r, at + 2)
                    val draws = label == GRAPHIC_CONTROL || label == PLAIN_TEXT || (label == APPLICATION && KEPT_APPLICATIONS.any { r.u8(start + 2) == it.length && r.matches(start + 3, it) })
                    if (draws) out.write(b, start, at)
                }

                IMAGE -> {
                    // Place, size and flags, the frame's colours, then the code size its pixels start with.
                    at = endOfBlocks(r, at + 10 + colourTable(r.u8(at + 9)) + 1)
                    out.write(b, start, at)
                    pictures++
                }

                TRAILER -> {
                    if (pictures == 0) malformed("no picture")
                    out.write(b, at, at + 1)
                    return out.toByteArray()
                }

                else -> {
                    malformed("unknown block")
                }
            }
        }
    }

    private fun colourTable(flags: Int): Int = if (flags and COLOUR_TABLE_FLAG != 0) 3 * (1 shl ((flags and 0x07) + 1)) else 0

    /** One past the empty block that closes the run of data blocks at [from]. */
    private fun endOfBlocks(
        r: ByteReader,
        from: Int,
    ): Int {
        var at = from
        while (true) {
            val size = r.u8(at)
            at += 1 + size
            if (size == 0) return at
        }
    }
}
