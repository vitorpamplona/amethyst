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
package com.vitorpamplona.amethyst.web

import com.vitorpamplona.agents.agentFile
import com.vitorpamplona.amethyst.commons.account.AccountCacheState
import com.vitorpamplona.amethyst.commons.account.AccountSessionHooks
import com.vitorpamplona.amethyst.commons.account.AccountSessionManager
import com.vitorpamplona.amethyst.commons.account.AccountState
import com.vitorpamplona.amethyst.commons.account.BrowserAccountStores
import com.vitorpamplona.amethyst.commons.account.StoreAccountSessionStore
import com.vitorpamplona.amethyst.commons.assistant.AssistantRuntime
import com.vitorpamplona.amethyst.commons.browser.BrowserHistoryRegistry
import com.vitorpamplona.amethyst.commons.browser.BrowserIconRegistry
import com.vitorpamplona.amethyst.commons.cashu.DataStoreCashuCounterStore
import com.vitorpamplona.amethyst.commons.connectedApps.DataStoreNostrSignerPermissionStore
import com.vitorpamplona.amethyst.commons.connectedApps.nip46.DataStoreNip46ClientStore
import com.vitorpamplona.amethyst.commons.cordn.SecretEncryptionCordnBlobCipher
import com.vitorpamplona.amethyst.commons.favorites.FavoriteAppsRegistry
import com.vitorpamplona.amethyst.commons.frontpage.DataStoreFrontPageInstallStore
import com.vitorpamplona.amethyst.commons.frontpage.DataStoreFrontPageModelMemory
import com.vitorpamplona.amethyst.commons.frontpage.DataStoreFrontPageScheduleStore
import com.vitorpamplona.amethyst.commons.frontpage.FrontPageEditionStore
import com.vitorpamplona.amethyst.commons.frontpage.FrontPageInstallInfo
import com.vitorpamplona.amethyst.commons.frontpage.FrontPagePrinters
import com.vitorpamplona.amethyst.commons.frontpage.InAppFrontPageScheduler
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.frontpage.FrontPageSystemNotifier
import com.vitorpamplona.amethyst.commons.graph.AppGraph
import com.vitorpamplona.amethyst.commons.graph.PlatformFactories
import com.vitorpamplona.amethyst.commons.keystorage.KeyStorageController
import com.vitorpamplona.amethyst.commons.keystorage.KeyStoragePrompts
import com.vitorpamplona.amethyst.commons.keystorage.SecureKeyStorage
import com.vitorpamplona.amethyst.commons.keystorage.SecureKeyStorageVault
import com.vitorpamplona.amethyst.commons.localSigner.LocalSignerPort
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.amethyst.commons.model.UiSettings
import com.vitorpamplona.amethyst.commons.model.UiSettingsFlow
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.cache.MemoryTrimmingService
import com.vitorpamplona.amethyst.commons.model.dock.DockLayoutPreferences
import com.vitorpamplona.amethyst.commons.model.marmot.MarmotGroupNotifier
import com.vitorpamplona.amethyst.commons.model.marmot.devices.MarmotHistoryBlobs
import com.vitorpamplona.amethyst.commons.model.marmot.devices.marmotHistoryBlobsOf
import com.vitorpamplona.amethyst.commons.model.nip03Timestamp.OtsSettings
import com.vitorpamplona.amethyst.commons.model.nip03Timestamp.TorAwareKtorOtsResolverBuilder
import com.vitorpamplona.amethyst.commons.model.preferences.AppPreferenceStores
import com.vitorpamplona.amethyst.commons.model.preferences.DrawerSectionCollapsePreferences
import com.vitorpamplona.amethyst.commons.model.preferences.NamecoinSettingsStore
import com.vitorpamplona.amethyst.commons.model.preferences.OtsSettingsStore
import com.vitorpamplona.amethyst.commons.model.preferences.PaneWidthPreferences
import com.vitorpamplona.amethyst.commons.model.preferences.UiSettingsStore
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationDismissal
import com.vitorpamplona.amethyst.commons.napplet.permissions.DataStoreNappletPermissionStore
import com.vitorpamplona.amethyst.commons.napplet.permissions.NappletPermissionLedger
import com.vitorpamplona.amethyst.commons.privacylock.DataStorePrivacyLockSettings
import com.vitorpamplona.amethyst.commons.privacylock.hidesPrivateMessages
import com.vitorpamplona.amethyst.commons.relayClient.RelayDialParking
import com.vitorpamplona.amethyst.commons.relayClient.RelayProxyClientConnector
import com.vitorpamplona.amethyst.commons.relayClient.connectionlimit.RelayPriorities
import com.vitorpamplona.amethyst.commons.relayClient.connectionlimit.relayPrioritiesFlow
import com.vitorpamplona.amethyst.commons.relayClient.diagnostics.relayFrameDecoder
import com.vitorpamplona.amethyst.commons.relays.eventsync.FileCopyCheckpoints
import com.vitorpamplona.amethyst.commons.relays.nip11RelayInfo.Nip11CachedRetriever
import com.vitorpamplona.amethyst.commons.scheduledposts.ScheduledPostStore
import com.vitorpamplona.amethyst.commons.service.AppForeground
import com.vitorpamplona.amethyst.commons.service.UsageCounter
import com.vitorpamplona.amethyst.commons.service.connectivity.networkIdentityChanges
import com.vitorpamplona.amethyst.commons.service.georelay.GeoRelay
import com.vitorpamplona.amethyst.commons.service.georelay.KtorGeoRelayCsvLoader
import com.vitorpamplona.amethyst.commons.service.http.DualKtorClients
import com.vitorpamplona.amethyst.commons.service.http.EncryptionKeyCache
import com.vitorpamplona.amethyst.commons.service.http.KtorEsploraTransport
import com.vitorpamplona.amethyst.commons.service.http.KtorLnurlTransport
import com.vitorpamplona.amethyst.commons.service.http.KtorMintTransport
import com.vitorpamplona.amethyst.commons.service.http.KtorNip05Fetcher
import com.vitorpamplona.amethyst.commons.service.http.KtorWebSocket
import com.vitorpamplona.amethyst.commons.service.http.RoleBasedKtorClients
import com.vitorpamplona.amethyst.commons.service.http.browserHttpClient
import com.vitorpamplona.amethyst.commons.service.http.uploadHttpPort
import com.vitorpamplona.amethyst.commons.service.pow.PoWJobStore
import com.vitorpamplona.amethyst.commons.service.pow.PoWPublishQueue
import com.vitorpamplona.amethyst.commons.service.pow.PowJobRestorer
import com.vitorpamplona.amethyst.commons.service.upload.BlossomClient
import com.vitorpamplona.amethyst.commons.service.upload.blossom.BlossomMirrorQueue
import com.vitorpamplona.amethyst.commons.service.upload.blossom.bud10.BlossomUriResolver
import com.vitorpamplona.amethyst.commons.service.uploads.BrowserUploadFiles
import com.vitorpamplona.amethyst.commons.service.uploads.BrowserVideoTranscoder
import com.vitorpamplona.amethyst.commons.service.uploads.MediaUploader
import com.vitorpamplona.amethyst.commons.service.uploads.SkiaImageTranscoder
import com.vitorpamplona.amethyst.commons.service.uploads.StillImageMediaUploader
import com.vitorpamplona.amethyst.commons.service.uploads.nip96.HttpPortNip96
import com.vitorpamplona.amethyst.commons.state.UiSettingsState
import com.vitorpamplona.amethyst.commons.tor.TorRelayState
import com.vitorpamplona.amethyst.commons.tor.TorSettings
import com.vitorpamplona.amethyst.commons.tor.TorSettingsFlow
import com.vitorpamplona.amethyst.commons.tor.TorType
import com.vitorpamplona.amethyst.commons.ui.actions.uploads.pickedFileName
import com.vitorpamplona.amethyst.commons.ui.components.animated.AnimatedImageFetcher
import com.vitorpamplona.amethyst.commons.ui.components.animated.DecryptingAnimatedImageFetcher
import com.vitorpamplona.amethyst.commons.ui.connectedApps.consent.QueuedNip46Consent
import com.vitorpamplona.amethyst.commons.util.BrowserStorageException
import com.vitorpamplona.amethyst.commons.util.PersistentFiles
import com.vitorpamplona.amethyst.commons.util.isDebug
import com.vitorpamplona.amethyst.commons.util.platformTempDirectory
import com.vitorpamplona.amethyst.commons.wot.network.checkPeriodically
import com.vitorpamplona.amethyst.web.call.WebCallCoordinator
import com.vitorpamplona.amethyst.web.napplet.WebNappletHost
import com.vitorpamplona.cordn.client.CordnBlobCipher
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip03Timestamp.ots.OtsBlockHeightCache
import com.vitorpamplona.quartz.nip05DnsIdentifiers.Nip05Client
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.ElectrumxServer
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.IElectrumXClient
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.NameShowResult
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.NamecoinNameResolver
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerClientMetadata
import com.vitorpamplona.quartz.utils.Log
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsBytes
import io.ktor.http.isSuccess
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import okio.Path
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** The settings the first frame needs. A page can't block on a read, so they are loaded before [WebAppModules] exists. */
class WebStartupSettings(
    val ui: UiSettings,
    val privacyLock: DataStorePrivacyLockSettings.Snapshot,
    val ots: OtsSettings,
)

