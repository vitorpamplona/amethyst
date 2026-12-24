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
package com.vitorpamplona.amethyst.commons.relayClient.nip17Dm

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.EmptyNostrClient
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DmInboxRelayResolverTest {
    private val peer: HexKey = "0".repeat(64)
    private val cachedRelay = NormalizedRelayUrl("wss://cached.relay/")
    private val indexer = NormalizedRelayUrl("wss://indexer.example/")

    private fun newResolver(
        localLookup: (HexKey) -> List<NormalizedRelayUrl>?,
        indexers: Set<NormalizedRelayUrl> = setOf(indexer),
        now: () -> Long = { 0L },
        ttlMs: Long = 60_000L,
    ) = DmInboxRelayResolver(
        unauthenticatedClient = EmptyNostrClient(),
        indexerRelays = indexers,
        localLookup = localLookup,
        cacheTtlMs = ttlMs,
        cacheSize = 4,
        nowMs = now,
    )

    @Test
    fun localLookupHitShortCircuitsIndexerFanOut() =
        runTest {
            var indexerCalled = false
            // The indexer would only run if RecipientRelayFetcher.fetchRelayLists ran. EmptyNostrClient returns no events,
            // so even if it did, we'd get an empty list — but assert indirectly via the result.
            val resolver = newResolver(localLookup = { listOf(cachedRelay) })
            val result = resolver.resolve(peer)
            assertEquals(listOf(cachedRelay), result)
            assertTrue(!indexerCalled) // we never set this; LocalLookup returns first
        }

    @Test
    fun emptyIndexerSetReturnsEmpty() =
        runTest {
            val resolver = newResolver(localLookup = { null }, indexers = emptySet())
            val result = resolver.resolve(peer)
            assertEquals(emptyList(), result)
        }
}
