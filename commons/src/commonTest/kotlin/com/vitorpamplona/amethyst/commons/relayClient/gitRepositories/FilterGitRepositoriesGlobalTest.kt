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

import com.vitorpamplona.amethyst.commons.model.topNavFeeds.global.GlobalTopNavPerRelayFilter
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.global.GlobalTopNavPerRelayFilterSet
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.relay.RelayTopNavPerRelayFilterSet
import com.vitorpamplona.amethyst.commons.relays.MutableTime
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Explore > Global lists repository announcements from the account's global relays and from its
 * GRASP servers, which need not be among those: a repository announced on relay.ngit.dev alone
 * never showed. With proxy relays, Global reads only those, GRASP servers included.
 */
class FilterGitRepositoriesGlobalTest {
    private val relay = RelayUrlNormalizer.normalizeOrNull("wss://relay.example/")!!
    private val grasp = RelayUrlNormalizer.normalizeOrNull("wss://grasp.example/")!!
    private val proxy = RelayUrlNormalizer.normalizeOrNull("wss://proxy.example/")!!

    private fun global(vararg relays: NormalizedRelayUrl) = GlobalTopNavPerRelayFilterSet(relays.associateWith { GlobalTopNavPerRelayFilter })

    @Test
    fun asksTheGraspRelaysBesideTheGlobalOnes() {
        val filters = filterGitRepositoriesGlobal(global(relay), null, 123L, setOf(grasp))

        assertEquals(setOf(relay, grasp), filters.map { it.relay }.toSet())
        filters.forEach {
            assertEquals(listOf(GitRepositoryEvent.KIND), it.filter.kinds, "kinds")
            assertEquals(200, it.filter.limit, "limit")
            assertEquals(123L, it.filter.since, "a GRASP relay has no cursor of its own, so it takes the default")
        }
    }

    @Test
    fun aGraspRelayAlreadyAGlobalRelayIsAskedOnce() {
        val filters = filterGitRepositoriesGlobal(global(grasp), null, 123L, setOf(grasp))

        assertEquals(1, filters.count { it.relay == grasp })
    }

    @Test
    fun aCursorHeldForAGraspRelayIsUsed() {
        val since = mutableMapOf<NormalizedRelayUrl, MutableTime>(grasp to MutableTime(456L))

        val filters = filterGitRepositoriesGlobal(global(relay), since, 123L, setOf(grasp))

        assertEquals(456L, filters.first { it.relay == grasp }.filter.since)
    }

    @Test
    fun anEmptyGlobalListStaysEmpty() {
        val filters = filterGitRepositoriesGlobal(GlobalTopNavPerRelayFilterSet(emptyMap()), null, null, setOf(grasp))

        assertTrue(filters.isEmpty())
    }

    @Test
    fun exploreGlobalAsksTheGraspRelaysWithoutProxyRelays() {
        val filters = makeGitRepositoriesExploreFilter(global(relay), null, 123L, setOf(grasp), emptySet())

        assertEquals(setOf(relay, grasp), filters.map { it.relay }.toSet())
    }

    @Test
    fun exploreGlobalThroughProxyRelaysAsksOnlyThem() {
        // GlobalTopNavFilter resolves to the proxy relays alone when the user has any.
        val filters = makeGitRepositoriesExploreFilter(global(proxy), null, 123L, setOf(grasp), setOf(proxy))

        assertEquals(setOf(proxy), filters.map { it.relay }.toSet())
    }

    @Test
    fun aSingleRelayFeedAsksOnlyThatRelay() {
        val filters = makeGitRepositoriesExploreFilter(RelayTopNavPerRelayFilterSet(relay), null, 123L, setOf(grasp), emptySet())

        assertEquals(setOf(relay), filters.map { it.relay }.toSet())
    }
}
