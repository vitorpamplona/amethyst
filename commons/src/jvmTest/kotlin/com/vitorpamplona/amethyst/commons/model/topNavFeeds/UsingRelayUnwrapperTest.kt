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

import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip17Dm.settings.DmRelayListEvent
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The throttled, memoized map ends up as a map computed from scratch, whatever arrives and when. */
class UsingRelayUnwrapperTest {
    private val random = Random(6)

    private fun hex(): HexKey = random.nextBytes(32).toHexKey()

    private fun arrive(
        author: HexKey,
        createdAt: Long,
        dm: Boolean,
        vararg relays: String,
    ) {
        val sig = hex() + hex()
        LocalCache.justConsumeMyOwnEvent(
            if (dm) {
                DmRelayListEvent(hex(), author, createdAt, relays.map { arrayOf("relay", it) }.toTypedArray(), "", sig)
            } else {
                AdvertisedRelayListEvent(hex(), author, createdAt, relays.map { arrayOf("r", it) }.toTypedArray(), "", sig)
            },
        )
    }

    private fun snapshot(authors: Set<HexKey>): Map<NormalizedRelayUrl, Set<HexKey>> = UsingRelayUnwrapper().usersPerRelaySnapshot(authors, LocalCache) { it }

    @Test
    fun followsEveryListAsAFreshMapWould() =
        runBlocking<Unit> {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                val authors = (0 until 200).map { hex() }
                val authorSet = authors.toSet()
                val maps = AtomicInteger()
                val flow =
                    UsingRelayUnwrapper()
                        .toUsersPerRelayFlow(authorSet, LocalCache) { it }
                        .map {
                            maps.incrementAndGet()
                            it
                        }.stateIn(scope, SharingStarted.Eagerly, null)
                assertEquals(emptyMap(), withTimeout(10_000) { flow.first { it != null } })

                authors.forEachIndexed { i, author ->
                    arrive(author, 1_700_000_000L, dm = false, "wss://a${i % 9}.using.example.com", "wss://b${i % 5}.using.example.com", "ws://127.0.0.1:7777")
                    if (i % 3 == 0) arrive(author, 1_700_000_000L, dm = true, "wss://a${i % 4}.using.example.com", "wss://dm${i % 2}.using.example.com")
                }
                val full = snapshot(authorSet)
                assertEquals(9 + 5 + 2, full.size)
                withTimeout(10_000) { flow.first { it == full } }
                assertTrue(maps.get() < 100, "${maps.get()} maps for one burst of lists")

                // After the burst: one author moves, another drops their DM relays.
                arrive(authors[0], 1_700_000_100L, dm = false, "wss://moved.using.example.com")
                arrive(authors[3], 1_700_000_100L, dm = true)
                val moved = snapshot(authorSet)
                assertTrue(moved != full)
                withTimeout(10_000) { flow.first { it == moved } }
            } finally {
                scope.cancel()
            }
        }
}
