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
package com.vitorpamplona.amethyst.commons.relayClient.reqCommand.account.metadata

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.amethyst.commons.model.InMemoryGeohashIdentityStore
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.location.LocationResult
import com.vitorpamplona.amethyst.commons.model.marmot.MarmotGroupNotifier
import com.vitorpamplona.amethyst.commons.model.nip46Signer.Nip46ConsentPrompter
import com.vitorpamplona.amethyst.commons.model.nip51Lists.subscribedMuteSetsList.MuteSetSubscriptionResult
import com.vitorpamplona.amethyst.commons.relayClient.assemblers.CashuMintDirectoryFilterAssembler
import com.vitorpamplona.amethyst.commons.relayClient.nip47WalletConnect.NWCPaymentFilterAssembler
import com.vitorpamplona.amethyst.commons.relayClient.reqCommand.account.AccountQueryState
import com.vitorpamplona.amethyst.commons.service.http.EncryptionKeyCache
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.EmptyNostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.SubscriptionListener
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip03Timestamp.EmptyOtsResolverBuilder
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.AddressBookmark
import com.vitorpamplona.quartz.nip51Lists.muteSet.MuteSetEvent
import com.vitorpamplona.quartz.nip60Cashu.mintApi.OkHttpMintTransport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import java.util.concurrent.ConcurrentHashMap
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * The account-scoped loader of subscribed mute sets: what it asks the relays as the account
 * subscribes and unsubscribes, with no screen involved.
 */
class SubscribedMuteSetsEoseManagerTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    // LocalCache is global: a fresh key per test keeps tests apart.
    private val keyPair = KeyPair()
    private val signer = NostrSignerInternal(keyPair)
    private val curator = KeyPair().pubKey.toHexKey()
    private val spam = MuteSetEvent.createAddress(curator, "spam")
    private val phishing = MuteSetEvent.createAddress(curator, "phishing")
    private val hint = RelayUrlNormalizer.normalize("wss://hint.example.com")
    private val otherHint = RelayUrlNormalizer.normalize("wss://other.example.com")

    private val client = RecordingClient()
    private val account = account()
    private val manager = SubscribedMuteSetsEoseManager(client) { setOf(AccountQueryState(account, emptySet())) }

    @AfterTest
    fun tearDown() {
        manager.destroy()
        scope.cancel()
    }

    private fun account() =
        Account(
            settings = AccountSettings(keyPair),
            signer = signer,
            geolocationFlow = { MutableStateFlow<LocationResult>(LocationResult.Loading) },
            nwcFilterAssembler = { NWCPaymentFilterAssembler(client) },
            cashuMintDirectoryFilterAssembler = { CashuMintDirectoryFilterAssembler(client) },
            cashuMintTransport = OkHttpMintTransport { OkHttpClient() },
            otsResolverBuilder = { EmptyOtsResolverBuilder.build() },
            cache = LocalCache,
            client = client,
            scope = scope,
            appVersion = "test",
            encryptionKeyCache = EncryptionKeyCache(),
            saveSettings = {},
            marmotNotifier = { MarmotGroupNotifier.None },
            nip46Consent = Nip46ConsentPrompter.Unanswered,
            geohashIdentityStore = InMemoryGeohashIdentityStore(),
        )

    private suspend fun awaitEntries(predicate: (List<AddressBookmark>) -> Boolean) = withContext(Dispatchers.Default) { withTimeout(5_000) { account.subscribedMuteSetsList.flow.first(predicate) } }

    /** The filters of the manager's subscription, per relay; null when it has none open. */
    private fun asked(): Map<NormalizedRelayUrl, List<Filter>>? {
        manager.forceInvalidate()
        return client.reqs[manager.sub.id]
    }

    @Test
    fun anEmptySubscriptionListOpensNoSubscription() {
        assertEquals(null, asked())
    }

    @Test
    fun subscribingAsksForTheSetAndItsDeletionOnItsHint() =
        runTest {
            assertIs<MuteSetSubscriptionResult.Signed>(account.subscribeToMuteSet(spam, hint))
            awaitEntries { it.size == 1 }

            val filters = asked()!!

            assertEquals(setOf(hint), filters.keys)
            val kinds = filters.getValue(hint).map { it.kinds }
            assertEquals(listOf(listOf(MuteSetEvent.KIND), listOf(DeletionRequestEvent.KIND)), kinds)
            assertTrue(filters.getValue(hint).all { it.since == null })
        }

    @Test
    fun unsubscribingStopsAskingForThatAddressAndTheLastOneClosesTheSubscription() =
        runTest {
            assertIs<MuteSetSubscriptionResult.Signed>(account.subscribeToMuteSet(spam, hint))
            assertIs<MuteSetSubscriptionResult.Signed>(account.subscribeToMuteSet(phishing, otherHint))
            awaitEntries { it.size == 2 }
            assertEquals(setOf(hint, otherHint), asked()!!.keys)

            assertIs<MuteSetSubscriptionResult.Signed>(account.unsubscribeFromMuteSet(spam))
            awaitEntries { it.size == 1 }
            val after = asked()!!
            assertEquals(setOf(otherHint), after.keys)
            assertEquals(mapOf("d" to listOf("phishing")), after.getValue(otherHint).first().tags)

            assertIs<MuteSetSubscriptionResult.Signed>(account.unsubscribeFromMuteSet(phishing))
            awaitEntries { it.isEmpty() }
            assertEquals(null, asked(), "an empty list closes the subscription")
            assertTrue(manager.sub.id in client.closed)
        }

    private class RecordingClient(
        private val inner: INostrClient = EmptyNostrClient(),
    ) : INostrClient by inner {
        val reqs = ConcurrentHashMap<String, Map<NormalizedRelayUrl, List<Filter>>>()
        val closed: MutableSet<String> = ConcurrentHashMap.newKeySet()

        override fun subscribe(
            subId: String,
            filters: Map<NormalizedRelayUrl, List<Filter>>,
            listener: SubscriptionListener?,
        ) {
            reqs[subId] = filters
        }

        override fun unsubscribe(subId: String) {
            reqs.remove(subId)
            closed.add(subId)
        }

        override fun getReqFiltersOrNull(subId: String) = reqs[subId]

        override fun publish(
            event: Event,
            relayList: Set<NormalizedRelayUrl>,
        ) {}
    }
}
