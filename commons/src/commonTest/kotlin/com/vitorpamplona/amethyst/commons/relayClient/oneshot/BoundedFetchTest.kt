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
package com.vitorpamplona.amethyst.commons.relayClient.oneshot

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.client.EmptyNostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.SubscriptionListener
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration

/** A fetch ends and holds only what was asked for, whatever a relay does. */
@OptIn(ExperimentalCoroutinesApi::class)
class BoundedFetchTest {
    private val author = "a".repeat(64)
    private val url = relay("one")

    private fun note(
        n: Int,
        by: String = author,
    ) = Event(n.toString(16).padStart(64, '0'), by, n.toLong(), 1, emptyArray(), "note", "")

    /** Runs [answer] for each relay of each REQ, in [scope]. */
    private class Relays(
        private val scope: CoroutineScope,
        private val answer: suspend SubscriptionListener.(NormalizedRelayUrl, List<Filter>) -> Unit,
    ) : INostrClient by EmptyNostrClient() {
        var asked = 0

        override fun subscribe(
            subId: String,
            filters: Map<NormalizedRelayUrl, List<Filter>>,
            listener: SubscriptionListener?,
        ) = filters.forEach { (relay, list) ->
            asked++
            scope.launch { listener!!.answer(relay, list) }
        }
    }

    private fun filter(limit: Int? = null) = mapOf(url to listOf(Filter(authors = listOf(author), limit = limit)))

    @Test
    fun whatWasNotAskedForIsDropped() =
        runTest {
            val client =
                Relays(backgroundScope) { relay, _ ->
                    onEvent(note(1, by = "b".repeat(64)), false, relay, null)
                    onEvent(note(2), false, relay, null)
                    onEvent(note(2), false, relay, null)
                    onEose(relay, null)
                }
            val offered = mutableListOf<Event>()
            val result = client.fetchAllBounded(filter(), 1_000) { _, event -> offered.add(event) }

            assertEquals(listOf(2L), result.events.map { it.second.createdAt })
            assertEquals(1, offered.size, "nothing else is verified or stored")
            assertTrue(result.anyRelayServed)
        }

    @Test
    fun aRelayIsDoneAtItsLimit() =
        runTest {
            val client =
                Relays(backgroundScope) { relay, _ ->
                    for (n in 1..1_000) {
                        onEvent(note(n), false, relay, null)
                        delay(100)
                    }
                }
            // The third is forged: it does not use up the limit.
            val result = client.fetchAllBounded(filter(limit = 5), 1_000) { _, event -> event.createdAt != 3L }

            assertEquals(listOf(1L, 2L, 4L, 5L, 6L), result.events.map { it.second.createdAt })
            assertTrue(result.stalled.isEmpty())
            assertTrue(currentTime < 1_000, "$currentTime")
        }

    @Test
    fun aRelayThatTricklesForeverIsCutOffAndKeepsWhatItSent() =
        runTest {
            val other = relay("other")
            val client =
                Relays(backgroundScope) { relay, _ ->
                    if (relay == other) return@Relays onEose(relay, null)
                    var n = 0
                    while (true) {
                        onEvent(note(++n), false, relay, null)
                        delay(100)
                    }
                }
            val result = client.fetchAllBounded(filter() + (other to listOf(Filter(kinds = listOf(1)))), 1_000) { _, _ -> true }

            assertEquals(10_000, currentTime)
            assertTrue(result.events.size in 99..101, "${result.events.size}")
            assertEquals(setOf(url), result.stalled)
            assertEquals(mapOf(other to "eose"), result.doneReasons)
        }

    @Test
    fun noiseDoesNotKeepAFetchOpen() =
        runTest {
            val client =
                Relays(backgroundScope) { relay, _ ->
                    while (true) {
                        onEvent(note(1, by = "b".repeat(64)), false, relay, null)
                        onEvent(note(2), false, relay, null)
                        delay(100)
                    }
                }
            val result = client.fetchAllBounded(filter(), 1_000) { _, _ -> true }
            assertEquals(1, result.events.size)
            assertTrue(currentTime < 3_000, "$currentTime")
        }

    @Test
    fun nothingIsAskedOnceTheDeadlineHasPassed() =
        runTest {
            val client = Relays(backgroundScope) { _, _ -> }
            val result = withContext(FetchDeadline(Duration.ZERO)) { client.fetchAllBounded(filter(), 1_000) { _, _ -> true } }

            assertEquals(0, client.asked)
            assertEquals(setOf(url), result.stalled)
        }
}
