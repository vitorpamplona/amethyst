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
import java.awt.GraphicsDevice
import java.util.WeakHashMap

/**
 * How long a frame lasts on each screen, asked once per screen and kept.
 *
 * [GraphicsDevice.getDisplayMode] is not a cheap getter on X11. The JDK answers it with RandR's
 * `XRRGetScreenResources`, for which the X server probes every connector of the graphics card for a
 * monitor again (`XRRGetScreenResourcesCurrent` would not). The server draws for every app on the
 * one thread that waits for that probe, so asking on each scroll can make the whole desktop stutter,
 * videos and games included. `xrandr` timed against `xrandr --current` shows what one costs there.
 *
 * A refresh rate changed while the app runs is seen at its next start (AWT may keep the same device
 * for the screen): it only sizes the idle time prefetches may use.
 */
internal object ScreenRefresh {
    // Weak: a screen that is gone is not kept.
    private val intervals = WeakHashMap<GraphicsDevice, Long>()

    fun intervalNanos(device: GraphicsDevice?): Long {
        if (device == null) return DEFAULT_INTERVAL_NANOS
        synchronized(intervals) { intervals[device] }?.let { return it }
        val interval = intervalNanos(device.displayMode?.refreshRate)
        synchronized(intervals) { intervals[device] = interval }
        return interval
    }

    /** 60 Hz when the screen doesn't say (Xvfb, some Wayland setups). */
    internal fun intervalNanos(refreshHz: Int?): Long = if (refreshHz == null || refreshHz == DisplayMode.REFRESH_RATE_UNKNOWN) DEFAULT_INTERVAL_NANOS else NANOS_PER_SECOND / refreshHz

    private const val NANOS_PER_SECOND = 1_000_000_000L
    private const val DEFAULT_INTERVAL_NANOS = NANOS_PER_SECOND / 60
}
