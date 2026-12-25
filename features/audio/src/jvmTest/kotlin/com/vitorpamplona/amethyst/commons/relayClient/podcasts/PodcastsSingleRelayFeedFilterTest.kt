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
package com.vitorpamplona.amethyst.commons.relayClient.podcasts

import com.vitorpamplona.amethyst.commons.model.topNavFeeds.relay.RelayTopNavPerRelayFilterSet
import com.vitorpamplona.amethyst.commons.relays.MutableTime
import com.vitorpamplona.amethyst.commons.relays.SincePerRelayMap
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.RelayBasedFilter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The Podcasts episodes and shows feeds with a single relay picked in their top bar
 * ([RelayTopNavPerRelayFilterSet]): the checks `SingleRelayFeedFilterTest` in `:commons` runs on
 * every core feed, for the two feeds that left the core with this module.
 */
class PodcastsSingleRelayFeedFilterTest {
    private val relay = RelayUrlNormalizer.normalizeOrNull("wss://nos.lol")!!
    private val selection = RelayTopNavPerRelayFilterSet(relay)

    private val makers: List<Pair<String, (SincePerRelayMap?) -> List<RelayBasedFilter>>> =
        listOf(
            "makePodcastEpisodesFilter" to { since -> makePodcastEpisodesFilter(selection, since, null) },
            "makePodcastsFilter" to { since -> makePodcastsFilter(selection, since, null) },
        )

    @Test
    fun asksThePickedRelay() {
        makers.forEach { (name, make) ->
            val filters = make(null)
            assertTrue(filters.isNotEmpty(), "$name sent no REQ for a single relay")
            assertTrue(filters.all { it.relay == relay }, "$name asked a relay that was not picked")
        }
    }

    @Test
    fun doesNotAskTheSameThingTwice() {
        makers.forEach { (name, make) ->
            val filters = make(null).map { it.filter.toJson() }
            assertEquals(filters.size, filters.toSet().size, "$name sent a duplicate REQ filter")
        }
    }

    @Test
    fun aSingleRelayIsNotCutToARecentWindow() {
        makers.forEach { (name, make) ->
            val late = make(null).filter { it.filter.since != null }
            assertTrue(late.isEmpty(), "$name cut a single relay to since=${late.map { it.filter.since }}")
        }
    }

    @Test
    fun aSingleRelayResumesFromItsOwnEose() {
        makers.forEach { (name, make) ->
            val sinces = make(mutableMapOf(relay to MutableTime(5000L))).map { it.filter.since }
            assertEquals(setOf(5000L), sinces.toSet(), "$name did not resume from the relay's EOSE")
        }
    }
}
