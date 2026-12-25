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

import java.io.File
import javax.imageio.ImageIO
import javax.imageio.stream.ImageInputStream
import javax.imageio.stream.ImageInputStreamImpl

/**
 * Opens [source] for an ImageIO reader. A WebP gets a stream that reports no length: its reader
 * (TwelveMonkeys) refuses any image whose pixels take over 2048 times its file size, which turns
 * away a flat screenshot or pixel art saved lossless. Without a length it falls back to a fixed
 * cap, and callers check the pixel count against [ImageReencoder.maxInputPixels] before reading.
 */
internal fun openImageInput(source: File): ImageInputStream? {
    val opened = ImageIO.createImageInputStream(source) ?: return null
    return if (ImageFormatSniffer.sniff(source) is ImageFormat.WebP) UnknownLengthImageInputStream(opened) else opened
}

/**
 * Reads through [delegate] (the buffered stream ImageIO opens for a file) but reports no length.
 * Subclassing the JDK's `FileImageInputStream` instead would read the file a byte per system
 * call: minutes for a lossless WebP the buffered stream decodes in a second.
 */
private class UnknownLengthImageInputStream(
    private val delegate: ImageInputStream,
) : ImageInputStreamImpl() {
    override fun read(): Int {
        bitOffset = 0
        val b = delegate.read()
        if (b >= 0) streamPos++
        return b
    }

    override fun read(
        b: ByteArray,
        off: Int,
        len: Int,
    ): Int {
        bitOffset = 0
        val n = delegate.read(b, off, len)
        if (n > 0) streamPos += n
        return n
    }

    override fun seek(pos: Long) {
        super.seek(pos)
        delegate.seek(pos)
    }

    override fun length(): Long = -1L

    override fun close() {
        try {
            super.close()
        } finally {
            delegate.close()
        }
    }
}
