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
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.withContext
import okio.use
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorSpace
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
import platform.CoreFoundation.CFDataCreate
import platform.CoreFoundation.CFDictionaryCreateMutable
import platform.CoreFoundation.CFDictionarySetValue
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.kCFBooleanTrue
import platform.CoreFoundation.kCFTypeDictionaryKeyCallBacks
import platform.CoreFoundation.kCFTypeDictionaryValueCallBacks
import platform.CoreGraphics.CGBitmapContextCreate
import platform.CoreGraphics.CGColorSpaceCreateWithName
import platform.CoreGraphics.CGColorSpaceRelease
import platform.CoreGraphics.CGContextDrawImage
import platform.CoreGraphics.CGContextRelease
import platform.CoreGraphics.CGContextSetInterpolationQuality
import platform.CoreGraphics.CGImageAlphaInfo
import platform.CoreGraphics.CGImageGetHeight
import platform.CoreGraphics.CGImageGetWidth
import platform.CoreGraphics.CGImageRef
import platform.CoreGraphics.CGImageRelease
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.kCGColorSpaceSRGB
import platform.CoreGraphics.kCGInterpolationHigh
import platform.ImageIO.CGImageSourceCreateThumbnailAtIndex
import platform.ImageIO.CGImageSourceCreateWithData
import platform.ImageIO.kCGImageSourceCreateThumbnailFromImageAlways
import platform.ImageIO.kCGImageSourceCreateThumbnailWithTransform

/**
 * Decodes what Skia here can't, JPEG XL and AVIF, through Apple's ImageIO: JPEG XL from iOS 17 on,
 * AVIF from iOS 16. Picked by the file's signature ([ImageSignatures]), so a file behind an
 * extensionless Blossom URL decodes too. Where ImageIO can't read it, it returns nothing and the
 * load fails as any undecodable image does. An animated AVIF or JPEG XL shows its first frame.
 *
 * ImageIO turns the picture upright from its orientation; CoreGraphics then draws it, filtered and
 * converted to sRGB, at the size Coil asks for ([decodedSize], as [SkiaDownsamplingDecoder] picks
 * it). All of it runs on [ImageSignatures.decodeDispatcher], never the main thread.
 */
@OptIn(ExperimentalForeignApi::class)
class ImageIoDecoder(
    private val source: ImageSource,
    private val options: Options,
) : Decoder {
    override suspend fun decode(): DecodeResult =
        withContext(ImageSignatures.decodeDispatcher) {
            val bytes = source.source().use { it.readByteArray() }
            val image = decodeUpright(bytes) ?: throw IllegalStateException("ImageIO could not decode this image")
            try {
                val srcWidth = CGImageGetWidth(image).toInt()
                val srcHeight = CGImageGetHeight(image).toInt()
                val (width, height) = decodedSize(srcWidth, srcHeight, options)
                DecodeResult(
                    image = PixelExactImage(draw(image, width, height)),
                    isSampled = width < srcWidth || height < srcHeight,
                )
            } finally {
                CGImageRelease(image)
            }
        }

    /** The first frame, full size, with the file's orientation applied. The caller releases it. */
    private fun decodeUpright(bytes: ByteArray): CGImageRef? {
        if (bytes.isEmpty()) return null
        val data = bytes.usePinned { CFDataCreate(null, it.addressOf(0).reinterpret(), bytes.size.toLong()) } ?: return null
        val imageSource = CGImageSourceCreateWithData(data, null)
        CFRelease(data)
        imageSource ?: return null

        val decodeOptions = CFDictionaryCreateMutable(null, 2, kCFTypeDictionaryKeyCallBacks.ptr, kCFTypeDictionaryValueCallBacks.ptr)
        // A "thumbnail" with no size limit is the whole picture: the one ImageIO call that applies
        // the orientation for us.
        CFDictionarySetValue(decodeOptions, kCGImageSourceCreateThumbnailFromImageAlways, kCFBooleanTrue)
        CFDictionarySetValue(decodeOptions, kCGImageSourceCreateThumbnailWithTransform, kCFBooleanTrue)
        val image = CGImageSourceCreateThumbnailAtIndex(imageSource, 0u, decodeOptions)
        CFRelease(decodeOptions)
        CFRelease(imageSource)
        return image
    }

    /** [image] drawn into a [width] x [height] sRGB bitmap, premultiplied RGBA as Skia reads it. */
    private fun draw(
        image: CGImageRef,
        width: Int,
        height: Int,
    ): Bitmap {
        val rowBytes = width * 4
        val pixels = ByteArray(rowBytes * height)
        val space = CGColorSpaceCreateWithName(kCGColorSpaceSRGB)
        pixels.usePinned { pinned ->
            val context =
                CGBitmapContextCreate(
                    pinned.addressOf(0),
                    width.toULong(),
                    height.toULong(),
                    8u,
                    rowBytes.toULong(),
                    space,
                    CGImageAlphaInfo.kCGImageAlphaPremultipliedLast.value,
                )
            try {
                checkNotNull(context) { "No bitmap context for a ${width}x$height image" }
                CGContextSetInterpolationQuality(context, kCGInterpolationHigh)
                CGContextDrawImage(context, CGRectMake(0.0, 0.0, width.toDouble(), height.toDouble()), image)
            } finally {
                CGContextRelease(context)
            }
        }
        CGColorSpaceRelease(space)

        val bitmap = Bitmap()
        val info = ImageInfo(width, height, ColorType.RGBA_8888, ColorAlphaType.PREMUL, ColorSpace.sRGB)
        check(bitmap.installPixels(info, pixels, rowBytes)) { "Skia refused a ${width}x$height bitmap" }
        bitmap.setImmutable()
        return bitmap
    }

    /** JPEG XL and AVIF, the formats Skia here has no codec for. */
    class Factory : Decoder.Factory {
        override fun create(
            result: SourceFetchResult,
            options: Options,
            imageLoader: ImageLoader,
        ): Decoder? {
            val source = result.source.source()
            return if (ImageSignatures.isJxl(source) || ImageSignatures.isAvif(source)) ImageIoDecoder(result.source, options) else null
        }
    }
}
