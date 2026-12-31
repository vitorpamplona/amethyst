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
package com.vitorpamplona.amethyst.commons.graph

import com.vitorpamplona.amethyst.commons.account.AccountCacheState
import com.vitorpamplona.amethyst.commons.account.AccountSessionManager
import com.vitorpamplona.amethyst.commons.domain.nip46.RemoteSignerAuthPrompts
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.cache.AppLocalCacheHost
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.cache.attachShell
import com.vitorpamplona.amethyst.commons.model.nip03Timestamp.BitcoinExplorerEndpoint
import com.vitorpamplona.amethyst.commons.model.preferences.RelayGroupAdminCacheStore
import com.vitorpamplona.amethyst.commons.model.preferences.RelayGroupDeletionStore
import com.vitorpamplona.amethyst.commons.relayClient.CacheClientConnector
import com.vitorpamplona.amethyst.commons.relayClient.LocalRelayCopyClient
import com.vitorpamplona.amethyst.commons.relayClient.auth.AuthCoordinator
import com.vitorpamplona.amethyst.commons.relayClient.buildAppRelayClient
import com.vitorpamplona.amethyst.commons.relayClient.notify.NotifyCoordinator
import com.vitorpamplona.amethyst.commons.relayClient.reqCommand.RelaySubscriptionsCoordinator
import com.vitorpamplona.amethyst.commons.relays.health.FileRelayHealthPersistence
import com.vitorpamplona.amethyst.commons.relays.health.RelayLatencyMonitor
import com.vitorpamplona.amethyst.commons.service.georelay.GeohashRelays
import com.vitorpamplona.amethyst.commons.service.lnurl.HttpLnurlEndpointResolver
import com.vitorpamplona.amethyst.commons.tor.AccountsTorStateConnector
import com.vitorpamplona.amethyst.commons.tor.MoneyOpRelayRouting
import com.vitorpamplona.amethyst.commons.tor.SignerRelayRouting
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.RelayOfflineTracker
import com.vitorpamplona.quartz.nip01Core.relay.client.stats.RelayStats
import com.vitorpamplona.quartz.nip03Timestamp.BitcoinExplorerUrls
import com.vitorpamplona.quartz.nipBCOnchainZaps.chain.CachingOnchainBackend
import com.vitorpamplona.quartz.nipBCOnchainZaps.chain.EsploraClient
import kotlinx.coroutines.launch

/**
 * The service graph every front end runs: Android, the desktop and iOS build it in their
 * `AppModules`, and amy builds the JVM one for each command. It holds the nodes that are the same
 * on every platform; [PlatformFactories] supplies (or declines) the pieces only a platform can make.
 * A front end keeps only what is truly its own beside it (its window or Activity, Tor runtime,
 * notifications, media engines).
 *
 * Built in two steps, so a front end can make it as soon as its sockets exist:
 *
 *  - The constructor attaches the cache's shell (NIP-11, NIP-95, relay stats, zap-receipt checks,
 *    on-chain zaps, the live georelays directory), restores the device-global NIP-29 caches, and
 *    builds the relay nodes ([client] and everything that listens to it). Nothing here reads an
 *    account piece of [platform].
 *  - [accountsCache] and [sessionManager] are built on first use, from the account pieces.
 *
 * Nodes are listed in `commons/ARCHITECTURE.md` ("The app graph").
 */
