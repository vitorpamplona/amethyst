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

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlin.test.Test
import kotlin.test.assertEquals

/** A right-click menu opens with its corner on the cursor, and flips to stay inside the window. */
class CursorMenuPositionProviderTest {
    private val window = IntSize(1000, 800)
    private val menu = IntSize(200, 300)

    private fun place(
        anchor: IntRect,
        click: IntOffset,
        direction: LayoutDirection = LayoutDirection.Ltr,
    ) = CursorMenuPositionProvider(click).calculatePosition(anchor, window, direction, menu)

    @Test
    fun opensBelowAndAfterTheCursor() {
        assertEquals(IntOffset(310, 212), place(IntRect(300, 200, 336, 236), IntOffset(10, 12)))
    }

    @Test
    fun opensBeforeTheCursorAtTheWindowsRightEdge() {
        // The dock's strip sits on the right edge: the menu opens to the cursor's left.
        assertEquals(IntOffset(770, 212), place(IntRect(960, 200, 996, 236), IntOffset(10, 12)))
    }

    @Test
    fun opensAboveTheCursorNearTheWindowsBottom() {
        assertEquals(IntOffset(310, 412), place(IntRect(300, 700, 336, 736), IntOffset(10, 12)))
    }

    @Test
    fun opensBeforeTheCursorRightToLeft() {
        assertEquals(IntOffset(110, 212), place(IntRect(300, 200, 336, 236), IntOffset(10, 12), LayoutDirection.Rtl))
    }
}
