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
package com.vitorpamplona.amethyst.commons.relayClient.search

import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip19Bech32.entities.NEvent
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent
import kotlin.test.Test
import kotlin.test.assertEquals

/** A pasted link names the relays its author saw it on; the ones that still have it are often others. */
class SearchedReferenceRelaysTest {
    private val cache = EventCache()
    private val author = "aa".repeat(32)
    private val hinted = NormalizedRelayUrl("wss://gone.test/")
    private val mine = NormalizedRelayUrl("wss://mine.test/")

    private fun asked(
        kind: Int,
        relays: List<NormalizedRelayUrl>,
    ): Set<NormalizedRelayUrl> {
        val link = NAddress(kind, author, "mug", relays)
        cache.consume(link)
        return filterByAddress(cache, link, setOf(mine)).mapTo(mutableSetOf()) { it.relay }
    }

    @Test
    fun aProductLinkIsAskedOfItsHintsAndOfTheReadersRelays() {
        assertEquals(setOf(hinted, mine), asked(30402, listOf(hinted)))
    }

    @Test
    fun aLinkWithNoHintsIsAskedOfTheReadersRelays() {
        assertEquals(setOf(mine), asked(30023, emptyList()))
    }

    @Test
    fun anEventLinkIsAskedOfBothToo() {
        val link = NEvent("cc".repeat(32), listOf(hinted), author, 1)
        cache.consume(link)
        assertEquals(setOf(hinted, mine), filterByEvent(cache, link.hex, setOf(mine)).mapTo(mutableSetOf()) { it.relay })
    }

    @Test
    fun aRepositoryLinkStaysOnItsOwnRelays() {
        // It may be a private one this cache has not read yet: its name is not for every relay.
        assertEquals(setOf(hinted), asked(GitRepositoryEvent.KIND, listOf(hinted)))
    }
}
