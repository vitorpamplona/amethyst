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
package com.vitorpamplona.amethyst.commons.model.nip60Cashu

import com.vitorpamplona.amethyst.commons.cashu.CashuKeysetCounterStore
import com.vitorpamplona.amethyst.commons.cashu.CashuUnsavedClaim
import com.vitorpamplona.amethyst.commons.cashu.MemoryClaims
import com.vitorpamplona.amethyst.commons.cashu.UnavailableCashuKeysetCounterStore
import com.vitorpamplona.amethyst.commons.cashu.ops.CashuWalletOps
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.amethyst.commons.model.InMemoryGeohashIdentityStore
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.location.LocationResult
import com.vitorpamplona.amethyst.commons.model.marmot.MarmotGroupNotifier
import com.vitorpamplona.amethyst.commons.model.nip46Signer.Nip46ConsentPrompter
import com.vitorpamplona.amethyst.commons.notices.CashuUnsavedEcash
import com.vitorpamplona.amethyst.commons.notices.UserNoticeException
import com.vitorpamplona.amethyst.commons.relayClient.assemblers.CashuMintDirectoryFilterAssembler
import com.vitorpamplona.amethyst.commons.relayClient.nip47WalletConnect.NWCPaymentFilterAssembler
import com.vitorpamplona.amethyst.commons.service.http.EncryptionKeyCache
import com.vitorpamplona.marmot.client.InMemoryMlsGroupStateStore
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.EmptyNostrClient
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip03Timestamp.EmptyOtsResolverBuilder
import com.vitorpamplona.quartz.nip60Cashu.mintApi.MintHttpResponse
import com.vitorpamplona.quartz.nip60Cashu.mintApi.MintHttpTransport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * The app's key change and wallet deletion, while ecash a mint signed is not saved: refused, naming the
 * mint and the sats, since only the current key gets it back.
 */
class CashuUnsavedKeyChangeTest {
    /** No test here talks to a mint: any call fails instead of reaching the network. */
    private object NoMint : MintHttpTransport {
        override suspend fun get(url: String): MintHttpResponse = error("no mint in this test: $url")

        override suspend fun postJson(
            url: String,
            json: String,
        ): MintHttpResponse = error("no mint in this test: $url")
    }

    private val mint = "https://mint.example"
    private val oldKey = "11".repeat(32)
    private val keys = KeyPair()
    private val claims = MemoryClaims()
    private val counters =
        object : CashuKeysetCounterStore by UnavailableCashuKeysetCounterStore {
            override suspend fun unsavedClaims() = claims.unsavedClaims()

            override suspend fun editUnsavedClaims(edit: (Map<String, CashuUnsavedClaim>) -> Map<String, CashuUnsavedClaim>) = claims.editUnsavedClaims(edit)
        }

    private suspend fun account(scope: CoroutineScope): Account {
        val wallet = CashuWalletOps(signer = NostrSignerInternal(keys), publish = {}, mintTransport = NoMint).publishWallet(listOf(mint), oldKey, null)
        val client = EmptyNostrClient()
        return Account(
            settings = AccountSettings(keyPair = keys, backupCashuWallet = wallet, cashuCounters = counters),
            signer = NostrSignerInternal(keys),
            geolocationFlow = { MutableStateFlow<LocationResult>(LocationResult.Loading) },
            nwcFilterAssembler = { NWCPaymentFilterAssembler(client) },
            cashuMintDirectoryFilterAssembler = { CashuMintDirectoryFilterAssembler(client) },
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

    private fun withWallet(test: suspend (CashuWalletState) -> Unit) =
        runBlocking {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                val state = account(scope).cashuWalletState
                withTimeout(20_000) { state.mints.first { it.isNotEmpty() } }
                test(state)
            } finally {
                scope.cancel()
            }
        }

    @Test
    fun theKeyAndTheWalletStayWhileEcashIsUnsaved() =
        withWallet { state ->
            claims.claims = mapOf("a" to CashuUnsavedClaim(mint, 5, "token"), "b" to CashuUnsavedClaim(mint, 2, "melt"))

            for (change in listOf<suspend () -> Unit>({ state.recreateNutzapKey() }, { state.recreateNutzapKey("22".repeat(32)) }, { state.deleteWallet() })) {
                val e = assertFailsWith<UserNoticeException> { change() }
                assertEquals(CashuUnsavedEcash(mapOf(mint to 7L)), e.notice)
            }
            assertEquals(oldKey, state.exportP2pkPrivkeyHex())
            // The same key again gives nothing up.
            state.recreateNutzapKey(oldKey)

            claims.claims = emptyMap()
            state.recreateNutzapKey("22".repeat(32))
            assertEquals("22".repeat(32), state.exportP2pkPrivkeyHex())
            state.deleteWallet()
            assertEquals(false, state.hasWallet())
        }

    @Test
    fun anUnreadableNoteRefusesToo() =
        withWallet { state ->
            claims.unreadable = true
            assertFailsWith<IllegalStateException> { state.deleteWallet() }
            assertEquals(oldKey, state.exportP2pkPrivkeyHex())
        }

    /** The saved wallet has no relay to fall back on here, so a start that misses it never shows one. */
    @Test
    fun theSavedWalletIsThereOnEveryStart() =
        repeat(300) {
            CashuUnsavedKeyChangeTest().withWallet { state -> assertEquals(listOf(mint), state.mints.value) }
        }
}
