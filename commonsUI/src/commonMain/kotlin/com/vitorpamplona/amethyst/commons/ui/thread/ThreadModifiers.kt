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
package com.vitorpamplona.amethyst.commons.ui.thread

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.ui.theme.ReplyLevelStyle
import kotlinx.collections.immutable.ImmutableList

// shortcut: caps total indent width at 72dp so deep threads keep reading width; revisit if horizontal scroll is added.
private const val MAX_REPLY_INDENT_DP = 72
private const val REPLY_BAR_LEADING_DP = 2
private const val REPLY_BAR_STROKE_DP = 2

/**
 * Draws one vertical bar per nesting depth using [style].
 */
fun Modifier.drawReplyLevel(
    level: State<Int>,
    style: ReplyLevelStyle,
    isFocused: Boolean = false,
): Modifier = drawReplyLevel(level.value, style.colors, style.gapDp, isFocused, style.focusedColor)

/**
 * Overload for non-State level value using [style].
 */
fun Modifier.drawReplyLevel(
    level: Int,
    style: ReplyLevelStyle,
    isFocused: Boolean = false,
): Modifier = drawReplyLevel(level, style.colors, style.gapDp, isFocused, style.focusedColor)

/**
 * Draws one vertical bar per nesting depth using [colors] modulo its size, repeating after a full
 * cycle. Focused rows highlight their innermost bar with [focusedColor] or dim ancestor bars in
 * colored mode so the focused bar stands out at every gap width.
 */
private fun Modifier.drawReplyLevel(
    level: Int,
    colors: ImmutableList<Color>,
    gapDp: Int,
    isFocused: Boolean,
    focusedColor: Color?,
): Modifier {
    val stepDp = REPLY_BAR_STROKE_DP + gapDp.coerceAtLeast(0)
    val maxBars = ((MAX_REPLY_INDENT_DP - REPLY_BAR_LEADING_DP) / stepDp).coerceAtLeast(1)
    val count = level.coerceIn(0, maxBars)
    if (count == 0 || colors.isEmpty()) return this.padding(start = REPLY_BAR_LEADING_DP.dp)

    return this
        .drawBehind {
            val padding = REPLY_BAR_LEADING_DP.dp.toPx()
            val strokeWidth = REPLY_BAR_STROKE_DP.dp.toPx()
            val levelWidth = stepDp.dp.toPx()
            val isRtl = layoutDirection == LayoutDirection.Rtl

            repeat(count) { index ->
                val baseColor = colors[index % colors.size]
                val barColor =
                    when {
                        !isFocused -> baseColor
                        index == count - 1 -> focusedColor ?: baseColor.copy(alpha = 1f)
                        focusedColor == null -> baseColor.copy(alpha = baseColor.alpha * 0.45f)
                        else -> baseColor
                    }
                val offset = padding + index * levelWidth
                val x = if (isRtl) size.width - offset else offset
                drawLine(
                    color = barColor,
                    start = Offset(x, 0f),
                    end = Offset(x, size.height),
                    strokeWidth = strokeWidth,
                )
            }
        }.padding(start = (REPLY_BAR_LEADING_DP + (count * stepDp)).dp)
}
