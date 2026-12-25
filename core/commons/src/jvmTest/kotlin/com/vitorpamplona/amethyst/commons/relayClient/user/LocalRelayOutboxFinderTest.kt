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
package com.vitorpamplona.amethyst.commons.relayClient.user

import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.amethyst.commons.relayClient.LocalRelayCopyClient
import com.vitorpamplona.amethyst.commons.relayClient.user.loaders.UserOutboxFinderSubAssembler
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.EmptyNostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.RelayOfflineTracker
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip85TrustedAssertions.list.tags.ServiceProviderTag
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertTrue

/** The local relays are asked for relay lists too, without taking the place of the fallback. */
class LocalRelayOutboxFinderTest {
    private val indexRelay = NormalizedRelayUrl("wss://index.test/")
    private val local = NormalizedRelayUrl("ws://localhost:4869/")

    private val client = LocalRelayCopyClient(EmptyNostrClient(), provider = { setOf(local) })
    private val cache = EventCache()
    private val outboxFinder = UserOutboxFinderSubAssembler(client, cache, RelayOfflineTracker(client), { emptySet() })

    private val account =
        object : UserFinderAccount {
            override val userFinderPubkeyHex: HexKey = "00".repeat(32)

            override fun indexRelays() = setOf(indexRelay)

            override fun outboxHomeRelays() = emptySet<NormalizedRelayUrl>()

            override fun searchRelays() = emptySet<NormalizedRelayUrl>()

            override fun searchOnlyRelays() = emptySet<NormalizedRelayUrl>()

            override fun followPlusAllMineWithSearchRelays() = emptySet<NormalizedRelayUrl>()

            override fun commonRelays() = emptySet<NormalizedRelayUrl>()

            override fun cardHomeRelays() = emptySet<NormalizedRelayUrl>()

            override fun trustProvider(): ServiceProviderTag? = null

            override fun followerCountProvider(): ServiceProviderTag? = null

            override fun declaredFollowsByOutboxRelay() = emptyMap<NormalizedRelayUrl, Set<HexKey>>()
        }

    @AfterTest
    fun tearDown() = outboxFinder.destroy()

    @Test
    fun theLocalRelayIsAskedForUsersWithoutARelayList() {
        val user = UserFinderQueryState(cache.getOrCreateUser(NostrSignerSync(KeyPair()).pubKey), account)

        val filters = outboxFinder.updateFilter(listOf(user)).orEmpty()

        assertTrue(filters.any { it.relay == local && user.user.pubkeyHex in it.filter.authors.orEmpty() }, "${filters.map { it.relay }}")
    }

    @Test
    fun aLocalRelayThatNeverAnswersDoesNotKeepAUserFromTheFallback() {
        val user = UserFinderQueryState(cache.getOrCreateUser(NostrSignerSync(KeyPair()).pubKey), account)

        // The index relay answered without a relay list; the local relay (down, or blocked) never does.
        val first = outboxFinder.updateFilter(listOf(user)).orEmpty()
        outboxFinder.newEose(indexRelay, TimeUtils.now(), first.filter { it.relay == indexRelay }.map { it.filter })

        val next = outboxFinder.updateFilter(listOf(user)).orEmpty()
        val fallback = next.filter { it.relay != local && it.relay != indexRelay }

        assertTrue(fallback.isNotEmpty(), "the fallback indexers are asked: ${next.map { it.relay }}")
    }
}
