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
package com.vitorpamplona.amethyst.commons.ui.navigation.bottombars

import androidx.compose.ui.geometry.Rect
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Which screen's bar slot a platform-drawn bar follows, and how it fades as the slot slides out. */
class NativeBottomBarSlotsTest {
    private val width = 400f
    private val height = 800f

    private fun slot(left: Float) = Rect(left, 720f, left + width, 784f)

    @Test
    fun theSlotOnScreenWinsOverANewerOneSlidingIn() {
        // A screen sliding in from the right is newer but mostly off screen yet.
        assertEquals(0, onScreenSlotIndex(listOf(slot(-40f), slot(360f)), width))
    }

    @Test
    fun theNewestWinsWhenBothAreFullyOnScreen() {
        assertEquals(1, onScreenSlotIndex(listOf(slot(0f), slot(0f)), width))
    }

    @Test
    fun aSlotOffScreenOrNotPlacedYetIsNeverDrawn() {
        assertEquals(1, onScreenSlotIndex(listOf(slot(width), slot(0f), null), width))
        assertNull(onScreenSlotIndex(listOf(slot(-width), null), width))
        assertNull(onScreenSlotIndex(emptyList(), width))
    }

    @Test
    fun theBarFadesAsItsSlotSlidesBelowTheWindow() {
        assertEquals(1f, slotVisibleFraction(Rect(0f, 700f, width, 764f), height))
        assertEquals(0.5f, slotVisibleFraction(Rect(0f, 768f, width, 832f), height))
        assertEquals(0f, slotVisibleFraction(Rect(0f, 800f, width, 864f), height))
        assertEquals(0f, slotVisibleFraction(Rect(0f, 700f, width, 700f), height))
    }
}
