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
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import com.vitorpamplona.quartz.nip60Cashu.mintApi.MintHttpResponse
import com.vitorpamplona.quartz.nip60Cashu.mintApi.MintHttpTransport
import com.vitorpamplona.quartz.nip61Nutzaps.info.NutzapInfoEvent
import com.vitorpamplona.quartz.nip61Nutzaps.info.tags.NutzapMintTag
import com.vitorpamplona.quartz.nip77Negentropy.NegentropySettings
import com.vitorpamplona.quartz.nipB1Bolt12Zaps.offer.Bolt12OfferListEvent
import com.vitorpamplona.quartz.nipBCOnchainZaps.zap.OnchainZapEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import java.net.ServerSocket
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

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

    @Test
    fun aFailedFetchIsTriedAgainOnTheNextPassNotAnHourLater() =
        runBlocking {
            val inbox = EventStore(null)
            inbox.insert(owner.sign(MetadataEvent.createNew(name = "me", lnAddress = "me@wallet.example.com")))
            inbox.insert(owner.sign(NutzapInfoEvent.build(listOf(NutzapMintTag("https://mint.example.com", listOf("sat"))), emptyList(), nutzapKey)))
            var up = false
            val lnurl: suspend (String) -> String? = { if (up) """{"allowsNostr":true,"nostrPubkey":"$provider"}""" else null }
            val mint =
                object : MintHttpTransport {
                    override suspend fun get(url: String) = if (up) MintHttpResponse(200, """{"keysets":[{"id":"00ad268c4d1f5826","unit":"sat","keys":{"2":"$mintPub"}}]}""") else MintHttpResponse(503, "{}")

                    override suspend fun postJson(
                        url: String,
                        json: String,
                    ) = MintHttpResponse(404, "{}")
                }
            val payments = OwnerPayments(owner.pubKey)
            val worker = PersonalPaymentsWorker(owner.pubKey, payments, inbox, lnurl, mint)
            // Right after boot, the wallet and the mint don't answer.
            worker.refresh()
            assertEquals(emptySet(), payments.settings.zapProviders)
            assertEquals(emptyMap(), payments.settings.nutzapMints)

            // A pass later they do: the same events, yet the worker asks again.
            up = true
            worker.refresh()
            assertEquals(setOf(provider), payments.settings.zapProviders)
            assertEquals(setOf("https://mint.example.com"), payments.settings.nutzapMints.keys)

            inbox.close()
        }

    @Test
    fun aStrangersOnchainZapIsARegularEvent() =
        runBlocking {
            val port = ServerSocket(0).use { it.localPort }
            val url = "ws://127.0.0.1:$port/".normalizeRelayUrl()
            val personal = PersonalServer(StaticConfig(personal = StaticConfig.PersonalSection(owner = owner.pubKey)), url, verify = true, parallelVerify = false, fullTextSearch = false, Nip11RelayInformation(), NegentropySettings.Default)
            val server = KtorRelay(personal.inbox, host = "127.0.0.1", port = port, mounts = personal.mounts).start()
            val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
            val client = NostrClient(BasicOkHttpWebSocket.Builder { OkHttpClient() }, scope)
            try {
                val zap = stranger.sign(OnchainZapEvent.buildProfileZap("e".repeat(64), owner.pubKey, 1_000))
                assertTrue(client.publishAndConfirm(zap, setOf(url), timeoutInSeconds = 5), "OK true, unverified")
                assertEquals(1, personal.inbox.store.count(Filter()))
                val note = stranger.sign(TextNoteEvent.build("hi") { add(arrayOf("p", owner.pubKey)) })
                assertFalse(client.publishAndConfirm(note, setOf(url), timeoutInSeconds = 5), "an unpaid note from a stranger")
            } finally {
                client.disconnect()
                scope.cancel()
                server.stop()
                personal.close()
            }
        }
}
