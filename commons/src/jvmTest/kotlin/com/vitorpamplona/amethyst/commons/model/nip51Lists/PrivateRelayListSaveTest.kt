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
package com.vitorpamplona.amethyst.commons.model.nip51Lists

import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.nip51Lists.blockedRelays.BlockedRelayListDecryptionCache
import com.vitorpamplona.amethyst.commons.model.nip51Lists.blockedRelays.BlockedRelayListState
import com.vitorpamplona.amethyst.commons.model.nip51Lists.broadcastRelays.BroadcastRelayListDecryptionCache
import com.vitorpamplona.amethyst.commons.model.nip51Lists.broadcastRelays.BroadcastRelayListState
import com.vitorpamplona.amethyst.commons.model.nip51Lists.favoriteRelays.FavoriteRelayListDecryptionCache
import com.vitorpamplona.amethyst.commons.model.nip51Lists.favoriteRelays.FavoriteRelayListState
import com.vitorpamplona.amethyst.commons.model.nip51Lists.indexerRelays.IndexerRelayListDecryptionCache
import com.vitorpamplona.amethyst.commons.model.nip51Lists.indexerRelays.IndexerRelayListState
import com.vitorpamplona.amethyst.commons.model.nip51Lists.proxyRelays.ProxyRelayListDecryptionCache
import com.vitorpamplona.amethyst.commons.model.nip51Lists.proxyRelays.ProxyRelayListState
import com.vitorpamplona.amethyst.commons.model.nip51Lists.searchRelays.SearchRelayListDecryptionCache
import com.vitorpamplona.amethyst.commons.model.nip51Lists.searchRelays.SearchRelayListState
import com.vitorpamplona.amethyst.commons.model.nip51Lists.trustedRelays.TrustedRelayListDecryptionCache
import com.vitorpamplona.amethyst.commons.model.nip51Lists.trustedRelays.TrustedRelayListState
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip50Search.SearchRelayListEvent
import com.vitorpamplona.quartz.nip51Lists.PrivateTagArrayEvent
import com.vitorpamplona.quartz.nip51Lists.relayLists.BlockedRelayListEvent
import com.vitorpamplona.quartz.nip51Lists.relayLists.BroadcastRelayListEvent
import com.vitorpamplona.quartz.nip51Lists.relayLists.FavoriteRelayListEvent
import com.vitorpamplona.quartz.nip51Lists.relayLists.IndexerRelayListEvent
import com.vitorpamplona.quartz.nip51Lists.relayLists.ProxyRelayListEvent
import com.vitorpamplona.quartz.nip51Lists.relayLists.TrustedRelayListEvent
import com.vitorpamplona.quartz.nip51Lists.relayLists.tags.relays
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * A NIP-51 relay list whose relays are all private has no plain tags. Saving one the signer could
 * not decrypt (a bunker that timed out or refused) rebuilt it from what was readable, nothing, and
 * the relays it held were lost.
 */
class PrivateRelayListSaveTest {
    private val mine = RelayUrlNormalizer.normalize("wss://mine.example.com")
    private val second = RelayUrlNormalizer.normalize("wss://second.example.com")

    private class Lists(
        settings: AccountSettings,
        val signer: NostrSignerInternal,
        scope: CoroutineScope,
    ) {
        val savers: Map<Int, suspend (List<NormalizedRelayUrl>) -> PrivateTagArrayEvent> =
            mapOf(
                SearchRelayListEvent.KIND to SearchRelayListState(signer, LocalCache, SearchRelayListDecryptionCache(signer), scope, settings)::saveRelayList,
                TrustedRelayListEvent.KIND to TrustedRelayListState(signer, LocalCache, TrustedRelayListDecryptionCache(signer), scope, settings)::saveRelayList,
                ProxyRelayListEvent.KIND to ProxyRelayListState(signer, LocalCache, ProxyRelayListDecryptionCache(signer), scope, settings)::saveRelayList,
                IndexerRelayListEvent.KIND to IndexerRelayListState(signer, LocalCache, IndexerRelayListDecryptionCache(signer), scope, settings)::saveRelayList,
                BlockedRelayListEvent.KIND to BlockedRelayListState(signer, LocalCache, BlockedRelayListDecryptionCache(signer), scope, settings)::saveRelayList,
                BroadcastRelayListEvent.KIND to BroadcastRelayListState(signer, LocalCache, BroadcastRelayListDecryptionCache(signer), scope, settings)::saveRelayList,
                FavoriteRelayListEvent.KIND to FavoriteRelayListState(signer, LocalCache, FavoriteRelayListDecryptionCache(signer), scope, settings)::saveRelayList,
            )
    }

    private fun withLists(block: suspend (Lists) -> Unit) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val settings = AccountSettings(KeyPair())
            runBlocking { block(Lists(settings, NostrSignerInternal(settings.keyPair), scope)) }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun aListTheSignerCannotDecryptIsNotRebuiltFromNothing() =
        withLists { lists ->
            lists.savers.forEach { (kind, save) ->
                val held: Event = lists.signer.sign(TimeUtils.now() - 10, kind, emptyArray(), "not something this key can decrypt")
                LocalCache.justConsumeMyOwnEvent(held)

                assertFailsWith<SignerExceptions.UnauthorizedDecryptionException>("kind $kind") { save(listOf(mine)) }
            }
        }

    @Test
    fun aListIsUpdatedEmptiedAndFilledAgain() =
        withLists { lists ->
            lists.savers.forEach { (kind, save) ->
                listOf(listOf(mine), listOf(mine, second), emptyList(), listOf(second)).forEach { relays ->
                    val saved = save(relays)
                    // A new search list is public, the others private.
                    assertEquals(relays, saved.tags.relays() + saved.decrypt(lists.signer).relays(), "kind $kind")
                    LocalCache.justConsumeMyOwnEvent(saved)
                }
            }
        }
}
