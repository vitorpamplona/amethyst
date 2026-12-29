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
package com.vitorpamplona.amethyst.commons.video.hls

import kotlin.math.ceil

/** How much of the view a rendition must fill to count as filling it: media3's own tolerance. */
private const val FRACTION_THAT_FILLS = 0.98

/** What [bestHlsRenditionFor] answers when nothing should be held back. */
const val NO_HLS_RENDITION_CAP = -1

/**
 * The best of the stream's renditions, [sizes] as width to height from the lowest to the highest,
 * that is worth loading into a view of [viewWidth] x [viewHeight] pixels: the smallest that fills
 * it, by the rule of media3's track selector, which Android's player follows. [NO_HLS_RENDITION_CAP]
 * when none fills the view, or it is not laid out yet.
 */
fun bestHlsRenditionFor(
    viewWidth: Int,
    viewHeight: Int,
    sizes: List<Pair<Int, Int>>,
): Int {
    if (viewWidth <= 0 || viewHeight <= 0) return NO_HLS_RENDITION_CAP
    val enough =
        sizes
            .filter { (width, height) -> fills(width, height, viewWidth, viewHeight) }
            .minOfOrNull { it.pixels() } ?: return NO_HLS_RENDITION_CAP
    return sizes.indexOfLast { it.pixels() in 1..enough }
}

private fun Pair<Int, Int>.pixels() = first.toLong() * second

private fun fills(
    width: Int,
    height: Int,
    viewWidth: Int,
    viewHeight: Int,
): Boolean {
    if (width <= 0 || height <= 0) return false
    // The view may turn, so a landscape picture is measured against its long side, as on Android.
    val turned = (width > height) != (viewWidth > viewHeight)
    val boxWidth = if (turned) viewHeight else viewWidth
    val boxHeight = if (turned) viewWidth else viewHeight
    val byWidth = width.toLong() * boxHeight >= height.toLong() * boxWidth
    val shownWidth = if (byWidth) boxWidth else ceil(boxHeight.toDouble() * width / height).toInt()
    val shownHeight = if (byWidth) ceil(boxWidth.toDouble() * height / width).toInt() else boxHeight
    return width >= (shownWidth * FRACTION_THAT_FILLS).toInt() && height >= (shownHeight * FRACTION_THAT_FILLS).toInt()
}
