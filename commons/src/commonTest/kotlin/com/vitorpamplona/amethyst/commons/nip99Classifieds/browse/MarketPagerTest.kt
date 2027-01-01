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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.browse

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.client.EmptyNostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.RelayBasedFilter
import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.SubscriptionListener
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MarketPagerTest {
    private val big = NormalizedRelayUrl("wss://big.test/")
    private val small = NormalizedRelayUrl("wss://small.test/")
    private val dead = NormalizedRelayUrl("wss://dead.test/")

    /** Relays that serve [stored] newest first, at most [cap] a filter; one that isn't stored never answers. */
    internal class Relays(
        private val scope: CoroutineScope,
        private val stored: Map<NormalizedRelayUrl, List<Event>>,
        private val cap: Int = 100,
    ) : INostrClient by EmptyNostrClient() {
        val asked = mutableListOf<Pair<NormalizedRelayUrl, Filter>>()

        override fun subscribe(
            subId: String,
            filters: Map<NormalizedRelayUrl, List<Filter>>,
            listener: SubscriptionListener?,
        ) = filters.forEach { (relay, list) ->
            list.forEach { asked.add(relay to it) }
            val events = stored[relay] ?: return@forEach
            scope.launch {
                list.forEach { filter ->
                    events
                        .filter { filter.copy(limit = null).match(it) }
                        .sortedByDescending { it.createdAt }
                        .take(minOf(cap, filter.limit ?: cap))
                        .forEach { listener!!.onEvent(it, false, relay, null) }
                }
                listener!!.onEose(relay, null)
            }
        }
    }

    private fun listing(at: Int) = ClassifiedsEvent(at.toString(16).padStart(64, '0'), "aa".repeat(32), at.toLong(), arrayOf(arrayOf("d", "$at")), "", "22".repeat(64))

    private fun question(relay: NormalizedRelayUrl) = RelayBasedFilter(relay, Filter(kinds = listOf(ClassifiedsEvent.KIND), since = 9_999, limit = 1))

    @Test
    fun everyListingIsReachedAPageAtATime() =
        runTest {
            val seen = HashSet<Long>()
            val client = Relays(backgroundScope, mapOf(big to (1..250).map(::listing), small to (1..3).map(::listing)), cap = 40)
            val pager = MarketPager(client) { event, _ -> seen.add(event.createdAt) }
            val questions = listOf(question(big), question(small))

            assertTrue(pager.loadMore(questions))
            assertEquals(43, seen.size)
            assertFalse(pager.state.value.isExhausted)
            var rounds = 1
            while (pager.loadMore(questions)) rounds++
            assertEquals(250, seen.size)
            assertTrue(pager.state.value.isExhausted)
            assertTrue(rounds in 7..9, "$rounds")

            pager.reset()
            assertFalse(pager.state.value.isExhausted)
            assertTrue(pager.loadMore(questions))
        }

    @Test
    fun aSecondWithMoreListingsThanAPageIsReadWhole() =
        runTest {
            fun many(
                n: Int,
                at: Long,
            ) = ClassifiedsEvent(n.toString(16).padStart(64, '0'), "aa".repeat(32), at, arrayOf(arrayOf("d", "$n")), "", "22".repeat(64))

            val stored = (1..30).map { many(it, 2_000) } + (31..280).map { many(it, 1_000) } + (281..300).map { many(it, 500) }
            val seen = HashSet<String>()
            val pager = MarketPager(Relays(backgroundScope, mapOf(big to stored), cap = 500)) { event, _ -> seen.add(event.id) }
            var isMore = true
            while (isMore) isMore = pager.loadMore(listOf(question(big)))
            assertEquals(300, seen.size)
        }

    @Test
    fun anAnswerToOneQuestionDoesNotMoveTheOther() =
        runTest {
            val friend = "bb".repeat(32)
            val art = arrayOf("t", "art")
            val old = (1..90).map { ClassifiedsEvent(it.toString(16).padStart(64, '0'), friend, it.toLong(), arrayOf(arrayOf("d", "$it"), art), "", "22".repeat(64)) }
            val new = (1_001..1_300).map { ClassifiedsEvent(it.toString(16).padStart(64, '0'), "aa".repeat(32), it.toLong(), arrayOf(arrayOf("d", "$it"), art), "", "22".repeat(64)) }
            val seen = HashSet<String>()
            val pager = MarketPager(Relays(backgroundScope, mapOf(big to old + new))) { event, _ -> seen.add(event.id) }
            val questions = listOf(Filter(authors = listOf(friend)), Filter(tags = mapOf("t" to listOf("art")))).map { RelayBasedFilter(big, it) }
            var isMore = true
            while (isMore) isMore = pager.loadMore(questions)
            assertEquals(390, seen.size)
        }

    @Test
    fun aRelayThatNeverAnswersDoesNotKeepTheScreenWaiting() =
        runTest {
            val client = Relays(backgroundScope, mapOf(small to listOf(listing(1))))
            val pager = MarketPager(client) { _, _ -> }
            val questions = listOf(question(small), question(dead))
            pager.loadMore(questions)
            assertEquals(setOf(dead), pager.state.value.silent)
            repeat(5) { pager.loadMore(questions) }
            assertTrue(pager.state.value.isExhausted)
            assertFalse(pager.state.value.isLoading)
            assertEquals(2, client.asked.count { it.first == dead })
        }

    @Test
    fun aRelayGivenUpOnIsAskedAgainWhenTheShopperComesBackOrAsks() =
        runTest {
            val stored = HashMap<NormalizedRelayUrl, List<Event>>()
            val client = Relays(backgroundScope, stored)
            val seen = HashSet<Long>()
            val pager = MarketPager(client) { event, _ -> seen.add(event.createdAt) }
            val questions = listOf(question(big))
            while (pager.loadMore(questions)) yield()
            assertTrue(pager.state.value.isExhausted)
            assertFalse(pager.state.value.isAtEnd, "a relay that never answered may have more")

            // The network is back.
            stored[big] = listOf(listing(1), listing(2))
            assertFalse(pager.loadMore(questions), "scrolling alone does not ask again")
            pager.turnTo(questions)
            assertFalse(pager.state.value.isExhausted)
            while (pager.loadMore(questions)) yield()
            assertEquals(setOf(1L, 2L), seen)
            assertTrue(pager.state.value.isAtEnd)

            // What was read to its end stays read.
            val asked = client.asked.size
            pager.tryAgain()
            assertFalse(pager.loadMore(questions))
            assertEquals(asked, client.asked.size)
        }

    @Test
    fun anotherQuestionStartsFromTheTop() =
        runTest {
            val client = Relays(backgroundScope, mapOf(big to (1..50).map(::listing)), cap = 10)
            val pager = MarketPager(client) { _, _ -> }
            pager.loadMore(listOf(question(big)))
            pager.loadMore(listOf(question(big)))
            val narrower = RelayBasedFilter(big, Filter(kinds = listOf(ClassifiedsEvent.KIND), tags = mapOf("t" to listOf("art"))))
            pager.loadMore(listOf(narrower))
            assertEquals(listOf(null, 41L, null), client.asked.map { it.second.until })
        }
}
