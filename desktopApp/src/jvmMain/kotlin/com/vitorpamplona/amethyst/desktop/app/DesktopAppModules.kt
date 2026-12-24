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

import com.vitorpamplona.amethyst.commons.account.AccountCacheState
import com.vitorpamplona.amethyst.commons.account.AccountSessionHooks
import com.vitorpamplona.amethyst.commons.account.AccountSessionManager
import com.vitorpamplona.amethyst.commons.account.AccountState
import com.vitorpamplona.amethyst.commons.account.EncryptedFileAccountStores
import com.vitorpamplona.amethyst.commons.account.StoreAccountSessionStore
import com.vitorpamplona.amethyst.commons.appupdate.AppUpdateManager
import com.vitorpamplona.amethyst.commons.browser.BrowserHistoryRegistry
import com.vitorpamplona.amethyst.commons.browser.BrowserIconRegistry
import com.vitorpamplona.amethyst.commons.cashu.DataStoreCashuCounterStore
import com.vitorpamplona.amethyst.commons.connectedApps.DataStoreNostrSignerPermissionStore
import com.vitorpamplona.amethyst.commons.connectedApps.nip46.DataStoreNip46ClientStore
import com.vitorpamplona.amethyst.commons.cordn.SecretEncryptionCordnBlobCipher
import com.vitorpamplona.amethyst.commons.domain.nip46.RemoteSignerAuthPrompts
import com.vitorpamplona.amethyst.commons.favorites.FavoriteAppsRegistry
import com.vitorpamplona.amethyst.commons.frontpage.DataStoreFrontPageInstallStore
import com.vitorpamplona.amethyst.commons.frontpage.DataStoreFrontPageModelMemory
import com.vitorpamplona.amethyst.commons.frontpage.DataStoreFrontPageScheduleStore
import com.vitorpamplona.amethyst.commons.frontpage.FrontPageEditionStore
import com.vitorpamplona.amethyst.commons.frontpage.FrontPageInstallInfo
import com.vitorpamplona.amethyst.commons.frontpage.FrontPagePrinters
import com.vitorpamplona.amethyst.commons.hosting.HostingSecrets
import com.vitorpamplona.amethyst.commons.keystorage.KeyStoragePrompts
import com.vitorpamplona.amethyst.commons.keystorage.KeyStorageStatus
import com.vitorpamplona.amethyst.commons.keystorage.SecureAccountPqSeedStore
import com.vitorpamplona.amethyst.commons.keystorage.SecureKeyStorage
import com.vitorpamplona.amethyst.commons.keystorage.SecureKeyStorageVault
import com.vitorpamplona.amethyst.commons.localSigner.JvmLocalSignerPort
import com.vitorpamplona.amethyst.commons.localSigner.LocalSignerHost
import com.vitorpamplona.amethyst.commons.localSigner.LocalSignerServerState
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.NoteState
import com.vitorpamplona.amethyst.commons.model.UiSettingsFlow
import com.vitorpamplona.amethyst.commons.model.cache.AppLocalCacheHost
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.cache.MemoryTrimmingService
import com.vitorpamplona.amethyst.commons.model.cache.attachShell
import com.vitorpamplona.amethyst.commons.model.dock.DockLayoutPreferences
import com.vitorpamplona.amethyst.commons.model.localRelays.keepLocalRelaysSynced
import com.vitorpamplona.amethyst.commons.model.location.LocationResult
import com.vitorpamplona.amethyst.commons.model.marmot.MarmotCiphersuites
import com.vitorpamplona.amethyst.commons.model.marmot.MarmotGroupNotifier
import com.vitorpamplona.amethyst.commons.model.marmot.devices.marmotHistoryBlobsOf
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.model.nip03Timestamp.BitcoinExplorerEndpoint
import com.vitorpamplona.amethyst.commons.model.nip03Timestamp.TorAwareOkHttpOtsResolverBuilder
import com.vitorpamplona.amethyst.commons.model.preferences.AppPreferenceStores
import com.vitorpamplona.amethyst.commons.model.preferences.DrawerSectionCollapsePreferences
import com.vitorpamplona.amethyst.commons.model.preferences.NamecoinSettingsStore
import com.vitorpamplona.amethyst.commons.model.preferences.OtsSettingsStore
import com.vitorpamplona.amethyst.commons.model.preferences.PaneWidthPreferences
import com.vitorpamplona.amethyst.commons.model.preferences.TorSettingsStore
import com.vitorpamplona.amethyst.commons.model.preferences.UiSettingsStore
import com.vitorpamplona.amethyst.commons.napplet.blobs.NappletBlobHttp
import com.vitorpamplona.amethyst.commons.napplet.permissions.DataStoreNappletPermissionStore
import com.vitorpamplona.amethyst.commons.napplet.permissions.NappletPermissionLedger
import com.vitorpamplona.amethyst.commons.privacylock.DataStorePrivacyLockSettings
import com.vitorpamplona.amethyst.commons.relayClient.BlockedRelayFilteringClient
import com.vitorpamplona.amethyst.commons.relayClient.CacheClientConnector
import com.vitorpamplona.amethyst.commons.relayClient.LocalRelayCopyClient
import com.vitorpamplona.amethyst.commons.relayClient.RelayProxyClientConnector
import com.vitorpamplona.amethyst.commons.relayClient.auth.AuthCoordinator
import com.vitorpamplona.amethyst.commons.relayClient.diagnostics.relayFrameDecoder
import com.vitorpamplona.amethyst.commons.relayClient.event.EventFinderQueryState
import com.vitorpamplona.amethyst.commons.relayClient.notify.NotifyCoordinator
import com.vitorpamplona.amethyst.commons.relayClient.preload.AccountRelayPreconnect
import com.vitorpamplona.amethyst.commons.relayClient.reqCommand.RelaySubscriptionsCoordinator
import com.vitorpamplona.amethyst.commons.relayClient.reqCommand.account.AccountSubscriptionRegistry
import com.vitorpamplona.amethyst.commons.relayClient.user.UserFinderQueryState
import com.vitorpamplona.amethyst.commons.relays.health.FileRelayHealthPersistence
import com.vitorpamplona.amethyst.commons.relays.health.RelayLatencyMonitor
import com.vitorpamplona.amethyst.commons.relays.health.TorCircuitHealthTracker
import com.vitorpamplona.amethyst.commons.relays.nip11RelayInfo.Nip11CachedRetriever
import com.vitorpamplona.amethyst.commons.routstr.DataStoreRoutstrPurchaseStore
import com.vitorpamplona.amethyst.commons.routstr.RoutstrService
import com.vitorpamplona.amethyst.commons.service.connectivity.ConnectivityStatus
import com.vitorpamplona.amethyst.commons.service.crashreports.CrashReportCache
import com.vitorpamplona.amethyst.commons.service.crashreports.ReportAssembler
import com.vitorpamplona.amethyst.commons.service.crashreports.UnexpectedCrashSaver
import com.vitorpamplona.amethyst.commons.service.http.BlossomReadAuthTokenProvider
import com.vitorpamplona.amethyst.commons.service.http.DualHttpClientManager
import com.vitorpamplona.amethyst.commons.service.http.DualHttpClientManagerForRelays
import com.vitorpamplona.amethyst.commons.service.http.EncryptionKeyCache
import com.vitorpamplona.amethyst.commons.service.http.OnionLocationCache
import com.vitorpamplona.amethyst.commons.service.http.RoleBasedHttpClientBuilder
import com.vitorpamplona.amethyst.commons.service.lnurl.HttpLnurlEndpointResolver
import com.vitorpamplona.amethyst.commons.service.lnurl.OkHttpLnurlTransport
import com.vitorpamplona.amethyst.commons.service.namecoin.NamecoinServices
import com.vitorpamplona.amethyst.commons.service.pow.PoWJobStore
import com.vitorpamplona.amethyst.commons.service.pow.PoWPublishQueue
import com.vitorpamplona.amethyst.commons.service.pow.PowJobRestorer
import com.vitorpamplona.amethyst.commons.service.pow.platformMinerWorkers
import com.vitorpamplona.amethyst.commons.service.upload.BlossomClient
import com.vitorpamplona.amethyst.commons.service.upload.blossom.BlossomMirrorQueue
import com.vitorpamplona.amethyst.commons.service.upload.blossom.bud10.BlossomServerResolver
import com.vitorpamplona.amethyst.commons.service.upload.video.FfmpegEncoders
import com.vitorpamplona.amethyst.commons.service.upload.video.FfmpegLocator
import com.vitorpamplona.amethyst.commons.state.UiSettingsState
import com.vitorpamplona.amethyst.commons.tor.AccountsTorStateConnector
import com.vitorpamplona.amethyst.commons.tor.TorManager
import com.vitorpamplona.amethyst.commons.tor.TorRelayState
import com.vitorpamplona.amethyst.commons.tor.TorSettings
import com.vitorpamplona.amethyst.commons.tor.okHttpClientForRelay
import com.vitorpamplona.amethyst.commons.tor.redialTorRelays
import com.vitorpamplona.amethyst.commons.tor.supportedOn
import com.vitorpamplona.amethyst.commons.tor.torRelayDemand
import com.vitorpamplona.amethyst.commons.util.restrictToOwner
import com.vitorpamplona.amethyst.commons.wot.network.checkPeriodically
import com.vitorpamplona.amethyst.desktop.napplet.DesktopNip46Consent
import com.vitorpamplona.amethyst.desktop.network.runSleepResumeMonitor
import com.vitorpamplona.amethyst.desktop.service.calendar.DesktopCalendarReminders
import com.vitorpamplona.amethyst.desktop.service.frontpage.DesktopFrontPageNotifier
import com.vitorpamplona.amethyst.desktop.service.frontpage.DesktopFrontPageScheduler
import com.vitorpamplona.amethyst.desktop.service.frontpage.desktopInstallName
import com.vitorpamplona.amethyst.desktop.service.media.GlobalMediaPlayer
import com.vitorpamplona.amethyst.desktop.service.scheduledposts.DesktopScheduledPostScheduler
import com.vitorpamplona.amethyst.desktop.service.scheduledposts.DesktopScheduledPostStore
import com.vitorpamplona.amethyst.desktop.service.scheduledposts.OsScheduler
import com.vitorpamplona.amethyst.desktop.tor.DesktopTor
import com.vitorpamplona.amethyst.desktop.update.DesktopAppUpdates
import com.vitorpamplona.amethyst.desktop.update.InstallChannel
import com.vitorpamplona.marmot.mip01Groups.MlsCiphersuite
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.RelayOfflineTracker
import com.vitorpamplona.quartz.nip01Core.relay.client.stats.RelayStats
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrlOrNull
import com.vitorpamplona.quartz.nip01Core.relay.sockets.okhttp.BasicOkHttpWebSocket
import com.vitorpamplona.quartz.nip01Core.relay.sockets.okhttp.SurgeDns
import com.vitorpamplona.quartz.nip03Timestamp.okhttp.OkHttpBitcoinExplorer
import com.vitorpamplona.quartz.nip03Timestamp.ots.OtsBlockHeightCache
import com.vitorpamplona.quartz.nip05DnsIdentifiers.Nip05Client
import com.vitorpamplona.quartz.nip05DnsIdentifiers.OkHttpNip05Fetcher
import com.vitorpamplona.quartz.nip19Bech32.toNpub
import com.vitorpamplona.quartz.nip19Bech32.toNsec
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerClientMetadata
import com.vitorpamplona.quartz.nip60Cashu.mintApi.OkHttpMintTransport
import com.vitorpamplona.quartz.nipB7Blossom.BlossomServersEvent
import com.vitorpamplona.quartz.nipBCOnchainZaps.chain.CachingOnchainBackend
import com.vitorpamplona.quartz.nipBCOnchainZaps.chain.EsploraClient
import com.vitorpamplona.quartz.nipBCOnchainZaps.chain.OkHttpEsploraTransport
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okio.Path
import okio.Path.Companion.toOkioPath
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors

