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

import java.io.EOFException
import java.io.File
import java.io.RandomAccessFile

/** Reads the chunk headers of a WAV file. */
internal object WavChunks {
    private const val RIFF_HEADER = 12L
    private const val CHUNK_HEADER = 8

    /** The format, the samples and their count. Anything else (`LIST`, `id3 `, `bext`) says something about the recording. */
    private val SOUND = setOf("fmt ", "data", "fact")

    /** Whether [file] is a WAV with no chunk that could name where, when or by whom it was recorded. */
    fun holdsOnlySound(file: File): Boolean =
        RandomAccessFile(file, "r").use { raf ->
            val header = ByteArray(RIFF_HEADER.toInt())
            if (raf.length() < RIFF_HEADER) return false
            raf.readFully(header)
            if (String(header, 0, 4, Charsets.ISO_8859_1) != "RIFF" || String(header, 8, 4, Charsets.ISO_8859_1) != "WAVE") return false
            var at = RIFF_HEADER
            val chunk = ByteArray(CHUNK_HEADER)
            while (at < raf.length()) {
                raf.seek(at)
                try {
                    raf.readFully(chunk)
                } catch (e: EOFException) {
                    return false
                }
                if (String(chunk, 0, 4, Charsets.ISO_8859_1) !in SOUND) return false
                val size = (0..3).fold(0L) { sum, i -> sum or ((chunk[4 + i].toLong() and 0xFF) shl (8 * i)) }
                at += CHUNK_HEADER + size + (size and 1)
            }
            true
        }
}
