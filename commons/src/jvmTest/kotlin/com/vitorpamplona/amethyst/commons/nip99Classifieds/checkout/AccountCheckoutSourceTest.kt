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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.amethyst.commons.model.InMemoryGeohashIdentityStore
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.location.LocationResult
import com.vitorpamplona.amethyst.commons.model.marmot.MarmotGroupNotifier
import com.vitorpamplona.amethyst.commons.model.nip46Signer.Nip46ConsentPrompter
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ShopTestKit.tag
import com.vitorpamplona.amethyst.commons.nip99Classifieds.stress.StressRelays
import com.vitorpamplona.amethyst.commons.relayClient.assemblers.CashuMintDirectoryFilterAssembler
import com.vitorpamplona.amethyst.commons.relayClient.nip47WalletConnect.NWCPaymentFilterAssembler
import com.vitorpamplona.amethyst.commons.service.http.EncryptionKeyCache
import com.vitorpamplona.marmot.client.InMemoryMlsGroupStateStore
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.EmptyNostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip03Timestamp.EmptyOtsResolverBuilder
import com.vitorpamplona.quartz.nip60Cashu.mintApi.MintHttpResponse
import com.vitorpamplona.quartz.nip60Cashu.mintApi.MintHttpTransport
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.shipping.ShippingOptionEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

/** The checkout's lookups when nothing is known of the seller yet, as after a restart. */
class AccountCheckoutSourceTest {
    /** No test here talks to a mint: any call fails instead of reaching the network. */
    private object NoMint : MintHttpTransport {
        override suspend fun get(url: String): MintHttpResponse = error("no mint in this test: $url")

        override suspend fun postJson(
            url: String,
            json: String,
        ): MintHttpResponse = error("no mint in this test: $url")
    }

    private val seller = NostrSignerInternal(KeyPair())
    private val shop = NormalizedRelayUrl("wss://shop.example/")

    private suspend fun signed(
        kind: Int,
        vararg tags: Array<String>,
    ): Event = seller.sign(1_790_000_000, kind, arrayOf(*tags), "")

    private fun account(
        client: INostrClient,
        scope: CoroutineScope,
    ): Account {
        val keys = KeyPair()
        return Account(
            settings = AccountSettings(keyPair = keys),
            signer = NostrSignerInternal(keys),
            geolocationFlow = { MutableStateFlow<LocationResult>(LocationResult.Loading) },
            nwcFilterAssembler = { NWCPaymentFilterAssembler(EmptyNostrClient()) },
            cashuMintDirectoryFilterAssembler = { CashuMintDirectoryFilterAssembler(EmptyNostrClient()) },
            cashuMintTransport = NoMint,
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
            mlsGroupStateStore = InMemoryMlsGroupStateStore(),
            marmotPublishesOnItsOwn = false,
            eagerBackgroundWork = false,
        )
    }

    /** The index relays know where the seller publishes; only the seller's own relay has what they sell. */
    @Test
    fun theSellersRelaysAreFoundBeforeTheirEventsAreLookedFor() =
        runBlocking {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                val option = signed(ShippingOptionEvent.KIND, tag("d", "post"), tag("title", "Post"), tag("price", "5", "USD"), tag("country", "US"), tag("service", "standard"))
                val family = signed(ClassifiedsEvent.KIND, tag("d", "shirt"), tag("title", "Shirt"), tag("type", "variable", "physical")) as ClassifiedsEvent
                val red =
                    signed(
                        ClassifiedsEvent.KIND,
                        tag("d", "red"),
                        tag("title", "Red"),
                        tag("price", "10", "USD"),
                        tag("type", "variation", "physical"),
                        tag("a", family.address().toValue()),
                        tag("shipping_option", "30406:${seller.pubKey}:post"),
                    ) as ClassifiedsEvent
                val relayList = signed(AdvertisedRelayListEvent.KIND, tag("r", shop.url))
                val stored = mutableMapOf<NormalizedRelayUrl, List<Event>>(shop to listOf(option, family, red))
                val account = account(StressRelays(scope, stored), scope)
                account.indexRelays().forEach { stored[it] = listOf(relayList) }

                val source = AccountCheckoutSource(account, timeoutMs = 3_000)
                assertEquals(
                    setOf(option.id),
                    source
                        .shippingFor(listOf(red))
                        .options.values
                        .mapTo(HashSet()) { it.id },
                )
                assertEquals(listOf(red.id), source.variationsOf(family).map { it.id })
                assertEquals(family.id, source.parentOf(red)?.id)
            } finally {
                scope.cancel()
            }
        }

    /** A seller no index relay knows: the relay that had the listing has the rest. */
    @Test
    fun theRelayThatHadTheListingIsAskedForItsShipping() =
        runBlocking {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                val option = signed(ShippingOptionEvent.KIND, tag("d", "post"), tag("title", "Post"), tag("price", "5", "USD"), tag("country", "US"), tag("service", "standard"))
                val mug = signed(ClassifiedsEvent.KIND, tag("d", "mug"), tag("title", "Mug"), tag("price", "10", "USD"), tag("shipping_option", "30406:${seller.pubKey}:post")) as ClassifiedsEvent
                val account = account(StressRelays(scope, mapOf(shop to listOf(option, mug))), scope)
                LocalCache.justConsume(mug, shop, false)
                val found = AccountCheckoutSource(account, timeoutMs = 3_000).shippingFor(listOf(mug))
                assertEquals(setOf(option.id), found.options.values.mapTo(HashSet()) { it.id })
            } finally {
                scope.cancel()
            }
        }
}
