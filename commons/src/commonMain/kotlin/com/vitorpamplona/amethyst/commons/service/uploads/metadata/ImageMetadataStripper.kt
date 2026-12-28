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

/** What became of a picture handed to [ImageMetadataStripper.strip]. */
sealed interface ImageStrip {
    /** The same picture without its metadata. */
    class Stripped(
        val bytes: ByteArray,
    ) : ImageStrip

    /** Read to its end, with nothing in it to remove. */
    data object Clean : ImageStrip

    /** Not a format this reads (JPEG has its own stripper): it may carry anything. */
    data object NotSupported : ImageStrip

    /** A PNG, WebP, GIF or HEIF file that could not be read whole: whatever it carries is still there. */
    class Failed(
        val reason: String,
    ) : ImageStrip
}

/**
 * Removes what a PNG, WebP, GIF, HEIC or AVIF says about its maker (Exif, XMP, text, times, data
 * after the picture) without decoding it: the pictures, their colour profile and their animation
 * are copied bit for bit. Pure byte work, so every platform shares it. The format is read from the
 * bytes, never from a name or type.
 */
object ImageMetadataStripper {
    /** Bytes [reads] needs from the start of a file. */
    const val HEADER_BYTES = 256

    /** Whether the file that starts with [header] is of a format [strip] cleans. */
    fun reads(header: ByteArray): Boolean = stripperOf(header) != null

    fun strip(bytes: ByteArray): ImageStrip {
        val stripper = stripperOf(bytes) ?: return ImageStrip.NotSupported
        return try {
            val clean = stripper(bytes)
            if (clean.contentEquals(bytes)) ImageStrip.Clean else ImageStrip.Stripped(clean)
        } catch (e: MalformedImageException) {
            ImageStrip.Failed(e.message)
        }
    }

    private fun stripperOf(b: ByteArray): ((ByteArray) -> ByteArray)? =
        when {
            PngMetadata.matches(b) -> PngMetadata::strip
            WebpMetadata.matches(b) -> WebpMetadata::strip
            GifMetadata.matches(b) -> GifMetadata::strip
            HeifMetadata.matches(b) -> HeifMetadata::strip
            else -> null
        }
}

/** A picture whose structure doesn't hold together, or uses something these readers don't know. */
internal class MalformedImageException(
    override val message: String,
) : Exception(message)

internal fun malformed(reason: String): Nothing = throw MalformedImageException(reason)

/** Bounds-checked big- and little-endian reads: past the end is a [MalformedImageException], never a crash. */
internal class ByteReader(
    val bytes: ByteArray,
) {
    val size get() = bytes.size

    private fun need(
        at: Int,
        count: Int,
    ) {
        if (at < 0 || count < 0 || at > bytes.size - count) malformed("cut short")
    }

    fun u8(at: Int): Int {
        need(at, 1)
        return bytes[at].toInt() and 0xFF
    }

    fun u16be(at: Int): Int = (u8(at) shl 8) or u8(at + 1)

    fun u16le(at: Int): Int = u8(at) or (u8(at + 1) shl 8)

    fun u32be(at: Int): Long = (u16be(at).toLong() shl 16) or u16be(at + 2).toLong()

    fun u32le(at: Int): Long = u16le(at).toLong() or (u16le(at + 2).toLong() shl 16)

    fun u64be(at: Int): Long = (u32be(at) shl 32) or u32be(at + 4)

    /** Four characters, one per byte. */
    fun fourCc(at: Int): String {
        need(at, 4)
        return CharArray(4) { (bytes[at + it].toInt() and 0xFF).toChar() }.concatToString()
    }

    fun matches(
        at: Int,
        text: String,
    ): Boolean = at >= 0 && at <= bytes.size - text.length && text.indices.all { bytes[at + it] == text[it].code.toByte() }
}

/** Collects the pieces of the source worth keeping. */
internal class ByteCollector(
    capacity: Int,
) {
    private var buffer = ByteArray(capacity)
    var size = 0
        private set

    fun write(
        source: ByteArray,
        from: Int = 0,
        to: Int = source.size,
    ) {
        val count = to - from
        if (size + count > buffer.size) buffer = buffer.copyOf(maxOf(buffer.size * 2, size + count))
        source.copyInto(buffer, size, from, to)
        size += count
    }

    fun toByteArray(): ByteArray = if (size == buffer.size) buffer else buffer.copyOf(size)
}