/**
 * Everything the shared app needs from a desktop process, built once: the preference files, the
 * HTTP and relay clients (Tor-aware), the event cache's host, the account cache and the session
 * manager. Mirrors Android's `AppModules`, minus what only a phone has (connectivity callbacks,
 * the battery ledger, foreground services, push).
 */
class DesktopAppModules(
    /** Where the shared stores keep their files. */
    val filesDir: File,
    val appVersion: String,
    val isDebug: Boolean = false,
    /**
     * A key to log in with at start instead of the saved account (`AMETHYST_LOGIN`), for test runs
     * that should open on the feed without going through the login screen. See [startupLogin].
     */
    private val startupKey: String? = null,
    /** A display name to sign up a new account with at start (`AMETHYST_SIGNUP`). See [startupSignUp]. */
    private val startupSignUpName: String? = null,
    /**
     * Relays to add as the startup account's local relays (`AMETHYST_LOCAL_RELAYS`, comma-separated),
     * so a test run reads and writes on a relay it started itself, like `amy serve`. See [addStartupLocalRelays].
     */
    private val startupLocalRelays: List<String> = emptyList(),
    /**
     * Relays a startup sign-up gives the new account in place of the defaults (`AMETHYST_SIGNUP_RELAYS`,
     * comma-separated): every relay list it starts with names only these, and it publishes only to them.
     */
    private val startupSignUpRelays: List<String> = emptyList(),
) {
    val appAgent = "Amethyst-Desktop/$appVersion"

    init {
        // The napplet blob clients are built outside the factories below, so they take the agent here.
        NappletBlobHttp.userAgent = appAgent
    }

    private val exceptionHandler =
        CoroutineExceptionHandler { _, throwable ->
            Log.e("DesktopAppModules", "Uncaught exception in the app scope", throwable)
        }

    val applicationIOScope = CoroutineScope(Dispatchers.IO + SupervisorJob() + exceptionHandler)

    private val filesPath: Path = filesDir.toOkioPath()

    // Desktop runs the tabs layout: every install is moved to it once (see UiSettingsStore.desktopTabsLayout).
    val appStores =
        AppPreferenceStores(
            rootFilesDir = { filesPath },
            migrations = { name ->
                if (name == AppPreferenceStores.SHARED_SETTINGS) listOf(UiSettingsStore.desktopTabsLayout()) else emptyList()
            },
        )

    private val sharedSettingsStore get() = appStores.sharedSettings()

    /** The UI preferences, read before the first frame so the theme and language do not blink. */
    val uiPrefs: UiSettingsFlow =
        UiSettingsFlow.build(runBlocking { UiSettingsStore(sharedSettingsStore).load() } ?: UiSettingsFlow().toSettings())

    @OptIn(FlowPreview::class)
    private val uiPrefsSaving =
        uiPrefs.propertyWatchFlow
            .debounce(1000)
            .distinctUntilChanged()
            .onEach { UiSettingsStore(sharedSettingsStore).save(it) }
            .launchIn(applicationIOScope)

    /** Saves the UI preferences now: a change made in the last second before quitting is still in the debounce. */
    fun flushUiPrefs() {
        runBlocking { UiSettingsStore(sharedSettingsStore).save(uiPrefs.toSettings()) }
    }

    // A dev build on a host whose Arti library is not committed yet has no built-in Tor
    // (DesktopTor.hasBuiltInTor): a stored "internal" then runs with Tor off rather than waiting on
    // an engine that is not there. "External" (the user's own Tor or Orbot SOCKS port) always works.
    val torPrefs: TorSettingsStore =
        TorSettingsStore(
            (runBlocking { TorSettingsStore.torPreferences(sharedSettingsStore) } ?: TorSettings())
                .supportedOn(hasInternalTor = DesktopTor.hasBuiltInTor, hasExternalTor = true),
            sharedSettingsStore,
            applicationIOScope,
        )

    val namecoinPrefs by lazy { NamecoinSettingsStore(sharedSettingsStore, applicationIOScope) }

    // Loaded before the window opens, so a locked app never shows a frame of its content.
    val privacyLockSettings: DataStorePrivacyLockSettings =
        runBlocking {
            val settings =
                DataStorePrivacyLockSettings(DataStorePrivacyLockSettings.load(sharedSettingsStore), sharedSettingsStore, applicationIOScope)
            if (DataStorePrivacyLockSettings.isEmpty(sharedSettingsStore)) importLegacyPrivacyLock(settings)
            settings
        }

    val otsPrefs by lazy { OtsSettingsStore(sharedSettingsStore, runBlocking { OtsSettingsStore.load(sharedSettingsStore) }) }

    val drawerSectionCollapsePrefs = DrawerSectionCollapsePreferences(sharedSettingsStore, applicationIOScope)
    val paneWidthPrefs = PaneWidthPreferences(sharedSettingsStore, applicationIOScope)
    val dockLayoutPrefs = DockLayoutPreferences(sharedSettingsStore, applicationIOScope)

    // A desktop is never on a metered connection the app can see, and is always "connected":
    // relays find out about a lost network from their own sockets.
    private val isMobileOrNull = MutableStateFlow<Boolean?>(false)
    private val connectivity = MutableStateFlow<ConnectivityStatus>(ConnectivityStatus.Active(networkId = 0L, isMobile = false))

    val uiState = UiSettingsState(uiPrefs, MutableStateFlow(false), applicationIOScope)

    // The built-in Tor: the shared lifecycle (TorService, TorManager) over Arti's JNI library, the
    // same engine, watchdogs and self-heal Android and iOS run. TorManager starts it while its status
    // is collected (the relay pool's Tor route does, below).
    private val torService = DesktopTor.torService(applicationIOScope)
    val torManager = TorManager(torPrefs, torService, applicationIOScope)

    val keyCache = EncryptionKeyCache()
    private val surgeDns = SurgeDns()
    private val onionLocationCache = OnionLocationCache()

    // Every connection that is not a relay: images, video, NIP-05, uploads, payments.
    val okHttpClients =
        DualHttpClientManager(
            userAgent = appAgent,
            proxyPortProvider = torManager.activePortOrNull,
            isMobileDataProvider = isMobileOrNull,
            keyCache = keyCache,
            scope = applicationIOScope,
            dns = surgeDns,
            onionCache = onionLocationCache,
        )

    val roleBasedHttpClientBuilder = RoleBasedHttpClientBuilder(okHttpClients, torPrefs.value)

    val namecoinServices by lazy { NamecoinServices(namecoinPrefs, roleBasedHttpClientBuilder, applicationIOScope) }

    val nip05Client by lazy {
        Nip05Client(
            fetcher = OkHttpNip05Fetcher(roleBasedHttpClientBuilder::okHttpClientForNip05),
            namecoinResolverBuilder = { namecoinServices.resolver },
        )
    }

    val otsResolverBuilder by lazy {
        TorAwareOkHttpOtsResolverBuilder(
            roleBasedHttpClientBuilder::okHttpClientForMoney,
            roleBasedHttpClientBuilder::shouldUseTorForMoneyOperations,
            OtsBlockHeightCache(),
            customExplorerUrl = { otsPrefs.current.normalizedUrl() },
        )
    }

    val torEvaluatorFlow = TorRelayState(torPrefs.value, applicationIOScope)

    // A relay's own HTTP endpoints (NIP-11, NIP-86) go through Tor exactly when its socket does.
    fun okHttpClientForRelay(url: NormalizedRelayUrl): OkHttpClient = torEvaluatorFlow.okHttpClientForRelay(okHttpClients, url)

    // Relay sockets have their own pair of clients: longer timeouts, no per-request interceptors.
    val okHttpClientForRelays =
        DualHttpClientManagerForRelays(
            userAgent = appAgent,
            proxyPortProvider = torManager.activePortOrNull,
            isMobileDataProvider = isMobileOrNull,
            scope = applicationIOScope,
            dns = surgeDns,
            onionCache = onionLocationCache,
            // Each open relay socket holds a dispatcher thread for its reader loop: make
            // those virtual so hundreds of relays don't hold hundreds of platform threads.
            dispatcherExecutor = Executors.newVirtualThreadPerTaskExecutor(),
        )

    val websocketBuilder =
        BasicOkHttpWebSocket.Builder(
            httpClient = { url -> okHttpClientForRelays.getHttpClient(torEvaluatorFlow.shouldUseTorForRelay(url)) },
            // Tor-routed relays wait for Tor's SOCKS port; RelayProxyClientConnector re-dials them
            // the moment Tor is up.
            canDial = { url -> !torEvaluatorFlow.shouldUseTorForRelay(url) || torManager.activePortOrNull.value != null },
        )

    val cache: LocalCache = LocalCache

    // How fast each relay answers (a post's OK, a query's EOSE and first result) and which relays
    // are slow next to the others, for the relay screens. Measured off the relay client's traffic
    // and kept across restarts.
    val relayLatencyMonitor by lazy {
        RelayLatencyMonitor(
            client = client,
            persistence = FileRelayHealthPersistence(File(filesDir, RELAY_HEALTH_FILE)),
            scope = applicationIOScope,
            isTorRouted = { torEvaluatorFlow.shouldUseTorForRelay(it) },
            nip11 = { nip11Cache.getFromCache(it) },
        )
    }

    val nip11Cache by lazy { Nip11CachedRetriever(::okHttpClientForRelay) }

    init {
        // NIP-57 Appendix F: zap receipts are checked against the recipient's LNURL provider's
        // advertised `nostrPubkey`, over the money-tier client so the Tor choice applies.
        cache.attachShell(
            host =
                AppLocalCacheHost(
                    scopeOf = { applicationIOScope },
                    isDebug = isDebug,
                    nip95Directory = { filesPath / "nip95" },
                    relayStatsOf = { relayStats },
                    nip11Of = { nip11Cache },
                ),
            lnurlEndpointResolver = HttpLnurlEndpointResolver(OkHttpLnurlTransport(roleBasedHttpClientBuilder::okHttpClientForMoney)),
        )
        cache.onchainBackend =
            CachingOnchainBackend(
                EsploraClient(
                    // The explorer OpenTimestamps uses, so onchain zaps honour the same server and Tor choice.
                    baseUrl = {
                        BitcoinExplorerEndpoint.resolveNormalized(
                            customExplorerUrl = otsPrefs.current.normalizedUrl(),
                            usingTor = roleBasedHttpClientBuilder.shouldUseTorForMoneyOperations(OkHttpBitcoinExplorer.MEMPOOL_API_URL),
                        )
                    },
                    // Picks the money-tier client per request, so the explorer follows the Tor
                    // port and switches as they are now, not as they were at startup.
                    transport = OkHttpEsploraTransport(roleBasedHttpClientBuilder::okHttpClientForMoney),
                ),
            )
        // Resolve ffmpeg/ffprobe off the UI thread now, so the composer reads availability without probing.
        applicationIOScope.launch {
            FfmpegLocator.default.warmUp()
            FfmpegLocator.default.ffmpeg?.let { FfmpegEncoders.listAvailable(it) }
        }
    }

    // The relay pool. The active account's blocked relays (kind 10006) are subtracted from every
    // REQ, COUNT and publish here, once. Every publish also reaches the active account's local
    // relays, and every event new to the cache is copied to them (LocalRelayCopyClient); the EOSE
    // managers add them to the REQs they build.
    val client: INostrClient =
        LocalRelayCopyClient(
            BlockedRelayFilteringClient(
                NostrClient(websocketBuilder, applicationIOScope, relayFrameDecoder()),
                blockedRelays = {
                    sessionManager
                        .loggedInAccount()
                        ?.blockedRelayList
                        ?.flow
                        ?.value ?: emptySet()
                },
            ),
            provider = {
                sessionManager
                    .loggedInAccount()
                    ?.localRelayList
                    ?.flow
                    ?.value ?: emptySet()
            },
            scope = applicationIOScope,
        )

    // Counts every connection attempt from the first one, as on Android: created on first use, it
    // missed the attempts made before it and showed relays at 0% or 2147483647% uptime.
    val relayStats = RelayStats(client)

    // Self-heals the "Tor up but every circuit dead" state the lifecycle watchdogs can't see, as
    // on Android and iOS: enough Tor-routed relay failures with no success restart Arti.
    val torCircuitHealthTracker =
        TorCircuitHealthTracker(
            client = client,
            isTorRouted = { torEvaluatorFlow.shouldUseTorForRelay(it) },
            isTorActive = { torManager.isTorReady() },
            isConnectivityActive = { connectivity.value is ConnectivityStatus.Active },
            onCircuitsDead = { torManager.onTorCircuitsDead() },
        ).also { it.register() }

    // Tor's dormancy follows the relays: awake while a Tor-routed relay is connected or wanted by
    // the running pool (which, on the desktop, runs for as long as the app does), asleep once none
    // has been for a couple of minutes. A connection still wakes it on its own.
    //
    // A circuit rotation (TorManager's first answer to dead circuits) leaves the status as it was,
    // so drop the idle connections on the dead circuits and re-dial the failed Tor relays now.
    init {
        torManager.useTorDemand(
            torRelayDemand(
                client = client,
                routing = torEvaluatorFlow.flow,
            ),
        )
        applicationIOScope.launch {
            torManager.circuitRotations.drop(1).collect {
                okHttpClients.factory.evictPooledConnections()
                okHttpClientForRelays.factory.evictPooledConnections()
                client.redialTorRelays(torEvaluatorFlow.flow.value)
            }
        }
    }

    // Reconnects relays when Tor or the relay classification changes.
    val relayProxyClientConnector =
        RelayProxyClientConnector(
            torEvaluatorFlow.flow,
            okHttpClientForRelays.defaultHttpClient,
            okHttpClientForRelays.defaultHttpClientWithoutProxy,
            connectivity,
            torManager.status.map { it.isFullyBootstrapped },
            client,
            applicationIOScope,
        )

    val cacheClientConnector = CacheClientConnector(client, cache)

    val notifyCoordinator = NotifyCoordinator(client) { pubkey -> accountsCache.accounts.value[pubkey] }

    val authCoordinator = AuthCoordinator(client, applicationIOScope)

    val failureTracker = RelayOfflineTracker(client)

    val sources: RelaySubscriptionsCoordinator =
        RelaySubscriptionsCoordinator(cache, client, authCoordinator.receiver, failureTracker, applicationIOScope)

    /** Signs the BUD-01 retry when a gated Blossom host answers an image fetch with 401. */
    val blossomReadAuthTokens =
        BlossomReadAuthTokenProvider(
            signerProvider = { sessionManager.loggedInAccount()?.signer },
            scope = applicationIOScope,
        )

    /**
     * BUD-10: resolves a `blossom:` URI to a server that holds the blob, from the author's and the
     * user's Blossom server lists. Android's also tries the local Blossom cache, which the desktop
     * does not probe.
     */
    val blossomResolver by lazy {
        BlossomServerResolver(
            loggedInUsers = { listOfNotNull(sessionManager.loggedInAccount()?.pubKey) },
            blossomServers = { addresses ->
                val account = sessionManager.loggedInAccount() ?: return@BlossomServerResolver listOf()
                addresses.map { address ->
                    subscribedFlow(address, account).transform {
                        (it.note.event as? BlossomServersEvent)?.let { event -> emit(event) }
                    }
                }
            },
            httpClientBuilder = roleBasedHttpClientBuilder,
            scope = applicationIOScope,
        )
    }

    /** The note at [address], kept loaded from relays while the flow is collected. */
    private fun subscribedFlow(
        address: Address,
        account: Account,
    ): Flow<NoteState> {
        val note = cache.getOrCreateAddressableNote(address)

        val userSub = UserFinderQueryState(note.author ?: cache.getOrCreateUser(address.pubKeyHex), account)
        val noteSub = EventFinderQueryState(note, account)

        return note
            .flow()
            .metadata.stateFlow
            .onStart {
                sources.userFinder.subscribe(userSub)
                sources.eventFinder.subscribe(noteSub)
            }.onCompletion {
                sources.eventFinder.unsubscribe(noteSub)
                sources.userFinder.unsubscribe(userSub)
            }
    }

    val signerPermissionStore by lazy { DataStoreNostrSignerPermissionStore(appStores) }

    val nip46ClientStore by lazy { DataStoreNip46ClientStore(appStores.getDataStore(DataStoreNip46ClientStore.FILE_NAME)) }

    /** Asks the user before an app connects to an account's bunker, or before an operation it set to ask. */
    val nip46Consent = DesktopNip46Consent(clientStore = { nip46ClientStore })

    // Hydrated as it is made, as Android's Application does: until init() the registry neither reads
    // the stored favorites nor writes any, so every pin was lost when the app closed.
    val favoriteApps by lazy { FavoriteAppsRegistry(appStores.getDataStore(FavoriteAppsRegistry.FILE_NAME), applicationIOScope).also { it.init() } }

    val browserHistory by lazy { BrowserHistoryRegistry(appStores.getDataStore(BrowserHistoryRegistry.FILE_NAME), applicationIOScope) }

    val browserIcons by lazy { BrowserIconRegistry({ filesPath / BrowserIconRegistry.DIR }, applicationIOScope) }

    // What the user granted each napplet, per account, kept across launches (the same store as Android's).
    val nappletPermissionLedger by lazy {
        val accountScope = { sessionManager.loggedInAccount()?.pubKey ?: "" }
        NappletPermissionLedger(DataStoreNappletPermissionStore(appStores.getDataStore("napplet_permissions"), accountScope), accountScope)
    }

    // The legacy app's store (~/.amethyst/scheduled): posts scheduled there still go out, and the
    // OS timer's headless `--publish-scheduled` run drains the same file.
    val scheduledPostStore = DesktopScheduledPostStore.create()

    /** Publishes the logged-in account's due posts while the window is open. */
    val scheduledPostScheduler by lazy { DesktopScheduledPostScheduler(scheduledPostStore, applicationIOScope) }

    /** The OS timer that relaunches the app headless to publish while it is closed. */
    val osScheduler by lazy { OsScheduler(OsScheduler.resolveAppLaunchCommand() ?: emptyList()) }

    val powJobStore by lazy { PoWJobStore(File(filesDir, PoWJobStore.FILE_NAME), applicationIOScope) }

    /**
     * Where mining jobs are checkpointed and resumed from: only in the primary copy (see
     * DesktopInstance). Every copy logs into the same accounts, so a job a later copy saved would be
     * resumed and published again by the primary. The one place that decides it: the queue saves
     * and the restorer resumes only through this.
     */
    private val powCheckpoints: PoWJobStore? by lazy { powJobStore.takeIf { DesktopInstance.isPrimary } }

    val powPublishQueue by lazy {
        PoWPublishQueue(
            scope = applicationIOScope,
            maxConcurrent = 1,
            minerThreads = platformMinerWorkers(),
            persistence = powCheckpoints,
        )
    }

    /** Resumes checkpointed mining jobs at login; null where nothing is checkpointed ([powCheckpoints]). */
    val powJobRestorer: PowJobRestorer? by lazy { powCheckpoints?.let { PowJobRestorer(powPublishQueue, it, scheduledPostStore) } }

    fun blossomClient(serverBaseUrl: String) = BlossomClient(roleBasedHttpClientBuilder.okHttpClientForUploads(serverBaseUrl))

    val blossomMirrorQueue by lazy { BlossomMirrorQueue(scope = applicationIOScope, clientFor = ::blossomClient) }

    /** OS notifications: the native notifier, its settings, and what is worth a notification. */
    val notifications by lazy { DesktopNotifications(applicationIOScope) }

    /** Each account's front page: prints that outlive the screen, a week of editions, the morning schedule. */
    val frontPagePrinters by lazy {
        FrontPagePrinters(
            http = roleBasedHttpClientBuilder,
            memory = DataStoreFrontPageModelMemory(appStores),
            store = FrontPageEditionStore(File(filesDir, FrontPageEditionStore.FOLDER).path),
            schedules = DataStoreFrontPageScheduleStore(appStores),
            notifier = DesktopFrontPageNotifier(notifications),
            installs = DataStoreFrontPageInstallStore(appStores),
            // How this computer appears in the reader's synced schedule ("Desktop (Linux)").
            installInfo = FrontPageInstallInfo(name = desktopInstallName(), app = "amethyst-desktop"),
        )
    }

    val frontPageScheduler by lazy { DesktopFrontPageScheduler(frontPagePrinters, accountsCache.accounts, applicationIOScope) }

    /** Routstr: each account's purchases, kept in DataStore until the key is saved, and followed again on launch. */
    val routstr by lazy {
        RoutstrService(
            http = roleBasedHttpClientBuilder,
            store = DataStoreRoutstrPurchaseStore(appStores),
            torEnabled = { RoutstrService.onionsViaTor(torPrefs.value) },
            scope = applicationIOScope,
        )
    }

    /** "Starting soon" notifications for the appointments the user is attending. */
    val calendarReminders by lazy { DesktopCalendarReminders(appStores, notifications, { accountsCache.accounts.value.keys }, applicationIOScope) }

    /** What key storage asks the user (the key-file password, a key this device does not keep). */
    private val keyPrompts = KeyStoragePrompts()

    /** The OS keyring, or without one the NIP-49 password file in [filesDir]. */
    private val keyStorage = SecureKeyStorage.create(filesDir).also { it.prompts = keyPrompts }

    /** Hosting tokens and server records, beside the keys. */
    val hostingSecrets by lazy { HostingSecrets(SecureKeyStorageVault(keyStorage)) }

    /** Each account's NUT-13 counters, in `cashu_<npub>`: the file name Android uses. */
    private fun cashuCountersFor(npub: String) = DataStoreCashuCounterStore(appStores.getDataStore("cashu_$npub"))

    val sessionStore =
        StoreAccountSessionStore(
            rootFilesDir = { filesPath },
            appStores = appStores,
            keyVault = SecureKeyStorageVault(keyStorage),
            scope = applicationIOScope,
            cashuCounters = ::cashuCountersFor,
            keyPrompts = keyPrompts,
        )

    // A desktop has no location provider yet: location chats and "around me" ask for a geohash.
    private val noLocation = MutableStateFlow<LocationResult>(LocationResult.LackPermission)

    private val legacyCustomFeedImport = LegacyCustomFeedImport(filesDir)

    // The legacy deck's columns come over; the layout stays tabs (UiSettingsStore.desktopTabsLayout).
    private val legacyDeckImport = LegacyDeckImport(filesDir)

    // A NIP-46 signer's auth_url challenges, from logins and from the accounts' signers alike.
    val remoteSignerAuthPrompts = RemoteSignerAuthPrompts()

    val accountsCache =
        AccountCacheState(
            geolocationFlow = { noLocation },
            nwcFilterAssembler = { sources.nwc },
            cashuMintDirectoryFilterAssembler = { sources.cashuMintDirectory },
            cashuMintTransport = OkHttpMintTransport(roleBasedHttpClientBuilder::okHttpClientForMoney),
            // NIP-55 signer apps are Android's: an account that used one is read-only here.
            externalSignerFactory = { _, _ -> null },
            cordnBlobCipher = { SecretEncryptionCordnBlobCipher() },
            otsResolverBuilder = { otsResolverBuilder.build() },
            cache = cache,
            client = client,
            appVersion = appVersion,
            encryptionKeyCache = keyCache,
            saveSettings = { sessionStore.saveAccountSettings(it) },
            marmotNotifier = { MarmotGroupNotifier.None },
            nip46Consent = nip46Consent,
            geohashIdentityStore = { pubKey -> sessionStore.geohashIdentityStore(pubKey) },
            rootFilesDir = { filesDir.toOkioPath() },
            accountStores = EncryptedFileAccountStores,
            powQueue = { powPublishQueue },
            // The resource-usage ledger is Android's; nothing reads signer counts here.
            meterSigner = { it },
            signerPermissionStore = signerPermissionStore,
            nip46ClientStore = nip46ClientStore,
            remoteSignerMetadata = REMOTE_SIGNER_METADATA,
            // Same sockets as the app (Tor, blocked relays), but never filed into LocalCache.
            sideClientBuilder = { NostrClient(websocketBuilder) },
            remoteSignerAuthPrompts = remoteSignerAuthPrompts,
            // NIP-5F: accounts that logged in through a signer on this computer sign over its socket.
            localSignerPort = JvmLocalSignerPort,
            // Long device-group histories go through the account's Blossom servers, on the app's HTTP routes.
            marmotHistoryBlobs = { account -> marmotHistoryBlobsOf(account, roleBasedHttpClientBuilder) },
            // No metered networks to wait out on a desktop.
            canDownloadLargeFiles = { true },
            // The Marmot post-quantum identity seed, beside the account keys in the keyring or vault.
            marmotPqSeedStore = SecureAccountPqSeedStore.over(keyStorage),
            // Post-quantum Marmot groups have no setting yet: a developer variable turns 0x0020 on (tests).
            marmotCiphersuites = marmotCiphersuitesFromEnv(System.getenv(MARMOT_CIPHERSUITES_ENV)),
            // Each account's local-only state (Buzz workspaces and stars, declined Concord invites, ...).
            accountSettingsStore = sharedSettingsStore,
            // The legacy app's feeds and deck go to the first account that loads.
            onAccountCreated = { account ->
                legacyCustomFeedImport.importInto(account.settings)
                legacyDeckImport.importInto(account.settings, account.signer.pubKey)
            },
            moneyOpRelays = torEvaluatorFlow,
        )

    val sessionManager =
        AccountSessionManager(
            accountsCache = accountsCache,
            nip05ClientBuilder = { nip05Client },
            clientBuilder = { client },
            localPreferences = sessionStore,
            scope = applicationIOScope,
            hooks = DesktopAccountSessionHooks(),
            remoteSignerMetadata = REMOTE_SIGNER_METADATA,
            signerRelayRouting = torEvaluatorFlow,
            remoteSignerAuthPrompts = remoteSignerAuthPrompts,
            localSignerPort = JvmLocalSignerPort,
        )

    /**
     * NIP-5F: Amethyst as the signer of the other programs on this computer, on its Unix socket,
     * asking through the same windows as the NIP-46 bunker. Off until the user turns it on.
     */
    val localSignerServer =
        LocalSignerServerState(
            port = JvmLocalSignerPort,
            host =
                LocalSignerHost(
                    accounts = { accountsCache.accounts.value.values },
                    activeAccount = { sessionManager.loggedInAccount()?.signer?.pubKey },
                    clientStore = nip46ClientStore,
                    consent = nip46Consent,
                ),
            settings = sharedSettingsStore,
            scope = applicationIOScope,
        )

    /** Whether the main window has the focus; the account on screen holds its toasts back meanwhile. */
    val mainWindowFocused = MutableStateFlow(false)

    /** Every saved account that can sign pulls its notifications and raises its own OS notifications. */
    val accountsNotified =
        DesktopAccountsNotified(
            scope = applicationIOScope,
            accountsCache = accountsCache,
            sessionStore = sessionStore,
            subscriptions = AccountSubscriptionRegistry(sources.account),
            notifications = notifications,
            cache = cache,
            windowFocused = mainWindowFocused,
            onScreen =
                sessionManager.accountContent
                    .map { (it as? AccountState.LoggedIn)?.account?.pubKey }
                    .stateIn(applicationIOScope, SharingStarted.Eagerly, null),
            keysReadableSilently =
                keyStorage.status.map { it is KeyStorageStatus.Keyring || (it is KeyStorageStatus.PasswordFile && it.unlocked) },
        )

    private val _appUpdates = MutableStateFlow<AppUpdateManager?>(null)

    /**
     * The updater for this install, once [initiate] has built it off the main thread (reading the
     * install asks dpkg and rpm, and clears old update files); null until then, and for a
     * development run.
     */
    val appUpdates: StateFlow<AppUpdateManager?> = _appUpdates

    /** The updater's "quit so the new version can take over": the window collects it and exits as Quit does. */
    val quitRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Key Backup, the key prompts and the keyring alert, for the shared UI. */
    val keyStorageController by lazy {
        DesktopKeyStorage(
            storage = keyStorage,
            prompts = keyPrompts,
            scope = applicationIOScope,
            keepDeclinedKeys = sessionStore::keepDeclinedKeys,
            reopen = ::openKeysAndLogIn,
        )
    }

    // Before the first login, so a user of the legacy app starts where they left off; again after
    // the user retries the keyring or unlocks the password file. Then, an account already open
    // without the key it keeps (its password skipped, the keychain refused) loads again with it,
    // on [returnTo]: a new session starts a new back stack, which would otherwise open on Home.
    private suspend fun openKeysAndLogIn(returnTo: Route? = null) {
        LegacyDesktopAccountImport(sessionStore, keyStorage, filesDir).start()
        val readOnly = sessionManager.loggedInAccount()?.takeIf { !it.isWriteable() }
        if (readOnly == null) {
            sessionManager.loginWithDefaultAccountIfLoggedOff()
        } else {
            sessionStore
                .reloadWithKey(
                    readOnly.settings.keyPair.pubKey
                        .toNpub(),
                )?.let { sessionManager.startUI(it) { returnTo } }
        }
    }

    /**
     * Logs in with [key] (an nsec, npub, hex key, nprofile or `name@domain`) as a transient account:
     * nothing reaches the keyring, the password file or the account list, so a test run never stops
     * at a key prompt and the profile is left as it was. An unusable key falls back to the saved
     * account, or to the login screen.
     */
    private fun startupLogin(key: String) {
        sessionManager.login(
            key = key,
            password = "",
            transientAccount = true,
            rememberKey = false,
            // A domain's NIP-46 signer would wait on a remote approval; the address stays read-only.
            allowRemoteSigner = false,
        ) { error ->
            Log.e("DesktopAppModules") { "Could not log in with the startup key: ${error ?: "invalid key"}" }
            applicationIOScope.launch { openKeysAndLogIn() }
        }
    }

    /**
     * Signs up as the sign-up screen does with [name]: a new key, Amethyst's default relays (or
     * [startupSignUpRelays] when set) and lists
     * published to the relays, and the follow import to start on. Transient like [startupLogin], so
     * no key prompt; the nsec goes to [SIGNUP_KEY_FILE] (owner-only) for a later run's
     * `AMETHYST_LOGIN` to open the same account.
     */
    private suspend fun startupSignUp(name: String) {
        val relays = startupSignUpRelays.mapNotNull { it.normalizeRelayUrlOrNull() }.toSet()
        if (relays.size != startupSignUpRelays.distinct().size) {
            Log.w("DesktopAppModules") { "Ignoring unparsable sign-up relays in ${startupSignUpRelays.joinToString()}" }
        }
        val account =
            try {
                sessionManager.signUp(name, transientAccount = true, relays = relays.ifEmpty { null })
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                // signUp set the loading screen; without this it would stay there.
                Log.e("DesktopAppModules", "Could not sign up at start", e)
                openKeysAndLogIn()
                return
            }
        val keyFile = File(filesDir, SIGNUP_KEY_FILE)
        try {
            // Restricted while still empty, so the key is never readable by others.
            keyFile.writeText("")
            keyFile.restrictToOwner("DesktopAppModules")
            keyFile.writeText(account.keyPair.privKey!!.toNsec() + "\n")
        } catch (e: IOException) {
            Log.w("DesktopAppModules", "Could not save the signed-up account's key to $keyFile", e)
        }
        Log.i("DesktopAppModules") { "Signed up ${account.keyPair.pubKey.toNpub()} as \"$name\"; its nsec is in $keyFile" }
    }

    /**
     * Adds [startupLocalRelays] to the local relays of the first account that logs in. Local relays
     * are part of the account's outbox, inbox and Global, so the app then sees and reaches whatever
     * lives on them without anything published to public relays.
     */
    private fun addStartupLocalRelays() {
        val relays = startupLocalRelays.mapNotNull { it.normalizeRelayUrlOrNull() }
        if (relays.size != startupLocalRelays.size) {
            Log.w("DesktopAppModules") { "Ignoring unparsable local relays in ${startupLocalRelays.joinToString()}" }
        }
        if (relays.isEmpty()) return
        applicationIOScope.launch {
            val account = sessionManager.accountContent.mapNotNull { (it as? AccountState.LoggedIn)?.account }.first()
            account.saveLocalRelayList((account.localRelayList.flow.value + relays).toList())
            Log.i("DesktopAppModules") { "Local relays of ${account.pubKey.take(8)}: ${account.localRelayList.flow.value.joinToString { it.url }}" }
        }
    }

    /** Writes every account's Marmot receive state; bounded, for the shutdown hook. */
    fun flushMarmotReceivedState() {
        runBlocking {
            withTimeoutOrNull(FLUSH_TIMEOUT_MS) { accountsCache.flushMarmotReceivedState() }
        }
    }

    /**
     * Saves every loaded account's settings now, as [flushUiPrefs] does the UI's: a last-read marker
     * or a setting changed in the last second before quitting is still in the account's debounce.
     * Bounded, so a stuck keychain cannot hold up the exit.
     */
    fun flushAccountSettings() {
        runBlocking {
            withTimeoutOrNull(FLUSH_TIMEOUT_MS) {
                accountsCache.accounts.value.values
                    .forEach { sessionStore.saveAccountSettings(it.settings) }
            }
        }
    }

    private inner class DesktopAccountSessionHooks : AccountSessionHooks {
        override fun cashuCountersFor(npub: String) = this@DesktopAppModules.cashuCountersFor(npub)

        // What one account played must not keep playing, or show in the bar, for the next.
        override fun onSessionEnding() {
            GlobalMediaPlayer.stopVideo()
            GlobalMediaPlayer.stopAudio()
        }

        // A deleted account's parked posts and checkpointed mining jobs must not publish later.
        override suspend fun onAccountRemoved(pubkey: HexKey) {
            scheduledPostStore.removeForAccount(pubkey)
            powPublishQueue.cancelForOwner(pubkey)
            powJobStore.removeForAccount(pubkey)
            frontPageScheduler.forget(pubkey)
            frontPagePrinters.forget(pubkey)
            routstr.forget(pubkey)
            // A login imported from the legacy app may still own a bunker transport key in the keyring.
            try {
                keyStorage.deletePrivateKey(LegacyDesktopAccountImport.bunkerTransportKeyAlias(pubkey.hexToByteArray().toNpub()))
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w("DesktopAppModules", "Could not delete the bunker transport key of a removed account", e)
            }
        }
    }

    // Publishes, across every logged-in account, which relays are DM, trusted or money relays, so
    // the Tor policy can route each one.
    val accountsTorStateConnector = AccountsTorStateConnector(accountsCache, torEvaluatorFlow, applicationIOScope)

    /** The last crash's report, offered to the user on the next start as on Android. */
    val crashReportCache = CrashReportCache(filesDir)

    private val trimmingService = MemoryTrimmingService(cache)

    private val memoryPressureEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Fires when the heap runs high; the account ViewModels drop what they can rebuild. */
    val memoryPressure: Flow<Unit> = memoryPressureEvents

    /**
     * The JVM has no memory-pressure callback, and a desktop session runs for days, so the heap is
     * watched instead, as Android does for the trim it is never sent: above [HEAP_HIGH_WATER] the
     * event cache is pruned and the ViewModels told, at most every [MIN_RECLAIM_INTERVAL_MS].
     */
    private fun startHeapWatchdog() {
        applicationIOScope.launch {
            var lastRunAt = 0L
            while (isActive) {
                delay(HEAP_CHECK_INTERVAL_MS)
                val runtime = Runtime.getRuntime()
                val max = runtime.maxMemory()
                val used = runtime.totalMemory() - runtime.freeMemory()
                val ratio = used.toDouble() / max
                val now = System.nanoTime() / 1_000_000
                if (ratio >= HEAP_HIGH_WATER && now - lastRunAt >= MIN_RECLAIM_INTERVAL_MS) {
                    lastRunAt = now
                    Log.w("DesktopAppModules") { "Heap at ${(ratio * 100).toInt()}% (${used shr 20} MB of ${max shr 20} MB): reclaiming" }
                    memoryPressureEvents.tryEmit(Unit)
                    trimmingService.run(accountsCache.accounts.value.values)
                }
            }
        }
    }

    /** Starts the process-wide work: the saved account's session and the PoW jobs left on disk. */
    fun initiate() {
        startHeapWatchdog()

        // Serves other programs on the signer socket if the user left it on.
        localSignerServer.start()

        // Every account notified, once the first login is in: by then the keyring or the password
        // file has been opened, so the other accounts' keys load without a prompt of their own.
        applicationIOScope.launch {
            sessionManager.accountContent.first { it is AccountState.LoggedIn }
            accountsNotified.start()
        }

        // Starts measuring relay response times from the first connection; it reads its file on
        // creation, so off the main thread.
        applicationIOScope.launch { relayLatencyMonitor }

        // After the computer sleeps, the relay sockets are dead though OkHttp still reports them
        // open: re-dial every relay when a wake is detected. Tor gets the same nudge Android gives
        // it on returning to the foreground: a bootstrap the sleep froze is warm-reset.
        applicationIOScope.launch {
            runSleepResumeMonitor { asleepMs ->
                torManager.onReturnToForeground(asleepMs)
                client.reconnect(onlyIfChanged = false, ignoreRetryDelays = true)
            }
        }

        // Resumes PoW mining jobs checkpointed before the last exit, for every loaded account.
        // Idempotent (the queue dedupes by job id), so re-emissions are safe.
        powJobRestorer?.let { restorer ->
            applicationIOScope.launch {
                accountsCache.accounts.collect { loaded ->
                    loaded.values.forEach { restorer.restore(it) }
                }
            }
        }

        // Dials the logged-in account's relays as soon as it loads, while the window is still
        // composing the shell whose subscriptions will ask them: the TLS handshakes overlap the
        // first composition instead of following it.
        applicationIOScope.launch {
            val preconnect = AccountRelayPreconnect(client, applicationIOScope)
            sessionManager.accountContent
                .map { (it as? AccountState.LoggedIn)?.account }
                .distinctUntilChanged()
                .collect { account -> account?.let { preconnect.preconnect(it) } }
        }

        applicationIOScope.launch {
            when {
                startupKey != null -> startupLogin(startupKey)
                startupSignUpName != null -> startupSignUp(startupSignUpName)
                else -> openKeysAndLogIn()
            }
        }

        if (startupLocalRelays.isNotEmpty()) addStartupLocalRelays()

        calendarReminders.start()
        frontPageScheduler.start()
        routstr.start(accountsCache.accounts)

        // Web of Trust: Android brings the active account's network index up to date each time
        // the app comes to the foreground, and once a day from a worker. A desktop window stays
        // open for days, so check on login and then every hour; a no-op unless a sync is due. A
        // failed run retries by itself, sooner (TrustNetworkState, TrustNetworkRecheck).
        applicationIOScope.launch {
            sessionManager.accountContent
                .map { (it as? AccountState.LoggedIn)?.account }
                .distinctUntilChanged()
                .collectLatest { account -> account?.trustNetwork?.checkPeriodically() }
        }

        // Catches the active account's local relays up on login and every few hours after.
        applicationIOScope.launch {
            keepLocalRelaysSynced(sessionManager.accountContent.map { (it as? AccountState.LoggedIn)?.account })
        }

        applicationIOScope.launch {
            val updates =
                DesktopAppUpdates.create(
                    appVersion = appVersion,
                    channel = InstallChannel.detect(),
                    client = client,
                    downloadClient = roleBasedHttpClientBuilder::okHttpClientForVideo,
                    apiClient = roleBasedHttpClientBuilder::okHttpClientForPreview,
                    settings = sharedSettingsStore,
                    updatesDir = File(filesDir, "updates"),
                    scope = applicationIOScope,
                    quit = { quitRequests.tryEmit(Unit) },
                )
            _appUpdates.value = updates
            updates?.start()
        }
    }

    companion object {
        // As on Android (see its AppModules): 70% leaves real headroom; once a minute is cheap; a
        // prune that frees little must not spin.
        private const val HEAP_HIGH_WATER = 0.70
        private const val HEAP_CHECK_INTERVAL_MS = 60_000L
        private const val MIN_RECLAIM_INTERVAL_MS = 120_000L
        private const val FLUSH_TIMEOUT_MS = 3_000L

        /** Where [startupSignUp] leaves the new account's nsec, in the profile folder. */
        const val SIGNUP_KEY_FILE = "signup.nsec"

        /** What a NIP-46 remote signer shows when this app asks to connect. */
        val REMOTE_SIGNER_METADATA = BunkerClientMetadata(name = "Amethyst Desktop", url = "https://amethyst.social", image = "https://raw.githubusercontent.com/vitorpamplona/amethyst/refs/heads/main/icon.png")
    }
}

