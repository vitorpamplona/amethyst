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

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import okio.BufferedSource
import okio.ByteString.Companion.encodeUtf8
import okio.ByteString.Companion.toByteString

/**
 * The file signatures of the formats a platform decodes outside Skia (JPEG XL everywhere; AVIF on
 * iOS and desktop). Read without consuming the source, so the decoder that follows gets every byte.
 */
object ImageSignatures {
    // JPEG XL: the bare codestream, or the ISOBMFF container whose first box is `JXL `.
    private val JXL_CODESTREAM = byteArrayOf(0xFF.toByte(), 0x0A).toByteString()
    private val JXL_CONTAINER =
        byteArrayOf(0x00, 0x00, 0x00, 0x0C, 0x4A, 0x58, 0x4C, 0x20, 0x0D, 0x0A, 0x87.toByte(), 0x0A).toByteString()

    // AVIF: an ISOBMFF `ftyp` box whose major brand is a still image, an image sequence, or the old
    // single-image brand. The same brands Android's AvifAnimatedDecoderFactory takes.
    private val FTYP = "ftyp".encodeUtf8()
    private val AVIF_BRANDS = listOf("avif".encodeUtf8(), "avis".encodeUtf8(), "avo1".encodeUtf8())

    fun isJxl(source: BufferedSource): Boolean = source.rangeEquals(0, JXL_CODESTREAM) || source.rangeEquals(0, JXL_CONTAINER)

    fun isAvif(source: BufferedSource): Boolean = source.rangeEquals(4, FTYP) && AVIF_BRANDS.any { source.rangeEquals(8, it) }

    fun isJxl(bytes: ByteArray): Boolean {
        val start = bytes.toByteString(0, minOf(bytes.size, JXL_CONTAINER.size))
        return start.startsWith(JXL_CODESTREAM) || start == JXL_CONTAINER
    }

    /**
     * Whether a JPEG XL file holds an animation, from its first [JXL_ANIMATION_HEADER_BYTES] or so
     * (its header flag, without decoding). False for a still, another format, or a file whose
     * container puts more metadata than that before the codestream.
     */
    fun isAnimatedJxl(header: ByteArray): Boolean = JxlHeader.isAnimated(header)

    /** Enough of a file for [isAnimatedJxl], room included for a container's Exif and XMP boxes. */
    const val JXL_ANIMATION_HEADER_BYTES = 16 * 1024

    /**
     * Where these platform decoders run. Coil already calls a decoder off the main thread (its
     * `decoderCoroutineContext`, `Dispatchers.IO` unless a request overrides it); this pins the
     * CPU-heavy decode to the background pool even when a request does override it.
     */
    val decodeDispatcher: CoroutineDispatcher get() = Dispatchers.Default
}
