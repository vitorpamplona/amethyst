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
import com.vitorpamplona.amethyst.commons.nip34Git.DEFAULT_GRASP_RELAYS
import com.vitorpamplona.amethyst.commons.relays.MutableTime
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Explore > Global lists repository announcements from the account's global relays and from the
 * GRASP servers ngit hosts them on, which need not be among those: a repository announced on
 * relay.ngit.dev alone never showed.
 */
class FilterGitRepositoriesGlobalTest {
    private val relay = RelayUrlNormalizer.normalizeOrNull("wss://relay.example/")!!

    @Test
    fun asksTheDefaultGraspRelaysBesideTheGlobalOnes() {
        val filters = filterGitRepositoriesGlobal(GlobalTopNavPerRelayFilterSet(mapOf(relay to GlobalTopNavPerRelayFilter)), null, 123L)

        assertEquals(setOf(relay) + DEFAULT_GRASP_RELAYS, filters.map { it.relay }.toSet())
        filters.forEach {
            assertEquals(listOf(GitRepositoryEvent.KIND), it.filter.kinds, "kinds")
            assertEquals(200, it.filter.limit, "limit")
            assertEquals(123L, it.filter.since, "a GRASP relay has no cursor of its own, so it takes the default")
        }
    }

    @Test
    fun aGraspRelayAlreadyAGlobalRelayIsAskedOnce() {
        val relay = DEFAULT_GRASP_RELAYS.first()

        val filters = filterGitRepositoriesGlobal(GlobalTopNavPerRelayFilterSet(mapOf(relay to GlobalTopNavPerRelayFilter)), null, 123L)

        assertEquals(1, filters.count { it.relay == relay })
    }

    @Test
    fun aCursorHeldForAGraspRelayIsUsed() {
        val relay = DEFAULT_GRASP_RELAYS.first()
        val since = mutableMapOf<NormalizedRelayUrl, MutableTime>(relay to MutableTime(456L))

        val filters = filterGitRepositoriesGlobal(GlobalTopNavPerRelayFilterSet(mapOf(relay to GlobalTopNavPerRelayFilter)), since, 123L)

        assertEquals(456L, filters.first { it.relay == relay }.filter.since)
    }

    @Test
    fun anEmptyGlobalListStaysEmpty() {
        val filters = filterGitRepositoriesGlobal(GlobalTopNavPerRelayFilterSet(emptyMap()), null, null)

        assertTrue(filters.isEmpty())
    }
}
