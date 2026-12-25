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
package com.vitorpamplona.amethyst.commons.relayClient.gitRepositories

import com.vitorpamplona.amethyst.commons.model.topNavFeeds.relay.RelayTopNavPerRelayFilterSet
import com.vitorpamplona.amethyst.commons.relays.MutableTime
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The Git Repositories feed with a single relay picked in its top bar
 * ([RelayTopNavPerRelayFilterSet]): the same checks the core's SingleRelayFeedFilterTest runs on
 * every core feed builder, for the one this feature owns.
 */
class GitRepositoriesSingleRelayFilterTest {
    private val relay = RelayUrlNormalizer.normalizeOrNull("wss://nos.lol")!!
    private val selection = RelayTopNavPerRelayFilterSet(relay)

    @Test
    fun asksThePickedRelay() {
        val filters = makeGitRepositoriesFilter(selection, null, null)
        assertTrue(filters.isNotEmpty(), "sent no REQ for a single relay")
        assertTrue(filters.all { it.relay == relay }, "asked a relay that was not picked")
    }

    @Test
    fun asksNothingTwice() {
        val filters = makeGitRepositoriesFilter(selection, null, null).map { it.filter.toJson() }
        assertEquals(filters.size, filters.toSet().size, "sent a duplicate REQ filter")
    }

    @Test
    fun aSingleRelayIsNotCutToARecentWindow() {
        val late = makeGitRepositoriesFilter(selection, null, null).filter { it.filter.since != null }
        assertTrue(late.isEmpty(), "cut a single relay to since=${late.map { it.filter.since }}")
    }

    @Test
    fun aSingleRelayResumesFromItsOwnEose() {
        val since = mutableMapOf(relay to MutableTime(5000L))
        val sinces = makeGitRepositoriesFilter(selection, since, null).map { it.filter.since }
        assertEquals(setOf(5000L), sinces.toSet(), "did not resume from the relay's EOSE")
    }
}
