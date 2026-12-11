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

import androidx.compose.runtime.MutableState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput

/**
 * Sets [scrolling] when a mouse wheel or trackpad scrolls anywhere under this node, and clears it
 * only when the pointer really moves. The window hides its hover highlight meanwhile.
 *
 * A wheel scroll slides a new card under a pointer that has not moved, and Compose reports that as
 * the pointer entering the card, so the card would light up as if the reader had pointed at it.
 * Hover is the answer to moving the mouse, so a scroll leaves it off until the mouse moves.
 * Compose follows a scroll with a synthetic move at the same position; only a move to a new
 * position counts. Watches only; the events go on to what scrolls.
 */
fun Modifier.trackWheelScrolling(scrolling: MutableState<Boolean>): Modifier =
    pointerInput(scrolling) {
        awaitPointerEventScope {
            var last: Offset? = null
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val position = event.changes.firstOrNull()?.position ?: continue
                when (event.type) {
                    PointerEventType.Scroll -> {
                        scrolling.value = true
                    }

                    PointerEventType.Move -> {
                        if (scrolling.value && last != null && position != last) scrolling.value = false
                    }
                }
                last = position
            }
        }
    }
