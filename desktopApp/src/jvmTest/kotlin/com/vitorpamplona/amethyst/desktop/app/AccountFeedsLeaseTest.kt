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
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.location.LocationResult
import com.vitorpamplona.amethyst.commons.model.marmot.MarmotGroupNotifier
import com.vitorpamplona.amethyst.commons.model.nip46Signer.Nip46ConsentPrompter
import com.vitorpamplona.amethyst.commons.relayClient.assemblers.CashuMintDirectoryFilterAssembler
import com.vitorpamplona.amethyst.commons.relayClient.nip47WalletConnect.NWCPaymentFilterAssembler
import com.vitorpamplona.amethyst.commons.service.http.EncryptionKeyCache
import com.vitorpamplona.amethyst.commons.viewmodels.AccountFeeds
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.sockets.okhttp.BasicOkHttpWebSocket
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip03Timestamp.EmptyOtsResolverBuilder
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip25Reactions.ReactionEvent
import com.vitorpamplona.quartz.nip60Cashu.mintApi.OkHttpMintTransport
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** Leasing an account's feeds: after a logout, by several screens, and again after a pause. */
@OptIn(ExperimentalUuidApi::class)
class AccountFeedsLeaseTest {
    private val clientScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val client = NostrClient(BasicOkHttpWebSocket.Builder(httpClient = { OkHttpClient() }, canDial = { false }), clientScope)

    private fun account(scope: CoroutineScope): Account {
        val me = KeyPair()
        return Account(
            settings = AccountSettings(keyPair = me),
            signer = NostrSignerInternal(me),
            geolocationFlow = { MutableStateFlow<LocationResult>(LocationResult.LackPermission) },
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
    }

    @AfterTest
    fun tearDown() = clientScope.cancel()

    @Test
    fun aLoggedOutAccountStillGetsALease() {
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val account = account(scope)
        scope.cancel()

        // Used to spin forever: the feeds' job was born complete, so they went cold before the
        // registry stored them, and every retry built another set.
        val lease = CompletableFuture.supplyAsync { AccountFeeds.lease(account, emptyFlow()) }.get(10, TimeUnit.SECONDS)
        lease.release()
    }

    @Test
    fun twoLeasesOnALiveAccountShareTheFeeds() {
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val account = account(scope)
        val first = AccountFeeds.lease(account, emptyFlow())
        val second = AccountFeeds.lease(account, emptyFlow())
        assertSame(first.states, second.states)
        first.release()
        second.release()
        scope.cancel()
    }

    private fun reactionTo(account: Account) = ReactionEvent(randomId(), "b".repeat(64), TimeUtils.now(), arrayOf(arrayOf("p", account.signer.pubKey)), "+", "0".repeat(128))

    private fun randomId() = Uuid.random().toHexString() + Uuid.random().toHexString()

    /** Into the cache, and out to its listeners at once instead of in the next second's bundle. */
    private fun arrives(event: Event) =
        LocalCache.live.whileConsumingOwn(listOf(event.id)) {
            // Held, as a feed would: the cache holds notes weakly.
            held += LocalCache.getOrCreateNote(event.id)
            assertTrue(LocalCache.justConsume(event, null, true))
        }

    private val held = ArrayList<Note>()

    private suspend fun AccountFeeds.Lease.awaitReactions(count: Int) {
        val chart = states.notificationSummary.chartData
        withTimeoutOrNull(5_000) { chart.first { it != null && it.reactions.sum().toInt() >= count } }
        assertEquals(
            count,
            chart.value
                ?.reactions
                ?.sum()
                ?.toInt(),
        )
    }

    @Test
    fun theTotalsCountWhatArrivedWhileTheFeedsWerePaused() =
        runBlocking {
            val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
            val account = account(scope)
            AccountFeeds.lease(account, emptyFlow()).run {
                awaitReactions(0)
                release()
            }
            delay(300)
            // More than a paused set keeps: it settles for reading the cache again.
            repeat(AccountFeeds.MAX_MISSED + 1) { arrives(TextNoteEvent(randomId(), "c".repeat(64), TimeUtils.now(), emptyArray(), "$it", "0".repeat(128))) }
            arrives(reactionTo(account))
            delay(1_000)

            val again = AccountFeeds.lease(account, emptyFlow())
            again.awaitReactions(1)
            arrives(reactionTo(account))
            again.awaitReactions(2)
            again.release()
            scope.cancel()
        }

    @Test
    fun nothingIsLostWhilePausingAndResuming() =
        runBlocking {
            val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
            val account = account(scope)
            var lease = AccountFeeds.lease(account, emptyFlow())
            // From before the first count on.
            repeat(200) {
                arrives(reactionTo(account))
                lease.release()
                arrives(reactionTo(account))
                if (it % 3 == 0) delay(1)
                lease = AccountFeeds.lease(account, emptyFlow())
                arrives(reactionTo(account))
                if (it % 2 == 0) delay(2)
            }
            lease.awaitReactions(600)
            lease.release()
            scope.cancel()
        }

    @Test
    fun aDeletedReactionLeavesTheTotals() =
        runBlocking {
            val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
            val account = account(scope)
            val lease = AccountFeeds.lease(account, emptyFlow())
            val reaction = reactionTo(account)
            arrives(reaction)
            arrives(reactionTo(account))
            lease.awaitReactions(2)

            arrives(DeletionRequestEvent(randomId(), reaction.pubKey, TimeUtils.now() + 1, arrayOf(arrayOf("e", reaction.id)), "", "0".repeat(128)))
            withTimeoutOrNull(5_000) {
                lease.states.notificationSummary.chartData
                    .first { it?.reactions?.sum()?.toInt() == 1 }
            }
            lease.awaitReactions(1)
            lease.release()
            scope.cancel()
        }
}
