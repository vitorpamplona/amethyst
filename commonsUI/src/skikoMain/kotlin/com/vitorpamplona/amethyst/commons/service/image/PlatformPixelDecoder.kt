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
import okio.BufferedSource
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

/** A decoder the platform has: the picture upright and in sRGB, or null when it can't read [bytes]. */
fun interface PixelDecoder {
    fun decode(bytes: ByteArray): RgbaPixels?
}

/**
 * A format Skia has no codec for (JPEG XL; AVIF on desktop), through a decoder the platform has
 * ([PixelDecoder]). Picked by the file's signature, so a file behind an extensionless Blossom URL
 * decodes too. The full-size pixels are then filtered down to the size Coil asks for exactly as
 * [SkiaDownsamplingDecoder] does ([downsample]). All of it runs on [ImageSignatures.decodeDispatcher],
 * never the main thread.
 */
class PlatformPixelDecoder(
    private val source: ImageSource,
    private val options: Options,
    private val pixelDecoder: PixelDecoder,
) : Decoder {
    override suspend fun decode(): DecodeResult =
        withContext(ImageSignatures.decodeDispatcher) {
            val bytes = source.source().use { it.readByteArray() }
            val pixels = pixelDecoder.decode(bytes) ?: throw IllegalStateException("No decoder on this system could read this image")
            val alpha = if (pixels.premultiplied) ColorAlphaType.PREMUL else ColorAlphaType.UNPREMUL
            Bitmap().use { bitmap ->
                val info = ImageInfo(pixels.width, pixels.height, ColorType.RGBA_8888, alpha, ColorSpace.sRGB)
                check(bitmap.installPixels(info, pixels.rgba, pixels.width * 4)) { "Skia refused a ${pixels.width}x${pixels.height} bitmap" }
                Image.makeFromBitmap(bitmap).use { downsample(it, options) }
            }
        }

    /**
     * Takes the files [matches] accepts. [pixelDecoder] is asked for at the first of them, where Coil
     * calls factories (off the main thread), so loading a native library never runs where the loader
     * was built. Without one it declines, and the file fails as any unreadable image does.
     */
    class Factory(
        private val matches: (BufferedSource) -> Boolean,
        private val pixelDecoder: () -> PixelDecoder?,
    ) : Decoder.Factory {
        override fun create(
            result: SourceFetchResult,
            options: Options,
            imageLoader: ImageLoader,
        ): Decoder? {
            if (!matches(result.source.source())) return null
            val pixelDecoder = pixelDecoder() ?: return null
            return PlatformPixelDecoder(result.source, options, pixelDecoder)
        }
    }
}
