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
package com.vitorpamplona.amethyst.cli

import com.sun.management.UnixOperatingSystemMXBean
import com.vitorpamplona.amethyst.cli.commands.AccountSync
import com.vitorpamplona.amethyst.cli.commands.NoteSupport
import com.vitorpamplona.amethyst.cli.commands.RawEventSupport
import com.vitorpamplona.amethyst.cli.commands.SignerGateConsent
import com.vitorpamplona.amethyst.cli.stores.AmyMarmotStores
import com.vitorpamplona.amethyst.cli.stores.GroupStateLock
import com.vitorpamplona.amethyst.cli.stores.MarmotStoreMigration
import com.vitorpamplona.amethyst.commons.cashu.CashuWalletReader
import com.vitorpamplona.amethyst.commons.cashu.ops.CashuWalletOps
import com.vitorpamplona.amethyst.commons.cashu.ops.RestoreOutcome
import com.vitorpamplona.amethyst.commons.defaults.Constants
import com.vitorpamplona.amethyst.commons.defaults.DefaultDMRelayList
import com.vitorpamplona.amethyst.commons.defaults.DefaultGlobalRelays
import com.vitorpamplona.amethyst.commons.defaults.DefaultIndexerRelayList
import com.vitorpamplona.amethyst.commons.defaults.DefaultNIP65RelaySet
import com.vitorpamplona.amethyst.commons.defaults.DefaultSearchRelayList
import com.vitorpamplona.amethyst.commons.domain.nip46.FollowSignerRelaysUseCase
import com.vitorpamplona.amethyst.commons.domain.nip46.SIGNER_RELAY_WAIT_MS
import com.vitorpamplona.amethyst.commons.domain.nip46.SignerRelaysAnswer
import com.vitorpamplona.amethyst.commons.domain.nip46.awaitRelay
import com.vitorpamplona.amethyst.commons.graph.AppGraph
import com.vitorpamplona.amethyst.commons.marmot.MarmotPostQuantumSuiteSwitch
import com.vitorpamplona.amethyst.commons.model.AMETHYST_CLIENT_TAG_NAME
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.amethyst.commons.model.SecretKeyGuardSigner
import com.vitorpamplona.amethyst.commons.model.buzz.BuzzHeldAttestations
import com.vitorpamplona.amethyst.commons.model.buzz.BuzzRelayDialect
import com.vitorpamplona.amethyst.commons.model.buzz.withBuzzAttestation
import com.vitorpamplona.amethyst.commons.model.marmot.MarmotCiphersuites
import com.vitorpamplona.amethyst.commons.model.marmot.MarmotKeyPackageUpkeep
import com.vitorpamplona.amethyst.commons.model.marmot.devices.MarmotDevices
import com.vitorpamplona.amethyst.commons.model.marmotGroups.MarmotChatSettings
import com.vitorpamplona.amethyst.commons.model.nip51Lists.indexerRelays.IndexerRelayListDecryptionCache
import com.vitorpamplona.amethyst.commons.model.preferences.BuzzAttestationStore
import com.vitorpamplona.amethyst.commons.relayClient.auth.BackgroundAuths
import com.vitorpamplona.amethyst.commons.relayClient.auth.ScreenAuthAccount
import com.vitorpamplona.amethyst.commons.relayClient.auth.UserAuthChoice
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.NamedUser
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.PetnameInput
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.UnresolvedUser
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.UserInput
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.fetchAllBounded
import com.vitorpamplona.amethyst.commons.relayauth.RelayAuthPolicy
import com.vitorpamplona.amethyst.commons.relays.dialableRelays
import com.vitorpamplona.amethyst.commons.relays.dialableWriteRelays
import com.vitorpamplona.amethyst.commons.service.upload.BlossomClient
import com.vitorpamplona.marmot.RecipientRelayFetcher
import com.vitorpamplona.marmot.client.MarmotManager
import com.vitorpamplona.marmot.client.MarmotSyncPolicy
import com.vitorpamplona.marmot.features.ratchetTreeReference.RatchetTreeSendPolicy
import com.vitorpamplona.quartz.marmot.mip00KeyPackages.KeyPackageEvent
import com.vitorpamplona.quartz.marmot.mip00KeyPackages.KeyPackageRelayListEvent
import com.vitorpamplona.quartz.marmot.mip03GroupMessages.GroupEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.AdaptiveRelayLimiter
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.FetchAllResult
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PageRetryBackoff
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PagedFetchResult
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PublishResult
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAllPagesFromPoolWithHooks
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.publishAndCollectResults
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.publishAndConfirm
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.publishAwaitingOkThroughAuth
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.streamAllPagesFromPoolWithHooks
import com.vitorpamplona.quartz.nip01Core.relay.client.auth.RelayAuthenticator
import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.SubscriptionListener
import com.vitorpamplona.quartz.nip01Core.relay.client.single.newSubId
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.CachingEventDecoder
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.MachineReadablePrefix
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.toHttp
import com.vitorpamplona.quartz.nip01Core.relay.sockets.okhttp.BasicOkHttpWebSocket
import com.vitorpamplona.quartz.nip01Core.relay.sockets.okhttp.SurgeDns
import com.vitorpamplona.quartz.nip01Core.relay.sockets.okhttp.SurgeDnsStore
import com.vitorpamplona.quartz.nip01Core.relay.sockets.okhttp.TcpNoDelaySocketFactory
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip01Core.store.IEventStore
import com.vitorpamplona.quartz.nip01Core.store.verifyAndInsert
import com.vitorpamplona.quartz.nip02FollowList.ContactListEvent
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import com.vitorpamplona.quartz.nip17Dm.settings.DmRelayListEvent
import com.vitorpamplona.quartz.nip19Bech32.entities.NPub
import com.vitorpamplona.quartz.nip34Git.grasp.UserGraspListEvent
import com.vitorpamplona.quartz.nip42RelayAuth.RelayAuthEvent
import com.vitorpamplona.quartz.nip46RemoteSigner.signer.NostrSignerRemote
import com.vitorpamplona.quartz.nip51Lists.relayLists.BlockedRelayListEvent
import com.vitorpamplona.quartz.nip51Lists.relayLists.IndexerRelayListEvent
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import com.vitorpamplona.quartz.nip66RelayMonitor.reachability.RelayObserver
import com.vitorpamplona.quartz.nip66RelayMonitor.reachability.RelayReachabilityStore
import com.vitorpamplona.quartz.nip89AppHandlers.clientTag.NostrSignerWithClientTag
import com.vitorpamplona.quartz.nipB7Blossom.BlossomServersEvent
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import com.vitorpamplona.quartz.utils.runCatchingCancellable
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Dispatcher
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import okhttp3.coroutines.executeAsync
import okio.Path.Companion.toOkioPath
import java.io.File
import java.lang.management.ManagementFactory
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.Volatile

/**
 * Per-invocation wiring. Each CLI run constructs a Context, does its work,
 * and then closes it — no daemon.
 *
 * Responsibilities:
 *  - load identity + relay + run-state from the data-dir,
 *  - wire up a [NostrClient] pointing at those relays,
 *  - wire up the [MarmotManager] pipeline with file-backed stores,
 *  - expose helpers that every command needs (sync, publish-and-confirm,
 *    process-incoming, etc).
 *
 * Closing flushes run-state to disk and disconnects the client.
 *
 * # Source of truth — [store]
 *
 * Every Nostr event Amy observes — whether received from a relay
 * subscription, unwrapped from a NIP-59 gift wrap, or generated locally
 * before publish — is verified (NIP-01 signature + id check via
 * [Event.verify]) and persisted to the shared [IEventStore] under
 * `<data-dir>/shared/` (a SQLite DB by default, or the FS tree when
 * `AMY_STORE=fs` — see [StoreFactory]). Malformed events are dropped
 * before reaching command code.
 *
 * This makes [store] the authoritative cache of everything Amy has ever
 * seen: profile metadata, relay lists, contact lists, gift wraps,
 * group events, etc. Persistence is best-effort — an I/O failure on
 * the store does not break the relay subscription.
 *
 * Reads should prefer the local store via the helpers below
 * ([profileOf], [relaysOf], [contactsOf]) and only fall back to a
 * relay [drain] on cache miss.
 */
