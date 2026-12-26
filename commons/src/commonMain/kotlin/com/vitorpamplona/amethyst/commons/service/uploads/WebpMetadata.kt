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
package com.vitorpamplona.amethyst.commons.service.uploads

private const val HEADER = 12
private const val CHUNK_HEADER = 8
private const val EXIF_FLAG = 0x08
private const val XMP_FLAG = 0x04

/**
 * The WebP in [bytes] without its EXIF and XMP chunks, which hold the place and the camera; an
 * animation and a colour profile stay. Its pixels are not touched. [bytes] itself when it has
 * neither, null when it isn't a WebP this can follow to its end.
 */
fun webpWithoutMetadata(bytes: ByteArray): ByteArray? {
    if (bytes.size < HEADER || tag(bytes, 0) != "RIFF" || tag(bytes, 8) != "WEBP") return null

    val kept = ArrayList<IntRange>()
    var at = HEADER
    var removed = false
    while (at < bytes.size) {
        if (bytes.size - at < CHUNK_HEADER) return null
        val length = u32(bytes, at + 4)
        // Chunks are padded to an even size; some writers leave the last one's padding out.
        val end = at + CHUNK_HEADER + length + (length and 1L)
        if (at + CHUNK_HEADER + length > bytes.size) return null
        val name = tag(bytes, at)
        if (name == "EXIF" || name == "XMP ") removed = true else kept += at until minOf(end, bytes.size.toLong()).toInt()
        at = minOf(end, bytes.size.toLong()).toInt()
    }
    if (!removed) return bytes

    val out = ByteArray(HEADER + kept.sumOf { it.last - it.first + 1 })
    bytes.copyInto(out, 0, 0, HEADER)
    var written = HEADER
    for (chunk in kept) {
        bytes.copyInto(out, written, chunk.first, chunk.last + 1)
        if (tag(bytes, chunk.first) == "VP8X" && chunk.last - chunk.first >= CHUNK_HEADER) {
            val flags = written + CHUNK_HEADER
            out[flags] = (out[flags].toInt() and (EXIF_FLAG or XMP_FLAG).inv()).toByte()
        }
        written += chunk.last - chunk.first + 1
    }
    val riffSize = out.size - CHUNK_HEADER
    for (i in 0 until 4) out[4 + i] = (riffSize ushr (8 * i)).toByte()
    return out
}

private fun tag(
    bytes: ByteArray,
    at: Int,
) = CharArray(4) { (bytes[at + it].toInt() and 0xff).toChar() }.concatToString()

private fun u32(
    bytes: ByteArray,
    at: Int,
): Long = (0 until 4).sumOf { (bytes[at + it].toLong() and 0xff) shl (8 * it) }
