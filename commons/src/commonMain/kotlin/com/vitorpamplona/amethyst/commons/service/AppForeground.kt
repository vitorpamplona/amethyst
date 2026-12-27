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
package com.vitorpamplona.amethyst.commons.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Whether the app is in front of the person: the port each shim fills with its own idea of it.
 *
 * - Android: a main-process activity is started (`ForegroundTracker`, the process lifecycle).
 * - Desktop: the main window is shown and not minimized.
 * - iOS: the application is active or about to be (`IosAppLifecycle`).
 * - Web: the tab is visible.
 *
 * Shared code that should do something only while the person can see the app (cordn's online
 * and typing signals, Staircase's "foreground rule") reads [isForeground] and nothing
 * platform-specific.
 */
interface AppForeground {
    val isForeground: StateFlow<Boolean>

    /** A shim that sets the value itself. */
    class Mutable(
        initial: Boolean,
    ) : AppForeground {
        private val state = MutableStateFlow(initial)
        override val isForeground: StateFlow<Boolean> = state.asStateFlow()

        fun set(inFront: Boolean) {
            state.value = inFront
        }
    }

    companion object {
        /** Wraps a flow a shim already has. */
        fun of(flow: StateFlow<Boolean>): AppForeground =
            object : AppForeground {
                override val isForeground = flow
            }

        /** For a front end with no notion of it (amy, tests): always in front. */
        val ALWAYS: AppForeground = of(MutableStateFlow(true).asStateFlow())
    }
}
