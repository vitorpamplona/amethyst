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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.sell

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.amethyst.commons.model.InMemoryGeohashIdentityStore
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.location.LocationResult
import com.vitorpamplona.amethyst.commons.model.marmot.MarmotGroupNotifier
import com.vitorpamplona.amethyst.commons.model.nip46Signer.Nip46ConsentPrompter
import com.vitorpamplona.amethyst.commons.nip99Classifieds.stress.StressRelays
import com.vitorpamplona.amethyst.commons.relayClient.assemblers.CashuMintDirectoryFilterAssembler
import com.vitorpamplona.amethyst.commons.relayClient.nip47WalletConnect.NWCPaymentFilterAssembler
import com.vitorpamplona.amethyst.commons.service.http.EncryptionKeyCache
import com.vitorpamplona.marmot.client.InMemoryMlsGroupStateStore
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.EmptyNostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip03Timestamp.EmptyOtsResolverBuilder
import com.vitorpamplona.quartz.nip60Cashu.mintApi.MintHttpResponse
import com.vitorpamplona.quartz.nip60Cashu.mintApi.MintHttpTransport
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.collection.ProductCollectionEvent
import com.vitorpamplona.quartz.nip99Classifieds.shipping.ShippingOptionEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** A seller's shop as an account reads it from its relays and edits it. */
class ShopAccountTest {
    /** No test here talks to a mint: any call fails instead of reaching the network. */
    private object NoMint : MintHttpTransport {
        override suspend fun get(url: String): MintHttpResponse = error("no mint in this test: $url")

        override suspend fun postJson(
            url: String,
            json: String,
        ): MintHttpResponse = error("no mint in this test: $url")
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** The cache holds notes weakly. */
    private val held = ArrayList<Any>()

    @AfterTest
    fun stop() = scope.cancel()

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

    @Test
    fun aShopLargerThanOneAnswerOfTheRelayIsReadWhole() =
        runBlocking {
            val stored = mutableMapOf<NormalizedRelayUrl, List<Event>>()
            val account = account(StressRelays(scope, stored, cap = 10), scope)
            val items =
                (1..35).map { n ->
                    account.signer.sign<Event>(1_700_000_000L + n, ClassifiedsEvent.KIND, arrayOf(arrayOf("d", "item$n"), arrayOf("title", "Item $n"), arrayOf("price", "1", "USD")), "")
                }
            val relay =
                // Empty until the account has worked out its relays (here the defaults) on another thread.
                account.outboxRelays.flow
                    .first { it.isNotEmpty() }
                    .first()
            stored[relay] = items
            val shop = assertNotNull(ShopCatalog.fetch(account))
            items.forEach { assertNotNull(shop.listing((it as ClassifiedsEvent).address()), "the relay holds ${it.id}") }
        }

    private suspend fun collection(
        account: Account,
        createdAt: Long,
        products: List<Address>,
        shipping: List<Address>,
    ): Address {
        val tags = arrayOf(arrayOf("d", "summer"), arrayOf("title", "Summer")) + products.map { arrayOf("a", it.toValue()) } + shipping.map { arrayOf("shipping_option", it.toValue()) }
        val event = account.signer.sign<Event>(createdAt, ProductCollectionEvent.KIND, tags, "")
        LocalCache.justConsume(event, null, true)
        val address = (event as ProductCollectionEvent).address()
        held.add(LocalCache.getOrCreateAddressableNote(address))
        return address
    }

    @Test
    fun aCollectionEditKeepsWhatAnotherDeviceChangedMeanwhile() =
        runBlocking {
            val account = account(EmptyNostrClient(), scope)
            val me = account.signer.pubKey

            fun product(d: String) = Address(ClassifiedsEvent.KIND, me, d)

            fun option(d: String) = Address(ShippingOptionEvent.KIND, me, d)
            val address = collection(account, 1_700_000_000, listOf(product("a"), product("x"), product("y")), listOf(option("post")))

            val vm = CollectionEditorViewModel(account)
            vm.open(address.dTag)
            // Another device files b and takes y out.
            collection(account, 1_700_000_100, listOf(product("a"), product("x"), product("b")), listOf(option("post"), option("pickup")))
            vm.toggleProduct(product("c"))
            vm.toggleProduct(product("x"))
            vm.toggleShipping(option("express"))

            val saved = assertNotNull(vm.publish())
            assertEquals(listOf("a", "b", "c"), saved.products().map { it.dTag })
            assertEquals(listOf("post", "pickup", "express"), saved.shippingOptions().map { it.address.dTag })
        }

    @Test
    fun aCollectionWaitsForItsPicture() {
        val vm = CollectionEditorViewModel(account(EmptyNostrClient(), scope))
        vm.form = vm.form.copy(title = "Summer")
        vm.isUploading = true
        assertFalse(vm.canPublish())
        vm.isUploading = false
        assertTrue(vm.canPublish())
    }
}
