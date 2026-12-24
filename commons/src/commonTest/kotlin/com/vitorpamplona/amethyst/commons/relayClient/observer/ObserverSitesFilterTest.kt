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
package com.vitorpamplona.amethyst.commons.relayClient.observer

import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip5aStaticWebsites.NamedSiteEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ObserverSitesFilterTest {
    private val reader = "a".repeat(64)
    private val runner = "b".repeat(64)
    private val mine = NormalizedRelayUrl("wss://mine.example/")
    private val theirs = NormalizedRelayUrl("wss://theirs.example/")

    @Test
    fun ownSiteOnMyOutboxAndTheRunnersAlsoOnItsOwn() {
        val filters = filterObserverSites(reader, setOf(mine), runner, setOf(theirs), since = null)
        val own = filters.filter { it.filter.authors == listOf(reader) }
        assertEquals(listOf(mine), own.map { it.relay })
        val byRunner = filters.filter { it.filter.authors == listOf(runner) }
        assertEquals(setOf(mine, theirs), byRunner.map { it.relay }.toSet())
        // Only the runner's site that tags this reader.
        assertTrue(byRunner.all { it.filter.tags?.get("p") == listOf(reader) && it.filter.tags?.get("d") == listOf("observer") })
        assertTrue(filters.all { it.filter.kinds == listOf(NamedSiteEvent.KIND) })
    }

    @Test
    fun noRunnerAsksOnlyForMySite() {
        val filters = filterObserverSites(reader, setOf(mine), null, setOf(theirs), since = null)
        assertEquals(listOf(mine), filters.map { it.relay })
    }

    @Test
    fun loadedOnceEveryRelayAskedAnswered() {
        assertFalse(SiteLoad().done)
        assertTrue(SiteLoad(asked = emptySet()).done)
        assertFalse(SiteLoad(asked = setOf(mine, theirs), answered = setOf(mine)).done)
        assertTrue(SiteLoad(asked = setOf(mine, theirs), answered = setOf(mine, theirs)).done)
    }
}
