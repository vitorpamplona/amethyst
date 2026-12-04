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
package com.vitorpamplona.amethyst.commons.ui.components

import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import com.vitorpamplona.amethyst.commons.model.MediaAspectRatio

/**
 * [aspectRatio] for media: [ratio] goes through [MediaAspectRatio.of] first, so a ratio a stranger
 * declared or a picture reported can neither throw (`0f`, `NaN`) nor make a slot too tall for a
 * layout constraint to hold. Use it wherever the ratio comes from the media rather than the design.
 */
fun Modifier.mediaAspectRatio(
    ratio: Float,
    matchHeightConstraintsFirst: Boolean = false,
): Modifier = aspectRatio(MediaAspectRatio.of(ratio) ?: 1f, matchHeightConstraintsFirst)

/**
 * Holds media of no known shape to at most [MediaAspectRatio.MIN] wide for its height, and clips
 * it there. A slot that fills the width and takes its height from the picture inside (a decoded
 * `1x1000` PNG with no `dim`) would otherwise grow a thousand widths tall, past what a layout
 * constraint can hold, before the picture's size ever reaches the ratio cache.
 */
fun Modifier.capMediaHeight(): Modifier =
    layout { measurable, constraints ->
        val capped =
            if (constraints.hasBoundedWidth) {
                val tallest = (constraints.maxWidth / MediaAspectRatio.MIN).toInt().coerceAtLeast(constraints.minHeight)
                if (tallest < constraints.maxHeight) constraints.copy(maxHeight = tallest) else constraints
            } else {
                constraints
            }
        val placeable = measurable.measure(capped)
        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }.clipToBounds()
