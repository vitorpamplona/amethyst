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
import okio.ByteString.Companion.toByteString

/**
 * JPEG XL's two signatures: the bare codestream (`FF 0A`) and the ISOBMFF container, whose first
 * box is `JXL `. Read without consuming [source], so the decoder that follows gets every byte.
 */
object JxlSignature {
    const val MIME_TYPE = "image/jxl"

    private val CODESTREAM = byteArrayOf(0xFF.toByte(), 0x0A).toByteString()
    private val CONTAINER =
        byteArrayOf(0x00, 0x00, 0x00, 0x0C, 0x4A, 0x58, 0x4C, 0x20, 0x0D, 0x0A, 0x87.toByte(), 0x0A).toByteString()

    fun matches(source: BufferedSource): Boolean = source.rangeEquals(0, CODESTREAM) || source.rangeEquals(0, CONTAINER)

    /**
     * Where the JPEG XL decoders run. Coil already calls a decoder off the main thread (its
     * `decoderCoroutineContext`, `Dispatchers.IO` unless a request overrides it); this pins JXL,
     * a CPU-heavy decode, to the background pool even when a request does override it.
     */
    val decodeDispatcher: CoroutineDispatcher get() = Dispatchers.Default
}
