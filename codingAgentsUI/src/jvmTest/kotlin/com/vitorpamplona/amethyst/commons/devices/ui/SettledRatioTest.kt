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
package com.vitorpamplona.amethyst.commons.devices.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The device view keeps its shape through a scaled stream's rounding, and follows a real change. */
class SettledRatioTest {
    // An iPhone 17's 1206 x 2622 screen, scaled to a panel: 425 x 924 one stream, 426 x 924 the next.
    private val shown = 425f / 924f

    @Test
    fun theFirstFrameSetsTheRatio() {
        assertEquals(shown, settledRatio(null, shown))
        assertNull(settledRatio(null, null))
    }

    @Test
    fun aPixelOfRoundingKeepsTheShownRatio() {
        assertEquals(shown, settledRatio(shown, 426f / 924f))
        assertEquals(shown, settledRatio(shown, 425f / 923f))
    }

    @Test
    fun aTurnedScreenOrAnotherDeviceChangesIt() {
        assertEquals(924f / 425f, settledRatio(shown, 924f / 425f))
        assertEquals(1080f / 2424f, settledRatio(shown, 1080f / 2424f))
    }

    @Test
    fun noFrameKeepsWhatIsShown() {
        assertEquals(shown, settledRatio(shown, null))
    }
}
