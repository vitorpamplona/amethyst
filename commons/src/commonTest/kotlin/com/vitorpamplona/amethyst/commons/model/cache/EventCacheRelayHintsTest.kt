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

import com.vitorpamplona.amethyst.commons.model.cache.IndexedHints.Role
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip02FollowList.ContactListEvent
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A relay that sent an event is a hint for that event and everything it links. Each relay counts
 * once per event, however many of its subscriptions deliver it, and none may be missed.
 */
class EventCacheRelayHintsTest {
    private val author = "a".repeat(64)
    private val friend = "b".repeat(64)
    private val other = "c".repeat(64)
    private val parent = "1".repeat(64)
    private val sig = "0".repeat(128)

    private val relayA = NormalizedRelayUrl("wss://a.example.com/")
    private val relayB = NormalizedRelayUrl("wss://b.example.com/")
    private val local = NormalizedRelayUrl("ws://192.168.1.10/")

    private val reply = TextNoteEvent("2".repeat(64), author, 1_000, arrayOf(arrayOf("e", parent, "", "root"), arrayOf("p", friend)), "hi", sig)

    @Test
    fun everyRelayThatSendsAnEventIsAHintForItAndItsLinks() {
        val cache = EventCache()
        val deliveries = listOf(relayA, relayA, relayB, local, relayA, relayB)
        deliveries.forEach { cache.justConsume(reply, it, true) }

        val both = setOf(relayA, relayB)
        assertEquals(both, cache.relayHints.hintsForEvent(reply.id).toSet())
        assertEquals(both, cache.relayHints.hintsForEvent(parent).toSet())
        assertEquals(both, cache.relayHints.hintsForKey(friend).toSet())
    }

    @Test
    fun aRelayThatOnlyConfirmedAnEventIsHintedOnceItSendsIt() {
        val cache = EventCache()
        cache.justConsume(reply, null, true)
        cache.markAsSeen(reply.id, relayA)
        cache.justConsume(reply, relayA, true)

        assertEquals(setOf(relayA), cache.relayHints.hintsForKey(friend).toSet())
    }

    @Test
    fun aNewVersionHintsWhatItLinksOnARelayThatSentTheOldOne() {
        val cache = EventCache()
        val v1 = ContactListEvent("3".repeat(64), author, 1_000, arrayOf(arrayOf("p", friend)), "", sig)
        val v2 = ContactListEvent("4".repeat(64), author, 2_000, arrayOf(arrayOf("p", friend), arrayOf("p", other)), "", sig)
        cache.justConsume(v1, relayA, true)
        cache.justConsume(v2, relayA, true)

        assertEquals(setOf(relayA), cache.relayHints.hintsForKey(other).toSet())
    }

    @Test
    fun anEventFirstSeenAsALinkHintsItsOwnLinksWhenItArrives() {
        val cache = EventCache()
        val root = TextNoteEvent(parent, friend, 900, arrayOf(arrayOf("p", other)), "root", sig)
        cache.justConsume(reply, relayA, true)
        cache.justConsume(root, relayA, true)

        assertEquals(setOf(relayA), cache.relayHints.hintsForKey(other).toSet())
    }

    @Test
    fun theHintTableForgetsButNeverSkipsANewPair() {
        val hinted = IndexedHints()
        val relays = (0 until 40).map { NormalizedRelayUrl("wss://relay$it.example.com/") }
        val ids = (0 until 5_000).map { it.toString(16).padStart(64, '0') }

        for (id in ids) for (relay in relays) assertTrue(hinted.add(Role.EVENT, id, relay), "$id on ${relay.url}")
        assertFalse(hinted.add(Role.EVENT, ids.last(), relays.last()))
        assertTrue(hinted.add(Role.KEY, ids.last(), relays.last()))
    }
}
