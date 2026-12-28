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
package com.vitorpamplona.amethyst.ui.navigation

import androidx.navigationevent.DirectNavigationEventInput
import androidx.navigationevent.NavigationEvent
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventHandler
import androidx.navigationevent.NavigationEventInfo
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * A back swipe that starts beside an open menu also counts as a tap outside it, so Compose removes
 * the popup, and its back input, while Android is still animating the gesture. Android then sends one
 * more progress event to the removed input. navigationevent before 1.2.0 threw
 * "This input is not added to any dispatcher." there and took the app down; Compose UI 1.13 still
 * asks for 1.1.1, so this fails if the app ever resolves back to it.
 */
class RemovedBackInputTest {
    @Test
    fun aGestureThatOutlivesItsPopupIsIgnored() {
        var completed = 0
        val dispatcher = NavigationEventDispatcher()
        val handler =
            object : NavigationEventHandler<NavigationEventInfo>(NavigationEventInfo.None, isBackEnabled = true) {
                override fun onBackCompleted() {
                    completed++
                }
            }
        val input = DirectNavigationEventInput()
        dispatcher.addHandler(handler)
        dispatcher.addInput(input)

        input.backStarted(NavigationEvent())
        dispatcher.dispose()

        input.backProgressed(NavigationEvent(progress = 0.5f))
        input.backCancelled()
        input.backCompleted()

        assertEquals(0, completed)
    }
}
