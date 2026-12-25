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
package com.vitorpamplona.amethyst.desktop.service.images

import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.vitorpamplona.amethyst.commons.service.image.PixelDecoder
import com.vitorpamplona.amethyst.commons.service.image.RgbaPixels

/**
 * What Skia here can't decode, JPEG XL and AVIF, through macOS's ImageIO: JPEG XL from macOS 14 on,
 * AVIF from macOS 13. Where ImageIO can't read a file [decode] says null, so the next decoder can
 * try. An animated file gives its first frame.
 *
 * ImageIO turns the picture upright from its orientation; CoreGraphics draws it at full size into
 * premultiplied sRGB RGBA, converting from whatever colour space the file is in. A picture past
 * [MAX_PIXELS], read from its header before anything decodes, is refused.
 */
internal class MacImageIoDecoder private constructor(
    private val cf: CoreFoundation,
    private val cg: CoreGraphics,
    private val io: ImageIO,
    private val thumbnailFromImageAlways: Pointer,
    private val thumbnailWithTransform: Pointer,
    private val booleanTrue: Pointer,
    private val dictionaryKeyCallBacks: Pointer,
    private val dictionaryValueCallBacks: Pointer,
    private val srgbName: Pointer,
    private val pixelWidthKey: Pointer,
    private val pixelHeightKey: Pointer,
) : PixelDecoder {
    override fun decode(bytes: ByteArray): RgbaPixels? {
        if (bytes.isEmpty()) return null
        val image = decodeUpright(bytes) ?: return null
        try {
            val width = cg.CGImageGetWidth(image).toInt()
            val height = cg.CGImageGetHeight(image).toInt()
            if (width <= 0 || height <= 0) return null
            return RgbaPixels(width, height, draw(image, width, height), premultiplied = true)
        } finally {
            cg.CGImageRelease(image)
        }
    }

    /** The first frame, full size, with the file's orientation applied. The caller releases it. */
    private fun decodeUpright(bytes: ByteArray): Pointer? {
        val data = cf.CFDataCreate(null, bytes, bytes.size.toLong()) ?: return null
        val source = io.CGImageSourceCreateWithData(data, null)
        cf.CFRelease(data)
        source ?: return null
        if (!fitsInMemory(source)) {
            cf.CFRelease(source)
            return null
        }
        // A "thumbnail" with no size limit is the whole picture: the one ImageIO call that applies
        // the orientation for us.
        val options = cf.CFDictionaryCreateMutable(null, 2, dictionaryKeyCallBacks, dictionaryValueCallBacks)
        cf.CFDictionarySetValue(options, thumbnailFromImageAlways, booleanTrue)
        cf.CFDictionarySetValue(options, thumbnailWithTransform, booleanTrue)
        val image = io.CGImageSourceCreateThumbnailAtIndex(source, 0, options)
        cf.CFRelease(options)
        cf.CFRelease(source)
        return image
    }

    /** Whether the header's size is under [MAX_PIXELS]; false when it has none. */
    private fun fitsInMemory(source: Pointer): Boolean {
        val properties = io.CGImageSourceCopyPropertiesAtIndex(source, 0, null) ?: return false
        try {
            val width = number(properties, pixelWidthKey) ?: return false
            val height = number(properties, pixelHeightKey) ?: return false
            return width > 0 && height > 0 && width * height <= MAX_PIXELS
        } finally {
            cf.CFRelease(properties)
        }
    }

    private fun number(
        dictionary: Pointer,
        key: Pointer,
    ): Long? {
        val value = cf.CFDictionaryGetValue(dictionary, key) ?: return null
        Memory(8).use { out ->
            return if (cf.CFNumberGetValue(value, K_CF_NUMBER_SINT64_TYPE, out) != 0.toByte()) out.getLong(0) else null
        }
    }

    private fun draw(
        image: Pointer,
        width: Int,
        height: Int,
    ): ByteArray {
        val rowBytes = width * 4L
        val pixels = Memory(rowBytes * height)
        try {
            drawInto(pixels, image, width, height, rowBytes)
            return pixels.getByteArray(0, (rowBytes * height).toInt())
        } finally {
            pixels.close()
        }
    }

    private fun drawInto(
        pixels: Memory,
        image: Pointer,
        width: Int,
        height: Int,
        rowBytes: Long,
    ) {
        val space = cg.CGColorSpaceCreateWithName(srgbName) ?: error("No sRGB colour space")
        try {
            val context =
                cg.CGBitmapContextCreate(pixels, width.toLong(), height.toLong(), 8, rowBytes, space, K_CG_IMAGE_ALPHA_PREMULTIPLIED_LAST)
                    ?: error("No bitmap context for a ${width}x$height image")
            try {
                cg.CGContextDrawImage(context, CGRect(width.toDouble(), height.toDouble()), image)
            } finally {
                cg.CGContextRelease(context)
            }
        } finally {
            cg.CGColorSpaceRelease(space)
        }
    }

    // The C symbols' own names.
    @Suppress("FunctionName")
    private interface CoreFoundation : Library {
        fun CFDataCreate(
            allocator: Pointer?,
            bytes: ByteArray,
            length: Long,
        ): Pointer?

        fun CFDictionaryCreateMutable(
            allocator: Pointer?,
            capacity: Long,
            keyCallBacks: Pointer,
            valueCallBacks: Pointer,
        ): Pointer

        fun CFDictionarySetValue(
            dictionary: Pointer,
            key: Pointer,
            value: Pointer,
        )

        fun CFRelease(ref: Pointer)

        fun CFDictionaryGetValue(
            dictionary: Pointer,
            key: Pointer,
        ): Pointer?

        fun CFNumberGetValue(
            number: Pointer,
            type: Long,
            value: Pointer,
        ): Byte // Boolean, one byte: read as Kotlin's Boolean the other three would be garbage
    }

    @Suppress("FunctionName")
    private interface CoreGraphics : Library {
        fun CGImageGetWidth(image: Pointer): Long

        fun CGImageGetHeight(image: Pointer): Long

        fun CGImageRelease(image: Pointer)

        fun CGColorSpaceCreateWithName(name: Pointer): Pointer?

        fun CGColorSpaceRelease(space: Pointer)

        fun CGBitmapContextCreate(
            data: Pointer,
            width: Long,
            height: Long,
            bitsPerComponent: Long,
            bytesPerRow: Long,
            space: Pointer,
            bitmapInfo: Int,
        ): Pointer?

        fun CGContextDrawImage(
            context: Pointer,
            rect: CGRect,
            image: Pointer,
        )

        fun CGContextRelease(context: Pointer)
    }

    @Suppress("FunctionName")
    private interface ImageIO : Library {
        fun CGImageSourceCreateWithData(
            data: Pointer,
            options: Pointer?,
        ): Pointer?

        fun CGImageSourceCreateThumbnailAtIndex(
            source: Pointer,
            index: Long,
            options: Pointer,
        ): Pointer?

        fun CGImageSourceCopyPropertiesAtIndex(
            source: Pointer,
            index: Long,
            options: Pointer?,
        ): Pointer?
    }

    /** CoreGraphics' CGRect, passed by value: origin at zero. */
    @Structure.FieldOrder("x", "y", "width", "height")
    class CGRect(
        @JvmField var width: Double = 0.0,
        @JvmField var height: Double = 0.0,
    ) : Structure(),
        Structure.ByValue {
        @JvmField var x: Double = 0.0

        @JvmField var y: Double = 0.0
    }

    companion object {
        private const val K_CG_IMAGE_ALPHA_PREMULTIPLIED_LAST = 1
        private const val K_CF_NUMBER_SINT64_TYPE = 4L

        // 64 MP, 256 MB of pixels: what libjxl's decoder takes too.
        private const val MAX_PIXELS = 1L shl 26

        /** Throws where these frameworks don't load (not macOS). */
        fun load(): MacImageIoDecoder {
            val coreFoundation = NativeLibrary.getInstance("CoreFoundation")
            val coreGraphics = NativeLibrary.getInstance("CoreGraphics")
            val imageIo = NativeLibrary.getInstance("ImageIO")

            // A framework's exported CFStringRef/CFBooleanRef constants: the pointer each global holds.
            fun constant(
                library: NativeLibrary,
                name: String,
            ) = library.getGlobalVariableAddress(name).getPointer(0)
            return MacImageIoDecoder(
                cf = Native.load("CoreFoundation", CoreFoundation::class.java),
                cg = Native.load("CoreGraphics", CoreGraphics::class.java),
                io = Native.load("ImageIO", ImageIO::class.java),
                thumbnailFromImageAlways = constant(imageIo, "kCGImageSourceCreateThumbnailFromImageAlways"),
                thumbnailWithTransform = constant(imageIo, "kCGImageSourceCreateThumbnailWithTransform"),
                booleanTrue = constant(coreFoundation, "kCFBooleanTrue"),
                // These two are structs: their own address is what CFDictionaryCreateMutable takes.
                dictionaryKeyCallBacks = coreFoundation.getGlobalVariableAddress("kCFTypeDictionaryKeyCallBacks"),
                dictionaryValueCallBacks = coreFoundation.getGlobalVariableAddress("kCFTypeDictionaryValueCallBacks"),
                srgbName = constant(coreGraphics, "kCGColorSpaceSRGB"),
                pixelWidthKey = constant(imageIo, "kCGImagePropertyPixelWidth"),
                pixelHeightKey = constant(imageIo, "kCGImagePropertyPixelHeight"),
            )
        }
    }
}
