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
package com.vitorpamplona.amethyst.desktop.app

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.amethyst.commons.model.InMemoryGeohashIdentityStore
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.location.LocationResult
import com.vitorpamplona.amethyst.commons.model.marmot.MarmotGroupNotifier
import com.vitorpamplona.amethyst.commons.model.nip46Signer.Nip46ConsentPrompter
import com.vitorpamplona.amethyst.commons.relayClient.assemblers.CashuMintDirectoryFilterAssembler
import com.vitorpamplona.amethyst.commons.relayClient.auth.authenticateSideClient
import com.vitorpamplona.amethyst.commons.relayClient.nip47WalletConnect.NWCPaymentFilterAssembler
import com.vitorpamplona.amethyst.commons.relayauth.RelayAuthPolicy
import com.vitorpamplona.amethyst.commons.service.http.EncryptionKeyCache
import com.vitorpamplona.marmot.quic.QuicAgentTextStreamTransport
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.EmptyNostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.sockets.okhttp.BasicOkHttpWebSocket
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip03Timestamp.EmptyOtsResolverBuilder
import com.vitorpamplona.quartz.nip42RelayAuth.RelayAuthEvent
import com.vitorpamplona.quartz.nip60Cashu.mintApi.OkHttpMintTransport
import com.vitorpamplona.quartz.nip85TrustedAssertions.list.TrustProviderListEvent
import com.vitorpamplona.quartz.nip85TrustedAssertions.list.tags.ProviderTypes
import com.vitorpamplona.quartz.nip85TrustedAssertions.list.tags.ServiceProviderTag
import com.vitorpamplona.quic.tls.JdkCertificateValidator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The trust-network sync's AUTH under "decide per relay" (CUSTOM): the relay the account's own kind
 * 10040 names for a provider is one of the account's relays, so its challenge is answered without a
 * prompt, the same as on any relay the user listed. A real [Account] here, because what makes it so
 * is the wiring — the 10040's relays reach the "my relays" check through `trustedRelays` — and
 * nothing short of an account exercises it.
 */
class TrustSyncAuthPolicyTest {
    private val clientScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val client = NostrClient(BasicOkHttpWebSocket.Builder(httpClient = { OkHttpClient() }, canDial = { false }), clientScope)
    private val accountScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val authScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private val providerRelay = NormalizedRelayUrl("wss://search.brainstorm.world/")
    private val provider = "7d".repeat(32)

    private val me = KeyPair()
    private val signer = NostrSignerInternal(me)

    private fun account(): Account =
        Account(
            settings = AccountSettings(keyPair = me).also { it.defaultRelayAuthPolicy.value = RelayAuthPolicy.CUSTOM },
            signer = signer,
            geolocationFlow = { MutableStateFlow<LocationResult>(LocationResult.LackPermission) },
            nwcFilterAssembler = { NWCPaymentFilterAssembler(client) },
            cashuMintDirectoryFilterAssembler = { CashuMintDirectoryFilterAssembler(client) },
            cashuMintTransport = OkHttpMintTransport { OkHttpClient() },
            otsResolverBuilder = { EmptyOtsResolverBuilder.build() },
            cache = LocalCache,
            client = client,
            scope = accountScope,
            appVersion = "test",
            encryptionKeyCache = EncryptionKeyCache(),
            saveSettings = {},
            marmotNotifier = { MarmotGroupNotifier.None },
            nip46Consent = Nip46ConsentPrompter.Unanswered,
            geohashIdentityStore = InMemoryGeohashIdentityStore(),
            marmotStreamTransportFactory = { QuicAgentTextStreamTransport(parentScope = it, certificateValidator = JdkCertificateValidator()) },
        )

    @AfterTest
    fun tearDown() {
        authScope.cancel()
        accountScope.cancel()
        clientScope.cancel()
    }

    /** Publishes the account's 10040, naming [provider] on [providerRelay], and waits for the account to read it. */
    private suspend fun Account.declaresProvider(isPrivate: Boolean) {
        LocalCache.justConsume(TrustProviderListEvent.create(ServiceProviderTag(ProviderTypes.rank, provider, providerRelay), isPrivate, signer), null, true)
        withTimeout(10_000) { trustedRelays.flow.first { providerRelay in it } }
    }

    /** What the trust sync's client sends when [providerRelay] challenges it. */
    private suspend fun Account.answerChallenge(): List<RelayAuthEvent> = authenticateSideClient(EmptyNostrClient(), authScope).signWithAllLoggedInUsers(providerRelay, RelayAuthEvent.build(providerRelay, "challenge"), true)

    @Test
    fun theProviderRelayOfAPublicListIsAnsweredWithoutAPrompt() =
        runBlocking {
            val account = account()
            account.declaresProvider(isPrivate = false)
            assertEquals(listOf(signer.pubKey), account.answerChallenge().map { it.pubKey })
        }

    @Test
    fun theProviderRelayOfAPrivateListIsAnsweredToo() =
        runBlocking {
            val account = account()
            account.declaresProvider(isPrivate = true)
            assertEquals(listOf(signer.pubKey), account.answerChallenge().map { it.pubKey })
        }

    /** The control: the same relay, not named by the account's list, is not one of its relays. */
    @Test
    fun aRelayTheListDoesNotNameIsNotAnswered() =
        runBlocking {
            assertEquals(emptyList(), account().answerChallenge())
        }

    /** The user turned "my relays and venues" off: their own relays are no longer automatic, and neither is this one. */
    @Test
    fun theUsersMyRelaysSwitchStillGovernsIt() =
        runBlocking {
            val account = account()
            account.declaresProvider(isPrivate = false)
            account.settings.relayAuthTrustMyRelaysAndVenues.value = false
            assertEquals(emptyList(), account.answerChallenge())
        }
}