class Context(
    val dataDir: DataDir,
    val identity: Identity,
    val state: RunState,
    /**
     * Anonymous read-only run: no account on disk, [identity] is an ephemeral
     * key-less identity (see [Identity.anonymous]). Marmot state is not
     * restored and run-state is not persisted — the run only reads relays and
     * the shared event store. Signing verbs never take this path; they go
     * through [Companion.open], which requires a real account.
     */
    val anonymous: Boolean = false,
) : AutoCloseable {
    // Shared resolver — the SAME SurgeDns the Android app runs (stale-while-revalidate,
    // single-flight, jittered 24-48h positive TTL, 10-min negative TTL), persisted under
    // `<data-dir>/shared/` so repeat crawls start with the whole relay universe pre-resolved:
    // every previously-seen host serves its cached answer instantly and re-verifies in the
    // background instead of paying a blocking getaddrinfo per host.
    private val surgeDns = SurgeDns()
    private val dnsStore =
        SurgeDnsStore(dataDir.dnsCacheFile, surgeDns).also {
            // Best-effort warm start (~25KB read); a corrupt/missing blob just means a cold cache.
            if (!dataDir.storeInMemory) {
                val _ = runCatching { it.load() }
            }
        }

    // Internal (not private) so [CashuContext] can reuse the shared instance
    // for mint HTTP.
    internal val okhttp =
        LocalOnly
            .httpClientBuilder()
            .socketFactory(TcpNoDelaySocketFactory)
            // The crawl opens WebSockets to thousands of relays. Each WS-upgrade
            // handshake is an async call through OkHttp's shared Dispatcher, whose
            // default cap (maxRequests=64) throttles the connection ramp — worse,
            // a dead relay holds a slot for the whole connectTimeout, starving live
            // relays queued behind it. Widen the dispatcher so handshakes fan out,
            // and keep connectTimeout tight-ish so an unreachable relay frees its
            // slot fast. This is orthogonal to REQ concurrency (that runs on
            // already-open sockets, bounded by AdaptiveRelayLimiter), so it can't
            // trip a relay's REQ rate-limit — it only speeds connection setup.
            // Sized against the process FD budget: every pending handshake and
            // every open socket is one file descriptor. 7s
            // (not 5s): a 5s cap struck too many merely-busy relays as connect
            // failures — the crawl treats a connect *timeout* as retryable anyway,
            // but the extra headroom lets slow-but-alive relays finish the handshake.
            .connectTimeout(RelaySockets.connectSecs(7), TimeUnit.SECONDS)
            // DNS dominates a mass connection ramp without help: Dns.SYSTEM blocks a
            // dispatcher thread per lookup, the JVM's own cache lasts ~30s (useless
            // over a 30-minute crawl), a dead domain burns 10-30s of resolver
            // timeouts on EVERY re-dial, and the outbox model mints hundreds of
            // per-user URLs on one host — each a fresh lookup. SurgeDns (shared with
            // the Android app) collapses all of it: single-flight per host,
            // stale-while-revalidate positives, 10-min negative TTL, persisted
            // across runs via [dnsStore]. [LocalOnly.dns] judges the addresses it hands out, so
            // AMY_LOCAL_ONLY covers a persisted answer too, not only a fresh lookup.
            .dns(LocalOnly.dns(surgeDns))
            // Virtual threads: OkHttp runs each websocket's reader loop inside its
            // call, so every open relay socket holds a dispatcher thread for life,
            // and the default executor starts each as a platform thread inside the
            // caller of newWebSocket — a mass dial then serializes behind
            // Thread.start. OkHttp 5 locks with ReentrantLock, so a reader blocked in
            // a socket read unmounts instead of pinning its carrier. Thread dumps:
            // `jcmd <pid> Thread.print` omits virtual threads; use
            // `jcmd <pid> Thread.dump_to_file -format=json <file>`.
            .dispatcher(
                Dispatcher(Executors.newVirtualThreadPerTaskExecutor()).apply {
                    maxRequests = maxParallelHandshakes
                    maxRequestsPerHost = 16
                },
            ).build()

    /**
     * The Blossom client every command uses: it rides [okhttp], so [LocalOnly] covers Blossom
     * uploads and downloads the same way it covers relay sockets.
     */
    private val blossomHttp by lazy { BlossomHttp.client(okhttp) }

    val blossom: BlossomClient by lazy { BlossomClient(blossomHttp) }

    /**
     * [blossom] for the servers someone else's site names: from a public one, nothing leads to this machine
     * or its network (see [BlossomHttp.strangersClient]), except the [named] servers of `--server`.
     */
    fun siteBlossom(named: List<String>): BlossomClient = if (LocalOnly.enabled) blossom else BlossomClient(BlossomHttp.strangersClient(blossomHttp, named.mapNotNullTo(HashSet()) { it.toHttpUrlOrNull()?.host }))

    internal val sockets = RelaySockets.over(okhttp)

    val client: NostrClient =
        RelaySockets.traced(
            NostrClient(
                websocketBuilder = BasicOkHttpWebSocket.Builder { sockets },
                // Skips re-parsing EVENT frames that arrive again via another
                // subscription or relay.
                decoder = CachingEventDecoder(),
            ),
        )

    /** The remote signer sent a page to open, so its answer takes as long as the user does. */
    @Volatile
    private var signerAskedForBrowser = false

    /**
     * The key's own signer, without the app's decorators: a [NostrSignerInternal] over the stored
     * key, or for a NIP-46 bunker account a [NostrSignerRemote] that delegates signing/encryption
     * to the remote signer over [client] (its subscription + connect handshake are driven from
     * [prepare]). Sign with [signer]; this one is for signing someone else's template (amy as a
     * bunker or a NIP-5F signer) and for asking what kind of key the account holds.
     */
    val baseSigner: NostrSigner =
        identity.bunker?.let { b ->
            // It subscribes as it is built, and a relay may ask for a login at once: nothing is dialed
            // before [relayAuth] is there to hear it.
            client.disconnect()
            NostrSignerRemote(
                signer = NostrSignerInternal(identity.clientKeyPair()),
                remotePubkey = b.remotePubkey,
                relays = b.relays.mapNotNull { RelayUrlNormalizer.normalizeOrNull(it) }.toSet(),
                client = client,
                secret = b.connectSecret,
                // Bunker requires web authorization: surface the URL; the request keeps waiting.
                onAuthUrl = { url ->
                    signerAskedForBrowser = true
                    System.err.println("[nip46] authorize this request in a browser, then it will continue:\n  ${printableUrl(url)}")
                },
            ).also {
                // signer.pubKey must be the USER identity, not the ephemeral transport key, so
                // self-encryption/decryption (Concord list, private NIP-51 lists) uses the right peer.
                it.bindUserPubkey(identity.pubKeyHex)
            }
        } ?: identity.browser ?: NostrSignerInternal(identity.keyPair())

    /** The bunker account's remote signer, or null for a local key. */
    val remoteSigner: NostrSignerRemote? get() = baseSigner as? NostrSignerRemote

    /** The account's local signer (it holds the key), or null for a bunker or a read-only account. */
    val localSigner: NostrSignerInternal? get() = (baseSigner as? NostrSignerInternal)?.takeIf { it.keyPair.privKey != null }

    /**
     * The account's signer, as the apps sign: [baseSigner], refusing a text that holds a private key
     * ([SecretKeyGuardSigner]), with the NIP-89 client tag
     * (`["client","Amethyst"]`) while the account's synced client-tag setting is on (`amy settings
     * set client-tag on|off`, or for this machine alone with `--local`). The loaded [account] decides; before it is loaded, the value the last
     * run that loaded it saw ([AmyLocalSettings.clientTagMirror]), else the app's default, on.
     */
    val signer: NostrSigner =
        NostrSignerWithClientTag(
            inner = SecretKeyGuardSigner(baseSigner),
            clientName = AMETHYST_CLIENT_TAG_NAME,
            disabled = { !clientTagEnabled() },
        )

    private val localSettings: AmyLocalSettings? by lazy { if (anonymous) null else AmyLocalSettings(dataDir) }

    private val clientTagMirror: Boolean? get() = localSettings?.clientTagMirror

    /** This machine's own client-tag switch (`settings set client-tag … --local`), over the account's; null follows it. */
    val clientTagLocal: Boolean? get() = localSettings?.clientTagLocal

    private fun clientTagEnabled(): Boolean =
        clientTagLocal ?: accountValue
            ?.settings
            ?.syncedSettings
            ?.security
            ?.addClientTag
            ?.value
            ?: clientTagMirror
            ?: true

    /**
     * Client-wide tally of relay feedback — NOTICE frames, CLOSED reasons
     * (auth-required / rate-limited / restricted / …), and NIP-42 AUTH
     * challenges — so a failed REQ can be explained instead of guessed at.
     * Registered on [client] for the life of this run.
     *
     * Quartz's [RelayObserver], which also measures the connect/read/write
     * round trips behind that feedback and is what a [RelayMonitor] publishes
     * as NIP-66. One listener now answers both questions.
     */
    val relayDiagnostics: RelayObserver = RelayObserver().also { client.addConnectionListener(it) }

    /**
     * Adaptive per-relay concurrent-subscription cap. Starts every relay
     * generous (100) and demotes only the ones that complain about concurrency
     * (100 → 20 → 10), driven straight off the NOTICE/CLOSED frames it observes
     * as a connection listener. [drain]'s `gatePerRelay` path holds a relay's
     * permit for the life of that relay's subscription, so we never exceed the
     * cap the relay itself asked for. Idle for commands that don't opt in.
     */
    val relayLimiter: AdaptiveRelayLimiter =
        AdaptiveRelayLimiter(
            // The starting per-relay concurrent-sub cap dominates whether the crawl
            // floods a popular relay into timing out. Benchmarked: 16 is ~30% faster
            // on a from-scratch GrapeRank crawl than the old 100 (which drowned
            // damus/nos.lol in 100 concurrent giant REQs) at equal completeness, and
            // is still generous for the single-user fetches other amy commands do.
            // AMY_RELAY_SUB_CAP overrides for experiments — the crawl's Phase-B
            // throughput plateaus on hot-relay permit queues, and the 16-vs-100
            // benchmark predates the multithreaded-crawl fix, so the sweet spot may
            // sit higher; relays that complain still get demoted down the ladder.
            startCap = System.getenv("AMY_RELAY_SUB_CAP")?.toIntOrNull()?.coerceIn(1, 100) ?: 16,
        ).also { client.addConnectionListener(it) }

    /**
     * Concord plane stream-key AUTH registry (CORD-01 §4b) — see [ConcordAuth].
     * `amy concord` verbs register their stream secrets via
     * [registerConcordStreamKeys] before draining, and [relayAuth] answers a
     * challenge from one of those relays with one kind-22242 per stream key.
     */
    private val concordAuth = ConcordAuth()

    /** Registers raw 32-byte Concord stream [secrets] to answer NIP-42 challenges from [relays]. */
    fun registerConcordStreamKeys(
        relays: Set<NormalizedRelayUrl>,
        secrets: List<ByteArray>,
    ) = concordAuth.register(relays, secrets)

    /** The AUTH answers of a bunker or a browser extension, where each may be a prompt; null for a local key. See [BunkerRelayAuth]. */
    private val bunkerAuth: BunkerRelayAuth? =
        (remoteSigner ?: identity.browser)?.let { remote ->
            BunkerRelayAuth(timeoutMs = REMOTE_AUTH_TIMEOUT_MS, signerRelays = { remoteSigner?.relays.orEmpty() }) { template -> remote.sign(template) }
                .also { client.addConnectionListener(it) }
        }

    /** Where the graph's nodes and the account run their background work; cancelled by [close]. */
    private val graphScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** The account's AUTHs on the relays its remote signer is reached through. */
    private val backgroundAuths = BackgroundAuths(graphScope, ::resendAuths)

    private fun resendAuths(relay: NormalizedRelayUrl) = relayAuth.reauthenticate(relay)

    /**
     * [remote]'s relay asks for a login: the client key answers at once, or the signer could never be
     * asked anything. It names nobody, so a saved `relay-auth-policy never` does not hold it back. The
     * account's own AUTH follows only where that allows it, and if the relay still refuses something.
     */
    private suspend fun signInToSignerRelay(
        remote: NostrSignerRemote,
        relay: NormalizedRelayUrl,
        template: EventTemplate<RelayAuthEvent>,
    ): List<RelayAuthEvent> {
        val asClient = remote.signer.sign<RelayAuthEvent>(template)
        bunkerAuth?.signedInAsClient(relay, asClient.id)
        if (!authGate.allows(relay)) return listOf(asClient)
        val asAccount = backgroundAuths.signed(identity.pubKeyHex, relay, template) { bunkerAuth?.answer(relay, template, interactive = true)?.firstOrNull() }
        return listOfNotNull(asClient, asAccount)
    }

    /** Which relays asked for a login, for `--pre-auth`: it may start after a relay did. */
    internal val authChallenges = AuthChallenges().also { client.addConnectionListener(it) }

    /**
     * What answers AUTH in a run without an account that was asked to log in (`--auth`, `--pre-auth`): a
     * key of its own, made for this run and used for nothing else.
     */
    private val anonymousAuth: NostrSigner? = if (anonymous && RunOptions.auth == RelayAuthPolicy.ALWAYS) NostrSignerInternal(KeyPair()) else null

    /** Whether this run may tell a relay who it is; asked before every AUTH that no loaded [account] answers. */
    private val authGate =
        RelayAuthGate(
            runPolicy = RunOptions.auth,
            ask = { localSettings?.relayAuthAsk != AmyLocalSettings.DENY },
            saved = {
                accountValue?.let { return@RelayAuthGate savedRelayAuthOf(it) }
                localSettings?.let { local ->
                    // An account from before amy kept the copy: read its saved policy once, and keep it.
                    local.relayAuthMirror ?: AmyPlatformFactories.savedRelayAuth(dataDir, identity)?.also { local.setRelayAuthMirror(it) }
                }
            },
        )

    private suspend fun savedRelayAuthOf(account: Account) = SavedRelayAuth(account.settings.defaultRelayAuthPolicy.value, account.relayAuthPermissions.allDecisions())

    /**
     * Whether an AUTH that names the account may go to [relay]: `--auth` / `--no-auth`, else the
     * account's own NIP-42 settings. For a client of its own (a bulk sync); [client] asks by itself.
     */
    suspend fun mayAuthenticate(relay: NormalizedRelayUrl): Boolean = authGate.allows(relay)

    /** `--pre-auth`: a bunker account signs in when [relays] challenge it, instead of when they first refuse something. */
    fun signOnFirstChallenge(relays: Set<NormalizedRelayUrl>) = relays.forEach { bunkerAuth?.refusedUntilAuth(it) }

    /**
     * NIP-42 responder: answers a relay's AUTH challenge by signing with the
     * account key, where the user's settings allow it ([authGate]), so auth-gated relays serve our reads instead of CLOSing the
     * subscription. Constructing it registers its own listener on [client].
     * A local key signs every challenge. A NIP-46 bunker account goes through
     * [bunkerAuth], which signs only for relays that refused us until we sign
     * in, and at most once per challenge: paid inboxes such as inbox.nostr.wine
     * serve only the account that AUTHs, but each bunker signature is a round
     * trip and maybe a prompt. Any Concord stream keys registered via
     * [registerConcordStreamKeys] for the challenging relay are signed alongside
     * the account AUTH; they name no user, so only `--no-auth` holds them back.
     */
    private val relayAuth: RelayAuthenticator =
        RelayAuthenticator(
            client = client,
            signWithAllLoggedInUsers = signAll@{ relay, template, interactive ->
                if (RunOptions.auth == RelayAuthPolicy.NEVER) return@signAll emptyList()
                // Once a verb loaded the account, the graph's AuthCoordinator answers for it, through
                // the account's RelayAuthPermissionLedger (its policy, per-relay overrides, grants).
                val remote = remoteSigner?.takeIf { relay in it.relays }
                val accountAuth =
                    when {
                        accountValue != null -> emptyList()
                        remote != null -> signInToSignerRelay(remote, relay, template)
                        !authGate.allows(relay) -> emptyList()
                        else -> withHeldAttestation(relay, template).let { own -> bunkerAuth?.answer(relay, own, interactive) ?: runCatching { listOf((anonymousAuth ?: signer).sign(own)) }.getOrElse { emptyList() } }
                    }
                accountAuth + concordAuth.signAuths(relay, template)
            },
        )

    /** This account's owner attestation (`buzz attest hold`), read once from where the app keeps it. */
    @Volatile
    private var heldAttestation: BuzzHeldAttestations? = null

    /** [template] as the account's own AUTH to a Buzz workspace carries it: with the attestation it holds, if any. */
    private suspend fun withHeldAttestation(
        relay: NormalizedRelayUrl,
        template: EventTemplate<RelayAuthEvent>,
    ): EventTemplate<RelayAuthEvent> {
        if (anonymous || !BuzzRelayDialect.isBuzz(relay)) return template
        val held =
            heldAttestation ?: BuzzHeldAttestations(identity.pubKeyHex).also { held ->
                BuzzAttestationStore.load(AmyPlatformFactories.sharedSettings(dataDir), identity.pubKeyHex)?.let(held::put)
                heldAttestation = held
            }
        return template.withBuzzAttestation(relay, held::authTag)
    }

    init {
        if (!client.isActive()) client.connect()
    }

    // ---------------------------------------------------------------- the app graph

    private val graphLazy = lazy { AppGraph(AmyPlatformFactories(this, graphScope)) }

    /**
     * The service graph the apps run (`commons/.../graph/AppGraph`), over this run's [client]:
     * the cache's shell, the relay listeners, the accounts cache and the session manager. Built
     * on first use, by [account]: a verb that never needs the account pays nothing for it.
     */
    val graph: AppGraph by graphLazy

    private val accountLock = Mutex()

    /** Answers the account's NIP-46 consent dialogs while `amy bunker` runs ([SignerGateConsent]); declines otherwise. */
    val nip46Consent = SignerGateConsent()

    @Volatile
    private var accountValue: Account? = null

    /** The account, if a verb already loaded it with [account]; null otherwise. */
    val loadedAccount: Account? get() = accountValue

    /**
     * The real [Account] the apps run, for this identity: its settings (saved under `app/`), its
     * signer wrapped as the apps wrap it (the NIP-89 client tag, by the account's setting), its
     * relay-list states over the events the store holds, and its NIP-42 ledger, which answers
     * relays from then on ([relayAuth] steps aside). Built once per run; the first call costs the
     * graph and the account (see `cli/plans/2026-12-22-amy-real-account.md`).
     *
     * Prefer it over the [Context] helpers in new verbs: `ctx.account().outboxRelays.current()`,
     * `account.<x>RelayList.saveRelayList(...)`, `account.settings`. Fails for an anonymous run.
     */
    suspend fun account(): Account {
        accountValue?.let { return it }
        return accountLock.withLock { accountValue ?: buildAccount().also { accountValue = it } }
    }

    /** The account's own settings, read without loading the account when nothing else needs it. */
    private suspend fun savedSettings(): AccountSettings? = loadedAccount?.settings ?: (graph.platform as AmyPlatformFactories).sessionStore.loadAccountConfigFromEncryptedStorage(identity.npub)

    /** The relays on this machine or network that keep a copy: a setting, not an event. */
    suspend fun localRelays(): List<NormalizedRelayUrl> =
        savedSettings()
            ?.localRelayServers
            ?.value
            .orEmpty()
            .mapNotNull(RelayUrlNormalizer::normalizeOrNull)
            .distinct()

    /** The account's GRASP servers (kind 10317), as `GraspRelayListState` reads them; empty without a list. */
    suspend fun graspRelays(): List<NormalizedRelayUrl> = (latestReplaceable(identity.pubKeyHex, UserGraspListEvent.KIND) as? UserGraspListEvent ?: savedSettings()?.backupGraspList)?.graspsNorm()?.distinct().orEmpty()

    private suspend fun buildAccount(): Account {
        check(!anonymous) { "this command needs an account: run `amy login` or `amy create` first" }
        val platform = graph.platform as AmyPlatformFactories
        val sessionStore = platform.sessionStore
        val settings =
            sessionStore.loadAccountConfigFromEncryptedStorage(identity.npub)
                ?: sessionStore.setDefaultAccount(AccountSettings(keyPair = identity.keyPair()))
        // amy is a bunker only while `amy bunker` runs, which turns it on: never on a load, so an
        // interrupted bunker run does not leave every later verb answering NIP-46 clients.
        settings.changeNip46SignerEnabled(false)

        // The account's own lists, from the store, before the account reads them: its relay-list
        // states then start from the user's lists instead of the defaults. Only the kinds its
        // states read, and verified already: the store checked each event when it took it.
        store
            .query<Event>(Filter(authors = listOf(identity.pubKeyHex), kinds = AccountSync.ACCOUNT_STATE_KINDS))
            .forEach { event -> graph.cache.justConsume(event, null, true) }

        // Marmot state amy kept unencrypted in `marmot/` moves into the account's stores first, once.
        MarmotStoreMigration
            .migrateIfNeeded(dataDir, File(dataDir.appDir, "accounts/${identity.pubKeyHex}"), platform.marmotEncryption)
            ?.let { backup -> System.err.println("[marmot] moved this account's Marmot state into the app's encrypted stores; the old files are in $backup") }

        // The base signer: the accounts cache wraps it for the client tag, as for the apps.
        val account = graph.accountsCache.loadAccount(baseSigner, settings)
        account.marmotManager?.let { configureMarmot(it) }
        graph.authCoordinator.runPolicy = RunOptions.auth
        graph.authCoordinator.subscribe(ScreenAuthAccount(account))
        answerAuthPrompts(account)

        // The relay-list states map on IO; wait (briefly) until the outbox shows what was just read.
        withTimeoutOrNull(ACCOUNT_SETTLE_TIMEOUT_MS) {
            account.outboxRelays.flow.first { it == account.outboxRelays.current() }
        }
        // The blocked relays decrypt on IO too, and every dial and publish asks them ([blockedRelays]):
        // wait until the state shows the stored list, or a verb could dial a relay the user blocked.
        // A bunker answers over the network, so it gets longer; past that [blockedRelays] still
        // adds what the stored list says without asking the signer.
        withTimeoutOrNull(if (remoteSigner != null) REMOTE_BLOCKED_LIST_TIMEOUT_MS else ACCOUNT_SETTLE_TIMEOUT_MS) {
            val blocked = account.blockedRelayList
            val stored = blocked.normalizeBlockedRelayListWithBackup(blocked.blockedListNote)
            blocked.flow.first { it == stored }
        }
        return account
    }

    /**
     * Answers the relay-auth questions the ledger cannot settle on its own (a CUSTOM policy's
     * uncovered cases): amy has no dialog, so `amy settings set relay-auth-ask allow|deny` decides,
     * for this run only (allow, the default, is how amy always answered).
     */
    private fun answerAuthPrompts(account: Account) {
        val choice = if (AmyLocalSettings(dataDir).relayAuthAsk == AmyLocalSettings.DENY) UserAuthChoice.DISMISS else UserAuthChoice.ALLOW_ONCE
        graphScope.launch {
            graph.authCoordinator.promptBus.prompts.collect { prompt ->
                if (prompt.askingAccount == account.pubKey && !prompt.isResolved) prompt.respond(choice)
            }
        }
    }

    private val namecoin by lazy { AmyNamecoin(dataDir, okhttp, graphScope) }

    /**
     * NIP-05 resolver for turning `alice@damus.io`-style identifiers into pubkeys.
     * Uses the same OkHttp instance as the WebSocket client so we share connection
     * pools and TLS sessions.
     */
    val nip05Client: com.vitorpamplona.quartz.nip05DnsIdentifiers.Nip05Client =
        com.vitorpamplona.quartz.nip05DnsIdentifiers.Nip05Client(
            fetcher =
                com.vitorpamplona.quartz.nip05DnsIdentifiers
                    .OkHttpNip05Fetcher(okHttpClient = { _ -> okhttp }),
            // `.bit` addresses resolve on the Namecoin blockchain, as in the apps, not over HTTP.
            namecoinResolverBuilder = { namecoin.resolver() },
        )

    /**
     * Fetches [relay]'s NIP-11 relay-information document (over the same OkHttp instance), or null if
     * it serves none / the request fails. Used to read the relay's `self` pubkey — NIP-29's authority
     * for group metadata — so `relaygroup` reads can verify a 39000 was actually signed by the relay.
     */
    suspend fun relayInfo(relay: NormalizedRelayUrl): Nip11RelayInformation? =
        withContext(Dispatchers.IO) {
            runCatchingCancellable {
                val request =
                    Request
                        .Builder()
                        .url(relay.toHttp())
                        .header("Accept", "application/nostr+json")
                        .build()
                okhttp.newCall(request).executeAsync().use { resp ->
                    resp.body.string().let { Nip11RelayInformation.fromJson(it) }
                }
            }.getOrNull()
        }

    /**
     * Shared Nostr event store for this run, opened via [StoreFactory]
     * (SQLite by default, or the FS tree when `AMY_STORE=fs`). Lazy so
     * commands that don't touch persistent event state pay zero open cost
     * (no DB file / `.lock`, no seed allocation). Closed by [close] when
     * this Context shuts down.
     */
    private val storeDelegate: Lazy<IEventStore> = lazy { StoreFactory.open(dataDir) }
    val store: IEventStore by storeDelegate

    /** What this account heard lately in chats no relay stores. */
    val heardChats: HeardChatStore by lazy { HeardChatStore(dataDir) }

    /** What the gift wraps to this account hold, opened once each. */
    val openedWraps: OpenedWraps by lazy { OpenedWraps.of(dataDir, identity, signer) }

    /**
     * Shared relay-reachability cache (NIP-66 kind:30166 records in [store]), signed by
     * the machine's dedicated monitor key — derived from the operator master, NOT the
     * account (see [OperatorKeys.monitorKey]). The crawler and the WoT updater read its
     * dead set to skip proven-dead relays and write their findings back, so liveness
     * knowledge is shared across procedures and runs instead of rediscovered each time.
     * Lazy so a run that never touches relays doesn't materialize the operator master.
     */
    val reachability: RelayReachabilityStore by lazy {
        RelayReachabilityStore(
            store = store,
            signer = NostrSignerInternal(dataDir.operatorKeys().monitorKey()),
        )
    }

    /** Set by a verb that races its group Commit in an interop test ([CommitBarrier]); null otherwise. */
    @Volatile
    var commitBarrier: File? = null

    /**
     * The account's [MarmotManager] (`ctx.account().marmotManager`), the one the apps run, on the
     * apps' encrypted stores ([AmyMarmotStores]). The first use loads the account and waits until
     * its Marmot state is restored; a run that never touches Marmot pays nothing for it.
     */
    val marmot: MarmotManager
        get() = marmotAccount().marmotManager ?: error("this account has no Marmot")

    /**
     * The loaded account, loading it and restoring its Marmot state on first use. amy's account
     * restores Marmot only when asked ([AmyPlatformFactories.eagerAccountBackgroundWork]), so a
     * verb that never touches Marmot does not pay for it.
     *
     * Not `suspend`, on purpose: some 200 call sites in the Marmot verbs read `ctx.marmot` as a
     * property, many of them inside non-suspending lambdas. The blocking happens once per run, on
     * the first read; every later read returns at once.
     */
    private fun marmotAccount(): Account {
        loadedAccount?.takeIf { it.marmotRestored.isCompleted }?.let { return it }
        check(!anonymous) { "Marmot needs an account: run `amy login` or `amy create` first" }
        // The verbs read `ctx.marmot` as a property; the account loads on IO threads meanwhile.
        // Under the lock from the first read of the state to [close] (or [releaseMarmot]).
        return runBlocking(Dispatchers.IO) {
            marmotLock.acquire()
            account().also { it.awaitMarmotRestored() }
        }
    }

    /** Keeps other amy processes out of this account's Marmot state while this one holds it. */
    val marmotLock: GroupStateLock by lazy { AmyMarmotStores.lockFor(dataDir, File(dataDir.appDir, "accounts/${identity.pubKeyHex}")) }

    /**
     * Writes the Marmot state and lets other amy commands in, between two passes of a verb that
     * keeps running ([MarmotPasses][com.vitorpamplona.amethyst.cli.commands.MarmotPasses]). The next pass starts with [marmotLock]'s `resume`.
     */
    suspend fun releaseMarmot() {
        if (marmotLock.isStale) return marmotLock.release()
        loadedAccount?.flushMarmotReceivedState()
        dataDir.saveRunState(state)
        marmotLock.release()
    }

    /** The settings amy's Marmot runs with beyond the account's own: its env vars and one-shot runs. */
    private fun configureMarmot(manager: MarmotManager) {
        // A run per command keeps no timer: a leaf whose post-quantum key changed (kind 478, a lost
        // seed) is refreshed in the run that sees it, not after the app's random 0 to 15 minutes.
        manager.pqKeyChangeRefreshWindowSecs = 0
        // Classical groups it founds stay on {0x8009}, as MDK 0.24's app founds them while push v1
        // lives (`NewGroupPqSelection.DEFAULT`); `AMY_MARMOT_NEW_GROUP_PQ=require` founds them on
        // {0x8011} when every invitee carries it, `keep-v2` pins today's default (interop tests use all three).
        when (System.getenv("AMY_MARMOT_NEW_GROUP_PQ")) {
            "keep-v2" -> manager.newGroupPqSelection = MarmotManager.NewGroupPqSelection.KEEP_V2
            "require" -> manager.newGroupPqSelection = MarmotManager.NewGroupPqSelection.REQUIRE_PQ_WHEN_ALL_CARRY
        }
        // Ratchet trees by reference (`AMY_MARMOT_TREE_REFERENCE`); `off` also stops advertising it.
        val mode = TreeReferenceMode.fromEnv()
        manager.ratchetTreeSendPolicy = mode.policy
        if (mode == TreeReferenceMode.OFF) manager.ratchetTreeBlobs = null
    }

    /**
     * `AMY_MARMOT_TREE_REFERENCE`: how this run sends a Welcome's ratchet tree
     * (`features/ratchet-tree-reference.md`). `large` (the default, as the app) sends it as a Blossom
     * blob only when the inline Welcome would be too long, `always` whenever every invitee can join
     * that way (what interop tests use), `inline` never; `off` also stops advertising that this
     * device joins from one.
     */
    enum class TreeReferenceMode(
        val policy: RatchetTreeSendPolicy,
    ) {
        LARGE(RatchetTreeSendPolicy.WHEN_LARGE),
        ALWAYS(RatchetTreeSendPolicy.WHEN_SUPPORTED),
        INLINE(RatchetTreeSendPolicy.INLINE),
        OFF(RatchetTreeSendPolicy.INLINE),
        ;

        companion object {
            const val ENV = "AMY_MARMOT_TREE_REFERENCE"

            fun fromEnv(): TreeReferenceMode = parse(System.getenv(ENV))

            fun parse(value: String?): TreeReferenceMode =
                when (value?.trim()?.lowercase()) {
                    "always" -> ALWAYS
                    "inline" -> INLINE
                    "off", "never" -> OFF
                    else -> LARGE
                }
        }
    }

    /** Whether this account's device-group switch is on (`amy marmot devices enable`). */
    val deviceGroupsEnabled: Boolean get() = !anonymous && dataDir.deviceGroupSwitchFile.exists()

    /** The account's post-quantum suite setting: the app's own marker file, in amy's Marmot directory. */
    val postQuantumSwitch: MarmotPostQuantumSuiteSwitch get() = MarmotPostQuantumSuiteSwitch(dataDir.marmotDir.toOkioPath())

    /** Marmot device groups (`amy marmot devices`): the account's, or null while the switch is off. */
    val marmotDevices: MarmotDevices?
        get() = if (deviceGroupsEnabled) marmotAccount().marmotDevices else null

    /** This account's Blossom servers (its kind 10063), from its outbox relays, in its order. */
    suspend fun accountBlossomServers(timeoutMs: Long = 4_000): List<String> = blossomServersOf(identity.pubKeyHex, outboxRelays(), timeoutMs)

    /** The Blossom servers [pubKey] lists in its kind 10063, looked for on [relays], in its order. */
    suspend fun blossomServersOf(
        pubKey: HexKey,
        relays: Set<NormalizedRelayUrl>,
        timeoutMs: Long = 4_000,
    ): List<String> {
        val filter = Filter(kinds = listOf(BlossomServersEvent.KIND), authors = listOf(pubKey), limit = 1)
        drain(relays.associateWith { listOf(filter) }, timeoutMs)
        return (latestReplaceable(pubKey, BlossomServersEvent.KIND) as? BlossomServersEvent)?.servers().orEmpty()
    }

    /** Pin, mute and archive of this account's Marmot chats (`amy marmot devices chats|pin|mute|archive`). */
    val marmotChatSettings: MarmotChatSettings get() = marmotAccount().marmotChatSettings

    // ------------------------------------------------------------------
    // Cashu (NIP-60 / NIP-61) — shared wallet code from commons
    // ------------------------------------------------------------------

    /**
     * Cashu wiring (seed warming, snapshot projection, NUT-09 restore) —
     * see [CashuContext]. Lazy so a run that never touches the wallet pays
     * nothing. The `cashuOps` / `cashuSnapshot` / `cashuSeed` / `cashuRestore`
     * members below forward to it, keeping the command surface unchanged.
     */
    val cashu: CashuContext by lazy { CashuContext(this) }

    /**
     * cordn wiring (coordinator registry, MLS groups, key packages) — see
     * [CordnContext]. Lazy for the same reason: a run that never says `cordn`
     * opens no ContextVM transport and writes no blob key.
     */
    private val cordnDelegate = lazy { CordnContext(this) }
    val cordn: CordnContext by cordnDelegate

    /** See [CashuContext.ops]. */
    fun cashuOps(): CashuWalletOps = cashu.ops()

    /** See [CashuContext.snapshot]. */
    suspend fun cashuSnapshot(): CashuWalletReader.WalletSnapshot = cashu.snapshot()

    /** See [CashuContext.seed]. */
    suspend fun cashuSeed(): ByteArray? = cashu.seed()

    /** See [CashuContext.restore]. */
    suspend fun cashuRestore(mintUrl: String): RestoreOutcome? = cashu.restore(mintUrl)

    private val prepareLock = Mutex()

    @Volatile private var prepared = false

    /**
     * Hydrate MarmotManager from disk (groups + KeyPackage bundles) and
     * connect to relays. Safe to call multiple times — subsequent calls are
     * no-ops.
     */
    suspend fun prepare() {
        if (!prepared) prepareLock.withLock { if (!prepared) connect() }
    }

    private suspend fun connect() {
        // Marmot is the account's: restored when a verb first reads `marmot` (see [marmotAccount]).
        client.connect()
        // A bunker account must open its NIP-46 response subscription and run
        // the connect handshake before any signing/encryption call.
        remoteSigner?.let {
            it.openSubscription()
            it.awaitRelay(SIGNER_RELAY_WAIT_MS)
            try {
                connectTo(it)
            } catch (e: SignerExceptions.ManuallyUnauthorizedException) {
                throw RemoteSignerException("${e.message}. The signer knows this client as ${it.signer.pubKey}: authorize that key there, or log in again", it.signer.pubKey)
            }
            askToSwitchRelays(it)
        }
        prepared = true
    }

    /** `connect`, given up after [REMOTE_CONNECT_TIMEOUT_MS] unless the signer sent the user to a page. */
    private suspend fun connectTo(remote: NostrSignerRemote) {
        val answered =
            coroutineScope {
                val connecting = async { remote.connect() }
                val inTime = withTimeoutOrNull(REMOTE_CONNECT_TIMEOUT_MS) { connecting.join() } != null
                if (inTime || signerAskedForBrowser) {
                    connecting.await()
                    true
                } else {
                    connecting.cancel()
                    false
                }
            }
        if (answered) return
        val on = remote.relays.joinToString { it.url }
        throw RemoteSignerException("the remote signer did not answer in ${REMOTE_CONNECT_TIMEOUT_MS / 1000}s on $on. Is it running? It knows this client as ${remote.signer.pubKey}", remote.signer.pubKey)
    }

    /**
     * NIP-46 asks clients to send `switch_relays` once connected, so a signer that moved can say so.
     * amy runs once per command, so it asks at most once a [SWITCH_RELAYS_INTERVAL_SECONDS] and
     * waits [SWITCH_RELAYS_TIMEOUT_MS]: a signer from before the method may never answer it. A
     * refusal or no answer changes nothing; a new relay list is saved for the next run once the
     * signer answered there.
     */
    private suspend fun askToSwitchRelays(remote: NostrSignerRemote) {
        val bunker = identity.bunker ?: return
        // A one-off key's address is the user's to keep, and says where the signer is.
        if (dataDir.isOneOff) return
        val now = TimeUtils.now()
        val checkedAt = bunker.relaysCheckedAt
        if (checkedAt != null && now - checkedAt < SWITCH_RELAYS_INTERVAL_SECONDS) return

        val relays =
            when (val answer = FollowSignerRelaysUseCase.execute(remote, SWITCH_RELAYS_TIMEOUT_MS, SWITCH_RELAYS_TIMEOUT_MS)) {
                SignerRelaysAnswer.Stayed -> {
                    remote.relays
                }

                is SignerRelaysAnswer.Moved -> {
                    System.err.println("[nip46] remote signer moved to ${answer.relays.joinToString { it.url }}")
                    answer.relays
                }

                is SignerRelaysAnswer.Unreachable -> {
                    System.err.println(
                        "[nip46] warning: the remote signer says it moved to ${answer.relays.joinToString { it.url }}, but does not answer there. " +
                            "Staying on ${remote.relays.joinToString { it.url }}",
                    )
                    remote.relays
                }
            }
        dataDir.updateBunkerRelays(relays.map { it.url }, now)
    }

    /**
     * Per-account alias map, read once per invocation. Alias lookups only
     * apply to short name-shaped inputs: an npub/nprofile/NIP-05/64-hex input
     * always resolves as itself, so an alias can never silently shadow a real
     * identifier (`amy dm send bob@damus.io …` reaches the actual NIP-05 owner
     * even if a local account happens to carry that name).
     */
    private val aliases by lazy { Aliases.load(dataDir) }

    private fun aliasFor(input: String): String? {
        if (!Aliases.isValidName(input)) return null
        return aliases[input]
    }

    /**
     * The person [input] names: an alias (per-account `aliases.json`), an npub, nprofile or 64 hex,
     * a `name@domain` or a bare domain, with the relays that came with the name, or a NIP-02
     * petname path (`~/erin/david`, [PetnameInput]), whose npub is said on stderr. Aliases are checked
     * first: they are local, unambiguous names the user chose (`amy dm send bob "hi"`). Anything
     * else must be the name and nothing more ([UserInput]), or it throws an
     * [IllegalArgumentException], which the top level answers with `bad_args`. An nsec is refused:
     * whom to pay, follow or write to is public, and a private key has no place on a command line.
     */
    suspend fun requireUser(input: String): NamedUser {
        val named = aliasFor(input) ?: input
        if (!PetnameInput.looksLikePath(named)) return UserInput.resolve(named, nip05Client)
        UserInput.refusal(named)?.let { throw UnresolvedUser(it) }
        val path =
            PetnameInput.parseOrNull(named)
                ?: throw UnresolvedUser("not a petname path: ${UserInput.shown(named)} (like '~/erin/david', '~npub1…/erin' or '~name@domain/erin'; names are letters, digits and _)")
        // Quoting is easy to forget, and what a path means changes with the follow lists: show whom it named.
        val pubKey =
            withTimeoutOrNull(PETNAME_TIMEOUT_MS) {
                prepare()
                val access = NoteSupport.access(this@Context)
                PetnameInput.walk(
                    path = path,
                    reader = identity.pubKeyHex.takeUnless { anonymous },
                    followListOf = { key, refresh -> PetnameInput.followList(access, key, refresh, PETNAME_HOP_MS) },
                    resolveNip05 = { UserInput.resolve(it, nip05Client).pubKey },
                )
            } ?: throw UnresolvedUser("${path.encode()} took over ${PETNAME_TIMEOUT_MS / 1000} seconds to follow")
        System.err.println("${path.encode()} is ${NPub.create(pubKey)}")
        return NamedUser(pubKey)
    }

    /** The key of [requireUser], for a caller that has no use for the relays the name came with. */
    suspend fun requireUserHex(input: String): HexKey = requireUser(input).pubKey

    /**
     * Outbox / NIP-65 write relays for this account. Read from the
     * local kind:10002 (after `amy create` or `amy relay publish-lists`
     * has written one); falls back to [DefaultNIP65RelaySet] when no
     * advertised list exists yet.
     *
     * Returns *write*-marked URLs only — the semantic is "where I
     * publish from", which mirrors `User.outboxRelays()` in the
     * Android app.
     */
    suspend fun outboxRelays(): Set<NormalizedRelayUrl> {
        val nip65 =
            relaysOf(identity.pubKeyHex)?.allWriteRelaysNorm()?.takeIf { it.isNotEmpty() }?.toSet()
                ?: return fallbackRelays(DefaultNIP65RelaySet)
        // With the account loaded, the apps' outbox: NIP-65 write plus the private-storage (10013),
        // local and broadcast relays (AccountOutboxRelayState).
        return loadedAccount?.outboxRelays?.current()?.plus(nip65) ?: nip65
    }

    /**
     * NIP-65 *write* relays only, with no fallback: where a NIP-FA key list and NIP-FB tasks are
     * read and written (their Editing names the user's write relays and nothing else). Empty when
     * the account has advertised none.
     */
    suspend fun nip65WriteRelays(): Set<NormalizedRelayUrl> = relaysOf(identity.pubKeyHex)?.allWriteRelaysNorm()?.toSet().orEmpty()

    /**
     * [nip65WriteRelays], after looking for this account's own kind:10002 through
     * [bootstrapRelays] when none is stored here: on a fresh machine "no list" and "not
     * fetched yet" look the same, and a NIP-FA or NIP-FB edit must read the user's real write
     * relays. Only the list is looked for there; the edit itself never uses those relays.
     */
    suspend fun ownWriteRelays(): Set<NormalizedRelayUrl> {
        val me = identity.pubKeyHex
        if (relaysOf(me) == null) {
            val filter = Filter(authors = listOf(me), kinds = listOf(AdvertisedRelayListEvent.KIND), limit = 1)
            drain(bootstrapRelays().associateWith { listOf(filter) })
        }
        return nip65WriteRelays()
    }

    /**
     * Asks [bootstrapRelays] and [indexRelays] for this account's kind:10002 even when one is
     * stored, for a caller that must not act on a stale list; the newest copy is then what
     * [relaysOf] returns. False when no relay answered, so "could not check" never reads as the
     * stored copy. `AMY_BOOTSTRAP_RELAYS` replaces the whole set, as in [bootstrapRelays].
     */
    suspend fun refreshOwnRelayList(): Boolean {
        val filter = Filter(authors = listOf(identity.pubKeyHex), kinds = listOf(AdvertisedRelayListEvent.KIND), limit = 1)
        val lookup = bootstrapOverride() ?: (bootstrapRelays() + indexRelays())
        return drainResult(lookup.associateWith { listOf(filter) }).anyRelayServed
    }

    /**
     * NIP-65 *read* (inbox) relays for this account — "where others reach me".
     * Mirrors the Android app's NIP-65 inbox set (the `notificationRelays`
     * flow). Used as the default `relay` tags advertised in a kind:10019
     * nutzap-info event. Falls back to [outboxRelays] when no read relays are
     * marked.
     */
    suspend fun nip65ReadRelays(): Set<NormalizedRelayUrl> =
        relaysOf(identity.pubKeyHex)?.allReadRelaysNorm()?.takeIf { it.isNotEmpty() }?.toSet()
            ?: outboxRelays()

    /**
     * DM inbox relays (NIP-17 kind:10050) for this account. Falls back
     * to [DefaultDMRelayList] when no kind:10050 has been seen.
     */
    suspend fun inboxRelays(): Set<NormalizedRelayUrl> =
        dmInboxOf(identity.pubKeyHex)?.allRelays()?.takeIf { it.isNotEmpty() }?.toSet()
            ?: fallbackRelays(DefaultDMRelayList.toSet())

    /**
     * Our own KeyPackage relay list (MIP-00 kind:10051). Falls back to
     * [outboxRelays] when no kind:10051 has been seen — the same fallback the
     * Android app uses for KeyPackage discovery.
     *
     * `allRelays()`: this is a list we published ourselves, so every entry
     * counts. Someone else's list is read through `dialableRelays()`
     * (commons `relays/OthersRelays.kt`), which drops their local relays.
     * Reading our own filtered made a deliberately configured local relay look
     * like no configuration at all, and the publisher then fell back to a
     * default relay set the operator never chose — sending a KeyPackage
     * somewhere they did not pick.
     */
    suspend fun keyPackageRelays(): Set<NormalizedRelayUrl> =
        keyPackageRelaysOf(identity.pubKeyHex)?.allRelays()?.takeIf { it.isNotEmpty() }?.toSet()
            ?: outboxRelays()

    /**
     * Where this account publishes its kind:30443 KeyPackages: the loaded account's choice
     * (`AccountMarmotActions.keyPackageRelayChoice`, the app's): its NIP-65 write set, the other
     * outbox relays the user picked (private storage, local, broadcast), its kind:10051, and with
     * no kind:10002 amy's defaults ([fallbackRelays]) where the app uses its own.
     */
    suspend fun keyPackagePublishRelays(): Set<NormalizedRelayUrl> {
        val account = account()
        AccountSync.awaitRoutingLists(this, account, everywhere = false)
        return account.marmot.keyPackageRelayChoice(fallbackRelays(Constants.eventFinderRelays)).relays
    }

    /**
     * [relays], a set the loaded account's own routing answered, without the stock relays that
     * stand in for a list this account never published: `AMY_BOOTSTRAP_RELAYS` replaces those, as
     * [fallbackRelays] does for amy's own reads. Unchanged when it is not set. A stock relay the
     * user's own lists name stays.
     */
    suspend fun withoutStockRelays(relays: Set<NormalizedRelayUrl>): Set<NormalizedRelayUrl> {
        val override = bootstrapOverride() ?: return relays
        return replaceStockRelays(relays, declaredRelays(), override)
    }

    /** The relays this account's own published lists name, no default among them. */
    private suspend fun declaredRelays(): Set<NormalizedRelayUrl> {
        val me = identity.pubKeyHex
        return buildSet {
            relaysOf(me)?.relaysNorm()?.let { addAll(it) }
            dmInboxOf(me)?.allRelays()?.let { addAll(it) }
            keyPackageRelaysOf(me)?.allRelays()?.let { addAll(it) }
            loadedAccount?.let {
                addAll(it.privateStorageRelayList.flow.value)
                addAll(it.broadcastRelayList.flow.value)
                addAll(it.localRelayList.flow.value)
            }
        }
    }

    /** Union of all three buckets. */
    suspend fun anyRelays(): Set<NormalizedRelayUrl> = outboxRelays() + inboxRelays() + keyPackageRelays()

    /**
     * Index relays: where profiles (kind 0), follow lists (kind 3) and relay lists are looked up.
     * The account's kind 10086, as the apps read it (public and private entries; an empty list is
     * the user saying "none" and is kept), or the apps' [DefaultIndexerRelayList] when there is
     * none. `amy relay indexer add|remove` edits that list. `AMY_BOOTSTRAP_RELAYS` replaces the
     * default, as everywhere amy falls back to a public set.
     */
    suspend fun indexRelays(): Set<NormalizedRelayUrl> {
        loadedAccount?.let { account ->
            account.indexerRelayList.getIndexerRelayList()?.let { return account.indexerRelayList.decryptionCache.relays(it) }
        }
        val list = latestReplaceable(identity.pubKeyHex, IndexerRelayListEvent.KIND) as? IndexerRelayListEvent
        return list?.let { IndexerRelayListDecryptionCache(signer).relays(it) } ?: fallbackRelays(DefaultIndexerRelayList)
    }

    /**
     * Where [author]'s events are found: our outbox, plus for someone else their NIP-65 outbox
     * and the index relays. Ours stays in for them too: their list may name only relays amy
     * drops from other people's lists (loopback, private ranges).
     */
    suspend fun readRelaysOf(author: HexKey): Set<NormalizedRelayUrl> =
        if (author == identity.pubKeyHex) {
            outboxRelays()
        } else {
            outboxRelays() + relaysOf(author)?.dialableWriteRelays().orEmpty() + indexRelays()
        }

    /**
     * Seed relays for "look up someone we know nothing about" queries —
     * fetching another user's kind:10002 / 10050 / 10051 / 30443 before we
     * can deliver something to them.
     *
     * Strategy: union our own configured relays with Amethyst's hard-coded
     * defaults (DefaultNIP65RelaySet + DefaultDMRelayList). The defaults are
     * what every fresh Amethyst account publishes to first, so they're the
     * most reliable place to find a stranger's replaceable events even when
     * we and they have completely disjoint relay configurations. Our own
     * relays include the NIP-65 read set: replies and mentions of us land
     * there, so a bare event id someone hands us is often only there.
     */
    suspend fun bootstrapRelays(): Set<NormalizedRelayUrl> {
        // `AMY_BOOTSTRAP_RELAYS=wss://a,wss://b` replaces the whole seed set: an offline harness
        // (or an air-gapped setup) never reaches the public defaults through it.
        bootstrapOverride()?.let { return it }
        return buildSet {
            addAll(anyRelays())
            addAll(nip65ReadRelays())
            addAll(DefaultNIP65RelaySet)
            addAll(DefaultDMRelayList)
        }
    }

    /**
     * The relays of [relays] this run may dial: under AMY_LOCAL_ONLY a refused one would only fail,
     * and the pool would wait out its timeout. Every relay funnel here (publish, the drains, the page
     * walks, request/response, the Marmot publisher) filters through it.
     */
    suspend fun dialable(relays: Collection<NormalizedRelayUrl>): Set<NormalizedRelayUrl> {
        val blocked = blockedRelays()
        return LocalOnly.dialable(if (blocked.isEmpty()) relays else relays.filterNot { it in blocked })
    }

    /** [filters] keyed only by the relays [dialable] keeps. */
    suspend fun <V> dialable(filters: Map<NormalizedRelayUrl, V>): Map<NormalizedRelayUrl, V> {
        if (!LocalOnly.enabled && blockedRelays().isEmpty()) return filters
        val keep = dialable(filters.keys)
        return filters.filterKeys { it in keep }
    }

    /**
     * The stored kind 10006's relays as [storedBlockedRelays] last read them, tagged with the
     * [blockedGeneration] they were read at. Kept in memory: every dial and publish asks
     * [blockedRelays] (each wrap of a DM fan-out does), and the list only changes when this run
     * stores a newer one, which [verifyAndStore] marks by bumping [blockedGeneration].
     */
    @Volatile
    private var storedBlocked: Pair<Long, Set<NormalizedRelayUrl>>? = null
    private val blockedGeneration = AtomicLong()
    private val storedBlockedLock = Mutex()

    /**
     * The relays the account blocked (kind 10006), which no funnel dials, as the apps'
     * BlockedRelayFilteringClient does: the loaded account's list, together with the stored one
     * ([storedBlockedRelays]), so a list the account state has not decrypted yet, or one a drain
     * stored later in this run, still counts.
     */
    suspend fun blockedRelays(): Set<NormalizedRelayUrl> {
        val stored = storedBlockedRelays()
        val loaded = loadedAccount?.blockedRelayList?.flow?.value ?: return stored
        return if (stored.isEmpty()) loaded else loaded + stored
    }

    /**
     * The newest kind 10006 the store holds, read once and again only after this run stored a newer
     * one: its private entries too when the key is local (a bunker would be asked on every run, so
     * a bunker account counts only the public ones here; its loaded account decrypts the rest).
     */
    private suspend fun storedBlockedRelays(): Set<NormalizedRelayUrl> {
        if (anonymous) return emptySet()
        storedBlocked?.let { (generation, relays) -> if (generation == blockedGeneration.get()) return relays }
        return storedBlockedLock.withLock {
            val generation = blockedGeneration.get()
            storedBlocked?.let { (cached, relays) -> if (cached == generation) return@withLock relays }
            // Tagged with the generation read before the query: a list stored meanwhile bumps it,
            // so this read counts as stale and the next call reads again.
            readStoredBlockedRelays().also { storedBlocked = generation to it }
        }
    }

    private suspend fun readStoredBlockedRelays(): Set<NormalizedRelayUrl> {
        val list = latestReplaceable(identity.pubKeyHex, BlockedRelayListEvent.KIND) as? BlockedRelayListEvent ?: return emptySet()
        return when {
            localSigner != null -> runCatchingCancellable { list.relays(signer) }.getOrElse { list.publicRelays() }
            else -> list.publicRelays()
        }.toSet()
    }

    /**
     * Publish an event to the given relays and wait for OK confirmations.
     *
     * Returns the set of relays that ACK'd `true`. Does not throw on rejection —
     * callers inspect the map and decide.
     */
    suspend fun publish(
        event: Event,
        relayList: Set<NormalizedRelayUrl>,
        timeoutSecs: Long = 15,
        /** False for an event that must not count until a relay took it: the caller stores it then. */
        store: Boolean = true,
    ): Map<NormalizedRelayUrl, PublishResult> {
        // Persist locally before broadcasting. The store is the source of
        // truth — even if every relay rejects, we want our own outbound
        // event in the local cache.
        if (store) verifyAndStore(event)
        // A blocked relay, or under AMY_LOCAL_ONLY a refused one, is answered here without dialing
        // it: the user said never to, or the socket would only fail and the pool wait out its timeout.
        val allowed = dialable(relayList)
        val blocked = blockedRelays()
        val refusedResults =
            (relayList - allowed).associateWith { relay ->
                if (relay in blocked) PublishResult(false, "blocked: in your blocked relay list (kind 10006)") else PublishResult(false, "${LocalOnly.ENV}: not on this machine or its private network")
            }
        if (allowed.isEmpty()) return refusedResults

        // NIP-42 write path: an auth-required relay refuses the FIRST publish `auth-required:`, and the
        // pool sends the event again once our AUTH lands. That re-send's OK is the relay's real answer
        // (a Buzz DM command's carries the channel it made); publishing again ourselves only gets
        // `duplicate:`. [publishAwaitingOkThroughAuth] keeps one OK listener open across the AUTH and
        // warms it up with a `pendingOnAuthRequired` read, the same code the app runs. A relay that
        // refuses our AUTH `blocked:` (a banned key) answers with that at once.
        return publishThroughAuth(event, allowed, timeoutSecs) + refusedResults
    }

    /**
     * [publish] for events that don't depend on each other, each with its relays, all at once: one
     * after another, a relay that never answers was waited for once per event. Answers in [sends]' order.
     */
    suspend fun publishAll(sends: List<Pair<Event, Set<NormalizedRelayUrl>>>): List<Map<NormalizedRelayUrl, PublishResult>> = coroutineScope { sends.map { (event, relays) -> async { publish(event, relays) } }.awaitAll() }

    /** What this run learned about relays that don't answer; a client's failed dials cost it the full wait only once. */
    private val quietRelays = QuietRelays()

    /**
     * The sending half of [publish], for relays already checked against [dialable] and an event that isn't
     * stored. Those that were quiet before get a short wait, beside the others.
     */
    suspend fun publishThroughAuth(
        event: Event,
        relays: Set<NormalizedRelayUrl>,
        timeoutSecs: Long = 15,
    ): Map<NormalizedRelayUrl, PublishResult> {
        suspend fun send(
            to: Set<NormalizedRelayUrl>,
            secs: Long,
        ) = client.publishAwaitingOkThroughAuth(event, to, secs) { needAuth ->
            val warmFilter = listOf(Filter(kinds = listOf(event.kind), limit = 1))
            drain(needAuth.associateWith { warmFilter }, idleTimeoutMs = if (bunkerAuth != null) REMOTE_AUTH_TIMEOUT_MS else 8_000, pendingOnAuthRequired = true)
        }

        val split = quietRelays.split(relays, timeoutSecs * 1000)
        if (split.quiet.isEmpty()) return send(relays, timeoutSecs).also { quietRelays.learn(it, timeoutSecs * 1000) }
        return coroutineScope {
            val full = async { if (split.full.isEmpty()) emptyMap() else send(split.full, timeoutSecs).also { quietRelays.learn(it, timeoutSecs * 1000) } }
            val quick = client.publishAndCollectResults(event, split.quiet, QuietRelays.SHORT_PUBLISH_SECS, transportRetries = 0)
            quietRelays.afterShortWait(quick)
            // One that asks for AUTH is back: it gets the whole exchange.
            val back = quick.filterValues { MachineReadablePrefix.parse(it.message) == MachineReadablePrefix.AUTH_REQUIRED }.keys
            quick + (if (back.isEmpty()) emptyMap() else send(back, timeoutSecs)) + full.await()
        }
    }

    /**
     * Subscribe to the given filters across the given relays, drain all events
     * until either every relay has sent EOSE or the line has been silent for
     * the timeout (an idle window — progress resets it), and
     * return them. Used for one-shot catch-up queries — not live subscriptions.
     * Thin adapter over commons' [fetchAllBounded]: an event nobody asked that relay for is
     * dropped, a relay that delivered its filters' limits is done, and the whole takes at most ten
     * times [idleTimeoutMs]. Every event left is verified + persisted via [verifyAndStore] before
     * it is surfaced.
     *
     * Returns the events only. Use [drainResult] when the per-relay outcome matters:
     * it carries `FetchAllResult.dead` (relays that reported they could not be
     * connected to, so callers can prune them from future routing instead of paying
     * the full [idleTimeoutMs] on them again — slow-but-connected relays and 429s are
     * deliberately absent) and `FetchAllResult.anyRelayServed`.
     *
     * With [pendingOnAuthRequired], a relay that refuses the REQ with an
     * `auth-required` CLOSED is kept pending rather than treated as terminal: the
     * NIP-42 responder answers the challenge and the client re-fires this same
     * subscription (`syncFilters`), so the post-auth events are collected instead of
     * returning empty. On by default, as in quartz: a relay.nostr.build REQ (`auth-required:
     * authenticate with AUTH before subscribing`) otherwise came back empty in ~4 s even with
     * an account to answer the challenge, while a challenge nobody can answer still ends in
     * the short AUTH grace. Needed too for Concord planes, whose kind-1059 wraps are served
     * only to a connection authenticated as the derived stream key.
     */
    suspend fun drain(
        filters: Map<NormalizedRelayUrl, List<Filter>>,
        idleTimeoutMs: Long = 8_000,
        pendingOnAuthRequired: Boolean = true,
    ): List<Pair<NormalizedRelayUrl, Event>> = drainResult(filters, idleTimeoutMs, pendingOnAuthRequired).events

    /**
     * [drain] keeping the whole [FetchAllResult] rather than just its events, for the
     * callers that must tell "a relay answered and had nothing" from "nobody answered"
     * — see [FetchAllResult.anyRelayServed]. Reach for this before a read-merge-write
     * on a replaceable event.
     *
     * This is also where a stall diagnostic belongs, should one be wanted again: the
     * result names every relay that never answered ([FetchAllResult.stalled]) and why
     * each of the rest stopped ([FetchAllResult.doneReasons]). The previous
     * `diagnoseSlow` flag printed exactly that to stderr but no caller ever set it, so
     * it only ever ran as dead code.
     *
     * [onEvent] hears each valid event as it arrives, one at a time and once per relay that sent it.
     */
    suspend fun drainResult(
        filters: Map<NormalizedRelayUrl, List<Filter>>,
        idleTimeoutMs: Long = 8_000,
        pendingOnAuthRequired: Boolean = true,
        unverified: UnverifiedEvents? = null,
        onEvent: ((relay: NormalizedRelayUrl, event: Event) -> Unit)? = null,
    ): FetchAllResult {
        val allowed = dialable(filters)
        val accepted = ConcurrentHashMap<HexKey, Event>()
        // The groups below are asked side by side, and [onEvent] hears one event at a time.
        val telling = Mutex()

        suspend fun accept(
            relay: NormalizedRelayUrl,
            event: Event,
        ): Boolean {
            // Most events come from several relays: a copy equal to one already verified is taken as it is.
            val known = accepted[event.id]
            val valid =
                when {
                    unverified != null -> unverified.accept(event)
                    known != null && known.hasSameContentAs(event) -> true
                    else -> verifyAndStore(event).also { if (it) accepted[event.id] = event }
                }
            if (valid && onEvent != null) telling.withLock { onEvent(relay, event) }
            return valid
        }

        suspend fun fetch(
            relays: Set<NormalizedRelayUrl>,
            windowMs: Long,
        ) = client.fetchAllBounded(
            filters = if (relays.size == allowed.size) allowed else allowed.filterKeys { it in relays },
            idleTimeoutMs = windowMs,
            pendingOnAuthRequired = pendingOnAuthRequired,
            onEvent = ::accept,
        )

        val split = quietRelays.split(allowed.keys, idleTimeoutMs)
        if (split.quiet.isEmpty()) return fetch(allowed.keys, idleTimeoutMs).also { quietRelays.learn(it, idleTimeoutMs) }
        // On their own: an unreachable relay's failed dials would restart the others' idle window.
        return coroutineScope {
            val full = async { if (split.full.isEmpty()) null else fetch(split.full, idleTimeoutMs).also { quietRelays.learn(it, idleTimeoutMs) } }
            val short =
                listOf(split.silent, split.unreachable)
                    .filter { it.isNotEmpty() }
                    .map { relays -> async { quietRelays.afterShortWait(fetch(relays, QuietRelays.SHORT_WAIT_MS)) } }
            QuietRelays.merge(listOfNotNull(full.await()) + short.awaitAll())
        }
    }

    /**
     * Like [drain], but paginates every relay to completion via
     * [fetchAllPagesFromPoolWithHooks] instead of stopping at the first EOSE — so a
     * query larger than a relay's per-`REQ` cap (strfry's `limit`, ~500) is fully
     * retrieved instead of silently truncated. Each relay is walked on its own
     * `until` cursor, up to [maxConcurrentRelays] at once, and every event funnels
     * through [verifyAndStore]; the result is tagged by the relay that first
     * delivered it. Unlike [drain], it IS deduped across relays: the same
     * widely-mirrored event arrives once per relay, and the repeats are dropped by
     * the accessory's `SeenIds` filter BEFORE the expensive verify+store — an id is
     * marked seen only after it verifies, so a forged copy (valid id, bad signature)
     * delivered first can't suppress the genuine one from another relay.
     *
     * Bound the work with the filters' `limit`: each relay pages until it reaches
     * the limit, so an unbounded filter pages that relay's entire matching history.
     * A `search` filter is fetched as a single relevance-ranked page (see
     * [com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAllPages]).
     * [onRelayResult] receives each relay's [PagedFetchResult], including the reason a
     * relay refused the walk. A non-null [resumeBackoff] asks a walk its connection ended
     * again from where it got to (quartz's `fetchAllPagesResuming`), telling [onRelayResume].
     */
    suspend fun drainAllPages(
        filters: Map<NormalizedRelayUrl, List<Filter>>,
        idleTimeoutMs: Long = 30_000,
        maxConcurrentRelays: Int = 8,
        onRelayResult: ((relay: NormalizedRelayUrl, result: PagedFetchResult) -> Unit)? = null,
        resumeBackoff: PageRetryBackoff? = null,
        onRelayResume: ((relay: NormalizedRelayUrl, attempt: Int, last: PagedFetchResult) -> Unit)? = null,
        unverified: UnverifiedEvents? = null,
    ): List<Pair<NormalizedRelayUrl, Event>> =
        client.fetchAllPagesFromPoolWithHooks(
            filters = dialable(filters),
            idleTimeoutMs = idleTimeoutMs,
            maxConcurrentRelays = maxConcurrentRelays,
            onRelayResult = onRelayResult,
            resumeBackoff = resumeBackoff,
            onRelayResume = onRelayResume,
        ) { _, event -> unverified?.accept(event) ?: verifyAndStore(event) }

    /**
     * [drainAllPages] for a walk too large to hold: the same paging, verify+store and
     * cross-relay dedup, but each accepted event is handed to [onEvent] as it arrives and
     * then dropped — only the dedup set's ids stay in memory. Events come in arrival order
     * (several relays page at once, so their events interleave), not sorted. A slow [onEvent]
     * holds the walks back. Returns how many were accepted. [cache] false verifies without
     * storing, for an export too large for the local store; [unverified] lets every event
     * through, forged ones included, and stores none.
     */
    suspend fun streamAllPages(
        filters: Map<NormalizedRelayUrl, List<Filter>>,
        idleTimeoutMs: Long = 30_000,
        maxConcurrentRelays: Int = 8,
        onRelayResult: ((relay: NormalizedRelayUrl, result: PagedFetchResult) -> Unit)? = null,
        cache: Boolean = true,
        resumeBackoff: PageRetryBackoff? = null,
        onRelayResume: ((relay: NormalizedRelayUrl, attempt: Int, last: PagedFetchResult) -> Unit)? = null,
        unverified: UnverifiedEvents? = null,
        onEvent: (relay: NormalizedRelayUrl, event: Event) -> Unit,
    ): Int =
        client.streamAllPagesFromPoolWithHooks(
            filters = dialable(filters),
            idleTimeoutMs = idleTimeoutMs,
            maxConcurrentRelays = maxConcurrentRelays,
            onRelayResult = onRelayResult,
            resumeBackoff = resumeBackoff,
            onRelayResume = onRelayResume,
        ) { relay, event -> (unverified?.accept(event) ?: if (cache) verifyAndStore(event) else event.verify()).also { if (it) onEvent(relay, event) } }

    /**
     * Publish [request] to [relays], then wait for the FIRST signed event matching [responseFilter]
     * — a live reply that arrives after our own EOSE, which [drain] would miss (it returns at
     * EOSE). The match is checked here, not left to the relay. Verifies and stores the reply. Returns it, or null on timeout; always tears the
     * subscription down. Used for request/response round-trips (e.g. a CLINK offer invoice).
     */
    suspend fun requestResponse(
        request: Event,
        relays: Set<NormalizedRelayUrl>,
        responseFilter: Filter,
        timeoutMs: Long = 15_000,
    ): Event? = (requestOutcome(request, relays, responseFilter, timeoutMs) as? RequestOutcome.Reply)?.event

    /**
     * [requestResponse] that tells "never sent" apart from "no reply in time": only the second
     * may still have been acted on (an NWC payment), so only it must be reported as unconfirmed.
     */
    suspend fun requestOutcome(
        request: Event,
        relays: Set<NormalizedRelayUrl>,
        responseFilter: Filter,
        timeoutMs: Long = 15_000,
    ): RequestOutcome {
        val reachable = dialable(relays)
        if (reachable.isEmpty()) return RequestOutcome.NotSent(emptyMap())
        val reply = CompletableDeferred<Event>()
        val listening = reachable.associateWith { CompletableDeferred<Unit>() }
        val subId = newSubId()
        val filters = reachable.associateWith { listOf(responseFilter) }
        val listener =
            object : SubscriptionListener {
                override suspend fun onEvent(
                    event: Event,
                    isLive: Boolean,
                    relay: NormalizedRelayUrl,
                    forFilters: List<Filter>?,
                ) {
                    // A relay can send anything: only a signed event the filter asks for (the
                    // service's key, our request's id) may answer, or a third party could hand
                    // us its invoice. Checked before completing, so a forgery can't end the wait.
                    if (reply.isCompleted || !responseFilter.match(event) || !event.verify()) return
                    reply.complete(event)
                }

                override fun onEose(
                    relay: NormalizedRelayUrl,
                    forFilters: List<Filter>?,
                ) = settled(relay)

                override fun onClosed(
                    message: String,
                    relay: NormalizedRelayUrl,
                    forFilters: List<Filter>?,
                ) = settled(relay)

                override fun onCannotConnect(
                    relay: NormalizedRelayUrl,
                    message: String,
                    forFilters: List<Filter>?,
                ) = settled(relay)

                private fun settled(relay: NormalizedRelayUrl) {
                    listening[relay]?.complete(Unit)
                }
            }
        client.subscribe(subId, filters, listener)
        return try {
            // Published while a connection is still opening, the client sends the request twice: with
            // what it replays on connecting, and again right after. A wallet pays the first copy and
            // answers the second "already paid", and whichever answer lands first is the one we
            // report. Once the relay has answered our subscription, the request goes out once.
            // Each relay waits for its own answer only: a dead one holds up neither the others nor a reply.
            RequestOutcome.exchange(reachable, reply, timeoutMs, ::verifyAndStore) { relay ->
                withTimeoutOrNull(minOf(timeoutMs, LISTENING_TIMEOUT_MS)) { listening.getValue(relay).await() }
                publish(request, setOf(relay))
            }
        } finally {
            client.unsubscribe(subId)
        }
    }

    /** Whether [other] is this event in every field, so that this one's verification holds for it too. */
    private fun Event.hasSameContentAs(other: Event) = this === other || (id == other.id && sig == other.sig && pubKey == other.pubKey && createdAt == other.createdAt && kind == other.kind && content == other.content && tags.contentDeepEquals(other.tags))

    /**
     * Verify [event]'s NIP-01 id+signature and, if valid, persist it to [store].
     * Returns `true` when the event was accepted (and therefore should be surfaced
     * to callers). Persistence failures (I/O errors, full disk) are logged but do
     * not propagate; a UNIQUE-constraint rejection is normal and swallowed quietly.
     *
     * Every event-arrival path in the CLI funnels through this so that [store] is
     * the authoritative cache of what Amy has seen. Delegates to the shared quartz
     * [verifyAndInsert] sink so the CLI and the GrapeRank crawler apply the exact
     * same verify-then-store policy.
     */
    suspend fun verifyAndStore(event: Event): Boolean =
        store.verifyAndInsert(event).also { stored ->
            // A newer own blocked-relay list: [blockedRelays] reads it before the next dial.
            if (stored && event.kind == BlockedRelayListEvent.KIND && event.pubKey == identity.pubKeyHex) blockedGeneration.incrementAndGet()
            // The loaded account reads its lists from the cache: the next edit in this run builds on this one.
            if (stored && accountValue != null && event.pubKey == identity.pubKeyHex) graph.cache.justConsumeMyOwnEvent(event)
        }

    // ------------------------------------------------------------------
    // Cache-first reads from [store]
    // ------------------------------------------------------------------

    /**
     * Latest known kind:0 metadata for [pubKey], read from the local
     * store. Returns null if Amy has never observed a profile for
     * this user. Callers that need a network fetch on miss should fall
     * back to [drain] explicitly — this helper never hits the network.
     */
    suspend fun profileOf(pubKey: HexKey): MetadataEvent? =
        store
            .query<Event>(
                Filter(authors = listOf(pubKey), kinds = listOf(MetadataEvent.KIND), limit = 1),
            ).firstOrNull() as? MetadataEvent

    /**
     * Latest known kind:10002 advertised relay list (NIP-65) for
     * [pubKey]. `null` when Amy has never seen one.
     */
    suspend fun relaysOf(pubKey: HexKey): AdvertisedRelayListEvent? =
        store
            .query<Event>(
                Filter(authors = listOf(pubKey), kinds = listOf(AdvertisedRelayListEvent.KIND), limit = 1),
            ).firstOrNull() as? AdvertisedRelayListEvent

    /**
     * Latest known kind:3 contact list (NIP-02) for [pubKey], or
     * `null` if Amy has never observed one. Useful for follow-graph
     * lookups without re-hitting relays.
     */
    suspend fun contactsOf(pubKey: HexKey): ContactListEvent? =
        store
            .query<Event>(
                Filter(authors = listOf(pubKey), kinds = listOf(ContactListEvent.KIND), limit = 1),
            ).firstOrNull() as? ContactListEvent

    /**
     * Latest known kind:10050 chat-message (NIP-17 DM) inbox relay list
     * for [pubKey], or `null` if Amy has never observed one. Used by
     * `dm send` to resolve where to deliver a wrap.
     */
    suspend fun dmInboxOf(pubKey: HexKey): DmRelayListEvent? =
        store
            .query<Event>(
                Filter(authors = listOf(pubKey), kinds = listOf(DmRelayListEvent.KIND), limit = 1),
            ).firstOrNull() as? DmRelayListEvent

    /**
     * Latest known kind:10051 KeyPackage relay list (MIP-00) for
     * [pubKey], or `null` if Amy has never observed one. Used by
     * `marmot key-package check` and `marmot await key-package` to
     * locate where the recipient publishes their KeyPackages.
     */
    suspend fun keyPackageRelaysOf(pubKey: HexKey): KeyPackageRelayListEvent? =
        store
            .query<Event>(
                Filter(authors = listOf(pubKey), kinds = listOf(KeyPackageRelayListEvent.KIND), limit = 1),
            ).firstOrNull() as? KeyPackageRelayListEvent

    /**
     * Latest known replaceable event of [kind] authored by [pubKey] in the
     * local store, or `null`. Generic sibling of [relaysOf] / [dmInboxOf] /
     * [keyPackageRelaysOf] used by the relay-settings commands to load any of
     * the NIP-51 relay lists (blocked / search / proxy / indexer / …) without
     * a dedicated typed helper for each kind.
     */
    suspend fun latestReplaceable(
        pubKey: HexKey,
        kind: Int,
    ): Event? =
        store
            .query<Event>(Filter(authors = listOf(pubKey), kinds = listOf(kind), limit = 1))
            .firstOrNull()

    /**
     * The `created_at` for the next version of this account's replaceable [kind]: now, or a second
     * after the version stored, whichever is later. Two edits in one second (a script running
     * `relay add`, then `relay dm remove`) would otherwise sign two versions with one timestamp,
     * and NIP-01 keeps the one with the lower id, as often the older list as the newer.
     */
    suspend fun nextReplaceableCreatedAt(kind: Int): Long = maxOf(TimeUtils.now(), (latestReplaceable(identity.pubKeyHex, kind)?.createdAt ?: 0) + 1)

    /**
     * Assemble a [RecipientRelayFetcher.Lists] from the local store —
     * the same shape callers get from [RecipientRelayFetcher.fetchRelayLists]
     * after a network drain, but no network round-trip. Returns `null`
     * only when the cache has *no* relay-list events at all for
     * [pubKey] (none of kind 10050 / 10051 / 10002), so callers can
     * trivially fall back to the network fetcher with `?:`.
     *
     * Stale-data caveat: replaceable events are immutable per snapshot
     * — if the recipient has rotated their inbox since we last saw them,
     * we'll still hand back the old list. Commands that care can drain
     * (which re-populates the cache) or expose a `--refresh` flag.
     */
    suspend fun cachedRelayListsOf(pubKey: HexKey): RecipientRelayFetcher.Lists? {
        val dm = dmInboxOf(pubKey)
        val kp = keyPackageRelaysOf(pubKey)
        val nip65 = relaysOf(pubKey)
        if (dm == null && kp == null && nip65 == null) return null
        // Someone else's lists: only the relays we may dial. A recipient whose DM inbox is all
        // local relays reads as withheld rather than as having no list.
        val dmInbox = dm?.dialableRelays().orEmpty()
        return RecipientRelayFetcher.Lists(
            dmInbox = dmInbox,
            keyPackage = kp?.dialableRelays().orEmpty(),
            nip65 = nip65,
            dmInboxWithheld = dmInbox.isEmpty() && dm?.allRelays().orEmpty().isNotEmpty(),
        )
    }

    /** Where the policy's drain leaves the kind:445s of the catch-up in progress. */
    @Volatile
    private var drainedGroupEvents: MutableList<GroupEvent>? = null

    /**
     * marmot-kmp's one-shot Marmot catch-up ([MarmotSyncPolicy]: gift-wrap 2-day lookback,
     * per-group `since` filters, Welcomes first, MIP-00 consumed-KeyPackage rotation), wired to
     * the CLI's pieces: [drain] for the one-shot subscription, [RunState] for the persisted
     * cursors, and [publish] for the rotation replacements. Lazy so an anonymous run never
     * materialises [marmot].
     *
     * The policy opens only the gift wraps. The kind:445s its drain fetched go to the account's
     * `GroupEventHandler`, the handler the app's live subscription feeds, as one catch-up batch
     * ([syncIncoming]): applied once, oldest first, convergence settled and staged departures
     * committed before the run ends, cursors moved by the policy's rules. The app runs no such
     * batch; its handler applies each event as LocalCache files it. The relay choice of what
     * follows a join is shared: a consumed KeyPackage's replacement goes to
     * [keyPackagePublishRelays], the app's `keyPackageRelayChoice`. A Welcome that fails for a
     * reason that can pass is retried by the app with backoff; here, by the next run, whose
     * lookback fetches it again.
     */
    private val marmotSyncPolicy: MarmotSyncPolicy by lazy {
        MarmotSyncPolicy(
            marmot = marmot,
            userPubKey = identity.pubKeyHex,
            cursors =
                object : MarmotSyncPolicy.Cursors {
                    override var giftWrapSince: Long?
                        // The policy takes it from the wraps' own dates: one dated ahead would hide every later Welcome.
                        get() = state.giftWrapSince?.takeIf { it <= TimeUtils.now() }
                        set(value) {
                            state.giftWrapSince = value?.coerceAtMost(TimeUtils.now())
                        }

                    override fun groupSince(groupId: HexKey): Long? = state.groupSince[groupId]

                    override fun setGroupSince(
                        groupId: HexKey,
                        value: Long,
                    ) {
                        state.groupSince[groupId] = value
                    }
                },
            relays =
                object : MarmotSyncPolicy.Relays {
                    override suspend fun inboxRelays() = this@Context.inboxRelays()

                    override suspend fun outboxRelays() = this@Context.outboxRelays()

                    // Only the rotation reads this (unioned with the outbox): the app's KeyPackage relays.
                    override suspend fun keyPackageRelays() = this@Context.keyPackagePublishRelays()

                    override suspend fun anyRelays() = this@Context.anyRelays()

                    override fun groupRelays(nostrGroupId: HexKey) = marmotGroupRelays(nostrGroupId)
                },
            // kind:445s go to the account's handler instead ([syncIncoming]); the policy keeps the
            // Welcomes, the filters, the gift-wrap cursor and the KeyPackage rotation.
            drain = { filters, timeoutMs ->
                val (groupEvents, rest) = drain(filters, timeoutMs).partition { it.second is GroupEvent }
                drainedGroupEvents?.addAll(groupEvents.map { it.second as GroupEvent })
                rest
            },
            publish = { event, relayList ->
                if (!deferKeyPackage(event, relayList)) publish(event, relayList)
            },
            log = { System.err.println("[cli] $it") },
            publishAndConfirm = { event, relayList ->
                !deferKeyPackage(event, relayList) && publish(event, relayList).values.any { it.accepted }
            },
        )
    }

    /**
     * KeyPackages the sync's rotation made while the device group's own events were still held
     * back by the catch-up ([syncIncoming]): an announcement committed then would be staged on an
     * epoch the device group has moved past. [publishDeferredKeyPackages] sends them once it caught up.
     */
    private val deferredKeyPackages = ArrayList<Pair<KeyPackageEvent, Set<NormalizedRelayUrl>>>()

    /** Whether [event] is a KeyPackage that waits for the device group ([deferredKeyPackages]). */
    private fun deferKeyPackage(
        event: Event,
        relays: Set<NormalizedRelayUrl>,
    ): Boolean {
        if (event !is KeyPackageEvent || !deviceGroupsEnabled) return false
        deferredKeyPackages.add(event to relays)
        System.err.println("[cli] rotated KeyPackage ${event.id.take(8)} waits for the device group to catch up before it is announced")
        return true
    }

    /** Whether this run started the device group for a KeyPackage ([publishKeyPackage]). */
    private var deviceGroupStartedForKeyPackages = false

    /**
     * Publishes [event], a KeyPackage of this device, to [relays] through the device group's gate,
     * the app's path ([MarmotKeyPackageUpkeep.publishThroughGate]). With device groups on, the device
     * group starts first (without the start broadcast, which stays the `devices` verbs'): before its
     * start the gate holds everything. Returns the relays' answers, or null when the gate held it
     * back: it is not published, and the caller says so instead of reporting success.
     */
    suspend fun publishKeyPackage(
        event: KeyPackageEvent,
        relays: Set<NormalizedRelayUrl>,
    ): Map<NormalizedRelayUrl, PublishResult>? {
        val devices = marmotDevices
        if (devices != null && !deviceGroupStartedForKeyPackages) {
            devices.start(announce = false)
            deviceGroupStartedForKeyPackages = true
        }
        val ack =
            MarmotKeyPackageUpkeep.publishThroughGate(
                devices,
                event,
                publish = { publish(event, relays) },
                accepted = { answers -> answers.values.any { it.accepted } },
            )
        if (ack == null) {
            System.err.println(
                "[cli] KeyPackage ${event.id.take(8)} (slot ${event.dTag().take(8)}) held back: the device group has not taken its announcement yet",
            )
        }
        return ack
    }

    /** The sync's [deferredKeyPackages], through the gate, now that the device group caught up. */
    private suspend fun publishDeferredKeyPackages() {
        if (deferredKeyPackages.isEmpty()) return
        val pending = deferredKeyPackages.toList()
        deferredKeyPackages.clear()
        for ((event, relays) in pending) {
            val ack = publishKeyPackage(event, relays) ?: continue
            if (ack.values.any { it.accepted }) {
                marmot.confirmKeyPackagePublished(event)
                System.err.println("[cli] rotated KeyPackage → ${event.id.take(8)} on ${relays.size} relay(s)")
            } else {
                System.err.println("[cli] rotated KeyPackage ${event.id.take(8)} was not confirmed by any relay")
            }
        }
    }

    /**
     * Publishes a replacement for every KeyPackage that is stale (an older component set, or another
     * post-quantum key than this device's: after a kind 478 transfer or a lost seed), each through
     * the device group's gate ([publishKeyPackage]).
     */
    suspend fun replaceStaleKeyPackages(): KeyPackageReplacement {
        val relays = keyPackagePublishRelays()
        val published = ArrayList<HexKey>()
        val held = ArrayList<HexKey>()
        for (event in marmot.replaceStaleKeyPackages(relays.toList())) {
            val ack = publishKeyPackage(event, relays)
            if (ack == null) {
                held.add(event.id)
                continue
            }
            if (RawEventSupport.publishGuard(ack, event.id) != null) continue
            marmot.confirmKeyPackagePublished(event)
            published.add(event.id)
        }
        return KeyPackageReplacement(published, held)
    }

    /** [replaceStaleKeyPackages]: the ids a relay took, and those the device group's gate held back. */
    class KeyPackageReplacement(
        val published: List<HexKey>,
        val held: List<HexKey>,
    )

    /**
     * Pull down everything needed to bring local Marmot state current —
     * kind:1059 gift wraps and kind:445 group events — advancing the `since`
     * cursors in [state] and rotating consumed KeyPackages. All policy
     * (lookback windows, cursor advancement rules, MIP-00 rotation) lives in
     * the shared [MarmotSyncPolicy]; see its docs for the reasoning.
     */
    suspend fun syncIncoming(timeoutMs: Long = 8_000) {
        // One path per kind:445: the account's GroupEventHandler, the one the app runs. The drain
        // files every event into LocalCache, whose handler would apply it as it arrives while the
        // policy applied it again; the open catch-up holds the handler's copies back and applies
        // the batch once, oldest first, after the policy has opened the Welcomes.
        val groupEvents = marmotAccount().newNotesPreProcessor.groupEvents
        val drained = mutableListOf<GroupEvent>()
        groupEvents.beginCatchUp()
        drainedGroupEvents = drained
        try {
            marmotSyncPolicy.syncIncoming(timeoutMs)
        } finally {
            drainedGroupEvents = null
            // Even when the sync was cancelled: the held-back kind:445s must still be applied and
            // the gate reopened, or the run ends with them unapplied and the cursors unmerged. A
            // cancelled run is on its way out, so that gets [FINISH_CATCH_UP_ON_CANCEL_MS] and no
            // more: past it the cursors stay where they were and the next run fetches the rest.
            val cancelled = !currentCoroutineContext().isActive
            withContext(NonCancellable) {
                val merged =
                    if (cancelled) {
                        withTimeoutOrNull(FINISH_CATCH_UP_ON_CANCEL_MS) { groupEvents.finishCatchUp(drained) { state.groupSince[it] } }
                    } else {
                        groupEvents.finishCatchUp(drained) { state.groupSince[it] }
                    }
                if (merged != null) {
                    state.groupSince.putAll(merged)
                } else {
                    Log.w("Context") { "cancelled run: applying ${drained.size} held-back group events took over $FINISH_CATCH_UP_ON_CANCEL_MS ms; the next run fetches them again" }
                }
            }
        }
        // What the device group queued while ingesting (hand-offs, small state) leaves before the run ends.
        marmotDevices?.afterIngest()
        // The rotation's KeyPackages, now that the device group caught up: announced, then published.
        publishDeferredKeyPackages()
        // So does what a group ReInit owes: amy runs no upgrade timer, so an offer whose 5-60 s
        // jitter (MDK's) ran out since an earlier run, or a 462/463 no relay took, goes out here.
        // It starts no upgrade: that stays `amy marmot group upgrade`'s.
        runCatchingCancellable { marmot.reInit.sendOwed() }.onFailure { Log.w("Context", "group ReInit messages did not go out", it) }
    }

    /**
     * Resolve a group identifier given on the CLI to the nostr_group_id that
     * amy's [MarmotManager] indexes on.
     *
     * amy internally keys everything off MIP-01's `nostr_group_id`. whitenoise
     * (and every other mdk consumer) keys off the MLS `GroupContext.groupId` —
     * a separate 32-byte random value stamped at group creation. Cross-client
     * scripts therefore wind up juggling both ids, and it's very easy to pass
     * the wrong one to amy. Rather than make every caller translate, we accept
     * either format and resolve here:
     *  1. If the input is an active nostr_group_id, use it unchanged.
     *  2. Otherwise scan active groups for one whose MLS groupId matches.
     *  3. Otherwise return the input unchanged (so the caller still gets a
     *     sensible `not_member` response rather than a silent mismatch).
     */
    fun resolveGroupId(input: HexKey): HexKey {
        if (marmot.isMember(input)) return input
        val normalized = input.lowercase()
        return marmot.activeGroupIds().firstOrNull { nostrId ->
            marmot.mlsGroupIdHex(nostrId)?.lowercase() == normalized
        } ?: input
    }

    /**
     * The group's own relay set, from whichever routing component it carries.
     *
     * Delegates rather than reading `MarmotGroupData` directly: a
     * current-profile group has no `0xF2EE` extension at all, and reading only
     * that one silently returned an empty set for every group the current
     * profile creates.
     */
    fun marmotGroupRelays(nostrGroupId: HexKey): Set<NormalizedRelayUrl> = marmot.groupRelays(nostrGroupId).toSet()

    /** Runs [write] for [close], bounded by [timeoutMs]; a timeout or a failure is logged, never thrown. */
    private fun writeOnClose(
        what: String,
        timeoutMs: Long,
        write: suspend () -> Unit,
    ) {
        try {
            val done = runBlocking { withTimeoutOrNull(timeoutMs) { write() } }
            if (done == null) Log.w("Context") { "could not write $what within $timeoutMs ms: this run's changes to it may be lost" }
        } catch (e: Exception) {
            Log.w("Context", "could not write $what", e)
        }
    }

    /** One step of [close]: a failure is logged and the next step still runs. */
    private inline fun closeStep(
        what: String,
        step: () -> Unit,
    ) {
        try {
            step()
        } catch (e: Exception) {
            Log.w("Context", "while closing, could not $what", e)
        }
    }

    /**
     * Saves what the run changed and lets go of the account, the relay client and the store. Every
     * step is independent: one that fails (a full disk, a read-only account dir) is logged and the
     * rest still run, and nothing is thrown, since the verb has already printed its result and a
     * save failure must not turn that into exit 1. The client and the store close whatever happens.
     */
    override fun close() {
        try {
            // Nothing to persist for an anonymous run (no account dir to write into).
            // A run whose Marmot state another command moved past saved its own cursors before that.
            val stale = !anonymous && marmotLock.isStale
            if (!anonymous && !stale) closeStep("save the run state to ${dataDir.stateFile}") { dataDir.saveRunState(state) }
            // The account's settings are saved after a debounce: write them now, then stop its work.
            accountValue?.let { account ->
                // Marmot's receive ratchets are written after a burst; write them now, before the scope
                // goes. A lost write means re-deriving keys a peer already moved past, so it gets longer.
                if (!stale) writeOnClose("the Marmot receive state", MARMOT_FLUSH_TIMEOUT_MS) { account.flushMarmotReceivedState() }
                writeOnClose("the account settings", ACCOUNT_SETTLE_TIMEOUT_MS) { graph.platform.saveAccountSettings(account.settings) }
                closeStep("save the client-tag setting") {
                    val tag = account.settings.syncedSettings.security.addClientTag.value
                    if (tag != clientTagMirror) AmyLocalSettings(dataDir).set(AmyLocalSettings.CLIENT_TAG_MIRROR, tag.toString())
                }
                writeOnClose("the relay-auth settings", ACCOUNT_SETTLE_TIMEOUT_MS) {
                    val local = AmyLocalSettings(dataDir)
                    val auth = savedRelayAuthOf(account)
                    if (auth != local.relayAuthMirror) local.setRelayAuthMirror(auth)
                }
                closeStep("stop the relay-auth coordinator") { graph.authCoordinator.destroy() }
                closeStep("unload the account") { graph.accountsCache.removeAccount(account.pubKey) }
            }
            closeStep("cancel the background work") { graphScope.cancel() }
            // Persist the DNS cache (shared dir, account-independent) so the next run's
            // connection storm starts with every known host pre-resolved.
            if (!dataDir.storeInMemory) closeStep("save the DNS cache") { dnsStore.save() }
            remoteSigner?.let { closeStep("close the remote signer's subscription") { it.closeSubscription() } }
        } finally {
            if (!anonymous) closeStep("release the Marmot lock") { marmotLock.release() }
            if (cordnDelegate.isInitialized()) closeStep("release the cordn lock") { cordn.release() }
            closeStep("close the relay client") { client.close() }
            // Only close the store if it was actually opened — by-lazy
            // otherwise allocates the lock channel just to release it.
            if (storeDelegate.isInitialized()) closeStep("close the event store") { storeDelegate.value.close() }
        }
    }

    companion object {
        /**
         * The relays [BOOTSTRAP_ENV] names, or null when it is unset or blank. Throws
         * [IllegalArgumentException] (exit 2, `bad_args`) when it is set but names no valid relay:
         * `amy create` would otherwise sign relay lists that list nothing and exit 0.
         */
        fun bootstrapOverride(): Set<NormalizedRelayUrl>? = parseBootstrapOverride(Env[BOOTSTRAP_ENV])

        internal fun parseBootstrapOverride(raw: String?): Set<NormalizedRelayUrl>? {
            if (raw.isNullOrBlank()) return null
            val relays = raw.split(',').mapNotNullTo(LinkedHashSet()) { RelayUrlNormalizer.normalizeOrNull(it.trim()) }
            require(relays.isNotEmpty()) { "$BOOTSTRAP_ENV is set but names no valid relay: $raw" }
            return relays
        }

        /**
         * [defaults] — one of the public relay sets Amethyst ships — unless [BOOTSTRAP_ENV] names the
         * relays to use instead. Every place amy would fall back to a public default set asks this, so
         * an offline harness's accounts stay on its own relays even when nobody advertised a list.
         */
        fun fallbackRelays(defaults: Set<NormalizedRelayUrl>): Set<NormalizedRelayUrl> = bootstrapOverride() ?: defaults

        /** The public relays the apps fall back to for a list an account never published. */
        private val STOCK_RELAYS: Set<NormalizedRelayUrl> =
            DefaultNIP65RelaySet + DefaultDMRelayList + DefaultIndexerRelayList + DefaultSearchRelayList + DefaultGlobalRelays + Constants.eventFinderRelays

        /** [relays] with every stock relay not in [declared] dropped, and [override] in when any was. */
        internal fun replaceStockRelays(
            relays: Set<NormalizedRelayUrl>,
            declared: Set<NormalizedRelayUrl>,
            override: Set<NormalizedRelayUrl>,
        ): Set<NormalizedRelayUrl> {
            val stock = relays.filterTo(HashSet()) { it in STOCK_RELAYS && it !in declared && it !in override }
            return if (stock.isEmpty()) relays else relays - stock + override
        }

        /** How long [account] waits for its relay-list states to settle, and [close] for its settings to save. */
        private const val ACCOUNT_SETTLE_TIMEOUT_MS = 2_000L

        /** How long [account] waits for a bunker to decrypt the blocked relay list. */
        private const val REMOTE_BLOCKED_LIST_TIMEOUT_MS = 10_000L

        /** How long a cancelled [syncIncoming] may spend applying the group events it held back. */
        private const val FINISH_CATCH_UP_ON_CANCEL_MS = 5_000L

        /** How long [close] waits for Marmot's receive state to reach the disk. */
        private const val MARMOT_FLUSH_TIMEOUT_MS = 15_000L

        /** Replaces [bootstrapRelays]' seed set, comma-separated. */
        const val BOOTSTRAP_ENV = "AMY_BOOTSTRAP_RELAYS"

        /** The MLS ciphersuites this run supports, comma-separated ([parseCiphersuites]). */
        const val CIPHERSUITES_ENV = "AMY_MARMOT_CIPHERSUITES"

        /**
         * The suites a run supports: [CIPHERSUITES_ENV]'s [value] when set, else the account's
         * post-quantum setting ([postQuantum], [MarmotCiphersuites.of]).
         */
        fun ciphersuitesFor(
            value: String?,
            postQuantum: Boolean = true,
        ): List<Int> = parseCiphersuites(value) ?: MarmotCiphersuites.of(postQuantum)

        /**
         * The ciphersuite ids of a comma-separated list (`0x0020` or `32`), or null when [value] is
         * blank. An id that is not a number fails, rather than silently running classical only.
         */
        fun parseCiphersuites(value: String?): List<Int>? {
            val items =
                value
                    ?.split(',')
                    ?.map { it.trim() }
                    ?.filter { it.isNotEmpty() }
                    .orEmpty()
            if (items.isEmpty()) return null
            return items.map { item ->
                val id = if (item.startsWith("0x", ignoreCase = true)) item.drop(2).toIntOrNull(16) else item.toIntOrNull()
                requireNotNull(id) { "$CIPHERSUITES_ENV: '$item' is not a ciphersuite id" }
            }
        }

        /** How often a bunker account asks its signer `switch_relays`: once a day. */
        private const val SWITCH_RELAYS_INTERVAL_SECONDS = 24 * 60 * 60L

        /** How long [requestOutcome] waits for a relay to answer its subscription before sending anyway. */
        private const val LISTENING_TIMEOUT_MS = 5_000L

        /** How long that one question may hold up a command. */
        private const val SWITCH_RELAYS_TIMEOUT_MS = 10_000L

        /** How long a remote signer has to answer `connect`. A phone may have to wake up first. */
        private const val REMOTE_CONNECT_TIMEOUT_MS = 45_000L

        /** For a whole petname path: every hop may ask relays for a relay list and a follow list. */
        private const val PETNAME_TIMEOUT_MS = 30_000L
        private const val PETNAME_HOP_MS = 5_000L

        /**
         * How long one AUTH waits on the bunker, long enough for a tap on the phone. A read waits
         * for it within its own idle window (`fetch --timeout`); the publish retry waits this long.
         */
        private const val REMOTE_AUTH_TIMEOUT_MS = 60_000L

        /** FDs reserved for everything that isn't a relay socket (store, jars, pipes, DNS). */
        private const val FD_RESERVE = 256L

        /**
         * The process's max-open-files limit (`ulimit -n`), the hard ceiling on
         * concurrent sockets: every open WebSocket AND every in-flight handshake is
         * one file descriptor, and the JVM cannot raise its own rlimit. Falls back
         * to the conservative 1024 (the common soft default) when the platform bean
         * doesn't expose it.
         */
        val maxFileDescriptors: Long =
            (ManagementFactory.getOperatingSystemMXBean() as? UnixOperatingSystemMXBean)
                ?.maxFileDescriptorCount ?: 1024L

        /**
         * Concurrent WS-upgrade handshakes (OkHttp Dispatcher.maxRequests): a quarter
         * of the FD budget, so pending dials can never crowd out the sockets already
         * held open (warm pool, drains, parked subs). It is not a thread budget: the
         * dispatcher runs on virtual threads, so in-flight calls cost no platform thread.
         */
        val maxParallelHandshakes: Int =
            ((maxFileDescriptors - FD_RESERVE) / 4).coerceIn(64, 1024).toInt()

        /**
         * Default cap for the crawl's mass pre-connect (warm pool): half the FD
         * budget goes to held-open relay sockets, leaving the other half for
         * in-flight handshakes, drain/parked subscriptions and headroom. At the
         * common 1024-FD soft limit this is ~384; `ulimit -n 16384` unlocks the
         * full 4000. Overridable per-run with --preconnect-cap.
         */
        val defaultPreconnectCap: Int =
            ((maxFileDescriptors - FD_RESERVE) / 2).coerceIn(100, 4000).toInt()

        /**
         * Build a Context but require an account with a usable identity —
         * signing verbs can't run without one. Throws [IllegalArgumentException]
         * (→ exit 2) when no account was resolvable, carrying the "which
         * account?" hint from [DataDir.resolveOptional]; throws
         * [NoAccountException] when the account has no identity.
         */
        fun open(dataDir: DataDir): Context {
            require(dataDir.hasAccount) {
                dataDir.noAccountDetail ?: "no account selected; pass --account <name> or run `amy use <name>`"
            }
            val identity =
                dataDir.loadIdentityOrNull()
                    ?: throw NoAccountException(dataDir.accountName)
            return Context(
                dataDir = dataDir,
                identity = identity,
                state = dataDir.loadRunState(),
            )
        }

        /**
         * Context for read-only verbs: use the resolved account when one is
         * present, otherwise run anonymously (ephemeral key-less identity, no
         * persisted state). Lets `fetch`/`subscribe`/`count`/`publish`/`outbox`/
         * … query relays and the shared store with no account on disk — they
         * read fine, they just can't sign.
         */
        fun openOrAnonymous(dataDir: DataDir): Context =
            if (dataDir.hasAccount && dataDir.identityExists()) {
                open(dataDir)
            } else {
                Context(
                    dataDir = dataDir,
                    identity = Identity.anonymous(),
                    state = RunState(),
                    anonymous = true,
                )
            }
    }
}
