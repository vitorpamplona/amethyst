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
}
