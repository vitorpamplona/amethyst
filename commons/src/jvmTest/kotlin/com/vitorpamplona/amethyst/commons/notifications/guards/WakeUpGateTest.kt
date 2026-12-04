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
package com.vitorpamplona.amethyst.commons.notifications.guards

import com.vitorpamplona.quartz.experimental.notifications.wake.WakeUpEvent
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WakeUpGateTest {
    private var now = 5_000_000L
    private val gate = WakeUpGate(nowMs = { now })
    private val me = NostrSignerInternal(KeyPair())
    private val stranger = NostrSignerInternal(KeyPair())
    private var counter = 0

    private fun wake(
        signer: NostrSignerInternal = stranger,
        extraEvents: Int = 0,
    ): WakeUpEvent =
        runBlocking {
            val subject = stranger.sign(TextNoteEvent.build("subject ${counter++}"))
            signer.sign(
                WakeUpEvent.build(EventHintBundle(subject)) {
                    repeat(extraEvents) { i -> add(arrayOf("e", i.toString(16).padStart(64, '0'))) }
                    repeat(extraEvents) { i -> add(arrayOf("p", (i + 1).toString(16).padStart(64, '0'))) }
                },
            )
        }

    @Test
    fun aWakeUpFromAnUnknownKeyIsNotTrusted() {
        assertFalse(gate.isTrustedSource(wake(), setOf(me.pubKey)))
    }

    @Test
    fun aWakeUpUnwrappedFromAPushIsTrustedForAWhile() {
        val event = wake()
        gate.markFromPush(event.id)
        assertTrue(gate.isTrustedSource(event, setOf(me.pubKey)))
        now += WakeUpGate.PUSH_ORIGIN_TTL_MS + 1
        assertFalse(gate.isTrustedSource(event, setOf(me.pubKey)))
    }

    @Test
    fun aWakeUpSignedByMyOwnKeyIsTrusted() {
        assertTrue(gate.isTrustedSource(wake(signer = me), setOf(me.pubKey)))
    }

    @Test
    fun oneWindowPerAccountAndEachWakeUpOnce() {
        val account = me.pubKey
        val first = wake()
        val second = wake()
        assertTrue(gate.tryBeginWindow(account, first))
        assertFalse(gate.tryBeginWindow(account, second), "waits for the open window")
        assertTrue(gate.tryBeginWindow(stranger.pubKey, second), "another account has its own window")
        assertEquals(listOf(second), gate.finishWindow(account), "handed over for one more window")
        assertEquals(emptyList(), gate.finishWindow(account))
        assertFalse(gate.tryBeginWindow(account, first), "the same WakeUp never opens a second window")
        assertTrue(gate.tryBeginWindow(account, wake()))
    }

    @Test
    fun aWakeUpThatLandsDuringAWindowIsNotLost() {
        val account = me.pubKey
        val first = wake()
        val second = wake()
        val third = wake()
        assertTrue(gate.tryBeginWindow(account, first))
        assertFalse(gate.tryBeginWindow(account, second))
        assertFalse(gate.tryBeginWindow(account, third))

        // The queued ones run together in one more window, which looks up what each one named.
        val next = gate.finishWindow(account)
        assertEquals(listOf(second, third), next)
        val looksUp = WakeUpGate.referencedEventsOf(next).map { it.eventId }
        assertTrue(second.events().all { it.eventId in looksUp })
        assertTrue(third.events().all { it.eventId in looksUp })

        // That window still holds the account: a fourth waits for it.
        val fourth = wake()
        assertFalse(gate.tryBeginWindow(account, fourth))
        assertEquals(listOf(fourth), gate.finishWindow(account))
        assertEquals(emptyList(), gate.finishWindow(account))
    }

    @Test
    fun aFailedWindowLetsTheNextWakeUpIn() {
        val account = me.pubKey
        assertTrue(gate.tryBeginWindow(account, wake()))
        assertFalse(gate.tryBeginWindow(account, wake()))
        gate.endWindow(account)
        assertTrue(gate.tryBeginWindow(account, wake()))
    }

    @Test
    fun aWindowThatIsNeverEndedStopsBlockingAfterItsLease() {
        val account = me.pubKey
        assertTrue(gate.tryBeginWindow(account, wake()))
        now += WakeUpGate.WINDOW_LEASE_MS + 1
        assertTrue(gate.tryBeginWindow(account, wake()))
    }

    @Test
    fun referencedEventsAndAuthorsAreCapped() {
        val event = wake(extraEvents = 500)
        val events = WakeUpGate.referencedEvents(event)
        assertEquals(WakeUpGate.MAX_REFERENCED, events.size)
        assertEquals(WakeUpGate.MAX_REFERENCED, WakeUpGate.referencedAuthors(event, events).size)
    }
}
