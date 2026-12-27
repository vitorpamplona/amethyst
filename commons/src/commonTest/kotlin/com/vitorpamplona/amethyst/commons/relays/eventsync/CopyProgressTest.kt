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

import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CopyProgressTest {
    private val source = NormalizedRelayUrl("wss://source.example/")
    private val one = NormalizedRelayUrl("wss://one.example/")
    private val two = NormalizedRelayUrl("wss://two.example/")

    private fun lane(target: NormalizedRelayUrl) = CopyLane(CopyWalk.AUTHORED, source, target)

    private fun CopyProgress.read(vararg targets: NormalizedRelayUrl) = start(CopyWalk.AUTHORED, source, targets.toSet())

    @Test
    fun aPositionMovesOnceEveryEventAboveItWasAnswered() {
        val progress = CopyProgress()
        val reading = assertNotNull(progress.read(one, two))
        assertNull(reading.from, "from the top")

        val first = reading.open(setOf(one, two))
        reading.pageEnded(900)
        val second = reading.open(setOf(one))
        reading.pageEnded(800)
        assertTrue(progress.positions().isEmpty())

        first.end(two, delivered = true)
        assertEquals(mapOf(lane(two) to 800L), progress.positions(), "nothing of the second page was for two")

        second.end(one, delivered = true)
        assertEquals(mapOf(lane(two) to 800L), progress.positions(), "one still owes the first page")
        first.end(one, delivered = true)
        assertEquals(800L, progress.positions()[lane(one)])

        reading.finished()
        assertTrue(progress.isDone(lane(one)) && progress.isDone(lane(two)))
        assertNull(progress.read(one, two), "nothing left to read")
    }

    @Test
    fun aLostEventHoldsItsLaneWhereItWas() {
        val progress = CopyProgress()
        val reading = assertNotNull(progress.read(one, two))
        reading.pageEnded(900)
        val ticket = reading.open(setOf(one, two))
        reading.pageEnded(800)
        ticket.end(one, delivered = false)
        ticket.end(two, delivered = true)
        reading.pageEnded(700)
        reading.finished()
        assertEquals(mapOf(lane(one) to 900L, lane(two) to CopyProgress.DONE), progress.positions())
    }

    @Test
    fun aClosedTargetIsReadForAgainFromItsOwnPosition() {
        val progress = CopyProgress()
        val reading = assertNotNull(progress.read(one, two))
        reading.pageEnded(900)
        progress.close(one)
        assertEquals(setOf(two), reading.targets())
        assertEquals(setOf(two), reading.lacking(850, setOf(one, two)))
        reading.pageEnded(800)
        assertNull(progress.read(one), "closed for this pass")

        progress.startPass()
        val again = assertNotNull(progress.read(one, two))
        assertEquals(900L, again.from, "the one furthest behind")
        assertEquals(setOf(one), again.lacking(850, setOf(one, two)))
        assertEquals(setOf(one, two), again.lacking(800, setOf(one, two)), "the boundary second is read again")
    }

    @Test
    fun aWalkCutShortKeepsThePagesBeforeIt() {
        val progress = CopyProgress(mapOf(lane(one) to 1_000L))
        val reading = assertNotNull(progress.read(one))
        assertEquals(1_000L, reading.from)
        reading.pageEnded(900)
        val ticket = reading.open(setOf(one))
        reading.interrupted()
        ticket.end(one, delivered = true)
        assertEquals(mapOf(lane(one) to 900L), progress.positions())
        assertEquals(900L, assertNotNull(progress.read(one)).from)
    }

    @Test
    fun aWalkCutShortOnItsFirstPageStaysAtTheTop() {
        val progress = CopyProgress()
        assertNotNull(progress.read(one)).interrupted()
        assertTrue(progress.positions().isEmpty())
    }
}
