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
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class WheelDragTest {
    private data class Touch(
        val action: PointerAction,
        val y: Float,
        val at: Long,
    )

    /** The view's input queue: one gesture at a time, in order, as LiveDeviceScreen runs them. */
    private class Device(
        val scope: TestScope,
    ) {
        val touches = mutableListOf<Touch>()
        val queue = Channel<suspend () -> Unit>(Channel.UNLIMITED)
        var fail = false

        init {
            scope.backgroundScope.launch {
                for (job in queue) {
                    try {
                        job()
                    } catch (_: IOException) {
                    }
                }
            }
        }

        fun wheel(
            drag: WheelDrag,
            dy: Float,
            fy: Float = 0.5f,
        ) {
            drag.scroll(0.5f, fy, dy)?.let { gesture ->
                queue.trySend {
                    gesture { action, _, y ->
                        if (fail) throw IOException("gone")
                        touches += Touch(action, y, scope.testScheduler.currentTime)
                    }
                }
            }
        }
    }

    @Test
    fun aTrackpadFlickIsOneDragThatStopsWithTheWheel() =
        runTest {
            val device = Device(this)
            val drag = WheelDrag()
            // A trackpad flick: 30 small events, one every 8 ms, for a quarter of a second.
            repeat(30) {
                device.wheel(drag, 0.1f)
                advanceTimeBy(8)
            }
            val lastEvent = testScheduler.currentTime
            advanceTimeBy(2_000)
            runCurrent()

            val t = device.touches
            assertEquals(1, t.count { it.action == PointerAction.DOWN }, "one press: $t")
            assertEquals(1, t.count { it.action == PointerAction.UP }, "one lift: $t")
            assertEquals(PointerAction.UP, t.last().action)
            // The finger lifts soon after the wheel stops, not seconds later.
            assertTrue(t.last().at - lastEvent <= 200, "lifted ${t.last().at - lastEvent} ms after the last event")
            // It travelled the whole turn: 30 x 0.1 x the step.
            assertEquals(0.5f - 3f * WheelDrag.WHEEL_STEP, t.last().y, 0.001f)
            // Still before lifting, so the device doesn't fling.
            val lastMove = t.last { it.action == PointerAction.MOVE }
            assertTrue(t.last().at - lastMove.at >= 40, "moved ${t.last().at - lastMove.at} ms before lifting")
        }

    @Test
    fun aTinyTurnNeverPresses() =
        runTest {
            val device = Device(this)
            val drag = WheelDrag()
            device.wheel(drag, 0.05f)
            advanceTimeBy(1_000)
            runCurrent()
            assertEquals(emptyList(), device.touches, "a press that never moves would be a tap")
        }

    @Test
    fun scrollingDownMovesTheFingerUpAndUpMovesItDown() =
        runTest {
            val device = Device(this)
            val drag = WheelDrag()
            device.wheel(drag, 1f)
            advanceTimeBy(1_000)
            device.wheel(drag, -1f)
            advanceTimeBy(1_000)
            runCurrent()
            val ups = device.touches.filter { it.action == PointerAction.UP }
            assertEquals(2, ups.size, "${device.touches}")
            assertEquals(0.5f - WheelDrag.WHEEL_STEP, ups[0].y, 0.001f)
            assertEquals(0.5f + WheelDrag.WHEEL_STEP, ups[1].y, 0.001f)
        }

    @Test
    fun aLongTurnGripsAgainAtTheEdge() =
        runTest {
            val device = Device(this)
            val drag = WheelDrag()
            // 30 notches: far more than one screen of finger travel.
            repeat(30) {
                device.wheel(drag, 1f)
                advanceTimeBy(20)
            }
            advanceTimeBy(2_000)
            runCurrent()
            val t = device.touches
            assertTrue(t.count { it.action == PointerAction.DOWN } > 1, "$t")
            assertEquals(t.count { it.action == PointerAction.DOWN }, t.count { it.action == PointerAction.UP })
            assertTrue(t.all { it.y in WheelDrag.MIN_Y..WheelDrag.MAX_Y }, "$t")
        }

    @Test
    fun aFailedDeviceDoesNotStopTheNextTurn() =
        runTest {
            val device = Device(this)
            val drag = WheelDrag()
            device.fail = true
            device.wheel(drag, 1f)
            advanceTimeBy(1_000)
            device.fail = false
            device.wheel(drag, 1f)
            advanceTimeBy(1_000)
            runCurrent()
            assertEquals(1, device.touches.count { it.action == PointerAction.DOWN }, "${device.touches}")
        }
}
