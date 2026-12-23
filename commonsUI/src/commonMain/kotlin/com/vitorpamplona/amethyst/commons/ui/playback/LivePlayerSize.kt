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
package com.vitorpamplona.amethyst.commons.ui.playback

import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** The narrowest a live stream's player gets: its five top buttons, 50 dp each with 10 dp gaps, and their padding. */
val MIN_LIVE_PLAYER_WIDTH = 300.dp

/**
 * Sizes a live stream's player by its picture's [ratio]: the full width, unless that is taller than
 * the stream header allows. Then it takes the full height and the width its shape needs, but never
 * less than [MIN_LIVE_PLAYER_WIDTH], with the picture in the middle.
 *
 * `fillMaxWidth().aspectRatio(ratio)` can't do this: a fixed width leaves no size that fits the
 * capped height, and `aspectRatio` then ignores the cap and paints over the top bar and the chat.
 *
 * Remember the result: a new instance on each recomposition measures the player again.
 */
fun Modifier.livePlayerSize(ratio: Float): Modifier =
    layout { measurable, constraints ->
        val fitted =
            when {
                constraints.hasBoundedWidth && (!constraints.hasBoundedHeight || constraints.maxWidth / ratio <= constraints.maxHeight) -> {
                    Constraints.fixed(constraints.maxWidth, (constraints.maxWidth / ratio).roundToInt())
                }

                constraints.hasBoundedHeight -> {
                    val width = maxOf((constraints.maxHeight * ratio).roundToInt(), MIN_LIVE_PLAYER_WIDTH.roundToPx())
                    Constraints.fixed(width.coerceAtMost(constraints.maxWidth), constraints.maxHeight)
                }

                else -> {
                    constraints
                }
            }
        val placeable = measurable.measure(fitted)
        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }
