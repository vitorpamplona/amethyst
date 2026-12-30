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
package com.vitorpamplona.amethyst.commons.relayClient.catallax

import com.vitorpamplona.amethyst.commons.model.topNavFeeds.global.GlobalTopNavPerRelayFilter
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.global.GlobalTopNavPerRelayFilterSet
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.noteBased.author.AuthorsTopNavPerRelayFilter
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.noteBased.author.AuthorsTopNavPerRelayFilterSet
import com.vitorpamplona.quartz.catallax.arbiter.CatallaxArbiterEvent
import com.vitorpamplona.quartz.catallax.conclusion.CatallaxTaskConclusionEvent
import com.vitorpamplona.quartz.catallax.task.CatallaxTaskEvent
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BountiesFilterTest {
    private val relay = RelayUrlNormalizer.normalizeOrNull("wss://nos.lol")!!

    @Test
    fun globalAsksForTasksAndArbitersSeparatelyWithNoRecentWindow() {
        val filters = makeBountiesFilter(GlobalTopNavPerRelayFilterSet(mapOf(relay to GlobalTopNavPerRelayFilter)), null)

        // One filter per kind, so the many tasks on a relay cannot use up the arbiters' limit,
        // and one for the tasks tagged catallax, which exercise templates cannot crowd out.
        val onRelay = filters.filter { it.relay == relay }
        assertEquals(listOf(listOf(CatallaxTaskEvent.KIND), listOf(CatallaxArbiterEvent.KIND), listOf(CatallaxTaskConclusionEvent.KIND), listOf(CatallaxTaskEvent.KIND)), onRelay.map { it.filter.kinds })
        assertEquals(mapOf("t" to listOf("catallax")), onRelay.last().filter.tags)
        assertTrue(filters.all { it.filter.limit == 200 && it.filter.since == null })
        // The Catallax apps' relays are asked too.
        assertEquals(setOf(relay) + CatallaxHomeRelays, filters.map { it.relay }.toSet())
    }

    @Test
    fun authorsNarrowBothKinds() {
        val author = "a".repeat(64)
        val filters = makeBountiesFilter(AuthorsTopNavPerRelayFilterSet(mapOf(relay to AuthorsTopNavPerRelayFilter(setOf(author)))), null)

        assertEquals(3, filters.size)
        assertTrue(filters.all { it.filter.authors == listOf(author) })
    }
}
