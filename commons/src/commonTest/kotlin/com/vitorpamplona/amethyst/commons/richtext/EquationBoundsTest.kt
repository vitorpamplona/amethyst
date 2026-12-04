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

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EquationBoundsTest {
    private val text = 40f

    @Test
    fun realEquationsFit() {
        assertTrue(EquationBounds.fits(120, 50, text))
        // A 20-row matrix, and a long display equation that scrolls.
        assertTrue(EquationBounds.fits(400, 20 * 50, text))
        assertTrue(EquationBounds.fits(6_000, 80, text))
    }

    /** `\rule{1pt}{99999pt}` and its sideways twin: far past what a layout can hold. */
    @Test
    fun hugeRulesDoNot() {
        assertFalse(EquationBounds.fits(3, 99_999 * 3, text))
        assertFalse(EquationBounds.fits(99_999 * 3, 3, text))
        assertFalse(EquationBounds.fits(300, 3_000, text))
    }

    @Test
    fun brokenSizesDoNot() {
        assertFalse(EquationBounds.fits(-1, 10, text))
        assertFalse(EquationBounds.fits(10, 10, Float.NaN))
        assertFalse(EquationBounds.fits(10, 10, 0f))
    }
}
