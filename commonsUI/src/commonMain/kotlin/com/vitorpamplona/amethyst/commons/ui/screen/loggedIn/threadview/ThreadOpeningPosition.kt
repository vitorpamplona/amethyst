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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.threadview

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first

/** How much of the parent stays in view above the opened note, in pixels. */
private const val PARENT_PEEK_PX = 200

/**
 * Keeps the note a thread was opened on near the top while the rest of the thread loads around it,
 * until the reader scrolls.
 *
 * A thread opened from a notification starts with one or two notes, too few to scroll to anything,
 * and its parents and siblings arrive over the next seconds. So the list is placed again every time
 * the note's [position] changes. Once the reader has moved the list, by any means, it is theirs:
 * [userHasScrolled] turns true and stays so, and the list is never placed again.
 */
@Composable
internal fun KeepOpenedNoteInPlace(
    listState: LazyListState,
    noteId: String,
    position: Int,
    itemCount: Int,
    userHasScrolled: MutableState<Boolean>,
) {
    // Any scroll counts, not only a drag: a mouse wheel and a trackpad start no drag interaction.
    // The placement below is a request, not a scroll, so it never shows up here. Neither do Home
    // and End, which jump in one step: `keyboardScrollable` reports those.
    LaunchedEffect(listState, userHasScrolled) {
        snapshotFlow { listState.isScrollInProgress }.first { it }
        userHasScrolled.value = true
    }

    DisposableEffect(noteId, position) {
        if (position >= 0 && !userHasScrolled.value) {
            // The last notes have nothing below them to fill the screen with.
            val offset = if (position > itemCount - 3) 0 else -PARENT_PEEK_PX
            listState.requestScrollToItem(position, offset)
        }
        onDispose { }
    }
}
