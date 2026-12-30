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
package com.vitorpamplona.amethyst.commons.model.topNavFeeds

import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals

class OutboxRelayLoaderHintsTest {
    private val fallback = NormalizedRelayUrl("wss://fallback.example.com/")
    private val hinted = NormalizedRelayUrl("wss://hinted.example.com/")
    private val declared = NormalizedRelayUrl("wss://declared.example.com/")
    private val listed = "1".repeat(64)
    private val unlisted = "2".repeat(64)

    private fun relayList(
        author: HexKey,
        createdAt: Long,
        vararg relays: String,
    ) = AdvertisedRelayListEvent(createdAt.toString(16).padStart(64, '0'), author, createdAt, relays.map { arrayOf("r", it) }.toTypedArray(), "", "f".repeat(128))

    /** Hints are kept for a moment while lists stream in: the last of them must not be left with old ones. */
    @Test
    fun aHintSeenDuringABurstReachesTheMapWithoutAnotherList() =
        runBlocking {
            val cache = EventCache()
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val loader = OutboxRelayLoader(fallbackRelays = setOf(fallback))
            val authors = setOf(listed, unlisted)
            val map = loader.toAuthorsPerRelayFlow(authors, cache) { it }.stateIn(scope, SharingStarted.Eagerly, emptyMap())

            withTimeout(10_000) { map.first { it[fallback] == authors } }

            // Right behind the first build, whose hints (none) are still kept.
            cache.relayHints.addKey(unlisted, hinted)
            cache.justConsumeMyOwnEvent(relayList(listed, 1_000, declared.url))

            val settled = withTimeout(10_000) { map.first { it[hinted] == setOf(unlisted) } }
            assertEquals(mapOf(declared to setOf(listed), hinted to setOf(unlisted)), settled)
            assertEquals(loader.authorsPerRelaySnapshot(authors, cache) { it }, settled)
            scope.cancel()
        }

    @Test
    fun relaysWeMayNotDialAndExcludedOnesAreLeftOutForEveryAuthor() {
        val cache = EventCache()
        val excluded = "wss://filter.nostr.wine/x"
        cache.justConsumeMyOwnEvent(relayList(listed, 1_000, "ws://192.168.1.10/", excluded, declared.url))
        cache.justConsumeMyOwnEvent(relayList(unlisted, 1_001, "ws://192.168.1.10/", excluded))

        val map = OutboxRelayLoader(fallbackRelays = setOf(fallback)).authorsPerRelaySnapshot(setOf(listed, unlisted), cache) { it }

        // The second author's only dialable relay is excluded: it declared one, so no fallback.
        assertEquals(mapOf(declared to setOf(listed)), map)
    }
}
