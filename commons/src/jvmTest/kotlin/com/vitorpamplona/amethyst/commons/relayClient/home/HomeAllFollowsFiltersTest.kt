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
package com.vitorpamplona.amethyst.commons.relayClient.home

import com.vitorpamplona.amethyst.commons.model.topNavFeeds.allFollows.AllFollowsTopNavPerRelayFilter
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.allFollows.AllFollowsTopNavPerRelayFilterSet
import com.vitorpamplona.amethyst.commons.relayClient.home.nip65Follows.filterHomePostsByAllFollows
import com.vitorpamplona.amethyst.commons.relays.MutableTime
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.RelayBasedFilter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlin.test.Test
import kotlin.test.assertEquals

class HomeAllFollowsFiltersTest {
    private fun List<RelayBasedFilter>.wire() = map { it.relay to it.filter.toJson() }

    /** Filters shared between relays are the ones each relay would get alone. */
    @Test
    fun askingManyRelaysAsksEachWhatItWouldBeAskedAlone() {
        val relays = (0 until 6).map { NormalizedRelayUrl("wss://r$it.example.com/") }
        // The same word as a hashtag and a geohash: neither may stand in for the other.
        val words = setOf("u4pru", "Nostr", "bitcoin")
        val byRelay =
            relays.mapIndexed { i, relay ->
                relay to
                    when (i) {
                        1 -> AllFollowsTopNavPerRelayFilter(authors = setOf("b".repeat(64), "a".repeat(64)), hashtags = words, geotags = words)
                        2 -> AllFollowsTopNavPerRelayFilter(hashtags = setOf("other"), geotags = words)
                        3 -> AllFollowsTopNavPerRelayFilter(authors = setOf("c".repeat(64)))
                        else -> AllFollowsTopNavPerRelayFilter(authors = setOf("$i".repeat(64)), hashtags = words, geotags = words)
                    }
            }
        val since = mutableMapOf(relays[4] to MutableTime(700))

        val together = filterHomePostsByAllFollows(AllFollowsTopNavPerRelayFilterSet(byRelay.toMap()), since, 100, 50)
        val alone = byRelay.flatMap { filterHomePostsByAllFollows(AllFollowsTopNavPerRelayFilterSet(mapOf(it)), since, 100, 50) }

        assertEquals(alone.wire(), together.wire())
    }
}
