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
package com.vitorpamplona.amethyst.desktop.napplet

import com.vitorpamplona.quartz.utils.Log
import org.cef.CefApp
import org.cef.CefApp.CefAppState
import java.util.concurrent.TimeUnit
import javax.swing.SwingUtilities
import javax.swing.Timer

/**
 * Runs Chromium's message loop on the AWT event thread, in place of JCEF's own pump, which is a
 * fixed one: from the first page on it wakes the event thread about 30 times a second until the app
 * quits, whether a page is open or not, and those wakeups were most of an idle window's CPU once a
 * single video had played in Chromium.
 *
 * With a page open ([hasPages]) this pumps exactly as JCEF does: at once when Chromium asks for it,
 * and every [ACTIVE_INTERVAL_MS] whatever it asked. [LINGER_MS] after the last page closed it goes by
 * what Chromium asks for (`onScheduleMessagePumpWork`, which every task posted to its UI thread
 * calls, the creation of the next page included), with a look every [IDLE_INTERVAL_MS] besides.
 */
internal class CefMessagePump(
    /** One iteration of Chromium's message loop. On the event thread. */
    private val work: () -> Unit,
    /** Whether any page is open, or closing. */
    private val hasPages: () -> Boolean,
    /** Whether Chromium has shut down: nothing may call into it again. */
    private val isOver: () -> Boolean,
) {
    // Everything below is the event thread's.
    private val timer = Timer(ACTIVE_INTERVAL_MS) { pump() }.apply { isRepeats = false }
    private var lastPageAt = System.nanoTime()

    /** Chromium wants its loop run in [delayMs] (at once for 0 or less). From any thread. */
    fun schedule(delayMs: Long) =
        SwingUtilities.invokeLater {
            if (isOver()) {
                // Asked for as Chromium shut down: there is no CefApp left for interval() to ask.
            } else if (delayMs <= 0) {
                pump()
            } else {
                arm(delayMs.coerceAtMost(interval().toLong()).toInt())
            }
        }

    private fun pump() {
        timer.stop()
        if (isOver()) return
        work()
        if (interval() == ACTIVE_INTERVAL_MS) {
            // Posted, so that it comes after what work() scheduled and replaces it, as in JCEF.
            SwingUtilities.invokeLater { arm(ACTIVE_INTERVAL_MS) }
        } else {
            // What work() scheduled comes after this and may only bring it forward.
            arm(IDLE_INTERVAL_MS)
        }
    }

    private fun arm(delayMs: Int) {
        if (isOver()) return
        timer.initialDelay = delayMs
        timer.restart()
    }

    private fun interval(): Int {
        val now = System.nanoTime()
        if (hasPages()) lastPageAt = now
        return if (now - lastPageAt < TimeUnit.MILLISECONDS.toNanos(LINGER_MS)) ACTIVE_INTERVAL_MS else IDLE_INTERVAL_MS
    }

    companion object {
        private const val TAG = "CefMessagePump"

        // JCEF's own cap: 30 a second.
        const val ACTIVE_INTERVAL_MS = 33

        /**
         * Well under a second, always: Chromium's UI thread is the event thread it started on, and AWT
         * ends that thread after a second without events when the app has no window (it sits in the
         * tray), starting another for the next event. No page would ever load again.
         */
        const val IDLE_INTERVAL_MS = 250

        /** How long a closed page keeps the pump at its full rate, for what Chromium still tears down. */
        const val LINGER_MS = 5_000L

        /**
         * The pump of the running [CefApp], or null when this JCEF has other names for what it needs:
         * JCEF keeps both private, so they are reached by reflection, and its own pump then stays.
         */
        fun ofJcef(): CefMessagePump? =
            try {
                val doWork = CefApp::class.java.getDeclaredMethod("N_DoMessageLoopWork").apply { isAccessible = true }
                val clients = CefApp::class.java.getDeclaredField("clients_").apply { isAccessible = true }
                CefMessagePump(
                    work = { doWork.invoke(CefApp.getInstance()) },
                    // Read without JCEF's lock, which a thread waiting on the event thread may hold: a
                    // stale answer only moves the change of pace to the next look.
                    hasPages = { (clients.get(CefApp.getInstance()) as Collection<*>).isNotEmpty() },
                    isOver = { CefApp.getState() == CefAppState.TERMINATED },
                )
            } catch (e: ReflectiveOperationException) {
                Log.w(TAG, "Chromium keeps JCEF's own message pump", e)
                null
            }
    }
}
