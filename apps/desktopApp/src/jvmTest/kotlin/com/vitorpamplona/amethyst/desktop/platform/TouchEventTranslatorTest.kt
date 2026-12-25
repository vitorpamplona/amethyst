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
package com.vitorpamplona.amethyst.desktop.platform

import java.awt.event.InputEvent.BUTTON1_DOWN_MASK
import java.awt.event.InputEvent.SHIFT_DOWN_MASK
import java.awt.event.MouseEvent
import java.awt.event.MouseWheelEvent
import javax.swing.JPanel
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** The sequences are the ones the JetBrains Runtime sends for a finger under XWayland. */
class TouchEventTranslatorTest {
    private val window = JPanel().apply { setSize(360, 720) }
    private val translator = TouchEventTranslator()

    @Test
    fun aTapIsAWholeClick() {
        val out =
            translate(
                wheel(type = 2, rotation = 1, at = 10),
                wheel(type = 4, rotation = 1, at = 70),
                mouse(MouseEvent.MOUSE_MOVED, at = 70, button = MouseEvent.NOBUTTON),
                mouse(MouseEvent.MOUSE_DRAGGED, at = 70),
                mouse(MouseEvent.MOUSE_PRESSED, at = 70),
                mouse(MouseEvent.MOUSE_RELEASED, at = 70),
                mouse(MouseEvent.MOUSE_CLICKED, at = 70),
            )
        assertEquals(
            listOf(
                MouseEvent.MOUSE_EXITED to false,
                MouseEvent.MOUSE_MOVED to false,
                MouseEvent.MOUSE_PRESSED to true,
                MouseEvent.MOUSE_RELEASED to false,
                MouseEvent.MOUSE_CLICKED to false,
                MouseEvent.MOUSE_EXITED to false,
            ),
            out.map { it.id to (it.modifiersEx and BUTTON1_DOWN_MASK != 0) },
        )
    }

    @Test
    fun aSwipeScrollsByTheDistanceTheFingerMoved() {
        val out =
            translate(
                wheel(type = 2, rotation = 1, at = 10),
                wheel(type = 3, rotation = 18, at = 20),
                wheel(type = 3, rotation = -17, at = 30),
                wheel(type = 4, rotation = 1, at = 40),
            )
        val scrolls = out.filterIsInstance<MouseWheelEvent>()
        assertEquals(listOf(18.0, -17.0), scrolls.map { Math.round(it.preciseWheelRotation * sqrt(720.0)).toDouble() })
        assertTrue(scrolls.all { it.scrollType != MouseWheelEvent.WHEEL_BLOCK_SCROLL && it.modifiersEx == 0 && it.wheelRotation == 0 })
        assertEquals(listOf(18.0, -17.0), scrolls.map { Math.round(it.touchScrollDistance()!!).toDouble() })
        assertEquals(MouseEvent.MOUSE_EXITED, out.last().id)
    }

    @Test
    fun aSidewaysSwipeStaysSideways() {
        val scroll =
            translate(
                wheel(type = 2, rotation = 1, at = 10),
                wheel(type = 3, rotation = 3, at = 20, x = 88, y = 197),
                wheel(type = 3, rotation = 12, at = 20, modifiers = SIDEWAYS, x = 88, y = 197),
            ).single() as MouseWheelEvent
        assertTrue(scroll.isShiftDown)
        assertEquals(12.0, scroll.preciseWheelRotation * sqrt(360.0), 0.001)
    }

    @Test
    fun aSwipeDownThatDriftsDoesNotScrollSideways() {
        val out =
            translate(
                wheel(type = 2, rotation = 1, at = 10),
                wheel(type = 3, rotation = 18, at = 20, x = 94, y = 182),
                wheel(type = 3, rotation = 6, at = 20, modifiers = SIDEWAYS, x = 94, y = 182),
                // Later moves keep to it, even one mostly sideways.
                wheel(type = 3, rotation = 2, at = 30, x = 60, y = 180),
                wheel(type = 3, rotation = 34, at = 30, modifiers = SIDEWAYS, x = 60, y = 180),
            )
        assertEquals(2, out.size)
        assertTrue(out.none { it.isShiftDown })
    }

    @Test
    fun theNextTouchPicksItsOwnDirection() {
        translate(wheel(type = 2, rotation = 1, at = 10), wheel(type = 3, rotation = 18, at = 20, y = 182))
        val next =
            translate(
                wheel(type = 2, rotation = 1, at = 50),
                wheel(type = 3, rotation = 20, at = 60, modifiers = SIDEWAYS, x = 80),
            )
        assertTrue(next.single().isShiftDown)
    }

    @Test
    fun aMouseIsLeftAlone() {
        val events =
            arrayOf(
                wheel(type = MouseWheelEvent.WHEEL_UNIT_SCROLL, rotation = 1, at = 10, modifiers = 0),
                mouse(MouseEvent.MOUSE_PRESSED, at = 20),
                mouse(MouseEvent.MOUSE_DRAGGED, at = 30),
                mouse(MouseEvent.MOUSE_RELEASED, at = 40, modifiers = 0),
            )
        translate(*events).zip(events).forEach { (out, event) -> assertSame(event, out) }
        assertEquals(events.size, translate(*events).size)
        assertNull((events.first() as MouseWheelEvent).touchScrollDistance())
    }

    private companion object {
        const val SIDEWAYS = BUTTON1_DOWN_MASK or SHIFT_DOWN_MASK
    }

    private fun translate(vararg events: MouseEvent) = events.flatMap(translator::translate)

    private fun wheel(
        type: Int,
        rotation: Int,
        at: Long,
        modifiers: Int = BUTTON1_DOWN_MASK,
        x: Int = 100,
        y: Int = 200,
    ) = MouseWheelEvent(window, MouseEvent.MOUSE_WHEEL, at, modifiers, x, y, 0, false, type, 1, rotation)

    private fun mouse(
        id: Int,
        at: Long,
        modifiers: Int = BUTTON1_DOWN_MASK,
        button: Int = MouseEvent.BUTTON1,
    ) = MouseEvent(window, id, at, modifiers, 100, 200, 1, false, button)
}
