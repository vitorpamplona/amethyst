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
package com.vitorpamplona.amethyst.service.images

import android.graphics.Bitmap
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DecodeResult
import coil3.decode.DecodeUtils
import coil3.decode.Decoder
import coil3.decode.ImageSource
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import coil3.request.allowRgb565
import coil3.request.bitmapConfig
import coil3.request.maxBitmapSize
import coil3.size.Dimension
import coil3.size.Precision
import coil3.size.Scale
import coil3.size.isOriginal
import com.awxkee.jxlcoder.JxlAnimatedImage
import com.awxkee.jxlcoder.JxlCoder
import com.awxkee.jxlcoder.JxlResizeFilter
import com.awxkee.jxlcoder.PreferredColorConfig
import com.awxkee.jxlcoder.ScaleMode
import com.vitorpamplona.amethyst.commons.service.image.ImageSignatures
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * Decodes JPEG XL through libjxl ([JxlCoder]); Android's own decoders don't read it. Picked by the
 * file's signature ([ImageSignatures.isJxl]), so a `.jxl` behind an extensionless Blossom URL decodes too.
 *
 * Not the library's own `coil` module: it decodes in whatever context Coil calls it from and its
 * animated decoder starts a thread per image that only quits on finalization. This decodes on
 * [ImageSignatures.decodeDispatcher], never the main thread. An animation (its header flag,
 * [ImageSignatures.isAnimatedJxl]) comes back as a [JxlAnimatedDrawable] that plays its frames at
 * the size decoded here, the way Coil's own decoder returns an `AnimatedImageDrawable` for a GIF.
 *
 * libjxl decodes straight to the size Coil asks for (the same math as Coil's BitmapFactory decoder,
 * never larger than the picture when inexact), applies the file's orientation and converts its
 * colours to sRGB.
 */
class JxlDecoder(
    private val source: ImageSource,
    private val options: Options,
) : Decoder {
    override suspend fun decode(): DecodeResult =
        withContext(ImageSignatures.decodeDispatcher) {
            val bytes = source.source().use { it.readByteArray() }
            val size = JxlCoder.getSize(bytes) ?: throw IllegalStateException("Not a decodable JPEG XL image")

            val (width, height) = targetSize(size.width, size.height)
            val original = width == size.width && height == size.height

            val colorConfig = colorConfig()
            val hardware = options.bitmapConfig == Bitmap.Config.HARDWARE
            val image =
                if (ImageSignatures.isAnimatedJxl(bytes)) {
                    // decodeSampled would give the animation's last frame.
                    val first =
                        JxlAnimatedImage(bytes, colorConfig, ScaleMode.FIT, JxlResizeFilter.BILINEAR).use {
                            it.getFrame(0, width, height)
                        }
                    JxlAnimatedDrawable(bytes, first.onGpu(hardware), colorConfig, hardware).asImage()
                } else {
                    JxlCoder
                        .decodeSampled(
                            byteArray = bytes,
                            width = if (original) -1 else width,
                            height = if (original) -1 else height,
                            preferredColorConfig = colorConfig,
                            scaleMode = ScaleMode.FIT,
                            jxlResizeFilter = JxlResizeFilter.BILINEAR,
                        ).onGpu(hardware)
                        .asImage()
                }
            DecodeResult(image = image, isSampled = !original)
        }

    private fun targetSize(
        srcWidth: Int,
        srcHeight: Int,
    ): Pair<Int, Int> {
        // The original size is still held to maxBitmapSize, as Coil's own decoders do: a huge file
        // opened full screen must not decode past what a bitmap can be drawn at.
        val original = options.size.isOriginal
        var multiplier =
            DecodeUtils.computeSizeMultiplier(
                srcWidth = srcWidth,
                srcHeight = srcHeight,
                dstWidth = if (original) srcWidth else options.size.width.toPx(options.scale),
                dstHeight = if (original) srcHeight else options.size.height.toPx(options.scale),
                scale = options.scale,
                maxSize = options.maxBitmapSize,
            )
        if (options.precision == Precision.INEXACT) multiplier = multiplier.coerceAtMost(1.0)
        return (multiplier * srcWidth).roundToInt().coerceAtLeast(1) to (multiplier * srcHeight).roundToInt().coerceAtLeast(1)
    }

    /**
     * Never [PreferredColorConfig.HARDWARE]: for it the library wraps a `HardwareBuffer` it never
     * closes, so each image's GPU buffer waits for the finalizer (StrictMode's
     * LeakedClosableViolation). A hardware request decodes to a regular bitmap, which [onGpu] copies.
     */
    private fun colorConfig(): PreferredColorConfig {
        val config = options.bitmapConfig
        return when {
            config == Bitmap.Config.RGBA_F16 -> PreferredColorConfig.RGBA_F16
            config == Bitmap.Config.RGB_565 && options.allowRgb565 -> PreferredColorConfig.RGB_565
            else -> PreferredColorConfig.RGBA_8888
        }
    }

    class Factory : Decoder.Factory {
        override fun create(
            result: SourceFetchResult,
            options: Options,
            imageLoader: ImageLoader,
        ): Decoder? = if (ImageSignatures.isJxl(result.source.source())) JxlDecoder(result.source, options) else null
    }
}

/**
 * This bitmap as a `HARDWARE` one when [hardware] (Coil asks for one unless the request reads
 * pixels back), copied here on the decoding thread. Drawn as a regular bitmap, its pixels would be
 * uploaded to the GPU while the main thread waits in the frame's sync with the render thread: for a
 * 640x640 animation that was a third of the main thread's time. Falls back to this bitmap, sent to
 * the GPU ahead of its first draw, when the copy fails (out of graphics memory, too big).
 */
internal fun Bitmap.onGpu(hardware: Boolean): Bitmap {
    if (hardware) {
        copy(Bitmap.Config.HARDWARE, false)?.let { onGpu ->
            recycle()
            return onGpu
        }
    }
    prepareToDraw()
    return this
}

/** An undefined side doesn't limit the size: it loses to the other side under either [Scale]. */
private fun Dimension.toPx(scale: Scale): Int =
    when (this) {
        is Dimension.Pixels -> px
        Dimension.Undefined -> if (scale == Scale.FILL) Int.MIN_VALUE else Int.MAX_VALUE
    }
