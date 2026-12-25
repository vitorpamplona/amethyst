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
package com.vitorpamplona.amethyst.commons.relays.move

import com.vitorpamplona.amethyst.commons.relays.checkup.CheckStatus
import com.vitorpamplona.amethyst.commons.relays.eventsync.CopyCategory
import com.vitorpamplona.amethyst.commons.relays.eventsync.CopyOutcome
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** How [MoveCopyTracker] counts a copy and orders its sources for the Move's progress list. */
class MoveCopyTrackerTest {
    private val to = NormalizedRelayUrl("wss://to.com/")
    private val other = NormalizedRelayUrl("wss://other-target.com/")
    private val s0 = NormalizedRelayUrl("wss://s0.com/")
    private val s1 = NormalizedRelayUrl("wss://s1.com/")
    private val s2 = NormalizedRelayUrl("wss://s2.com/")
    private val s3 = NormalizedRelayUrl("wss://s3.com/")
    private val s4 = NormalizedRelayUrl("wss://s4.com/")

    private fun event(n: Int) = Event(n.toString(16).padStart(64, '0'), "f".repeat(64), 1_700_000_000L + n, 1, emptyArray(), "e$n", "0".repeat(128))

    private fun MoveCopyTracker.copy(
        n: Int,
        source: NormalizedRelayUrl,
        outcome: CopyOutcome = CopyOutcome.COPIED,
    ) {
        onEventFound(event(n), source, setOf(CopyCategory.AUTHORED), isNew = true)
        onTargetResult(event(n).id, to, outcome, source)
    }

    @Test
    fun sourcesWaitInTheirOrderBeforeTheCopyStarts() {
        val tracker = MoveCopyTracker(to, listOf(s0, s1, s2))
        val sources = tracker.sources()
        assertEquals(listOf(s0, s1, s2), sources.map { it.relay })
        assertEquals(List(3) { CheckStatus.NOT_TESTED }, sources.map { it.status })
        assertEquals(0, tracker.total())
    }

    @Test
    fun runningFirstThenFinishedByNewEventsThenFailedThenWaiting() {
        val tracker = MoveCopyTracker(to, listOf(s0, s1, s2, s3, s4))
        // s0 finishes with 1 new event, s1 fails, s2 finishes with 3, s3 is still running, s4 waits.
        tracker.onSourceStart(s0)
        tracker.copy(1, s0)
        tracker.onSourceComplete(s0)
        tracker.onSourceStart(s1)
        tracker.onSourceError(s1, "connection refused")
        tracker.onSourceStart(s2)
        (2..4).forEach { tracker.copy(it, s2) }
        tracker.onSourceComplete(s2)
        tracker.onSourceStart(s3)

        val sources = tracker.sources()
        assertEquals(listOf(s3, s2, s0, s1, s4), sources.map { it.relay })
        assertEquals(
            listOf(CheckStatus.RUNNING, CheckStatus.GOOD, CheckStatus.GOOD, CheckStatus.BAD, CheckStatus.NOT_TESTED),
            sources.map { it.status },
        )
        assertEquals(listOf(0, 3, 1, 0, 0), sources.map { it.newEvents })
    }

    @Test
    fun finishedSourcesWithTheSameCountKeepTheirSourceOrder() {
        val tracker = MoveCopyTracker(to, listOf(s0, s1, s2))
        listOf(s2, s1, s0).forEach {
            tracker.onSourceStart(it)
            tracker.onSourceComplete(it)
        }
        assertEquals(listOf(s0, s1, s2), tracker.sources().map { it.relay })
    }

    @Test
    fun aFailedSourceStaysFailedWhenItCompletes() {
        val tracker = MoveCopyTracker(to, listOf(s0))
        tracker.onSourceStart(s0)
        tracker.onSourceError(s0, "boom")
        tracker.onSourceComplete(s0)
        assertEquals(CheckStatus.BAD, tracker.sources().single().status)
    }

    @Test
    fun countsOnlyTheDestinationsAnswers() {
        val tracker = MoveCopyTracker(to, listOf(s0, s1))
        tracker.onSourceStart(s0)
        tracker.copy(1, s0)
        tracker.copy(2, s0, CopyOutcome.ALREADY_THERE)
        tracker.copy(3, s0, CopyOutcome.REFUSED)
        // Another target's answer is not the Move's.
        tracker.onTargetResult(event(1).id, other, CopyOutcome.REFUSED, s0)
        // A second source delivering the same event is not a new one.
        tracker.onEventFound(event(1), s1, setOf(CopyCategory.AUTHORED), isNew = false)
        // An id every target holds, skipped over NIP-77, still counts toward the total.
        tracker.onSkippedEverywhere(event(4).id, s1)

        assertEquals(1, tracker.copied())
        assertEquals(1, tracker.alreadyThere())
        assertEquals(1, tracker.refused())
        assertEquals(4, tracker.total())
        val bySource = tracker.sources().associateBy { it.relay }
        assertEquals(3, bySource.getValue(s0).found)
        assertEquals(1, bySource.getValue(s0).newEvents, "only COPIED credits the source")
        assertEquals(2, bySource.getValue(s1).found)
        assertEquals(0, bySource.getValue(s1).newEvents)
    }

    @Test
    fun pagesAndNegentropyShowWhileASourceRuns() {
        val tracker = MoveCopyTracker(to, listOf(s0, s1))
        tracker.onSourceStart(s0)
        tracker.onSourceNegentropy(s0, true)
        assertEquals(s0, tracker.reconcilingSource())
        assertEquals(true, tracker.sources().first { it.relay == s0 }.negentropy)

        tracker.onSourceNegentropy(s0, false)
        tracker.onSourcePage(s0, 1_700_000_500L)
        tracker.onSourcePage(s0, 1_700_000_100L)
        assertNull(tracker.reconcilingSource())
        val s0Progress = tracker.sources().first { it.relay == s0 }
        assertEquals(2, s0Progress.pages)
        assertEquals(1_700_000_100L, s0Progress.pageUntil)

        // A source that finishes while reconciling stops showing as reconciling.
        tracker.onSourceStart(s1)
        tracker.onSourceNegentropy(s1, true)
        tracker.onSourceComplete(s1)
        assertNull(tracker.reconcilingSource())
        assertEquals(false, tracker.sources().first { it.relay == s1 }.negentropy)
    }

    @Test
    fun relaysThatAreNotSourcesAreIgnored() {
        val tracker = MoveCopyTracker(to, listOf(s0))
        tracker.onSourceStart(s4)
        tracker.onSourceError(s4, "x")
        tracker.onSourcePage(s4, 1)
        tracker.onSourceComplete(s4)
        tracker.onEventFound(event(1), s4, setOf(CopyCategory.AUTHORED), isNew = true)
        tracker.onTargetResult(event(1).id, to, CopyOutcome.COPIED, s4)
        assertEquals(listOf(s0), tracker.sources().map { it.relay })
        // The totals still count: the event did reach the destination.
        assertEquals(1, tracker.total())
        assertEquals(1, tracker.copied())
    }
}
