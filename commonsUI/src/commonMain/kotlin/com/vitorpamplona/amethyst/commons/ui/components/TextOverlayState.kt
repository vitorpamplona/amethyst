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
package com.vitorpamplona.amethyst.commons.ui.components

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.text.TextLayoutResult

/** A text field's layout and the text it laid out, as typed (before the output transformation): always a pair. */
@Immutable
class LaidOutText(
    val layout: TextLayoutResult,
    val text: CharSequence,
)

/**
 * What a text field hands its `textOverlay`: its last [LaidOutText], written while the field measures
 * its text. Read it where the overlay is measured or placed, not in composition: there it is this
 * frame's layout, where composition only sees the last frame's, a key behind the text.
 */
@Stable
class TextOverlayState {
    var laidOut: LaidOutText? by mutableStateOf(null)
        private set

    /**
     * Hands the overlay the layout the field just measured, from inside that measure. The write
     * is applied at once so the overlay's layout, which reads [laidOut], is invalidated within
     * this same layout pass and placed against this frame's text. Compose only applies global
     * writes once per frame (Compose Multiplatform 1.13 dropped the apply it did between layout
     * and draw, matching Android), so without this a card placed from the text moved a frame
     * after it. SubcomposeLayout applies from inside a measure the same way.
     */
    internal fun publish(layout: LaidOutText?) {
        laidOut = layout
        Snapshot.sendApplyNotifications()
    }
}
