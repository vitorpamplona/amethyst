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
package com.vitorpamplona.amethyst.commons.ui.features

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey

/**
 * How a feature shapes the thread screen (`ThreadFeedView`) around its own kinds
 * ([AmethystUiFeature.threadParts]). Each member defaults to leaving the thread as the core draws it.
 */
interface FeatureThreadParts {
    /**
     * Whether a note with [event] is a change to the item its parent is, drawn as a one-line
     * [TimelineRow] when that parent is in the thread. Such a note is never hidden as a reply.
     */
    fun isTimelineEvent(event: Event?): Boolean = false

    /** Whether a note with [event] leaves the thread when its parent is in it (and it is not the note opened). */
    fun isHiddenInThread(event: Event?): Boolean = false

    /** The ids of the replies in [thread] (root first) that start collapsed. */
    @Composable
    fun collapsedByDefault(thread: List<Note>): Set<HexKey> = emptySet()

    /** The timeline row of a note [isTimelineEvent] accepts. */
    @Composable
    fun TimelineRow(
        baseNote: Note,
        modifier: Modifier,
        background: Color,
        accountViewModel: AccountViewModel,
        nav: INav,
    ) {}
}
