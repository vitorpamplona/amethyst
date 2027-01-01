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
package com.vitorpamplona.amethyst.commons.model.cache

import com.vitorpamplona.amethyst.commons.model.nip51Lists.subscribedMuteSetsList.LogCapture
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip46RemoteSigner.NostrConnectEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderMessageEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.PaymentReceiptEvent
import com.vitorpamplona.quartz.utils.EventFactory
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.LogLevel
import com.vitorpamplona.quartz.utils.LogSink
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Events of a kind quartz has no class for are kept so the fallback card can draw them: a regular
 * one by its id, a replaceable or addressable one at its address (newest version wins), and an
 * ephemeral one not at all.
 *
 * Stored events go in through [NotePins], or a GC could drop a note nothing else references, such
 * as the older version of an addressable, before the lookup.
 */
class EventCacheUnknownKindTest {
    private val alice = "460c25e682fda7832b52d1f22d3d22b3176d972f60dcdc3212ed8c92ef85065c"

    private val pins = NotePins()

    private fun event(
        idSeed: Char,
        kind: Int,
        createdAt: Long,
        tags: Array<Array<String>> = emptyArray(),
    ): Event = EventFactory.create(idSeed.toString().repeat(64), alice, createdAt, kind, tags, "", "0".repeat(128))

    @Test
    fun regularUnknownKindIsKeptById() {
        val cache = EventCache()
        val e = event('1', 4_242, 1_000)
        assertTrue(pins.consume(cache, e))
        assertEquals(e, cache.getNoteIfExists(e.id)?.event)
    }

    @Test
    fun addressableUnknownKindLivesAtItsAddressAndTheNewestWins() {
        val cache = EventCache()
        val v1 = event('1', 35_123, 1_000, arrayOf(arrayOf("d", "bread")))
        val v2 = event('2', 35_123, 2_000, arrayOf(arrayOf("d", "bread")))
        val address = Address(35_123, alice, "bread")
        pins.consume(cache, v2, address = address)
        pins.consume(cache, v1, address = address)

        assertEquals(v2.id, cache.getAddressableNoteIfExists(address)?.event?.id)
        // Each version is still reachable by its id, as an nevent link would ask for it.
        assertEquals(v1.id, cache.getNoteIfExists(v1.id)?.event?.id)
    }

    @Test
    fun replaceableUnknownKindLivesAtItsAddress() {
        val cache = EventCache()
        val e = event('3', 17_777, 1_000)
        val address = Address(17_777, alice, "")
        pins.consume(cache, e, address = address)
        assertEquals(e.id, cache.getAddressableNoteIfExists(address)?.event?.id)
    }

    /** An order carries an address and a phone number: it is kept for the chat and My Orders, and never quoted in the log. */
    @Test
    fun openMarketsOrderRumorsAreKeptAndNeverLogged() {
        val cache = EventCache()
        val order = arrayOf("order", "o-1")

        fun rumor(
            idSeed: Char,
            kind: Int,
            vararg tags: Array<String>,
        ): Event = EventFactory.create(idSeed.toString().repeat(64), alice, 1_000, kind, arrayOf(order, *tags), "SECRET", "")

        val creation = rumor('5', 16, arrayOf("type", "1"))
        val receipt = rumor('6', 17, arrayOf("payment", "lightning", "lnbc1", "00"))
        assertIs<OrderMessageEvent>(creation)
        assertIs<PaymentReceiptEvent>(receipt)
        val log =
            LogCapture().apply {
                capture {
                    assertTrue(cache.justConsume(creation, null, true))
                    assertTrue(cache.justConsume(receipt, null, true))
                }
            }
        assertIs<OrderMessageEvent>(cache.getNoteIfExists(creation.id)?.event)
        assertIs<PaymentReceiptEvent>(cache.getNoteIfExists(receipt.id)?.event)
        assertFalse(log.lines.any { "SECRET" in it.toString() }, log.lines.toString())
    }

    /** A sealed rumor's text is private, whatever its kind: the "not supported" line must not quote it. */
    @Test
    fun anUnsupportedPrivateRumorIsNotQuotedInTheLog() {
        val cache = EventCache()

        fun shopstrCart(sig: String): Event = EventFactory.create("9".repeat(64), alice, 1_000, 30_405, arrayOf(arrayOf("d", "cart")), "SECRET", sig)

        fun logged(block: () -> Unit) = LogCapture().apply { capture(block) }.lines.map { it.toString() }

        val private = logged { assertFalse(cache.justConsume(shopstrCart(sig = ""), null, true)) }
        assertFalse(private.any { "SECRET" in it }, private.toString())
        assertTrue(private.any { "30405" in it }, "the kind is still reported")

        val public = logged { assertFalse(cache.justConsume(shopstrCart(sig = "0".repeat(128)), null, true)) }
        assertTrue(public.any { "SECRET" in it }, "a public event is still quoted")
    }

    @Test
    fun anInactiveListingIsKeptBesideTheActiveOne() {
        val cache = EventCache()
        val tags = arrayOf(arrayOf("d", "socks"), arrayOf("title", "Socks"))
        val active = event('7', 30_402, 1_000, tags)
        val inactive = event('8', 30_403, 2_000, tags)
        pins.consume(cache, active, address = Address(30_402, alice, "socks"))
        pins.consume(cache, inactive, address = Address(30_403, alice, "socks"))

        assertEquals(active.id, cache.getAddressableNoteIfExists(Address(30_402, alice, "socks"))?.event?.id)
        assertEquals(inactive.id, cache.getAddressableNoteIfExists(Address(30_403, alice, "socks"))?.event?.id)
    }

    @Test
    fun ephemeralUnknownKindIsNotKept() {
        val cache = EventCache()
        val e = event('4', 24_242, 1_000)
        assertFalse(cache.justConsume(e, null, true))
        assertNull(cache.getNoteIfExists(e.id)?.event)
    }

    /** `amy bunker` sees one per request: each was dumped whole as "Event Not Supported". */
    @Test
    fun remoteSignerTrafficIsNotStoredAndNotWarnedAbout() {
        val previous = Log.sink
        val warned = mutableListOf<String>()
        Log.sink =
            LogSink { level, tag, message, throwable ->
                if (level >= LogLevel.WARN && "24133" in message) warned += "$tag $message"
                previous.log(level, tag, message, throwable)
            }
        try {
            val e = event('5', NostrConnectEvent.KIND, 1_000)
            assertFalse(EventCache().justConsume(e, null, true))
            assertEquals(emptyList(), warned)
        } finally {
            Log.sink = previous
        }
    }
}