/**
 * Keeps a report of any uncaught exception in [filesDir], where [DesktopAppModules.crashReportCache]
 * hands it to the user on the next start. Installed before the modules are built, so a crash
 * while building them is kept too.
 */
fun installDesktopCrashReporter(
    filesDir: File,
    appVersion: String,
) {
    Thread.setDefaultUncaughtExceptionHandler(
        UnexpectedCrashSaver(
            CrashReportCache(filesDir),
            ReportAssembler(
                versionLine = "$appVersion-DESKTOP",
                deviceRows =
                    listOf(
                        "OS" to "${System.getProperty("os.name")} ${System.getProperty("os.version")}",
                        "Arch" to System.getProperty("os.arch").orEmpty(),
                        "Java" to "${System.getProperty("java.vendor")} ${System.getProperty("java.version")}",
                    ),
            ),
        ),
    )
}

private const val RELAY_HEALTH_FILE = "relay_health.json"

/**
 * A comma-separated list of MLS ciphersuite ids for Marmot (`0x0001` alone opts out of the
 * post-quantum `0x0020`) that overrides every account's own post-quantum setting; developer and
 * test use only. Unset, each account runs what its setting says ([MarmotCiphersuites.DEFAULT]
 * unless the user turned it off).
 */
internal const val MARMOT_CIPHERSUITES_ENV = "AMETHYST_MARMOT_CIPHERSUITES"

/**
 * The ids [value] lists (`0x0020` or `32`), `0x0001` always first; null (each account's setting)
 * when blank or unreadable.
 */
internal fun marmotCiphersuitesFromEnv(value: String?): List<Int>? {
    val ids =
        value
            ?.split(',')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.map { item -> if (item.startsWith("0x", ignoreCase = true)) item.drop(2).toIntOrNull(16) else item.toIntOrNull() }
            .orEmpty()
    if (ids.isEmpty()) return null
    if (ids.any { it == null }) {
        Log.w("DesktopAppModules") { "$MARMOT_CIPHERSUITES_ENV=$value is not a list of ciphersuite ids; each account runs its own post-quantum setting" }
        return null
    }
    return (listOf(MlsCiphersuite.DEFAULT.id) + ids.filterNotNull()).distinct()
}
