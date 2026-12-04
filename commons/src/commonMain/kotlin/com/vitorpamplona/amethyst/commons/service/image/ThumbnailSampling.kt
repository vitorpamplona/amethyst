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

/**
 * The power-of-two sample size to decode a [width] x [height] picture at for a [targetSize]
 * square thumbnail (center-cropped): the largest that keeps the shorter side at least
 * [targetSize], then larger still until the decode holds no more than [maxPixels].
 *
 * The shorter side alone isn't enough: a 100 x 1,000,000 picture has a short side under any
 * target, so it would decode at full size, 400 MB of bitmap for one avatar.
 */
fun thumbnailSampleSize(
    width: Int,
    height: Int,
    targetSize: Int,
    maxPixels: Long = MAX_THUMBNAIL_DECODE_PIXELS,
): Int {
    if (width <= 0 || height <= 0) return 1
    var sample = 1
    while (width / (sample * 2) >= targetSize && height / (sample * 2) >= targetSize) sample *= 2
    while ((width.toLong() / sample) * (height.toLong() / sample) > maxPixels && sample < MAX_SAMPLE) sample *= 2
    return sample
}

/** 2048 x 2048: a thumbnail never needs more pixels than this decoded. */
const val MAX_THUMBNAIL_DECODE_PIXELS = 2048L * 2048L

private const val MAX_SAMPLE = 1 shl 20
