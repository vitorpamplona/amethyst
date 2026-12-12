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

import coil3.ImageLoader
import coil3.decode.DecodeResult
import coil3.decode.Decoder
import coil3.decode.ImageSource
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import kotlinx.coroutines.withContext
import okio.use
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorSpace
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.impl.use

/** A decoded picture: [width] x [height], four bytes a pixel in R, G, B, A order, sRGB. */
class RgbaPixels(
    val width: Int,
    val height: Int,
    val rgba: ByteArray,
    val premultiplied: Boolean,
) {
    init {
        require(width > 0 && height > 0 && rgba.size >= width * height * 4) { "${rgba.size} bytes for ${width}x$height pixels" }
    }
}

/** A platform's own JPEG XL decoder: the picture upright and in sRGB, or null when it can't read [bytes]. */
fun interface JxlPixelDecoder {
    fun decode(bytes: ByteArray): RgbaPixels?
}

/**
 * JPEG XL through a decoder the platform has ([JxlPixelDecoder]), since Skia has no JPEG XL codec.
 * Picked by the file's signature ([JxlSignature]), so a `.jxl` behind an extensionless Blossom URL
 * decodes too. The full-size pixels are then filtered down to the size Coil asks for exactly as
 * [SkiaDownsamplingDecoder] does ([downsample]). All of it runs on [JxlSignature.decodeDispatcher],
 * never the main thread.
 */
class PlatformJxlDecoder(
    private val source: ImageSource,
    private val options: Options,
    private val pixelDecoder: JxlPixelDecoder,
) : Decoder {
    override suspend fun decode(): DecodeResult =
        withContext(JxlSignature.decodeDispatcher) {
            val bytes = source.source().use { it.readByteArray() }
            val pixels = pixelDecoder.decode(bytes) ?: throw IllegalStateException("No decoder on this system could read this JPEG XL image")
            val alpha = if (pixels.premultiplied) ColorAlphaType.PREMUL else ColorAlphaType.UNPREMUL
            Bitmap().use { bitmap ->
                val info = ImageInfo(pixels.width, pixels.height, ColorType.RGBA_8888, alpha, ColorSpace.sRGB)
                check(bitmap.installPixels(info, pixels.rgba, pixels.width * 4)) { "Skia refused a ${pixels.width}x${pixels.height} bitmap" }
                Image.makeFromBitmap(bitmap).use { downsample(it, options) }
            }
        }

    /**
     * [pixelDecoder] is asked for at the first file, where Coil calls factories (off the main
     * thread), so loading a native library never runs where the loader was built. Without one it
     * declines every file, which then fails as any unreadable image does.
     */
    class Factory(
        private val pixelDecoder: () -> JxlPixelDecoder?,
    ) : Decoder.Factory {
        override fun create(
            result: SourceFetchResult,
            options: Options,
            imageLoader: ImageLoader,
        ): Decoder? {
            if (!JxlSignature.matches(result.source.source())) return null
            val pixelDecoder = pixelDecoder() ?: return null
            return PlatformJxlDecoder(result.source, options, pixelDecoder)
        }
    }
}
