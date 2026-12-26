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
package com.vitorpamplona.amethyst.commons.muteSets

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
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
import com.vitorpamplona.amethyst.commons.service.pow.PoWPublishQueue
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.client.EmptyNostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.SubscriptionListener
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip03Timestamp.EmptyOtsResolverBuilder
import com.vitorpamplona.quartz.nip60Cashu.mintApi.OkHttpMintTransport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import kotlin.test.assertTrue

/**
 * An [Account] for the mute set screens' view models, on the global [LocalCache] with a fresh key,
 * a client that records what it sends, and a [launcher] that runs each action at once and keeps
 * what it throws, as `launchSigner` would report it. It sets Main for the view models while it
 * lives: a test that builds one calls [close] when it ends.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class MuteSetScreenHarness(
    val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {
    val keyPair = KeyPair()
    val client = RecordingClient(scope = scope)

    // LocalCache holds notes weakly: these keep the ones a test reads alive.
    private val pins = Collections.synchronizedList(mutableListOf<Note>())

    /** What the actions threw, in order: what `launchSigner` would have shown the user. */
    val reported: MutableList<Throwable> = Collections.synchronizedList(mutableListOf())

    val launcher: SignerLauncher = { action ->
        runBlocking {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                reported.add(e)
            }
        }
    }

    /** Actions [holdingLauncher] took and has not run yet, as a slow signer would leave them. */
    val held: MutableList<suspend () -> Unit> = Collections.synchronizedList(mutableListOf())

    /** Takes each action without running it, so a test can tap again while the first is in flight. */
    val holdingLauncher: SignerLauncher = { action -> held.add(action) }

    /** Runs the [held] actions, in order, as [launcher] would have. */
    fun runHeld() {
        val actions = held.toList()
        held.clear()
        actions.forEach { launcher(it) }
    }

    fun account(
        signer: NostrSigner = NostrSignerInternal(keyPair),
        settings: AccountSettings = AccountSettings(keyPair),
    ) = testAccount(settings, signer, client, scope)

    fun consume(
        event: Event,
        address: Address,
    ) {
        pins.add(LocalCache.getOrCreateAddressableNote(address))
        assertTrue(LocalCache.justConsume(event, null, true))
    }

    fun pin(address: Address) {
        pins.add(LocalCache.getOrCreateAddressableNote(address))
    }

    private val viewModels = Collections.synchronizedList(mutableListOf<ViewModel>())

    // Last of the initializers: nothing here throws after Main is set and before close can put it back.
    init {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    /** [viewModel], kept so [close] ends it: every view model a test makes goes through here. */
    fun <T : ViewModel> track(viewModel: T): T = viewModel.also { viewModels.add(it) }

    /**
     * Ends the [track]ed view models, then the account, waits for both, and only then puts Main
     * back. Cancelling is not enough. An account coroutine on IO that is past its last suspension
     * point still sets its StateFlow, and that resumes a view model's collector on Main; with Main
     * unset the resume throws, and the next `runTest` to start, in this class or another, fails
     * with it. The view models go first, so a late emission finds no collector, and the account's
     * own coroutines all end while Main is still there.
     */
    fun close() {
        try {
            runBlocking {
                withTimeout(10_000) {
                    viewModels.forEach {
                        it.viewModelScope.coroutineContext.job
                            .cancelAndJoin()
                    }
                    scope.coroutineContext.job.cancelAndJoin()
                }
            }
        } finally {
            Dispatchers.resetMain()
        }
    }

    fun stored(address: Address) = LocalCache.getAddressableNoteIfExists(address)?.event

    /** The events of [kind] that reached the relays, in order. */
    fun published(kind: Int) = client.published.filter { it.kind == kind }

    /**
     * Records what the account sends and asks for, and answers each REQ as every relay would:
     * with the events it holds that match, then EOSE; or, while [relays] is null, as relays that
     * cannot be reached. A relay in [heldBy] holds its own events; every other one holds [relays].
     */
    class RecordingClient(
        private val inner: INostrClient = EmptyNostrClient(),
        private val scope: CoroutineScope,
    ) : INostrClient by inner {
        val published: MutableList<Event> = Collections.synchronizedList(mutableListOf())
        val reqs = ConcurrentHashMap<String, Map<NormalizedRelayUrl, List<Filter>>>()
        val closed: MutableSet<String> = ConcurrentHashMap.newKeySet()

        /** What every relay holds; null while no relay can be reached. */
        @Volatile
        var relays: List<Event>? = emptyList()

        /** Relays that hold something else than [relays]. */
        val heldBy = ConcurrentHashMap<NormalizedRelayUrl, List<Event>>()

        /** Every REQ, per relay, in order: [reqs] keeps only the open ones. */
        val asked: MutableList<Pair<NormalizedRelayUrl, Filter>> = Collections.synchronizedList(mutableListOf())

        override fun subscribe(
            subId: String,
            filters: Map<NormalizedRelayUrl, List<Filter>>,
            listener: SubscriptionListener?,
        ) {
            reqs[subId] = filters
            filters.forEach { (relay, relayFilters) -> relayFilters.forEach { asked.add(relay to it) } }
            if (listener == null) return
            val everyRelay = relays
            // Undispatched: the answer is in the listener's hands before subscribe returns, so a
            // fetch waiting on virtual time (runTest) cannot time out before it arrives.
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                filters.forEach { (relay, relayFilters) ->
                    val held = heldBy[relay] ?: everyRelay
                    if (held == null) {
                        listener.onCannotConnect(relay, "unreachable", relayFilters)
                    } else {
                        held.filter { event -> relayFilters.any { it.match(event) } }.forEach { listener.onEvent(it, false, relay, relayFilters) }
                        listener.onEose(relay, relayFilters)
                    }
                }
            }
        }

        override fun unsubscribe(subId: String) {
            reqs.remove(subId)
            closed.add(subId)
        }

        override fun getReqFiltersOrNull(subId: String) = reqs[subId]

        override fun publish(
            event: Event,
            relayList: Set<NormalizedRelayUrl>,
        ) {
            published.add(event)
        }
    }
}

/**
 * An [Account] as the app builds one, on the global [LocalCache], for the tests that need its real
 * wiring: [client] is where it sends and subscribes, [scope] runs its collectors.
 */
internal fun testAccount(
    settings: AccountSettings,
    signer: NostrSigner,
    client: INostrClient,
    scope: CoroutineScope,
    powQueue: PoWPublishQueue? = null,
) = Account(
    settings = settings,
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
    powQueue = { powQueue },
)

/** The account's flows settle on other dispatchers: wait for [predicate] in real time. */
internal suspend fun <T> Flow<T>.awaitValue(predicate: (T) -> Boolean): T = withContext(Dispatchers.Default) { withTimeout(30_000) { first(predicate) } }
