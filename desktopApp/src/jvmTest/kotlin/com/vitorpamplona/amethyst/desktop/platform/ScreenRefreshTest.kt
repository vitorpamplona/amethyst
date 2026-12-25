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

import java.awt.DisplayMode
import java.awt.GraphicsConfiguration
import java.awt.GraphicsDevice
import kotlin.test.Test
import kotlin.test.assertEquals

class ScreenRefreshTest {
    /** A screen that counts how often it is asked for its mode: on X11 each time probes every monitor. */
    private class CountingScreen(
        private val hz: Int,
    ) : GraphicsDevice() {
        var asked = 0

        override fun getDisplayMode(): DisplayMode {
            asked++
            return DisplayMode(1920, 1080, 32, hz)
        }

        override fun getType() = TYPE_RASTER_SCREEN

        override fun getIDstring() = "counting"

        override fun getConfigurations() = emptyArray<GraphicsConfiguration>()

        override fun getDefaultConfiguration(): GraphicsConfiguration? = null
    }

    @Test
    fun aScreenIsAskedForItsModeOnlyOnce() {
        val screen = CountingScreen(144)
        repeat(50) { assertEquals(1_000_000_000L / 144, ScreenRefresh.intervalNanos(screen)) }
        assertEquals(1, screen.asked)
    }

    @Test
    fun eachScreenKeepsItsOwnRate() {
        val fast = CountingScreen(240)
        val slow = CountingScreen(60)
        assertEquals(1_000_000_000L / 240, ScreenRefresh.intervalNanos(fast))
        assertEquals(1_000_000_000L / 60, ScreenRefresh.intervalNanos(slow))
        assertEquals(1_000_000_000L / 240, ScreenRefresh.intervalNanos(fast))
    }

    @Test
    fun aScreenThatDoesNotSayCountsAsSixtyHertz() {
        assertEquals(1_000_000_000L / 60, ScreenRefresh.intervalNanos(CountingScreen(DisplayMode.REFRESH_RATE_UNKNOWN)))
        assertEquals(1_000_000_000L / 60, ScreenRefresh.intervalNanos(null as GraphicsDevice?))
    }
}
