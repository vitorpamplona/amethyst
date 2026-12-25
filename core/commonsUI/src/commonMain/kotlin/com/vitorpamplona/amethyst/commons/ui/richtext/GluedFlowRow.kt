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
package com.vitorpamplona.amethyst.commons.ui.richtext

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import com.vitorpamplona.amethyst.commons.richtext.GluedSegment
import com.vitorpamplona.amethyst.commons.richtext.Segment

/** A paragraph's words with each [GluedSegment] opened into its parts; [touchesPrevious] marks the parts after the first. */
@Immutable
internal class GluedWords private constructor(
    val words: List<Segment>,
    val touchesPrevious: BooleanArray,
) {
    companion object {
        /** Null when no word is glued, which is almost every paragraph: a plain FlowRow draws those. */
        fun of(words: List<Segment>): GluedWords? {
            if (words.none { it is GluedSegment }) return null

            val flat = ArrayList<Segment>(words.size + 8)
            words.forEach { if (it is GluedSegment) flat.addAll(it.parts) else flat.add(it) }

            val touches = BooleanArray(flat.size)
            var index = 0
            words.forEach { word ->
                val count = if (word is GluedSegment) word.parts.size else 1
                for (part in 1 until count) touches[index + part] = true
                index += count
            }
            return GluedWords(flat, touches)
        }
    }
}

/**
 * The paragraph's FlowRow, except that glued parts have no space between them, which FlowRow's
 * single spacing cannot say. A glued word moves to the next line whole when it fits there. One
 * wider than a line (a preview card and its comma, a long URL, text in a script without spaces)
 * breaks between its parts, and the words around it still share their lines.
 */
@Composable
internal fun GluedFlowRow(
    glued: GluedWords,
    spaceWidth: Dp,
    modifier: Modifier = Modifier,
    renderWord: @Composable (Segment) -> Unit,
) {
    Layout(
        contents = glued.words.map { word -> { renderWord(word) } },
        modifier = modifier,
    ) { wordMeasurables, constraints ->
        val space = spaceWidth.roundToPx()
        val maxWidth = constraints.maxWidth
        val childConstraints = constraints.copy(minWidth = 0, minHeight = 0)

        // A word usually draws one item, but may draw none or several.
        val items = ArrayList<Placeable>(wordMeasurables.size)
        val touches = ArrayList<Boolean>(wordMeasurables.size)
        wordMeasurables.forEachIndexed { index, measurables ->
            measurables.forEachIndexed { i, measurable ->
                items.add(measurable.measure(childConstraints))
                touches.add(i == 0 && glued.touchesPrevious[index])
            }
        }

        val xs = IntArray(items.size)
        val ys = IntArray(items.size)
        var lineStart = 0
        var x = 0
        var y = 0
        var lineHeight = 0
        var width = 0

        fun endLine(end: Int) {
            for (i in lineStart until end) ys[i] = y + (lineHeight - items[i].height) / 2
            width = maxOf(width, x)
            y += lineHeight
            lineStart = end
            x = 0
            lineHeight = 0
        }

        for (i in items.indices) {
            val item = items[i]
            if (i > lineStart) {
                val gap = if (touches[i]) 0 else space
                var needed = item.width
                if (!touches[i]) {
                    var next = i + 1
                    while (next < items.size && touches[next]) needed += items[next++].width
                    if (needed > maxWidth) needed = item.width
                }
                if (x + gap + needed > maxWidth) endLine(i) else x += gap
            }
            xs[i] = x
            x += item.width
            lineHeight = maxOf(lineHeight, item.height)
        }
        endLine(items.size)

        layout(constraints.constrainWidth(width), constraints.constrainHeight(y)) {
            items.forEachIndexed { i, item -> item.placeRelative(xs[i], ys[i]) }
        }
    }
}
