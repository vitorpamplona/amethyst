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
package com.vitorpamplona.amethyst.commons.model

import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.location.LocationResult
import com.vitorpamplona.amethyst.commons.model.marmot.MarmotGroupNotifier
import com.vitorpamplona.amethyst.commons.model.nip46Signer.Nip46ConsentPrompter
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
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A front end that says no eager background work (amy) gets an account whose Marmot state is
 * restored on first use, not as it is built; the apps' default still restores at once.
 */
class AccountEagerBackgroundWorkTest {
    /** No test here talks to a mint: any call fails instead of reaching the network. */
    private object NoMint : MintHttpTransport {
        override suspend fun get(url: String): MintHttpResponse = error("no mint in this test: $url")

        override suspend fun postJson(
            url: String,
            json: String,
        ): MintHttpResponse = error("no mint in this test: $url")
    }

    private fun account(
        eager: Boolean,
        scope: CoroutineScope,
    ): Account {
        val keys = KeyPair()
        val client = EmptyNostrClient()
        return Account(
            settings = AccountSettings(keyPair = keys),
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
            eagerBackgroundWork = eager,
        )
    }

    @Test
    fun theAppsRestoreMarmotAsTheAccountIsBuilt() =
        runBlocking {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                val account = account(eager = true, scope)
                assertTrue(account.marmotRestoreStarted, "the apps start the restore as the account is built")
                withTimeout(10_000) { account.marmotRestored.await() }
            } finally {
                scope.cancel()
            }
        }

    @Test
    fun withoutEagerWorkMarmotRestoresOnFirstUse() =
        runBlocking {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                val account = account(eager = false, scope)
                // The eager start is synchronous in the constructor, so this is not a race.
                assertFalse(account.marmotRestoreStarted, "restore started before anything asked for it")
                // Nothing restored, nothing to write, and flushing does not start the restore.
                account.flushMarmotReceivedState()
                assertFalse(account.marmotRestoreStarted, "a flush started the restore")
                withTimeout(10_000) { account.awaitMarmotRestored() }
                assertTrue(account.marmotRestoreStarted)
                assertTrue(account.marmotRestored.isCompleted)
            } finally {
                scope.cancel()
            }
        }

    @Test
    fun waitersWakeWhenTheScopeIsAlreadyCancelled() =
        runBlocking {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val account = account(eager = false, scope)
            // The account is torn down before anything asked for Marmot: the restore can never run,
            // but whoever waits for it must not hang.
            scope.cancel()
            withTimeout(10_000) { account.awaitMarmotRestored() }
            withTimeout(10_000) { account.marmotReadyForIngest() }
            assertTrue(account.marmotRestored.isCompleted)
        }
}
