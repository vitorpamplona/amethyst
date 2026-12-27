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
package com.vitorpamplona.amethyst.commons.relays.eventsync

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class CopyWindowTest {
    private val source = NormalizedRelayUrl("wss://source.example/")
    private val one = NormalizedRelayUrl("wss://one.example/")
    private val two = NormalizedRelayUrl("wss://two.example/")

    private fun event(
        n: Int,
        content: String = "",
    ) = Event(n.toString().padStart(64, '0'), "a".repeat(64), 1, 1, emptyArray(), content, "")

    private class Log : CopyWindow.Listener {
        val sent = mutableListOf<Pair<HexKey, NormalizedRelayUrl>>()
        val answers = mutableListOf<Pair<NormalizedRelayUrl, CopyOutcome>>()
        val settled = mutableListOf<HexKey>()
        val out = mutableListOf<Pair<NormalizedRelayUrl, CopyWindow.Out>>()

        override fun onSent(
            id: HexKey,
            target: NormalizedRelayUrl,
        ) {
            sent += id to target
        }

        override fun onAnswer(
            id: HexKey,
            target: NormalizedRelayUrl,
            outcome: CopyOutcome,
            source: NormalizedRelayUrl,
        ) {
            answers += target to outcome
        }

        override fun onSettled(id: HexKey) {
            settled += id
        }

        override fun onTargetOut(
            target: NormalizedRelayUrl,
            why: CopyWindow.Out,
        ) {
            out += target to why
        }
    }

    private val log = Log()

    private fun window(
        silenceMs: Long = 60_000,
        maxEvents: Int = 500,
        maxBytes: Long = 1_000_000,
    ) = CopyWindow(silenceMs, owedTo = { setOf(one, two) }, log, maxEvents, maxBytes)

    @Test
    fun anEventStaysUntilItsLastTargetSettles() =
        runTest {
            val window = window(maxEvents = 1)
            window.admit(event(1), source, setOf(one, two))
            val next = async { window.admit(event(2), source, setOf(one)) }

            window.answered(event(1).id, one, CopyOutcome.COPIED)
            runCurrent()
            assertFalse(next.isCompleted, "two still owes an answer")
            assertTrue(log.settled.isEmpty())

            window.answered(event(1).id, two, CopyOutcome.ALREADY_THERE)
            assertEquals(setOf(one), next.await())
            assertEquals(listOf(event(1).id), log.settled)
            assertEquals(listOf(one to CopyOutcome.COPIED, two to CopyOutcome.ALREADY_THERE), log.answers)
            assertEquals(2, log.sent.size, "an answer proves the send")
        }

    @Test
    fun largeEventsFillTheWindowByTheirSize() =
        runTest {
            val window = window(maxBytes = 10_000)
            window.admit(event(1, "x".repeat(50_000)), source, setOf(one))
            val next = async { window.admit(event(2), source, setOf(one)) }
            runCurrent()
            assertFalse(next.isCompleted, "an event larger than the window goes alone")
            window.answered(event(1).id, one, CopyOutcome.COPIED)
            assertEquals(setOf(one), next.await())
        }

    @Test
    fun aRefusalTheClientWillRetryIsNotTheVerdict() =
        runTest {
            val window = window()
            window.admit(event(1), source, setOf(one, two))
            window.refusedForNow(event(1).id, one, 0)
            window.refusedForNow(event(1).id, two, 0)
            assertTrue(log.answers.isEmpty())

            window.answered(event(1).id, one, CopyOutcome.COPIED)
            window.gaveUp(event(1).id, two)
            assertEquals(listOf(one to CopyOutcome.COPIED, two to CopyOutcome.REFUSED), log.answers)
        }

    @Test
    fun whatATargetPutsOffIsSentAgainAndGivenUpWhenItTakesNone() =
        runTest {
            val window = CopyWindow(silenceMs = 60_000, owedTo = { emptySet() }, log, putOffPauseMs = 0)
            val ends = mutableListOf<CopyWindow.End>()
            window.admit(event(1), source, setOf(one, two)) { _, end -> ends += end }
            assertTrue(window.hold(event(1).id, setOf(one, two)).isEmpty())
            window.putOff(event(1).id, one, "rate-limited: slow down")
            assertTrue(log.settled.isEmpty(), "that is no verdict")

            window.admit(event(2), source, setOf(one, two)) { _, end -> ends += end }
            assertEquals(setOf(one), window.hold(event(2).id, setOf(one, two)), "it waits with the first")
            assertEquals(mapOf(one to listOf(event(1).id, event(2).id)), window.due().mapValues { (_, events) -> events.map { it.id } })
            assertTrue(window.due().isEmpty(), "until it answers those")

            window.answered(event(1).id, one, CopyOutcome.COPIED)
            repeat(CopyWindow.MAX_FRUITLESS + 1) {
                window.putOff(event(2).id, one, "rate-limited: slow down")
                assertEquals(listOf(event(2).id), window.due().getValue(one).map { it.id })
            }
            window.putOff(event(2).id, one, "rate-limited: slow down")
            assertTrue(window.due().isEmpty())
            assertEquals(listOf(one to CopyWindow.Out.THROTTLED), log.out)
            assertEquals(listOf(CopyWindow.End.ANSWERED, CopyWindow.End.PUT_OFF), ends)
            assertEquals(listOf(one to CopyOutcome.COPIED), log.answers)
        }

    @Test
    fun aSilentTargetGetsNoMoreEventsUntilItAnswersAgain() =
        runTest {
            val window = window(silenceMs = 50)
            window.admit(event(1), source, setOf(one))
            window.drain()
            assertEquals(listOf(event(1).id), log.settled)
            assertTrue(log.answers.isEmpty(), "it never answered")

            assertEquals(setOf(two), window.admit(event(2), source, setOf(one, two)))
            assertEquals(emptySet(), window.admit(event(3), source, setOf(one)))

            window.answered(event(1).id, one, CopyOutcome.COPIED)
            assertEquals(setOf(one), window.admit(event(4), source, setOf(one)))
        }

    @Test
    fun aTargetThatKeepsTheOthersWaitingIsSetAside() =
        runTest {
            val window = CopyWindow(60_000, owedTo = { setOf(one, two) }, log, maxEvents = 4, maxBytes = 1_000_000, lagMs = 50, clock = testScheduler.timeSource)
            repeat(4) { window.admit(event(it), source, setOf(one, two)) }
            repeat(4) { window.answered(event(it).id, one, CopyOutcome.COPIED) }

            // Two holds all four places, and one has nothing to do.
            assertEquals(setOf(one), window.admit(event(4), source, setOf(one, two)))
            assertEquals(listOf(two to CopyWindow.Out.BEHIND), log.out)

            // Its backlog is still its own to answer.
            window.answered(event(4).id, one, CopyOutcome.COPIED)
            repeat(4) { window.answered(event(it).id, two, CopyOutcome.COPIED) }
            window.drain()
            assertEquals(9, log.answers.size)
            assertEquals(emptySet(), window.admit(event(5), source, setOf(two)), "until the end of the copy")
        }

    @Test
    fun theOnlyTargetIsNeverSetAside() =
        runTest {
            val window = CopyWindow(60_000, owedTo = { setOf(one) }, log, maxEvents = 1, maxBytes = 1_000_000, lagMs = 0, clock = testScheduler.timeSource)
            window.admit(event(1), source, setOf(one))
            val next = async { window.admit(event(2), source, setOf(one)) }
            runCurrent()
            window.answered(event(1).id, one, CopyOutcome.COPIED)
            assertEquals(setOf(one), next.await())
            assertTrue(log.out.isEmpty())
        }

    @Test
    fun howAnEventEndedIsToldToWhoSentIt() =
        runTest {
            val window = window()
            val ends = mutableListOf<Pair<NormalizedRelayUrl, CopyWindow.End>>()

            suspend fun send(n: Int) = window.admit(event(n), source, setOf(one)) { target, end -> ends += target to end }
            send(1)
            window.answered(event(1).id, one, CopyOutcome.REFUSED)
            send(2)
            window.sent(event(2).id, one)
            window.gaveUp(event(2).id, one)
            send(3)
            window.refusedForNow(event(3).id, one, 1_000, throttled = true)
            window.gaveUp(event(3).id, one)
            assertEquals(listOf(CopyWindow.End.ANSWERED, CopyWindow.End.LOST, CopyWindow.End.PUT_OFF), ends.map { it.second })
            assertTrue(log.out.isEmpty(), "one event lost is not a relay gone")
        }

    @Test
    fun anEventStillWaitingForASlowTargetHoldsNoOtherSourceBack() =
        runTest {
            val window = CopyWindow(60_000, owedTo = { setOf(one, two) }, log, maxEvents = 4, maxBytes = 1_000_000, lagMs = 50, clock = testScheduler.timeSource)
            repeat(4) { window.admit(event(it), source, setOf(one, two)) }
            repeat(4) { window.answered(event(it).id, one, CopyOutcome.COPIED) }
            window.admit(event(4), source, setOf(one, two))
            assertEquals(listOf(two to CopyWindow.Out.BEHIND), log.out)

            // The other walk has the same event for one, while two still owes the first an answer.
            val again = async { window.admit(event(0), source, setOf(one)) }
            runCurrent()
            val other = async { window.admit(event(5), source, setOf(one)) }
            runCurrent()
            assertFalse(again.isCompleted, "one entry per event")
            assertTrue(other.isCompleted, "there is room for an unrelated event")

            window.answered(event(0).id, two, CopyOutcome.COPIED)
            assertEquals(setOf(one), again.await())
        }

    @Test
    fun aTargetThatLosesEveryEventIsGoneEvenOneAtATime() =
        runTest {
            val window = window()
            repeat(CopyWindow.LOST_IN_A_ROW) {
                window.admit(event(it), source, setOf(one))
                window.sent(event(it).id, one)
                window.gaveUp(event(it).id, one)
            }
            assertEquals(listOf(one to CopyWindow.Out.SILENT), log.out)
        }
}
