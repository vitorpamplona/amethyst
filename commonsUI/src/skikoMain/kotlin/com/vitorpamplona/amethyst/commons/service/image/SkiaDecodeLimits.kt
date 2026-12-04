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

import org.jetbrains.skia.Codec
import org.jetbrains.skia.Data
import org.jetbrains.skia.impl.use

/**
 * An image whose header declares more pixels than its decoder allows. Thrown before anything is
 * allocated: a 36-byte WebP can declare 16383 x 16383 pixels, a gigabyte of bitmap, and an 85-byte
 * GIF 30000 x 30000.
 */
class ImageTooLargeException(
    val width: Int,
    val height: Int,
    val maxPixels: Long,
) : IllegalArgumentException("Image of $width x $height is over $maxPixels pixels")

/** A still decoded at full size: more than any phone camera takes, a 200 MB bitmap at most. */
const val MAX_DECODE_PIXELS = 50_000_000L

/**
 * An animation holds about three canvases at once (the first frame and the player's two buffers),
 * so it gets a smaller ceiling: 4096 x 4096, far past any GIF a feed shows.
 */
const val MAX_ANIMATION_PIXELS = 4096L * 4096L

/** Refuses a [width] x [height] picture over [maxPixels] (or with a side that isn't positive). */
fun checkDecodable(
    width: Int,
    height: Int,
    maxPixels: Long = MAX_DECODE_PIXELS,
) {
    if (width <= 0 || height <= 0 || width.toLong() * height.toLong() > maxPixels) throw ImageTooLargeException(width, height, maxPixels)
}

/**
 * Reads only the header of [bytes] (Skia's [Codec]) and refuses a picture over [maxPixels]. A
 * file Skia can't read a header from passes: its decode fails on its own, without allocating.
 */
fun checkEncodedSize(
    bytes: ByteArray,
    maxPixels: Long = MAX_DECODE_PIXELS,
) {
    val size =
        try {
            Data.makeFromBytes(bytes).use { data -> Codec.makeFromData(data).use { it.width to it.height } }
        } catch (e: IllegalArgumentException) {
            null
        }
    size?.let { (width, height) -> checkDecodable(width, height, maxPixels) }
}
