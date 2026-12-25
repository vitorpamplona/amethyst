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

import com.vitorpamplona.devicecore.screen.PointerAction
import kotlinx.coroutines.delay
import kotlin.math.abs

/**
 * The mouse wheel as one finger held on a touch screen: it goes down where the wheel turned, follows
 * the turns as they come, and lifts once the wheel has been still for [releaseMs].
 *
 * A trackpad or a smooth-scrolling mouse sends dozens of wheel events for one flick. Each one used to
 * become its own swipe, played one after another, so a flick kept scrolling the device for seconds
 * after the hand stopped, and every swipe could fling. Here the events add up into one gesture, which
 * moves a frame at a time, and the finger is still before it lifts, so the device doesn't fling: the
 * screen stops when the wheel does (a trackpad's own momentum still arrives as wheel events).
 */
internal class WheelDrag(
    /** The screen's share a finger moves for one unit of wheel. */
    private val step: Float = WHEEL_STEP,
    private val tickMs: Long = WHEEL_TICK_MS,
    private val releaseMs: Long = WHEEL_RELEASE_MS,
) {
    private val lock = Any()
    private var pending = 0f
    private var active = false
    private var startX = 0f
    private var startY = 0f

    /**
     * Adds [dy] of wheel turned at ([fx], [fy]). Returns the gesture to run when this starts one;
     * null when one is already running, which takes the turn itself.
     */
    fun scroll(
        fx: Float,
        fy: Float,
        dy: Float,
    ): (suspend (suspend (PointerAction, Float, Float) -> Unit) -> Unit)? {
        if (dy == 0f) return null
        synchronized(lock) {
            pending += dy
            if (active) return null
            active = true
            startX = fx
            startY = fy.coerceIn(MIN_Y, MAX_Y)
        }
        return ::drag
    }

    private fun take(): Float =
        synchronized(lock) {
            val d = pending
            pending = 0f
            d
        }

    /** Ends the gesture, unless a turn came in since the last [take]: then it goes on. */
    private fun finish(): Boolean =
        synchronized(lock) {
            if (pending != 0f) return false
            active = false
            true
        }

    private suspend fun drag(pointer: suspend (PointerAction, Float, Float) -> Unit) {
        var finished = false
        try {
            val x = startX
            var y = startY
            var still = 0L
            // Not down until the wheel has gone past a touch's slop: a press that never moves is a tap.
            var travel = 0f
            while (abs(travel) * step < MIN_TRAVEL) {
                delay(tickMs)
                val d = take()
                if (d == 0f) {
                    still += tickMs
                    if (still >= releaseMs && finish()) {
                        finished = true
                        return
                    }
                } else {
                    still = 0
                    travel += d
                }
            }
            pointer(PointerAction.DOWN, x, y)
            var turn = travel
            while (true) {
                if (turn != 0f) {
                    still = 0
                    val to = y - turn * step
                    y =
                        if (to in MIN_Y..MAX_Y) {
                            to
                        } else {
                            // The finger reached the screen's edge: still there a moment, so lifting
                            // doesn't fling, then down again across the screen to go on.
                            val edge = to.coerceIn(MIN_Y, MAX_Y)
                            pointer(PointerAction.MOVE, x, edge)
                            delay(EDGE_STILL_MS)
                            pointer(PointerAction.UP, x, edge)
                            val again = if (to < MIN_Y) maxOf(startY, REGRIP_FAR) else minOf(startY, 1 - REGRIP_FAR)
                            pointer(PointerAction.DOWN, x, again)
                            (again + (to - edge)).coerceIn(MIN_Y, MAX_Y)
                        }
                    pointer(PointerAction.MOVE, x, y)
                }
                delay(tickMs)
                turn = take()
                if (turn == 0f) {
                    still += tickMs
                    if (still >= releaseMs && finish()) {
                        finished = true
                        break
                    }
                }
            }
            pointer(PointerAction.UP, x, y)
        } finally {
            // Also when the device failed or the view went: the next turn starts a gesture of its own.
            if (!finished) {
                synchronized(lock) {
                    active = false
                    pending = 0f
                }
            }
        }
    }

    companion object {
        const val WHEEL_STEP = 0.12f

        /** About a frame: moves go out as the screen redraws, not one per wheel event. */
        const val WHEEL_TICK_MS = 16L

        /** How long the wheel is still before the finger lifts: past Android's 40 ms "pointer stopped", so no fling. */
        const val WHEEL_RELEASE_MS = 100L
        const val EDGE_STILL_MS = 60L

        const val MIN_Y = 0.02f
        const val MAX_Y = 0.98f

        /** Where the finger grips again after reaching an edge: this far from the edge it moves to. */
        const val REGRIP_FAR = 0.75f

        /** The screen's share the wheel must move before the finger goes down: a touch's slop, and some. */
        const val MIN_TRAVEL = 0.015f
    }
}
