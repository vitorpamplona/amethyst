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
package com.vitorpamplona.amethyst.commons.richtext

/**
 * Whether a rendered equation is a size a line of text can hold.
 *
 * LaTeX sizes come from the formula, and the formula from a stranger: `\rule{1pt}{99999pt}` draws
 * a box a thousand screens tall, past the height a layout constraint can carry, and laying it out
 * throws and takes the feed down. Real equations are a few lines tall (a tall matrix, a long
 * fraction) and at most a page or so wide, where display math scrolls.
 */
object EquationBounds {
    /** The tallest equation, in lines of its text size. */
    const val MAX_LINES_TALL = 40

    /** The widest equation, in its text size. */
    const val MAX_EMS_WIDE = 400

    /** Below any layout limit on either side, whatever the text size. */
    const val MAX_PIXELS = 8_000

    /** Whether an equation drawn [width] by [height] pixels at [textSizePx] fits. */
    fun fits(
        width: Int,
        height: Int,
        textSizePx: Float,
    ): Boolean {
        if (width < 0 || height < 0 || !textSizePx.isFinite() || textSizePx <= 0f) return false
        val maxHeight = minOf(textSizePx * MAX_LINES_TALL, MAX_PIXELS.toFloat())
        val maxWidth = minOf(textSizePx * MAX_EMS_WIDE, MAX_PIXELS.toFloat())
        return height <= maxHeight && width <= maxWidth
    }
}
