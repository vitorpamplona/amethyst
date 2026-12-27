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
package com.vitorpamplona.amethyst.commons.model.cordnGroups

import com.vitorpamplona.cordn.spec02Envelopes.CordnDeliveredMessage
import com.vitorpamplona.cordn.spec02Envelopes.CordnEnvelope
import com.vitorpamplona.cordn.spec02Envelopes.CordnMessageKinds
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CordnSystemEventTest {
    private val alice = "a".repeat(64)
    private val bob = "b".repeat(64)

    private fun message(
        id: String,
        cursor: Long,
    ) = CordnDeliveredMessage(
        CordnEnvelope(id = id.padEnd(64, '0'), pubKey = alice, createdAt = cursor, kind = CordnMessageKinds.TEXT, tags = emptyArray(), content = id),
        cursor,
    )

    @Test
    fun betweenListsAdditionsRemovalsAndARename() {
        val events =
            CordnSystemEvent.between(
                CordnSystemEvent.Snapshot("Old", listOf(alice)),
                CordnSystemEvent.Snapshot("New", listOf(bob)),
                cursor = 4,
            )
        assertEquals(
            listOf(CordnSystemEvent.MemberAdded(4, bob), CordnSystemEvent.MemberRemoved(4, alice), CordnSystemEvent.Renamed(4, "New")),
            events,
        )
    }

    @Test
    fun aChangedAdminListIsOneRowNamingWhoChangedIt() {
        // cordn-web and Staircase both say "X changed group admins", for any change to the list.
        val before = CordnSystemEvent.Snapshot("G", listOf(alice, bob), admins = listOf(alice))
        assertEquals(
            listOf(CordnSystemEvent.AdminsChanged(7, by = alice)),
            CordnSystemEvent.between(before, before.copy(admins = listOf(alice, bob)), cursor = 7, by = alice),
        )
        assertEquals(emptyList(), CordnSystemEvent.between(before, before.copy(admins = listOf(alice)), cursor = 7), "same list, no row")
        assertEquals(emptyList(), CordnSystemEvent.between(before, before.copy(admins = null), cursor = 7), "not read, no row")
        assertEquals(emptyList(), CordnSystemEvent.between(before.copy(admins = listOf(bob, alice)), before.copy(admins = listOf(alice, bob)), cursor = 7), "reordered only")
        val events = listOf(CordnSystemEvent.AdminsChanged(7, by = alice), CordnSystemEvent.AdminsChanged(8))
        assertEquals(events, CordnSystemEventCodec.decode(CordnSystemEventCodec.encode(events)))
    }

    @Test
    fun anEventSitsAboveTheFirstMessageAtOrAfterItsCursor() {
        val m1 = message("m1", 1)
        val m5 = message("m5", 5)
        val added = CordnSystemEvent.MemberAdded(5, bob)
        val renamed = CordnSystemEvent.Renamed(3, "x")
        val late = CordnSystemEvent.MemberRemoved(9, bob)

        val placement = CordnSystemPlacement.of(listOf(m1, m5), listOf(renamed, added, late))

        assertEquals(listOf<CordnSystemEvent>(renamed, added), placement.above[m5.envelope.id])
        assertEquals(null, placement.above[m1.envelope.id])
        assertEquals(listOf<CordnSystemEvent>(late), placement.trailing)
    }

    @Test
    fun aLongHistoryPlacesEachEventWhereALinearScanWould() {
        val messages = (1L..999L step 2).map { message("m$it", it) }
        val events = (0L..1001L).map { CordnSystemEvent.Renamed(it, "n$it") }

        val placement = CordnSystemPlacement.of(messages, events)

        events.forEach { event ->
            val expected = messages.firstOrNull { it.cursor >= event.cursor }
            if (expected == null) {
                assertTrue(event in placement.trailing)
            } else {
                assertTrue(event in placement.above.getValue(expected.envelope.id))
            }
        }
    }

    @Test
    fun betweenNamesTheCommitterOnEveryEvent() {
        val events =
            CordnSystemEvent.between(
                CordnSystemEvent.Snapshot("Old", listOf(alice)),
                CordnSystemEvent.Snapshot("New", listOf(alice, bob)),
                cursor = 4,
                by = alice,
            )
        assertEquals(
            listOf(CordnSystemEvent.MemberAdded(4, bob, by = alice), CordnSystemEvent.Renamed(4, "New", by = alice)),
            events,
        )
    }

    @Test
    fun theCodecRoundTripsEveryEventWithAndWithoutAnActor() {
        val events =
            listOf(
                CordnSystemEvent.MemberAdded(4, bob, by = alice),
                CordnSystemEvent.MemberRemoved(5, alice),
                CordnSystemEvent.Renamed(6, "Tab\tand\nnew line \u00e9 \ud83d\ude00", by = bob),
            )
        assertEquals(events, CordnSystemEventCodec.decode(CordnSystemEventCodec.encode(events)))
    }

    @Test
    fun theCodecSkipsALineItCannotRead() {
        val good = CordnSystemEvent.MemberAdded(4, bob, by = alice)
        val bytes = (CordnSystemEventCodec.encode(listOf(good)).decodeToString() + "\nX\tnot\n9\tbad").encodeToByteArray()
        assertEquals(listOf<CordnSystemEvent>(good), CordnSystemEventCodec.decode(bytes))
        assertEquals(emptyList(), CordnSystemEventCodec.decode(byteArrayOf()))
    }

    @Test
    fun aMergeWritesOnlyWhatIsNewAndNeverOverAnUnknownVersion() {
        val old = CordnSystemEvent.MemberAdded(1, bob, alice)
        val new = CordnSystemEvent.Renamed(2, "x", bob)
        val saved = CordnSystemEventCodec.encode(listOf(old))

        assertEquals(listOf(old), CordnSystemEventCodec.decode(CordnSystemEventCodec.mergeForWrite(null, listOf(old))!!), "no file yet")
        assertEquals(listOf(old, new), CordnSystemEventCodec.decode(CordnSystemEventCodec.mergeForWrite(saved, listOf(new))!!))
        assertNull(CordnSystemEventCodec.mergeForWrite(saved, listOf(old)), "nothing new, nothing written")

        // Written by a newer build: this one cannot read it, so it must not replace it.
        val future = "cordn-system-events 2\nA\t1".encodeToByteArray()
        assertNull(CordnSystemEventCodec.decodeOrNull(future))
        assertNull(CordnSystemEventCodec.mergeForWrite(future, listOf(new)))
    }
}