class AppGraph(
    val platform: PlatformFactories,
) {
    val scope = platform.scope

    /** The in-memory event cache, one per process. */
    val cache: LocalCache = LocalCache

    // ---------------------------------------------------------------- the cache's shell

    init {
        // Before any event arrives: the host reads through to the nodes below on each call, so the
        // NIP-11 cache, the relay stats and the NIP-95 directory may be built after it. NIP-57
        // Appendix F: zap receipts are checked against the recipient's LNURL provider over the
        // money route, so Tor preferences and proxy settings apply.
        cache.attachShell(
            host =
                AppLocalCacheHost(
                    scopeOf = { scope },
                    isDebug = platform.isDebug,
                    nip95Directory = { platform.nip95Directory() },
                    relayStatsOf = { relayStats },
                    nip11Of = { platform.nip11Cache },
                    usageCounter = platform.usageCounter,
                ),
            lnurlEndpointResolver = HttpLnurlEndpointResolver(platform.lnurlTransport),
        )

        // NIP-BC: on-chain zaps are summed from the outputs that pay the recipient, read from the
        // explorer OpenTimestamps uses (its settings' server, or the Tor-aware default), cached so a
        // feed of them is not one request per event.
        cache.onchainBackend =
            CachingOnchainBackend(
                EsploraClient(
                    baseUrl = {
                        BitcoinExplorerEndpoint.resolveNormalized(
                            customExplorerUrl = platform.customBitcoinExplorerUrl(),
                            usingTor = platform.usesTorForMoney(BitcoinExplorerUrls.MEMPOOL),
                        )
                    },
                    transport = platform.esploraTransport,
                ),
            )

        // Geohash chats route through the live georelays directory when the platform can fetch it.
        GeohashRelays.liveRelayLoader = platform.geoRelayDirectoryLoader
    }

    // ---------------------------------------------------------------- device-global stores

    /**
     * The NIP-29 channels deleted on this device (kind 9008), kept across restarts so a channel the
     * host relay still announces stays gone.
     */
    val relayGroupDeletionStore = RelayGroupDeletionStore(platform.sharedSettingsStore, scope)

    /** The last-known admins of joined NIP-29 groups, so the fork check works while a host is down. */
    val relayGroupAdminCacheStore = RelayGroupAdminCacheStore(platform.sharedSettingsStore, scope)

    // ---------------------------------------------------------------- relays

    /** The active account; null while logged off or before the session manager is built. */
    fun activeAccount(): Account? = if (sessionManagerLazy.isInitialized()) sessionManagerLazy.value.loggedInAccount() else null

    /**
     * The relay pool: the platform's sockets, the active account's blocked relays subtracted, and
     * a copy of everything to its local relays.
     */
    val client: LocalRelayCopyClient = buildAppRelayClient(platform.baseRelayClient(), ::activeAccount, scope)

    /** Counts every connection from the first one, so uptimes are right from the start. */
    val relayStats = RelayStats(client)

    /** Verifies and files every event from every relay and subscription into [cache]. */
    val cacheClientConnector = CacheClientConnector(client, cache)

    /** Answers relays' NIP-42 challenges for the logged-in accounts, by their own policies. */
    val authCoordinator = AuthCoordinator(client, scope)

    /** Tracks which relays cannot be reached, so subscriptions skip them for a while. */
    val failureTracker = RelayOfflineTracker(client)

    /** Every feed's and screen's relay subscriptions. */
    val sources: RelaySubscriptionsCoordinator =
        RelaySubscriptionsCoordinator(cache, client, authCoordinator.receiver, failureTracker, scope)

    /** Relay NOTIFY payment prompts, each routed to the account whose AUTH the relay refused. */
    val notifyCoordinator = NotifyCoordinator(client) { pubkey -> accountsCache.loadedAccount(pubkey) }

    /**
     * How fast each relay answers and which are slow next to the others, for the relay screens.
     * Kept across restarts; built off the main thread, since it reads its file on creation.
     */
    val relayLatencyMonitor: RelayLatencyMonitor by lazy {
        RelayLatencyMonitor(
            client = client,
            persistence = FileRelayHealthPersistence(platform.filesDir / RELAY_HEALTH_FILE),
            scope = scope,
            isTorRouted = { relay -> platform.torRelayState?.shouldUseTorForRelay(relay) ?: false },
            nip11 = { relay -> platform.nip11Cache.getFromCache(relay) },
        )
    }

    init {
        scope.launch { relayLatencyMonitor }
    }

    // ---------------------------------------------------------------- accounts

    /** A NIP-46 signer's `auth_url` challenges, from logins and from the accounts' signers alike. */
    val remoteSignerAuthPrompts = RemoteSignerAuthPrompts()

    private val moneyOpRelays: MoneyOpRelayRouting get() = platform.torRelayState ?: MoneyOpRelayRouting.None

    private val signerRelayRouting: SignerRelayRouting get() = platform.torRelayState ?: SignerRelayRouting.None

    private val accountsCacheLazy =
        lazy {
            AccountCacheState(
                geolocationFlow = { platform.geolocation() },
                nwcFilterAssembler = { sources.nwc },
                cashuMintDirectoryFilterAssembler = { sources.cashuMintDirectory },
                cashuMintTransport = platform.cashuMintTransport,
                externalSignerFactory = platform::externalSigner,
                cordnBlobCipher = platform.cordnBlobCipher,
                otsResolverBuilder = platform::otsResolver,
                cache = cache,
                client = client,
                appVersion = platform.appVersion,
                encryptionKeyCache = platform.encryptionKeyCache,
                saveSettings = platform::saveAccountSettings,
                marmotNotifier = platform::marmotNotifier,
                nip46Consent = platform.nip46Consent,
                geohashIdentityStore = platform::geohashIdentityStore,
                rootFilesDir = { platform.filesDir },
                accountStores = platform.accountStores,
                powQueue = platform::powQueue,
                meterSigner = platform::meterSigner,
                signerPermissionStore = platform.signerPermissionStore,
                nip46ClientStore = platform.nip46ClientStore,
                accountSettingsStore = platform.sharedSettingsStore,
                onAccountCreated = platform::onAccountCreated,
                remoteSignerMetadata = platform.remoteSignerMetadata,
                sideClientBuilder = platform.sideClientBuilder,
                dialParking = platform.dialParking,
                canDownloadLargeFiles = platform::canDownloadLargeFiles,
                asksBeforeLargeDownloads = platform::asksBeforeLargeDownloads,
                marmotPqSeedStore = platform.marmotPqSeedStore,
                marmotHistoryBlobs = platform.marmotHistoryBlobs,
                remoteSignerAuthPrompts = remoteSignerAuthPrompts,
                clientKeyAuth = authCoordinator,
                moneyOpRelays = moneyOpRelays,
                marmotCiphersuites = platform.marmotCiphersuites,
                localSignerPort = platform.localSignerPort,
                clientTagOverride = platform::clientTagOverride,
                eagerBackgroundWork = platform.eagerAccountBackgroundWork,
                appForeground = platform.appForeground,
            )
        }

    /** Every loaded account, built once per pubkey and kept while it is logged in. */
    val accountsCache: AccountCacheState by accountsCacheLazy

    private val sessionManagerLazy =
        lazy {
            AccountSessionManager(
                accountsCache = accountsCache,
                nip05ClientBuilder = { platform.nip05Client },
                clientBuilder = { client },
                localPreferences = platform.sessionStore,
                scope = scope,
                hooks = platform.sessionHooks,
                remoteSignerMetadata = platform.remoteSignerMetadata,
                signerRelayRouting = signerRelayRouting,
                remoteSignerAuthPrompts = remoteSignerAuthPrompts,
                localSignerPort = platform.localSignerPort,
                clientKeyAuth = authCoordinator,
            )
        }

    /** Which account is on screen, and logins, switches and logoffs. */
    val sessionManager: AccountSessionManager by sessionManagerLazy

    /**
     * Feeds the loaded accounts' DM, trusted, money and signer relays into [PlatformFactories.torRelayState],
     * which re-dials the relays whose route moved. Null without Tor.
     */
    val accountsTorStateConnector: AccountsTorStateConnector? by lazy {
        platform.torRelayState?.let { AccountsTorStateConnector(accountsCache, it, scope) }
    }

    companion object {
        const val RELAY_HEALTH_FILE = "relay_health.json"
    }
}