/**
 * The web's service graph: the shared [AppGraph] on the browser's transports (`fetch` and `WebSocket`
 * through Ktor) and storage. There is no Tor (a page can't pick a proxy), no scheduled posts
 * and no in-app browser. Built by [load], once the browser's storage is open.
 */
class WebAppModules private constructor(
    val applicationIOScope: CoroutineScope,
    val appStores: AppPreferenceStores,
    startup: WebStartupSettings,
) {
    val filesPath: Path = PersistentFiles.filesDirectory

    private val sharedSettingsStore get() = appStores.sharedSettings()

    val uiPrefs: UiSettingsFlow = UiSettingsFlow.build(startup.ui)

    init {
        @OptIn(FlowPreview::class)
        uiPrefs.propertyWatchFlow
            .debounce(UI_PREFS_SAVE_DEBOUNCE_MS)
            .distinctUntilChanged()
            .onEach { UiSettingsStore(sharedSettingsStore).save(it) }
            .launchIn(applicationIOScope)
    }

    val privacyLockSettings = DataStorePrivacyLockSettings(startup.privacyLock, sharedSettingsStore, applicationIOScope)

    val namecoinPrefs by lazy { NamecoinSettingsStore(sharedSettingsStore, applicationIOScope) }
    val otsPrefs = OtsSettingsStore(sharedSettingsStore, startup.ots)
    val drawerSectionCollapsePrefs = DrawerSectionCollapsePreferences(sharedSettingsStore, applicationIOScope)
    val paneWidthPrefs = PaneWidthPreferences(sharedSettingsStore, applicationIOScope)
    val dockLayoutPrefs = DockLayoutPreferences(sharedSettingsStore, applicationIOScope)

    /** Whether the tab is shown. A hidden tab keeps running, but the browser slows its timers. */
    val isForeground: StateFlow<Boolean> =
        visibilityChanges()
            .map { isPageVisible() }
            .stateIn(applicationIOScope, SharingStarted.Eagerly, isPageVisible())

    val connectivity = WebConnectivity(applicationIOScope)

    val uiState = UiSettingsState(uiPrefs, connectivity.isMobileOrFalse, applicationIOScope)

    /** Off, and not kept: a page can't choose a proxy. */
    val torSettings: TorSettingsFlow = TorSettingsFlow.build(TorSettings(torType = TorType.OFF))

    val torRelayState = TorRelayState(torSettings, applicationIOScope)

    val httpClients =
        DualKtorClients(
            proxyPort = MutableStateFlow(null),
            sessionBypass = MutableStateFlow(false),
            scope = applicationIOScope,
            build = ::browserHttpClient,
        )

    val roleBasedHttpClientBuilder = RoleBasedKtorClients(httpClients, torSettings)

    // Relays that keep failing wait out a parking that outlives their relay client (see RelayDialParking).
    val relayDialParking = RelayDialParking()

    /** A browser may refuse the page more sockets (Brave Shields does from the 31st): what is left is shared out here. */
    val connectionLimit: WebConnectionLimit =
        WebConnectionLimit(
            scope = applicationIOScope,
            store = sharedSettingsStore,
            parking = relayDialParking,
            client = { graph.client },
        )

    private val browserWebsocketBuilder =
        KtorWebSocket.Builder(
            httpClient = { httpClients.direct },
            scope = applicationIOScope,
        )

    val websocketBuilder = connectionLimit.budget.onDemand(browserWebsocketBuilder)

    // For the app's pool and side clients only; crawls and the user's own checks dial [websocketBuilder].
    private val sideWebsocketBuilder = relayDialParking.wrap(websocketBuilder)
    private val poolWebsocketBuilder = relayDialParking.wrap(connectionLimit.budget.forPool(browserWebsocketBuilder))

    val keyCache = EncryptionKeyCache()

    private val uploadPort = uploadHttpPort(roleBasedHttpClientBuilder::ktorClientForUploads)

    val blossom by lazy { BlossomClient(uploadPort) }

    val blossomResolver by lazy { webBlossomResolver(this) }

    /** Pictures are re-encoded by Skia, videos by the browser. Their files are in the page's memory, videos aside. */
    val mediaUploader: MediaUploader by lazy {
        val tempDir = platformTempDirectory / "uploads"
        StillImageMediaUploader(
            blossom = blossom,
            nip96 = HttpPortNip96(uploadPort),
            tempDir = tempDir,
            transcoder = SkiaImageTranscoder,
            pickedName = ::pickedFileName,
            videos = BrowserVideoTranscoder(tempDir),
            files = BrowserUploadFiles,
        )
    }

    /** A picture's bytes, or null when it can't be fetched. */
    internal suspend fun downloadImageBytes(url: String): ByteArray? = downloadBytes(url, roleBasedHttpClientBuilder.ktorClientForImage(url))

    /** The same for a video or an audio file. */
    internal suspend fun downloadVideoBytes(url: String): ByteArray? = downloadBytes(url, roleBasedHttpClientBuilder.ktorClientForVideo(url))

    private suspend fun downloadBytes(
        url: String,
        client: HttpClient,
    ): ByteArray? =
        try {
            val address = if (BlossomUriResolver.isBlossomUri(url)) blossomResolver.findServers(url)?.serverUrl ?: return null else url
            val response = client.get(address)
            if (response.status.isSuccess()) response.bodyAsBytes() else null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Download of $url failed", e)
            null
        }

    init {
        WebImageLoaderSetup.setup(httpClients.direct, keyCache, ::downloadImageBytes) { blossomResolver }
        AnimatedImageFetcher.installed = DecryptingAnimatedImageFetcher(keyCache, ::downloadImageBytes)
    }

    /** `.bit` names need ElectrumX's raw TLS sockets, which a page doesn't have: nothing resolves. */
    val namecoinResolver =
        NamecoinNameResolver(
            electrumxClient =
                object : IElectrumXClient {
                    override suspend fun nameShowWithFallback(
                        identifier: String,
                        servers: List<ElectrumxServer>,
                    ): NameShowResult? = null
                },
            serverListProvider = { emptyList() },
        )

    val nip05Client by lazy {
        Nip05Client(
            fetcher = KtorNip05Fetcher(roleBasedHttpClientBuilder::ktorClientForNip05),
            namecoinResolverBuilder = { namecoinResolver },
        )
    }

    val lnurlTransport = KtorLnurlTransport(roleBasedHttpClientBuilder::ktorClientForMoney)

    val nip11Cache by lazy { Nip11CachedRetriever { httpClients.direct } }

    // Read here, where `isDebug` still names the build's flag: inside the platform object below it
    // would name that object's own member.
    private val debugBuild = isDebug

    /** What only the web makes for the shared graph, or declines. */
    private val platform =
        object : PlatformFactories {
            override val scope get() = applicationIOScope
            override val isDebug get() = debugBuild
            override val appVersion get() = WebBuildInfo.VERSION_NAME
            override val filesDir get() = filesPath
            override val sharedSettingsStore get() = this@WebAppModules.sharedSettingsStore

            // A hidden tab is not in front: nobody is told that the user is online there.
            override val appForeground get() = AppForeground.of(isForeground)

            override fun baseRelayClient(): INostrClient =
                NostrClient(poolWebsocketBuilder, applicationIOScope, relayFrameDecoder())
                    .also { relayDialParking.attach(it) }
                    .also { it.expectsAuthChallenge = { relay -> nip11Cache.promisesAuthChallenge(relay) } }

            override val dialParking get() = this@WebAppModules.relayDialParking

            override val sideClientBuilder: () -> INostrClient = { NostrClient(sideWebsocketBuilder) }

            // A browser has no Tor: every relay is direct.
            override val torRelayState: TorRelayState? = null

            override val signerRelayRouting get() = connectionLimit.signIns
            override val nip11Cache get() = this@WebAppModules.nip11Cache
            override val nip05Client get() = this@WebAppModules.nip05Client

            // The page's files are in memory too: the bytes stay in their event, which can be dropped.
            override fun nip95Directory() = null

            override val usageCounter = UsageCounter.None
            override val lnurlTransport get() = this@WebAppModules.lnurlTransport
            override val esploraTransport = KtorEsploraTransport(roleBasedHttpClientBuilder::ktorClientForMoney)

            override fun customBitcoinExplorerUrl() = otsPrefs.current.normalizedUrl()

            override fun usesTorForMoney(url: String) = false

            override val geoRelayDirectoryLoader: suspend () -> List<GeoRelay> = { KtorGeoRelayCsvLoader(roleBasedHttpClientBuilder::ktorClientForRelayDirectory).fetch() }

            override val sessionStore get() = this@WebAppModules.sessionStore

            override suspend fun saveAccountSettings(settings: AccountSettings) = sessionStore.saveAccountSettings(settings)

            override val sessionHooks: AccountSessionHooks by lazy { SessionHooks() }

            override fun geolocation() = deviceLocation.geohashStateFlow

            override val cashuMintTransport = KtorMintTransport(roleBasedHttpClientBuilder::ktorClientForMoney)

            override fun externalSigner(
                pubKey: HexKey,
                packageName: String,
            ): NostrSigner? = WebExtensionSigner.signerFor(pubKey, packageName)

            override val cordnBlobCipher: () -> CordnBlobCipher = { SecretEncryptionCordnBlobCipher() }

            override fun otsResolver() = otsResolverBuilder.build()

            override val encryptionKeyCache get() = keyCache

            override fun marmotNotifier(): MarmotGroupNotifier = notifications.groups

            override val nip46Consent get() = this@WebAppModules.nip46Consent

            override fun geohashIdentityStore(pubKey: HexKey) = sessionStore.geohashIdentityStore(pubKey)

            override val accountStores = BrowserAccountStores

            override fun powQueue() = powPublishQueue

            override fun meterSigner(signer: NostrSigner): NostrSigner = signer

            override val signerPermissionStore get() = this@WebAppModules.signerPermissionStore
            override val nip46ClientStore get() = this@WebAppModules.nip46ClientStore
            override val remoteSignerMetadata = REMOTE_SIGNER_METADATA

            // NIP-5F is a desktop socket.
            override val localSignerPort: LocalSignerPort? = null

            override val marmotHistoryBlobs: (Account) -> MarmotHistoryBlobs? = { account -> marmotHistoryBlobsOf(account, roleBasedHttpClientBuilder) }

            // Beside the private keys, under the same password, and only where the user keeps one.
            override val marmotPqSeedStore by lazy { keyStorage.pqSeedStore() }

            override val marmotCiphersuites: List<Int>? = null

            override fun canDownloadLargeFiles() = !connectivity.isMeteredOrMobileNow()

            override fun asksBeforeLargeDownloads() = !describesConnection()

            override fun onAccountCreated(account: Account) {}
        }

    val graph: AppGraph = AppGraph(platform)

    val relayConnector =
        RelayProxyClientConnector(
            torEvaluator = torRelayState.flow,
            torConnection = httpClients.torRoute,
            clearConnection = httpClients.directRoute,
            connectivityStatus = connectivity.status,
            torBootstrapped = flowOf(false),
            client = graph.client,
            scope = applicationIOScope,
            dialParking = relayDialParking,
        )

    val signerPermissionStore by lazy { DataStoreNostrSignerPermissionStore(appStores) }

    /** What the NIP-46 bunker asks the user; [WebAppRoot] shows it. */
    val nip46Consent by lazy { QueuedNip46Consent(clientStore = { nip46ClientStore }) }

    val nip46ClientStore by lazy { DataStoreNip46ClientStore(appStores.getDataStore(DataStoreNip46ClientStore.FILE_NAME)) }

    val favoriteApps by lazy { FavoriteAppsRegistry(appStores.getDataStore(FavoriteAppsRegistry.FILE_NAME), applicationIOScope).also { it.init() } }

    val browserHistory by lazy { BrowserHistoryRegistry(appStores.getDataStore(BrowserHistoryRegistry.FILE_NAME), applicationIOScope).also { it.init() } }

    val browserIcons by lazy { BrowserIconRegistry({ PersistentFiles.cacheDirectory / BrowserIconRegistry.DIR }, applicationIOScope).also { it.init() } }

    val nappletPermissionLedger by lazy {
        val accountScope = { sessionManager.loggedInAccount()?.pubKey ?: "" }
        NappletPermissionLedger(DataStoreNappletPermissionStore(appStores.getDataStore("napplet_permissions"), accountScope), accountScope)
    }

    // AppServices needs a store, so it exists and stays empty: WebAccountViewModelHost does not
    // expose it, which hides scheduling in the composer, and WebAppRoot withdraws the screen.
    val scheduledPostStore = ScheduledPostStore(filesPath / "scheduled_posts.json")

    // Posts still mining when the page closes go on at the next visit.
    private val powJobStore = PoWJobStore(filesPath / PoWJobStore.FILE_NAME, applicationIOScope)

    val powPublishQueue by lazy { PoWPublishQueue(scope = applicationIOScope, maxConcurrent = 1, minerThreads = 1, persistence = powJobStore) }

    private val powJobRestorer by lazy { PowJobRestorer(powPublishQueue, powJobStore, scheduledPostStore) }

    val blossomMirrorQueue by lazy { BlossomMirrorQueue(scope = applicationIOScope, clientFor = { blossom }) }

    private val otsResolverBuilder by lazy {
        TorAwareKtorOtsResolverBuilder(
            client = roleBasedHttpClientBuilder::ktorClientForMoney,
            isTorActive = { false },
            cache = OtsBlockHeightCache(),
            customExplorerUrl = { otsPrefs.current.normalizedUrl() },
        )
    }

    private fun cashuCountersFor(npub: String) = DataStoreCashuCounterStore(appStores.getDataStore("cashu_$npub"))

    private val keyPrompts = KeyStoragePrompts()

    /** Private keys, each encrypted under a password that is typed once per visit. */
    private val keyStorage = SecureKeyStorage.create().also { it.prompts = keyPrompts }

    val sessionStore =
        StoreAccountSessionStore(
            rootFilesDir = { filesPath },
            appStores = appStores,
            keyVault = SecureKeyStorageVault(keyStorage),
            scope = applicationIOScope,
            cashuCounters = ::cashuCountersFor,
            keyPrompts = keyPrompts,
        )

    internal val deviceLocation by lazy { webDeviceLocation(applicationIOScope, isForeground) }

    // Built here, once every piece the graph's platform object reads for it is set.
    val accountsCache: AccountCacheState = graph.accountsCache

    val sessionManager: AccountSessionManager = graph.sessionManager

    /** The password prompts, and Key Backup's Unlock and Save keys, for the shared UI. */
    val keyStorageController: KeyStorageController by lazy { WebKeyStorage(keyStorage, keyPrompts, sessionStore, sessionManager, applicationIOScope) }

    /** The audio room the user is in (NIP-53 nests): its sound, and its screen over the app. */
    val nestRooms by lazy { WebNestRoomCoordinator(roleBasedHttpClientBuilder, connectivity.status, calls.active.map { it != null }, applicationIOScope) }

    /** Napplets, nSites and webxdc apps, in sandboxed frames of the page. */
    internal val nappletHost by lazy { WebNappletHost(this) }

    val notifications: WebNotifications =
        WebNotifications(
            scope = applicationIOScope,
            store = sharedSettingsStore,
            accountContent = sessionManager.accountContent,
            privateMessagesLocked = privacyLockSettings::hidesPrivateMessages,
            userFinder = { graph.sources.userFinder },
        ).also { it.start() }

    /** Voice and video calls, over the browser's own WebRTC. */
    val calls by lazy { WebCallCoordinator(notifications, connectivity.status.networkIdentityChanges()) }

    init {
        startCalendarReminders(appStores, notifications, graph, applicationIOScope)
    }

    init {
        applicationIOScope.launchSignerAlerts(nip46Consent.queues, notifications)
    }

    /** The Amethyst assistant: one conversation on the user's own AI key, as on Android (no agent program runs here). */
    val assistant by lazy { AssistantRuntime(agentFile((filesPath / "assistant").toString()), filesPath / "assistant-sessions") }

    val routstr = webRoutstr(this).also { it.start(accountsCache.accounts) }

    /** The Observer: each account's front page, printed here while the tab is open, as on desktop. */
    val frontPagePrinters by lazy {
        FrontPagePrinters(
            http = roleBasedHttpClientBuilder,
            memory = DataStoreFrontPageModelMemory(appStores),
            store = FrontPageEditionStore(filesPath / FrontPageEditionStore.FOLDER),
            schedules = DataStoreFrontPageScheduleStore(appStores),
            notifier = FrontPageSystemNotifier(notifications.settings) { notifications.dispatcher.also { it.refreshPermission() } },
            installs = DataStoreFrontPageInstallStore(appStores),
            // How this browser appears in the reader's synced schedule ("Web (Firefox)").
            installInfo = FrontPageInstallInfo(name = webInstallName(), app = "amethyst-web"),
        )
    }

    /** The morning edition: a timer per account while the tab is open, nothing once it closes. */
    val frontPageScheduler by lazy { InAppFrontPageScheduler(frontPagePrinters, accountsCache.accounts, applicationIOScope) }

    init {
        frontPageScheduler.start()
    }

    init {
        applicationIOScope.launch { powJobRestorer.restoreAsAccountsLoad(accountsCache.accounts) }
    }

    // Web of Trust: keeps the active account's network index up to date while the tab is shown, as iOS does.
    init {
        applicationIOScope.launch {
            combine(isForeground, sessionManager.accountContent) { foreground, state ->
                if (foreground) (state as? AccountState.LoggedIn)?.account else null
            }.distinctUntilChanged()
                .collectLatest { account -> account?.trustNetwork?.checkPeriodically() }
        }
    }

    init {
        @OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
        connectionLimit.follow(
            sessionManager.accountContent
                .map { (it as? AccountState.LoggedIn)?.account }
                .distinctUntilChanged()
                .flatMapLatest { account -> account?.let { relayPrioritiesFlow(it).debounce(RELAY_PRIORITIES_DEBOUNCE_MS) } ?: flowOf(RelayPriorities.EMPTY) },
        )
    }

    private inner class SessionHooks : AccountSessionHooks {
        override fun cashuCountersFor(npub: String) = this@WebAppModules.cashuCountersFor(npub)

        override fun onSessionEnding() = calls.leaveCall()

        override suspend fun onAccountRemoved(pubkey: HexKey) {
            powPublishQueue.cancelForOwner(pubkey)
            powJobStore.removeForAccount(pubkey)
            routstr.forget(pubkey)
            frontPageScheduler.forget(pubkey)
            frontPagePrinters.forget(pubkey)
            nappletHost.removeAccount(pubkey)
            notifications.dispatcher.dismiss(NotificationDismissal.OfAccount(pubkey))
            FileCopyCheckpoints.ofAccount(filesPath, pubkey).clear()
        }
    }

    private val memoryPressureEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Fires when the page nears its memory limit; the account ViewModels drop what they can rebuild. */
    val memoryPressure: Flow<Unit> = memoryPressureEvents.asSharedFlow()

    private val trimmingService = MemoryTrimmingService(LocalCache)

    // A hidden tab is the first one a browser closes for memory, and it may never run again: save
    // what a crash would lose, then prune the cache, as the other apps do in the background.
    init {
        isForeground
            .drop(1)
            .onEach { shown ->
                if (!shown) {
                    accountsCache.flushMarmotReceivedState()
                    flushSettings()
                    storeFiles()
                    trim(underPressure = !canReadMemoryUse && isFullTrimDue())
                }
            }.launchIn(applicationIOScope)

        applicationIOScope.launch {
            while (true) {
                delay(MEMORY_CHECK_INTERVAL)
                if (memoryLimitUsage() < MEMORY_HIGH_WATER) continue
                memoryPressureEvents.tryEmit(Unit)
                trim(underPressure = true)
                delay(MIN_RECLAIM_INTERVAL)
            }
        }
    }

    /** Firefox and Safari don't say how much memory the page uses, so the check below never sees it run low there. */
    private val canReadMemoryUse = memoryLimitUsage() >= 0
    private var lastFullTrim: TimeMark? = null

    private fun isFullTrimDue(): Boolean {
        if (lastFullTrim?.let { it.elapsedNow() < BLIND_RECLAIM_INTERVAL } == true) return false
        lastFullTrim = TimeSource.Monotonic.markNow()
        return true
    }

    /** What changed in the last second is still waiting to be written together with what follows it. */
    private suspend fun flushSettings() {
        try {
            UiSettingsStore(sharedSettingsStore).save(uiPrefs.toSettings())
            accountsCache.accounts.value.values
                .forEach { sessionStore.saveAccountSettings(it.settings) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not save the settings", e)
        }
    }

    private suspend fun storeFiles() =
        try {
            PersistentFiles.flush()
        } catch (e: BrowserStorageException) {
            Log.w(TAG, "The browser did not store the files", e)
        }

    private suspend fun trim(underPressure: Boolean) =
        try {
            trimmingService.run(accountsCache.accounts.value.values, underPressure)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Memory reclaim failed", e)
        }

    companion object {
        private const val TAG = "WebAppModules"

        private const val UI_PREFS_SAVE_DEBOUNCE_MS = 1_000L
        private const val RELAY_PRIORITIES_DEBOUNCE_MS = 2_000L
        private const val MEMORY_HIGH_WATER = 0.70
        private val MEMORY_CHECK_INTERVAL = 30.seconds
        private val MIN_RECLAIM_INTERVAL = 2.minutes
        private val BLIND_RECLAIM_INTERVAL = 10.minutes

        /** How a NIP-46 bunker shows this app when it asks the user to approve it. */
        private val REMOTE_SIGNER_METADATA = BunkerClientMetadata(name = "Amethyst Web", url = "https://amethyst.social", image = "https://raw.githubusercontent.com/vitorpamplona/amethyst/refs/heads/main/icon.png")

        /** Reads what the first frame needs, then builds the app. The browser's storage must be open. */
        suspend fun load(): WebAppModules {
            val scope =
                CoroutineScope(
                    Dispatchers.Default + SupervisorJob() +
                        CoroutineExceptionHandler { _, throwable -> Log.e(TAG, "Uncaught exception in the app scope", throwable) },
                )
            val stores = AppPreferenceStores(rootFilesDir = { PersistentFiles.filesDirectory })
            val shared = stores.sharedSettings()
            val startup =
                WebStartupSettings(
                    ui = UiSettingsStore(shared).load() ?: UiSettingsFlow().toSettings(),
                    privacyLock = DataStorePrivacyLockSettings.load(shared),
                    ots = OtsSettingsStore.load(shared),
                )
            return WebAppModules(scope, stores, startup)
        }
    }
}
