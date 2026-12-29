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

/** WebP, still and animated: keeps the picture, colour profile and frames, drops the EXIF, XMP and unknown chunks. */
internal object WebpMetadata {
    private const val RIFF_HEADER = 12
    private const val CHUNK_HEADER = 8

    /** A frame's place, size, duration and flags, before its own chunks. */
    private const val FRAME_HEADER = 16

    private const val EXIF_FLAG = 0x08
    private const val XMP_FLAG = 0x04

    private val PICTURE = setOf("VP8 ", "VP8L", "ALPH")

    fun matches(b: ByteArray) = ByteReader(b).run { matches(0, "RIFF") && matches(8, "WEBP") }

    fun strip(b: ByteArray): ByteArray {
        val r = ByteReader(b)
        // The size leaves out its own eight bytes; whatever follows is no part of the picture.
        val riffEnd = r.u32le(4) + 8
        if (riffEnd > b.size || riffEnd < RIFF_HEADER) malformed("cut short")
        val end = riffEnd.toInt()

        var orientation = TiffOrientation.NORMAL
        var declaresExif = false
        forEachChunk(r, RIFF_HEADER, end) { type, data, dataEnd ->
            when (type) {
                "VP8X" -> if (dataEnd == data) malformed("cut short") else declaresExif = r.u8(data) and EXIF_FLAG != 0
                "EXIF" -> if (orientation == TiffOrientation.NORMAL) orientation = TiffOrientation.ofExif(b, data, dataEnd)
            }
        }
        // A viewer only turns the picture when the header announces the Exif.
        val keepsOrientation = declaresExif && orientation != TiffOrientation.NORMAL

        val out = ByteCollector(end)
        out.write(b, 0, RIFF_HEADER)
        var pictures = 0
        forEachChunk(r, RIFF_HEADER, end) { type, data, dataEnd ->
            when (type) {
                "VP8X" -> {
                    val header = b.copyOfRange(data, dataEnd)
                    header[0] = (header[0].toInt() and (EXIF_FLAG or XMP_FLAG).inv() or (if (keepsOrientation) EXIF_FLAG else 0)).toByte()
                    writeChunk(out, type, header, 0, header.size)
                }

                "ANMF" -> {
                    val frame = strippedFrame(r, data, dataEnd)
                    writeChunk(out, type, frame, 0, frame.size)
                    pictures++
                }

                "ICCP", "ANIM" -> {
                    writeChunk(out, type, b, data, dataEnd)
                }

                in PICTURE -> {
                    writeChunk(out, type, b, data, dataEnd)
                    if (type != "ALPH") pictures++
                }
            }
        }
        if (pictures == 0) malformed("no picture")
        if (keepsOrientation) TiffOrientation.tiffWith(orientation).let { writeChunk(out, "EXIF", it, 0, it.size) }

        return out.toByteArray().also { size32(it.size - 8).copyInto(it, 4) }
    }

    /** One animation frame's data, whose own chunks can hide unknown ones too. */
    private fun strippedFrame(
        r: ByteReader,
        start: Int,
        end: Int,
    ): ByteArray {
        if (end - start < FRAME_HEADER) malformed("cut short")
        val out = ByteCollector(end - start)
        out.write(r.bytes, start, start + FRAME_HEADER)
        forEachChunk(r, start + FRAME_HEADER, end) { type, data, dataEnd ->
            if (type in PICTURE) writeChunk(out, type, r.bytes, data, dataEnd)
        }
        return out.toByteArray()
    }

    private inline fun forEachChunk(
        r: ByteReader,
        from: Int,
        end: Int,
        visit: (type: String, data: Int, dataEnd: Int) -> Unit,
    ) {
        var at = from
        while (at < end) {
            if (end - at < CHUNK_HEADER) malformed("cut short")
            val size = r.u32le(at + 4)
            if (size > end - at - CHUNK_HEADER) malformed("cut short")
            val dataEnd = at + CHUNK_HEADER + size.toInt()
            visit(r.fourCc(at), at + CHUNK_HEADER, dataEnd)
            // Padded to an even size, which some writers forget at the end of the file.
            at = dataEnd + (size.toInt() and 1)
        }
    }

    private fun writeChunk(
        out: ByteCollector,
        type: String,
        source: ByteArray,
        from: Int,
        to: Int,
    ) {
        out.write(type.encodeToByteArray())
        out.write(size32(to - from))
        out.write(source, from, to)
        if ((to - from) and 1 != 0) out.write(byteArrayOf(0))
    }

    private fun size32(value: Int) = ByteArray(4) { (value ushr (8 * it)).toByte() }
}
