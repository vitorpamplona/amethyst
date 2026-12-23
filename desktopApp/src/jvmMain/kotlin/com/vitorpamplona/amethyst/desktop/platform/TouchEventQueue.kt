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

import java.awt.AWTEvent
import java.awt.EventQueue
import java.awt.Toolkit
import java.awt.Window
import java.awt.event.InputEvent
import java.awt.event.MouseEvent
import java.awt.event.MouseWheelEvent
import javax.swing.SwingUtilities
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Makes a touchscreen work in Compose on X11 and XWayland.
 *
 * The JetBrains Runtime reports a finger as mouse events Compose misreads (`sun.awt.X11.XWindow`,
 * `handleTouchEvent`). A drag is a run of wheel events with scroll types of its own, whose rotation
 * counts pixels: taken for wheel notches, a short swipe flew to the end of the list. And every event
 * says the left button is down, the release included, so a tap only clicked once the next one came.
 * [TouchEventTranslator] rewrites those and leaves a real mouse's events alone.
 */
internal class TouchEventQueue : EventQueue() {
    private val translator = TouchEventTranslator()

    override fun dispatchEvent(event: AWTEvent) {
        if (event is MouseEvent) {
            translator.translate(event).forEach { super.dispatchEvent(it) }
        } else {
            super.dispatchEvent(event)
        }
    }

    companion object {
        /** Starts AWT, so only once [WaylandDisplay.configure] has run. Native Wayland reports no touch at all. */
        fun installIfNeeded() {
            if (!PlatformInfo.host.isLinux || !InputDevices.hasTouchscreen() || WaylandDisplay.isActive) return
            Toolkit.getDefaultToolkit().systemEventQueue.push(TouchEventQueue())
        }
    }
}

internal class TouchEventTranslator {
    private var beganX = 0
    private var beganY = 0

    /** Which way this touch scrolls, settled by its first move; null until then. */
    private var sideways: Boolean? = null

    /** When the last finger lifted: the click the runtime makes of a tap carries the same time. */
    private var liftedAt: Long? = null

    fun translate(event: MouseEvent): List<MouseEvent> {
        if (event is MouseWheelEvent) {
            return when (event.scrollType) {
                TOUCH_BEGIN -> {
                    liftedAt = null
                    beganX = event.x
                    beganY = event.y
                    sideways = null
                    emptyList()
                }

                // A finger never moves straight, and the runtime scrolls both ways at once: without
                // keeping to one, swiping down a feed also drags the pager around it sideways.
                TOUCH_UPDATE -> {
                    val locked = sideways ?: (abs(event.x - beganX) > abs(event.y - beganY)).also { sideways = it }
                    if (event.isShiftDown == locked) listOf(event.asScroll()) else emptyList()
                }

                TOUCH_END -> {
                    liftedAt = event.`when`
                    // A lifted finger points at nothing: no hover stays behind where it was.
                    listOf(event.asMouse(MouseEvent.MOUSE_EXITED))
                }

                else -> {
                    listOf(event)
                }
            }
        }
        if (event.`when` != liftedAt || event.modifiersEx and InputEvent.BUTTON1_DOWN_MASK == 0) return listOf(event)
        return when (event.id) {
            // Sent before the press, as if the button were already down.
            MouseEvent.MOUSE_MOVED -> listOf(event.asMouse(MouseEvent.MOUSE_MOVED))

            MouseEvent.MOUSE_DRAGGED -> emptyList()

            MouseEvent.MOUSE_RELEASED -> listOf(event.asMouse(MouseEvent.MOUSE_RELEASED))

            MouseEvent.MOUSE_CLICKED -> listOf(event.asMouse(MouseEvent.MOUSE_CLICKED), event.asMouse(MouseEvent.MOUSE_EXITED))

            else -> listOf(event)
        }
    }

    /**
     * The same distance as a wheel rotation. Compose on Linux scrolls a list by the rotation times the
     * square root of the list's size in pixels. The list isn't known here, so the window stands in for
     * it: a list that fills the window follows the finger, a smaller one a little slower.
     * The scroll type stays the runtime's own, which is how [touchScrollDistance] knows these.
     */
    private fun MouseWheelEvent.asScroll(): MouseWheelEvent =
        MouseWheelEvent(
            component,
            id,
            `when`,
            modifiersEx and InputEvent.BUTTON1_DOWN_MASK.inv(),
            x,
            y,
            xOnScreen,
            yOnScreen,
            clickCount,
            isPopupTrigger,
            TOUCH_UPDATE,
            1,
            // Whole notches: none. Compose animates those, and follows a precise rotation at once.
            0,
            preciseWheelRotation * rotationPerUnit(),
        )

    /** This event as [id], with the button up. */
    private fun MouseEvent.asMouse(id: Int) =
        MouseEvent(
            component,
            id,
            `when`,
            modifiersEx and InputEvent.BUTTON1_DOWN_MASK.inv(),
            x,
            y,
            xOnScreen,
            yOnScreen,
            if (id == MouseEvent.MOUSE_EXITED) 0 else clickCount,
            isPopupTrigger,
            if (id == MouseEvent.MOUSE_EXITED) MouseEvent.NOBUTTON else button,
        )
}

/**
 * How far the finger moved, in AWT units, for a scroll [TouchEventTranslator] made of one; null for a
 * real wheel's. For what scrolls by distance and not by Compose's rule, like a web page.
 */
internal fun MouseWheelEvent.touchScrollDistance(): Double? = if (scrollType == TOUCH_UPDATE) preciseWheelRotation / rotationPerUnit() else null

private fun MouseWheelEvent.rotationPerUnit(): Double {
    // Not getWindowAncestor for a window itself: a dialog's parent is the window that owns it.
    val window = component as? Window ?: SwingUtilities.getWindowAncestor(component) ?: component
    val scale = component.graphicsConfiguration?.defaultTransform?.scaleX ?: 1.0
    val size = (if (isShiftDown) window.width else window.height).coerceAtLeast(1)
    return scale / sqrt(size * scale)
}

// sun.awt.event.TouchEvent, the runtime's scroll types for a finger.
private const val TOUCH_BEGIN = 2
private const val TOUCH_UPDATE = 3
private const val TOUCH_END = 4
