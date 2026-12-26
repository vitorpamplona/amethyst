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

import com.vitorpamplona.amethyst.commons.blurhash.PlatformImage
import com.vitorpamplona.amethyst.commons.blurhash.toBlurhash
import com.vitorpamplona.amethyst.commons.thumbhash.toThumbhash
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Color
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorSpace
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Still pictures through Skia, for a platform with no codec of its own to reach (the web). */
object SkiaImageTranscoder : StillImageTranscoder {
    // Skia writes back what it reads of these. A WebP may be animated, so it goes up as it is.
    override fun reencodes(mimeType: String?): Boolean =
        when (mimeType?.lowercase()) {
            "image/jpeg", "image/jpg", "image/png", "image/bmp" -> true
            else -> false
        }

    override fun reencode(
        bytes: ByteArray,
        mimeType: String?,
        maxDimension: Int?,
        jpegQuality: Int,
    ): TranscodedImage? =
        decoding(bytes) { image ->
            val factor = maxDimension?.let { min(1.0, it.toDouble() / max(image.width, image.height)) } ?: 1.0
            write(image, wholeOf(image), factor, mimeType, jpegQuality)
        }

    override fun crop(
        bytes: ByteArray,
        mimeType: String?,
        crop: ImageCrop,
        jpegQuality: Int,
        maxPixels: Long,
    ): TranscodedImage? =
        decoding(bytes) { image ->
            val (x, y, w, h) = crop.pixels(image.width, image.height)
            val factor = min(1.0, sqrt(maxPixels.toDouble() / (w.toLong() * h)))
            write(image, Rect.makeXYWH(x.toFloat(), y.toFloat(), w.toFloat(), h.toFloat()), factor, mimeType, jpegQuality)
        }

    override fun describe(
        bytes: ByteArray,
        mimeType: String,
    ): TranscodedImage? = decoding(bytes) { image -> TranscodedImage(bytes, mimeType, image.width, image.height, blurhash(image), thumbhash(image)) }

    // Image.makeFromEncoded turns the picture upright, and throws on what it can't read.
    private fun decoding(
        bytes: ByteArray,
        block: (Image) -> TranscodedImage?,
    ): TranscodedImage? {
        val image = runCatching { Image.makeFromEncoded(bytes) }.getOrNull() ?: return null
        return try {
            if (image.width <= 0 || image.height <= 0) null else block(image)
        } finally {
            image.close()
        }
    }

    private fun wholeOf(image: Image) = Rect.makeWH(image.width.toFloat(), image.height.toFloat())

    private fun write(
        image: Image,
        part: Rect,
        factor: Double,
        mimeType: String?,
        jpegQuality: Int,
    ): TranscodedImage? {
        val png = mimeType.equals("image/png", ignoreCase = true)
        // A JPEG has no transparency: what shows through is white, not black.
        val drawn = draw(image, part, factor, background = if (png) Color.TRANSPARENT else Color.WHITE)
        return try {
            val data = drawn.encodeToData(if (png) EncodedImageFormat.PNG else EncodedImageFormat.JPEG, jpegQuality) ?: return null
            TranscodedImage(data.bytes, if (png) "image/png" else "image/jpeg", drawn.width, drawn.height, blurhash(drawn), thumbhash(drawn))
        } finally {
            drawn.close()
        }
    }

    /** [part] of [image] scaled by [factor], filtered through mipmaps. The caller closes it. */
    private fun draw(
        image: Image,
        part: Rect,
        factor: Double,
        background: Int,
    ): Image {
        val width = max(1, (part.width * factor).roundToInt())
        val height = max(1, (part.height * factor).roundToInt())
        // With a colour space, so a wide-gamut photo is converted to it: the profile isn't written.
        val surface = Surface.makeRaster(ImageInfo(width, height, ColorType.N32, ColorAlphaType.PREMUL, ColorSpace.sRGB))
        return try {
            surface.canvas.clear(background)
            surface.canvas.drawImageRect(image, part, Rect.makeWH(width.toFloat(), height.toFloat()), FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR), null, true)
            surface.makeImageSnapshot()
        } finally {
            surface.close()
        }
    }

    private fun blurhash(image: Image): String? = runCatching { smallPixels(image).toBlurhash() }.getOrNull()

    private fun thumbhash(image: Image): String? = runCatching { smallPixels(image).toThumbhash() }.getOrNull()

    /** The picture at most 100 pixels on its longer edge, as ARGB pixels for the hash encoders. */
    private fun smallPixels(image: Image): PlatformImage {
        val small = draw(image, wholeOf(image), min(1.0, HASH_EDGE.toDouble() / max(image.width, image.height)), Color.TRANSPARENT)
        val bitmap = Bitmap.makeFromImage(small)
        try {
            val width = small.width
            return PlatformImage.create(IntArray(width * small.height) { bitmap.getColor(it % width, it / width) }, width, small.height)
        } finally {
            bitmap.close()
            small.close()
        }
    }

    private const val HASH_EDGE = 100
}
