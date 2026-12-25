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
package com.vitorpamplona.amethyst.commons.relayClient.nip17Dm

import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.EphemeralGiftWrapEvent
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The account's gift-wrap subscription picks the narrowest filter the enabled features need: NIP-17 and
 * Marmot both take every kind-1059 wrap (Welcomes carry no distinguishing tag), and Concord alone asks
 * for `k=3313` invites only. Ephemeral wraps (21059) have a filter and a REQ of their own.
 */
class GiftWrapInboxTest {
    private val me = "aa".repeat(32)
    private val relay = NormalizedRelayUrl("wss://inbox.example/")

    @Test
    fun nip17TakesEveryWrapWhateverElseIsOn() {
        for (marmot in listOf(true, false)) {
            for (concord in listOf(true, false)) {
                assertEquals(GiftWrapInbox.EVERYTHING, GiftWrapInbox.choose(nip17 = true, marmot = marmot, concord = concord))
            }
        }
    }

    @Test
    fun withoutNip17MarmotNeedsAllWrapsAndCoversConcordToo() {
        assertEquals(GiftWrapInbox.MARMOT_WELCOMES, GiftWrapInbox.choose(nip17 = false, marmot = true, concord = true))
        assertEquals(GiftWrapInbox.MARMOT_WELCOMES, GiftWrapInbox.choose(nip17 = false, marmot = true, concord = false))
    }

    @Test
    fun concordAloneOnlyAsksForInvites() {
        assertEquals(GiftWrapInbox.CONCORD_INVITES, GiftWrapInbox.choose(nip17 = false, marmot = false, concord = true))
        assertEquals(GiftWrapInbox.NONE, GiftWrapInbox.choose(nip17 = false, marmot = false, concord = false))
    }

    /** Why it matters: see [filterGiftWrapsToPubkey]. */
    @Test
    fun giftWrapsAreAskedForAlone() {
        val filter = filterGiftWrapsToPubkey(relay, me, since = null).single()
        assertEquals(listOf(GiftWrapEvent.KIND), filter.filter.kinds)
    }

    @Test
    fun ephemeralWrapsHaveAFilterOfTheirOwn() {
        val since = 1_000_000L
        val filter = filterEphemeralWrapsToPubkey(relay, me, since).single()
        assertEquals(relay, filter.relay)
        assertEquals(listOf(EphemeralGiftWrapEvent.KIND), filter.filter.kinds)
        assertEquals(listOf(me), filter.filter.tags?.get("p"))
        assertEquals(since - TimeUtils.twoDays(), filter.filter.since)
    }

    @Test
    fun marmotWelcomeFilterSkipsEphemeralWraps() {
        val since = 1_000_000L
        val filter = filterMarmotWelcomesToPubkey(relay, me, since).single()
        assertEquals(relay, filter.relay)
        assertEquals(listOf(GiftWrapEvent.KIND), filter.filter.kinds)
        assertFalse(EphemeralGiftWrapEvent.KIND in filter.filter.kinds.orEmpty())
        assertEquals(listOf(me), filter.filter.tags?.get("p"))
        // Same backdate widening as the NIP-17 filter.
        assertEquals(since - TimeUtils.twoDays(), filter.filter.since)
    }

    @Test
    fun concordInviteFilterOnlyAsksForTaggedInvites() {
        val filter = filterConcordDirectInvitesToPubkey(relay, me, since = null).single()
        assertEquals(listOf(GiftWrapEvent.KIND), filter.filter.kinds)
        assertEquals(listOf(me), filter.filter.tags?.get("p"))
        assertEquals(listOf("3313"), filter.filter.tags?.get("k"))
        assertNull(filter.filter.since)
    }

    @Test
    fun wideInboxesSendNoSeparateInviteFilter() {
        val relays = listOf(relay, NormalizedRelayUrl("wss://inbox2.example/"))
        for (inbox in listOf(GiftWrapInbox.EVERYTHING, GiftWrapInbox.MARMOT_WELCOMES)) {
            // A cold invite cursor (null = all time) must not open an all-time `k=3313` REQ beside the tail.
            val filters = giftWrapInboxFilters(inbox, relays, me, since = 1_000_000L) { null }
            assertEquals(relays.size, filters.size, "$inbox: one filter per relay")
            assertTrue(filters.none { it.filter.tags?.containsKey("k") == true }, "$inbox: no k=3313 filter")
            assertTrue(filters.all { GiftWrapEvent.KIND in it.filter.kinds.orEmpty() }, "$inbox: tail carries kind 1059")
        }
    }

    @Test
    fun concordOnlyInboxAsksForInvitesFromTheCursor() {
        val filters = giftWrapInboxFilters(GiftWrapInbox.CONCORD_INVITES, listOf(relay), me, since = 1_000_000L) { 42L }
        val filter = filters.single()
        assertEquals(listOf("3313"), filter.filter.tags?.get("k"))
        assertEquals(42L, filter.filter.since)
    }

    @Test
    fun noInboxAsksForNothing() {
        assertTrue(giftWrapInboxFilters(GiftWrapInbox.NONE, listOf(relay), me, since = 1L) { 1L }.isEmpty())
    }
}
