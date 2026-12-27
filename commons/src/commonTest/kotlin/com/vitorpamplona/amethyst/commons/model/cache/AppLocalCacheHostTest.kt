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
package com.vitorpamplona.amethyst.commons.model.cache

import com.vitorpamplona.amethyst.commons.relays.nip11RelayInfo.HttpNip11Fetcher
import com.vitorpamplona.amethyst.commons.relays.nip11RelayInfo.Nip11CachedRetriever
import com.vitorpamplona.amethyst.commons.relays.nip11RelayInfo.Nip11HttpResponse
import com.vitorpamplona.quartz.nip01Core.relay.client.EmptyNostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.stats.RelayStats
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip29RelayGroups.GroupId
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupMetadataEvent
import com.vitorpamplona.quartz.nip57Zaps.validate.LnurlEndpointResolver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import okio.Path.Companion.toPath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.fail

/**
 * The shared host every front end installs. Without one, the cache knows no relay's `self` key and
 * takes any author's NIP-29 group metadata as the relay's own: iOS shipped that way until the host
 * became shared. These tests pin that the shared host closes it.
 */
class AppLocalCacheHostTest {
    private val relay = NormalizedRelayUrl("wss://groups.example.com/")
    private val relayKey = "1".repeat(64)
    private val strangerKey = "2".repeat(64)

    private suspend fun hostKnowingTheRelay(): AppLocalCacheHost {
        val nip11 = Nip11CachedRetriever(HttpNip11Fetcher { _, _, _ -> Nip11HttpResponse(200, """{"self":"$relayKey"}""") })
        nip11.loadRelayInfo(relay, onInfo = {}, onError = { _, _, _ -> fail("expected a document") })
        val stats = RelayStats(EmptyNostrClient())
        return AppLocalCacheHost(
            scopeOf = { CoroutineScope(Dispatchers.Unconfined) },
            isDebug = false,
            nip95Directory = { "/nowhere/nip95".toPath() },
            relayStatsOf = { stats },
            nip11Of = { nip11 },
        )
    }

    private fun metadata(
        author: String,
        name: String,
    ) = GroupMetadataEvent(
        id = author.take(63) + "a",
        pubKey = author,
        createdAt = 1_700_000_000L,
        tags = arrayOf(arrayOf("d", "g"), arrayOf("name", name)),
        content = "",
        sig = "0".repeat(128),
    )

    @Test
    fun theHostReadsTheRelaysSelfKeyFromNip11() =
        runTest {
            val host = hostKnowingTheRelay()

            assertEquals(relayKey, host.relaySelfPubKey(relay))
            assertEquals(relayKey, host.relayInfo(relay).self)
        }

    @Test
    fun askingUnknownRelaysForTheirSelfKeyDoesNotEvictAFetchedDocument() =
        runTest {
            val host = hostKnowingTheRelay()

            // Every relay a note was seen on is asked; a miss must not store a placeholder, or a
            // thousand of them push the relay's fetched document out of the 1000-entry cache.
            repeat(1100) { host.relaySelfPubKey(NormalizedRelayUrl("wss://other$it.example.com/")) }

            assertEquals(relayKey, host.relaySelfPubKey(relay))
        }

    @Test
    fun groupMetadataFromAStrangerIsNotTheRelays() =
        runTest {
            val cache = EventCache()
            cache.attachShell(hostKnowingTheRelay(), LnurlEndpointResolver { null })

            cache.consume(metadata(strangerKey, "Forged"), relay, wasVerified = true)

            assertNull(cache.getRelayGroupChannelIfExists(GroupId("g", relay)), "a stranger's 39000 must not name the relay's group")
        }

    @Test
    fun groupMetadataFromTheRelayNamesTheGroup() =
        runTest {
            val cache = EventCache()
            cache.attachShell(hostKnowingTheRelay(), LnurlEndpointResolver { null })

            cache.consume(metadata(relayKey, "Real"), relay, wasVerified = true)

            val channel = assertNotNull(cache.getRelayGroupChannelIfExists(GroupId("g", relay)))
            assertEquals("Real", channel.toBestDisplayName())
        }
}
