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
package com.vitorpamplona.amethyst.commons.model

import com.vitorpamplona.quartz.nip94FileMetadata.tags.DimensionTag

/**
 * The shape a media slot in a feed may take, whatever shape the media claims.
 *
 * A ratio comes from strangers: an imeta `dim`, or the size of a picture they host. A slot that
 * fills the width at `1x1000` is a thousand widths tall, past the height a layout constraint can
 * hold, and laying it out throws and takes the feed down with it. A `1000x1` one is a line nobody
 * can see. So every ratio that sizes media goes through [of]: it drops ratios that are not finite
 * and positive (`Modifier.aspectRatio` throws on `0f` and `NaN`) and clamps the rest to
 * [[MIN], [MAX]].
 *
 * One to three each way keeps real media as it is (a phone screenshot is about 1:2.2, a panorama
 * about 3:1) and puts a slot at most three widths tall, a few thousand pixels even on a wide
 * window. Media past the clamp is letterboxed or cropped in its slot, and shown whole in the
 * viewer.
 */
object MediaAspectRatio {
    /** The tallest slot: three times as tall as it is wide. */
    const val MIN = 1f / 3f

    /** The widest slot: three times as wide as it is tall. */
    const val MAX = 3f

    /** [ratio] (width over height) clamped to [[MIN], [MAX]], or null when it is not a usable ratio. */
    fun of(ratio: Float?): Float? = if (ratio != null && ratio > 0f && ratio.isFinite()) ratio.coerceIn(MIN, MAX) else null

    /** The ratio of a [width] by [height] picture, clamped, or null when either side is not positive. */
    fun of(
        width: Int,
        height: Int,
    ): Float? = if (width > 0 && height > 0) of(width.toFloat() / height.toFloat()) else null
}

/** The ratio to size media with from an imeta `dim`: [DimensionTag.aspectRatioOrNull], clamped by [MediaAspectRatio]. */
fun DimensionTag.mediaRatioOrNull(): Float? = MediaAspectRatio.of(aspectRatioOrNull())
