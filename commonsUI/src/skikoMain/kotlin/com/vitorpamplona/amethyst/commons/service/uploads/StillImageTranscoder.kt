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

/** A picture as it will be sent, with what an `imeta` tag says about it. */
class TranscodedImage(
    val bytes: ByteArray,
    val mimeType: String,
    val width: Int,
    val height: Int,
    val blurhash: String?,
    val thumbhash: String?,
)

/**
 * The platform's still-picture codec for [StillImageMediaUploader]. Decoding applies the camera's
 * orientation, and what is written holds pixels only: no location, no camera metadata.
 */
interface StillImageTranscoder {
    /** Whether this decodes [mimeType] and writes it again without losing what it is (an animation, a vector). */
    fun reencodes(mimeType: String?): Boolean

    /**
     * [bytes] scaled so the longer edge is at most [maxDimension] (never upscaled; null keeps the
     * size) and written again: a PNG stays a PNG, anything else becomes a JPEG at [jpegQuality]
     * (0..100). Null when it can't be decoded.
     */
    fun reencode(
        bytes: ByteArray,
        mimeType: String?,
        maxDimension: Int?,
        jpegQuality: Int,
    ): TranscodedImage?

    /**
     * The [crop] of [bytes], in fractions of the picture as shown, written again like [reencode].
     * Kept at full resolution unless the part kept is over [maxPixels]. Null when it can't be decoded.
     */
    fun crop(
        bytes: ByteArray,
        mimeType: String?,
        crop: ImageCrop,
        jpegQuality: Int,
        maxPixels: Long,
    ): TranscodedImage?

    /** [bytes] as they are, with their size and preview hashes; null when they can't be decoded. */
    fun describe(
        bytes: ByteArray,
        mimeType: String,
    ): TranscodedImage?
}
