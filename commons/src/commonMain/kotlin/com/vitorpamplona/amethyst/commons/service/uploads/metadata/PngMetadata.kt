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

/** PNG and APNG: keeps the chunks that draw the picture, drops the ones that only talk about it. */
internal object PngMetadata {
    private const val SIGNATURE = "\u0089PNG\r\n\u001a\n"

    /** Length, type and checksum around a chunk's data. */
    private const val CHUNK_OVERHEAD = 12

    /** Drawing: the picture, transparency, colour, size and animation. CgBI marks Apple's own PNG variant. */
    private val KEPT =
        setOf(
            "IHDR",
            "PLTE",
            "IDAT",
            "IEND",
            "CgBI",
            "tRNS",
            "cHRM",
            "gAMA",
            "iCCP",
            "sBIT",
            "sRGB",
            "cICP",
            "mDCV",
            "mDCv",
            "cLLI",
            "cLLi",
            "bKGD",
            "hIST",
            "pHYs",
            "sPLT",
            "acTL",
            "fcTL",
            "fdAT",
        )

    fun matches(b: ByteArray) = ByteReader(b).matches(0, SIGNATURE)

    fun strip(b: ByteArray): ByteArray {
        val r = ByteReader(b)
        val out = ByteCollector(b.size)
        out.write(b, 0, SIGNATURE.length)

        // Exif may come after the picture, but goes back in front of it.
        var orientation = TiffOrientation.NORMAL
        forEachChunk(r) { type, start, end ->
            if (type == "eXIf" && orientation == TiffOrientation.NORMAL) orientation = TiffOrientation.ofExif(b, start + 8, end - 4)
        }

        var pictures = 0
        forEachChunk(r) { type, start, end ->
            if (type == "IDAT") pictures++
            if (type in KEPT) {
                out.write(b, start, end)
            } else if (type[0] in 'A'..'Z') {
                malformed("unknown critical chunk")
            }
            if (type == "IHDR" && orientation != TiffOrientation.NORMAL) out.write(chunk("eXIf", TiffOrientation.tiffWith(orientation)))
        }
        if (pictures == 0) malformed("no picture")
        return out.toByteArray()
    }

    /** Calls [visit] with each chunk's type and the place of the whole chunk, up to and including IEND. */
    private inline fun forEachChunk(
        r: ByteReader,
        visit: (type: String, start: Int, end: Int) -> Unit,
    ) {
        var at = SIGNATURE.length
        while (true) {
            val length = r.u32be(at)
            val type = r.fourCc(at + 4)
            if (length > r.size - at - CHUNK_OVERHEAD) malformed("cut short")
            val end = at + CHUNK_OVERHEAD + length.toInt()
            visit(type, at, end)
            if (type == "IEND") return
            at = end
        }
    }

    private fun chunk(
        type: String,
        data: ByteArray,
    ): ByteArray {
        val out = ByteArray(CHUNK_OVERHEAD + data.size)
        putU32(out, 0, data.size)
        type.encodeToByteArray().copyInto(out, 4)
        data.copyInto(out, 8)
        putU32(out, 8 + data.size, crc32(out, 4, 8 + data.size))
        return out
    }

    private fun putU32(
        b: ByteArray,
        at: Int,
        value: Int,
    ) {
        for (i in 0..3) b[at + i] = (value ushr (24 - 8 * i)).toByte()
    }

    /** Only ever runs over the few bytes of an orientation, so it needs no table. */
    private fun crc32(
        b: ByteArray,
        from: Int,
        to: Int,
    ): Int {
        var crc = -1
        for (i in from until to) {
            crc = crc xor (b[i].toInt() and 0xFF)
            repeat(8) { crc = if (crc and 1 != 0) (crc ushr 1) xor 0xEDB88320.toInt() else crc ushr 1 }
        }
        return crc.inv()
    }
}
