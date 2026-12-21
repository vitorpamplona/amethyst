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
package com.vitorpamplona.geode.personal

import com.vitorpamplona.geode.KtorRelay
import com.vitorpamplona.geode.config.StaticConfig
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.publishAndConfirm
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.OwnerPayments
import com.vitorpamplona.quartz.nip01Core.relay.sockets.okhttp.BasicOkHttpWebSocket
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip01Core.store.sqlite.EventStore
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import com.vitorpamplona.quartz.nip60Cashu.mintApi.MintHttpResponse
import com.vitorpamplona.quartz.nip60Cashu.mintApi.MintHttpTransport
import com.vitorpamplona.quartz.nip61Nutzaps.info.NutzapInfoEvent
import com.vitorpamplona.quartz.nip61Nutzaps.info.tags.NutzapMintTag
import com.vitorpamplona.quartz.nip77Negentropy.NegentropySettings
import com.vitorpamplona.quartz.nipB1Bolt12Zaps.offer.Bolt12OfferListEvent
import com.vitorpamplona.quartz.nipBCOnchainZaps.chain.BitcoinAddressTx
import com.vitorpamplona.quartz.nipBCOnchainZaps.chain.BitcoinTx
import com.vitorpamplona.quartz.nipBCOnchainZaps.chain.BitcoinTxOutput
import com.vitorpamplona.quartz.nipBCOnchainZaps.chain.OnchainBackend
import com.vitorpamplona.quartz.nipBCOnchainZaps.chain.Utxo
import com.vitorpamplona.quartz.nipBCOnchainZaps.taproot.TaprootAddress
import com.vitorpamplona.quartz.nipBCOnchainZaps.verify.OnchainZapVerifier
import com.vitorpamplona.quartz.nipBCOnchainZaps.zap.OnchainZapEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import java.net.ServerSocket
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class PersonalPaymentsTest {
    private val owner = NostrSignerSync()
    private val stranger = NostrSignerSync()
    private val provider = KeyPair().pubKey.toHexKey()
    private val nutzapKey = KeyPair().pubKey.toHexKey()
    private val mintPub = "02" + "1".repeat(64)

    @Test
    fun theWorkerLoadsWhatTheOwnerPublished() =
        runBlocking {
            val inbox = EventStore(null)
            inbox.insert(owner.sign(MetadataEvent.createNew(name = "me", lnAddress = "me@wallet.example.com")))
            inbox.insert(owner.sign(NutzapInfoEvent.build(listOf(NutzapMintTag("https://mint.example.com", listOf("sat"))), emptyList(), nutzapKey)))
            inbox.insert(owner.sign(Bolt12OfferListEvent.build(listOf("lno1qcp4256ypq"))))

            val fetched = mutableListOf<String>()
            val lnurl: suspend (String) -> String? = { url ->
                fetched += url
                if (url == "https://wallet.example.com/.well-known/lnurlp/me") """{"allowsNostr":true,"nostrPubkey":"$provider"}""" else null
            }
            val mint =
                object : MintHttpTransport {
                    override suspend fun get(url: String) = MintHttpResponse(200, """{"keysets":[{"id":"00ad268c4d1f5826","unit":"sat","keys":{"2":"$mintPub"}}]}""")

                    override suspend fun postJson(
                        url: String,
                        json: String,
                    ) = MintHttpResponse(404, "{}")
                }
            val payments = OwnerPayments(owner.pubKey)
            val worker = PersonalPaymentsWorker(owner.pubKey, payments, inbox, lnurl, mint)
            worker.refresh()

            val settings = payments.settings
            assertEquals(setOf(provider), settings.zapProviders)
            assertEquals(setOf("lno1qcp4256ypq"), settings.bolt12Offers)
            assertEquals(nutzapKey, settings.nutzapKey)
            assertEquals(mapOf("https://mint.example.com" to mapOf("00ad268c4d1f5826" to mapOf("2" to mintPub))), settings.nutzapMints)

            worker.refresh()
            assertEquals(1, fetched.size, "nothing the owner published changed: no refetch")
            inbox.close()
        }

    /** A chain that knows the transactions it is given. */
    private class FakeChain(
        val txs: Map<String, BitcoinTx>,
    ) : OnchainBackend {
        override suspend fun getTx(txid: String) = txs[txid]

        override suspend fun getUtxosForAddress(address: String) = emptyList<Utxo>()

        override suspend fun getTxsForAddress(
            address: String,
            afterTxid: String?,
        ) = emptyList<BitcoinAddressTx>()

        override suspend fun broadcast(rawTxHex: String) = throw UnsupportedOperationException()

        override suspend fun tipHeight() = 900_000L

        override suspend fun feeEstimates() = throw UnsupportedOperationException()
    }

    @Test
    fun theQuarantinePublishesConfirmedZapsKeepsUnconfirmedOnesAndDropsTheRest() =
        runBlocking {
            val script = TaprootAddress.scriptPubKeyHexForRecipient(owner.pubKey)
            val confirmed = "a".repeat(64)
            val mempool = "b".repeat(64)
            val elsewhere = "c".repeat(64)
            val chain =
                FakeChain(
                    mapOf(
                        confirmed to BitcoinTx(confirmed, listOf(BitcoinTxOutput(0, 5_000, script)), confirmations = 3, blockHeight = 899_998),
                        mempool to BitcoinTx(mempool, listOf(BitcoinTxOutput(0, 5_000, script)), confirmations = 0),
                        elsewhere to BitcoinTx(elsewhere, listOf(BitcoinTxOutput(0, 5_000, "5120" + "0".repeat(64))), confirmations = 3),
                    ),
                )
            val pending = EventStore(null)
            val published = mutableListOf<String>()
            val quarantine =
                OnchainQuarantine(pending, OnchainZapVerifier(chain), publish = {
                    published += it.id
                    true
                })
            val zaps = listOf(confirmed, mempool, elsewhere, "d".repeat(64)).map { stranger.sign(OnchainZapEvent.buildProfileZap(it, owner.pubKey, 5_000)) }
            zaps.forEach { pending.insert(it) }

            quarantine.sweep()
            assertEquals(listOf(zaps[0].id), published)
            assertEquals(listOf(zaps[1].id), pending.query<Event>(Filter()).map { it.id }, "only the unconfirmed one waits")
            pending.close()
        }

    @Test
    fun aStrangersOnchainZapIsHeldNotStored() =
        runBlocking {
            val port = ServerSocket(0).use { it.localPort }
            val url = "ws://127.0.0.1:$port/".normalizeRelayUrl()
            val personal = PersonalServer(StaticConfig(personal = StaticConfig.PersonalSection(owner = owner.pubKey)), url, verify = true, parallelVerify = false, fullTextSearch = false, Nip11RelayInformation(), NegentropySettings.Default)
            val server = KtorRelay(personal.inbox, host = "127.0.0.1", port = port, mounts = personal.mounts).start()
            personal.start()
            val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
            val client = NostrClient(BasicOkHttpWebSocket.Builder { OkHttpClient() }, scope)
            try {
                val zap = stranger.sign(OnchainZapEvent.buildProfileZap("e".repeat(64), owner.pubKey, 1_000))
                assertFalse(client.publishAndConfirm(zap, setOf(url), timeoutInSeconds = 5))
                withTimeout(5_000) { while (personal.pendingStore.count(Filter()) < 1) delay(50) }
                assertEquals(0, personal.inbox.store.count(Filter()), "not in the inbox until verified")
            } finally {
                client.disconnect()
                scope.cancel()
                server.stop()
                personal.close()
            }
        }
}
