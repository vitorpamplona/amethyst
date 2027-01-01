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
package com.vitorpamplona.amethyst.commons.feeds

import com.vitorpamplona.amethyst.commons.model.Channel
import com.vitorpamplona.amethyst.commons.model.Note
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A channel that goes live while the list is being rebuilt stays in the list. */
class ChannelFeedContentStateRaceTest {
    private val first = mockk<Channel>(relaxed = true)
    private val arriving = mockk<Channel>(relaxed = true)

    private inner class SlowLoadFilter : AdditiveComplexFeedFilter<Channel, Note>() {
        @Volatile var slow = false
        val loading = CountDownLatch(1)
        val release = CountDownLatch(1)

        override fun feedKey(): Any = "live"

        override fun limit() = 100

        override fun feed(): List<Channel> {
            if (slow) {
                loading.countDown()
                release.await(5, TimeUnit.SECONDS)
            }
            return listOf(first)
        }

        override fun updateListWith(
            oldList: List<Channel>,
            newItems: Set<Note>,
        ) = oldList + arriving
    }

    @Test
    fun aChannelThatArrivesDuringARefreshIsKept() {
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        try {
            val filter = SlowLoadFilter()
            val state = ChannelFeedContentState(filter, scope)
            state.refreshSuspended()

            filter.slow = true
            val refresh = thread { state.refreshSuspended() }
            assertTrue(filter.loading.await(5, TimeUnit.SECONDS), "the refresh never started loading")
            val insert = thread { state.refreshFromOldState(setOf(Note("b".repeat(64)))) }
            insert.join(300)
            filter.release.countDown()
            refresh.join(5_000)
            insert.join(5_000)

            assertEquals(listOf(first, arriving), (state.feedContent.value as ChannelFeedState.Loaded).feed.value.list)
        } finally {
            scope.cancel()
        }
    }
}
