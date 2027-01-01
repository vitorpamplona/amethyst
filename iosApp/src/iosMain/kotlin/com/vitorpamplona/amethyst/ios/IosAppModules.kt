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
package com.vitorpamplona.amethyst.ios

import com.vitorpamplona.agents.agentFile
import com.vitorpamplona.amethyst.commons.account.AccountCacheState
import com.vitorpamplona.amethyst.commons.account.AccountSessionHooks
import com.vitorpamplona.amethyst.commons.account.AccountSessionManager
import com.vitorpamplona.amethyst.commons.account.AccountState
import com.vitorpamplona.amethyst.commons.account.EncryptedFileAccountStores
import com.vitorpamplona.amethyst.commons.account.StoreAccountSessionStore
import com.vitorpamplona.amethyst.commons.account.startup.LocalOnlyNetwork
import com.vitorpamplona.amethyst.commons.account.startup.StartupAccountOptions
import com.vitorpamplona.amethyst.commons.account.startup.StartupAccountRunner
import com.vitorpamplona.amethyst.commons.assistant.AssistantRuntime
import com.vitorpamplona.amethyst.commons.browser.BrowserHistoryRegistry
import com.vitorpamplona.amethyst.commons.browser.BrowserIconRegistry
import com.vitorpamplona.amethyst.commons.browser.BrowserSitePermissionRegistry
import com.vitorpamplona.amethyst.commons.cashu.DataStoreCashuCounterStore
import com.vitorpamplona.amethyst.commons.connectedApps.DataStoreNostrSignerPermissionStore
import com.vitorpamplona.amethyst.commons.connectedApps.nip46.DataStoreNip46ClientStore
import com.vitorpamplona.amethyst.commons.cordn.SecretEncryptionCordnBlobCipher
import com.vitorpamplona.amethyst.commons.favorites.FavoriteAppsRegistry
import com.vitorpamplona.amethyst.commons.frontpage.DataStoreFrontPageInstallStore
import com.vitorpamplona.amethyst.commons.frontpage.DataStoreFrontPageModelMemory
import com.vitorpamplona.amethyst.commons.frontpage.DataStoreFrontPageScheduleStore
import com.vitorpamplona.amethyst.commons.frontpage.FrontPageEditionStore
import com.vitorpamplona.amethyst.commons.frontpage.FrontPagePrinters
import com.vitorpamplona.amethyst.commons.frontpage.PressRelayOverride
import com.vitorpamplona.amethyst.commons.graph.AppGraph
import com.vitorpamplona.amethyst.commons.graph.PlatformFactories
import com.vitorpamplona.amethyst.commons.hosting.HostingSecrets
import com.vitorpamplona.amethyst.commons.keystorage.KeyStoragePrompts
import com.vitorpamplona.amethyst.commons.keystorage.SecureAccountPqSeedStore
import com.vitorpamplona.amethyst.commons.keystorage.SecureKeyStorage
import com.vitorpamplona.amethyst.commons.keystorage.SecureKeyStorageVault
import com.vitorpamplona.amethyst.commons.localSigner.LocalSignerPort
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.amethyst.commons.model.UiSettingsFlow
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.cache.MemoryTrimmingService
import com.vitorpamplona.amethyst.commons.model.dock.DockLayoutPreferences
import com.vitorpamplona.amethyst.commons.model.localRelays.keepLocalRelaysSynced
import com.vitorpamplona.amethyst.commons.model.marmot.MarmotGroupNotifier
import com.vitorpamplona.amethyst.commons.model.marmot.devices.MarmotHistoryBlobs
import com.vitorpamplona.amethyst.commons.model.marmot.devices.marmotHistoryBlobsOf
import com.vitorpamplona.amethyst.commons.model.nip03Timestamp.TorAwareKtorOtsResolverBuilder
import com.vitorpamplona.amethyst.commons.model.payments.InAppWallets
import com.vitorpamplona.amethyst.commons.model.preferences.AppPreferenceStores
import com.vitorpamplona.amethyst.commons.model.preferences.DrawerSectionCollapsePreferences
import com.vitorpamplona.amethyst.commons.model.preferences.NamecoinSettingsStore
import com.vitorpamplona.amethyst.commons.model.preferences.OtsSettingsStore
import com.vitorpamplona.amethyst.commons.model.preferences.PaneWidthPreferences
import com.vitorpamplona.amethyst.commons.model.preferences.TorSettingsStore
import com.vitorpamplona.amethyst.commons.model.preferences.UiSettingsStore
import com.vitorpamplona.amethyst.commons.moderation.notifications.DataStoreNotificationSettings
import com.vitorpamplona.amethyst.commons.moderation.notifications.KindToggles
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationDismissal
import com.vitorpamplona.amethyst.commons.napplet.permissions.DataStoreNappletPermissionStore
import com.vitorpamplona.amethyst.commons.napplet.permissions.NappletPermissionLedger
import com.vitorpamplona.amethyst.commons.privacylock.DataStorePrivacyLockSettings
import com.vitorpamplona.amethyst.commons.relayClient.RelayDialParking
import com.vitorpamplona.amethyst.commons.relayClient.RelayProxyClientConnector
import com.vitorpamplona.amethyst.commons.relayClient.diagnostics.RelayRouteLogger
import com.vitorpamplona.amethyst.commons.relayClient.diagnostics.relayFrameDecoder
import com.vitorpamplona.amethyst.commons.relayClient.reqCommand.RelaySubscriptionsCoordinator
import com.vitorpamplona.amethyst.commons.relays.eventsync.FileCopyCheckpoints
import com.vitorpamplona.amethyst.commons.relays.health.TorCircuitHealthTracker
import com.vitorpamplona.amethyst.commons.relays.nip11RelayInfo.Nip11CachedRetriever
import com.vitorpamplona.amethyst.commons.scheduledposts.ScheduledPostStore
import com.vitorpamplona.amethyst.commons.service.AppForeground
import com.vitorpamplona.amethyst.commons.service.UsageCounter
import com.vitorpamplona.amethyst.commons.service.connectivity.ConnectivityStatus
import com.vitorpamplona.amethyst.commons.service.connectivity.IosConnectivity
import com.vitorpamplona.amethyst.commons.service.connectivity.networkIdentityChanges
import com.vitorpamplona.amethyst.commons.service.georelay.GeoRelay
import com.vitorpamplona.amethyst.commons.service.georelay.KtorGeoRelayCsvLoader
import com.vitorpamplona.amethyst.commons.service.http.ConnectException
import com.vitorpamplona.amethyst.commons.service.http.DualKtorClients
import com.vitorpamplona.amethyst.commons.service.http.EOFException
import com.vitorpamplona.amethyst.commons.service.http.EncryptionKeyCache
import com.vitorpamplona.amethyst.commons.service.http.KtorEsploraTransport
import com.vitorpamplona.amethyst.commons.service.http.KtorHttpPort
import com.vitorpamplona.amethyst.commons.service.http.KtorLnurlTransport
import com.vitorpamplona.amethyst.commons.service.http.KtorMintTransport
import com.vitorpamplona.amethyst.commons.service.http.KtorNip05Fetcher
import com.vitorpamplona.amethyst.commons.service.http.KtorWebSocket
import com.vitorpamplona.amethyst.commons.service.http.LoopbackProbe
import com.vitorpamplona.amethyst.commons.service.http.RoleBasedKtorClients
import com.vitorpamplona.amethyst.commons.service.http.SSLHandshakeException
import com.vitorpamplona.amethyst.commons.service.http.SocketException
import com.vitorpamplona.amethyst.commons.service.http.SocketTimeoutException
import com.vitorpamplona.amethyst.commons.service.http.UnknownHostException
import com.vitorpamplona.amethyst.commons.service.http.darwinHttpClient
import com.vitorpamplona.amethyst.commons.service.pow.PoWJobStore
import com.vitorpamplona.amethyst.commons.service.pow.PoWPublishQueue
import com.vitorpamplona.amethyst.commons.service.pow.PowJobRestorer
import com.vitorpamplona.amethyst.commons.service.pow.platformMinerWorkers
import com.vitorpamplona.amethyst.commons.service.upload.BlossomClient
import com.vitorpamplona.amethyst.commons.service.upload.blossom.BlossomMirrorQueue
import com.vitorpamplona.amethyst.commons.service.uploads.StillImageMediaUploader
import com.vitorpamplona.amethyst.commons.service.uploads.nip96.HttpPortNip96
import com.vitorpamplona.amethyst.commons.state.UiSettingsState
import com.vitorpamplona.amethyst.commons.tor.TorManager
import com.vitorpamplona.amethyst.commons.tor.TorRelayState
import com.vitorpamplona.amethyst.commons.tor.TorService
import com.vitorpamplona.amethyst.commons.tor.TorSettings
import com.vitorpamplona.amethyst.commons.tor.redialTorRelays
import com.vitorpamplona.amethyst.commons.tor.socksReplyMessage
import com.vitorpamplona.amethyst.commons.tor.supportedOn
import com.vitorpamplona.amethyst.commons.tor.torRelayDemand
import com.vitorpamplona.amethyst.commons.ui.components.animated.AnimatedImageFetcher
import com.vitorpamplona.amethyst.commons.ui.components.animated.DecryptingAnimatedImageFetcher
import com.vitorpamplona.amethyst.commons.ui.connectedApps.consent.QueuedNip46Consent
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.frontpage.FrontPageSystemNotifier
import com.vitorpamplona.amethyst.commons.util.isDebug
import com.vitorpamplona.amethyst.commons.viewmodels.NestNetworkChangeBus
import com.vitorpamplona.amethyst.commons.wot.network.checkPeriodically
import com.vitorpamplona.amethyst.ios.calendar.IosCalendarReminders
import com.vitorpamplona.amethyst.ios.call.IosCallCoordinator
import com.vitorpamplona.amethyst.ios.call.IosWebRtc
import com.vitorpamplona.amethyst.ios.napplet.IosNappletHost
import com.vitorpamplona.amethyst.ios.napplet.IosNappletStores
import com.vitorpamplona.amethyst.ios.napplet.IosNappletWebEngine
import com.vitorpamplona.amethyst.ios.nests.IosNestRoomCoordinator
import com.vitorpamplona.amethyst.ios.notifications.IosSocialNotifications
import com.vitorpamplona.amethyst.ios.playback.IosPlaybackPlatform
import com.vitorpamplona.amethyst.ios.playback.NowPlaying
import com.vitorpamplona.amethyst.ios.playback.cache.IosVideoCache
import com.vitorpamplona.amethyst.ios.tor.IosArti
import com.vitorpamplona.cordn.client.CordnBlobCipher
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip03Timestamp.ots.OtsBlockHeightCache
import com.vitorpamplona.quartz.nip05DnsIdentifiers.Nip05Client
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.ElectrumXClient
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerClientMetadata
import com.vitorpamplona.quartz.utils.Log
import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.DarwinHttpRequestException
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsBytes
import io.ktor.http.Url
import io.ktor.http.isSuccess
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath
import platform.Foundation.NSCachesDirectory
import platform.Foundation.NSOSStatusErrorDomain
import platform.Foundation.NSPOSIXErrorDomain
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.NSURLErrorBadServerResponse
import platform.Foundation.NSURLErrorCannotConnectToHost
import platform.Foundation.NSURLErrorCannotFindHost
import platform.Foundation.NSURLErrorClientCertificateRequired
import platform.Foundation.NSURLErrorDNSLookupFailed
import platform.Foundation.NSURLErrorDomain
import platform.Foundation.NSURLErrorNetworkConnectionLost
import platform.Foundation.NSURLErrorSecureConnectionFailed
import platform.Foundation.NSURLErrorTimedOut
import platform.Foundation.NSUserDomainMask
import platform.posix.ECONNREFUSED
import platform.posix.ECONNRESET
import platform.posix.ENOTCONN
import platform.posix.EPIPE
import platform.posix.EPROTO
import platform.posix.ETIMEDOUT
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.coroutines.cancellation.CancellationException
import kotlin.native.runtime.GC
import kotlin.native.runtime.NativeRuntimeApi
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * The iOS service graph: the same shared classes Android's `AppModules` and the desktop's
 * `DesktopAppModules` wire, with the iOS transports (Ktor on NSURLSession, the Keychain).
 *
 * Walking-skeleton scope (plans/2026-10-09-ios-app.md, B0): enough for a read-only `npub` login and
 * the feeds. What is not wired yet throws or stays off, and each such spot names the plan step that
 * fills it. This class is meant to shrink, not grow: A3b moves the wiring all three front ends
 * share into `commons`, and this file then keeps only what is iOS's own.
 */
internal class IosAppModules(
    val appVersion: String,
) {
    val appAgent = "Amethyst-iOS/$appVersion"

    private val exceptionHandler =
        CoroutineExceptionHandler { _, throwable ->
            Log.e("IosAppModules", "Uncaught exception in the app scope", throwable)
        }

    val applicationIOScope = CoroutineScope(Dispatchers.IO + SupervisorJob() + exceptionHandler)

    /**
     * Debug builds only: a test run's account and relays, from the launch environment or arguments
     * (IosDebugStartup). The local-only gate goes up here, before any relay or HTTP client below
     * exists: the simulator shares the Mac's network, so the app itself must keep to its relays.
     */
    val startupOptions: StartupAccountOptions = IosDebugStartup.read()

    init {
        if (startupOptions.localOnly) LocalOnlyNetwork.restrictTo(startupOptions.localOnlyRelays)
        startupOptions.normalizedPressRelay?.let { PressRelayOverride.relay = it }
    }

    /** Application Support: kept across launches and in backups, hidden from the Files app. */
    val filesPath: Path = appFilesPath()

    val appStores = AppPreferenceStores(rootFilesDir = { filesPath })

    /** The Amethyst assistant: one conversation on the user's own AI key, as on Android (no agent program runs here). */
    val assistant by lazy { AssistantRuntime(agentFile((filesPath / ASSISTANT_FOLDER).toString()), filesPath / ASSISTANT_SESSIONS_FOLDER) }

    private val sharedSettingsStore get() = appStores.sharedSettings()

    /** The UI preferences, read before the first frame so the theme and language do not blink. */
    val uiPrefs: UiSettingsFlow =
        // The system's glass tab bar is iOS's own look: on until the user turns it off. Older iOS
        // has no glass bar, and the setting does nothing there.
        UiSettingsFlow.build(
            runBlocking { UiSettingsStore(sharedSettingsStore, nativeBottomBarByDefault = true).load() }
                ?: UiSettingsFlow().toSettings().copy(nativeBottomBar = true),
        )

    // Saved as they change, as the desktop app does: without this, every UI setting (theme,
    // language, the tab bar style) went back to its default when the app restarted.
    @OptIn(FlowPreview::class)
    private val uiPrefsSaving =
        uiPrefs.propertyWatchFlow
            .debounce(UI_PREFS_SAVE_DEBOUNCE_MS)
            .distinctUntilChanged()
            .onEach { UiSettingsStore(sharedSettingsStore).save(it) }
            .launchIn(applicationIOScope)

    /** The privacy lock's settings, read before the first frame so a locked app never shows its content. */
    val privacyLockSettings: DataStorePrivacyLockSettings =
        runBlocking {
            DataStorePrivacyLockSettings(DataStorePrivacyLockSettings.load(sharedSettingsStore), sharedSettingsStore, applicationIOScope)
        }

    // Tor settings, read before anything connects (as Android's blocking load does), so nothing
    // dials before the routing is known. A fresh install gets TorSettings()'s defaults: the built-in
    // Tor, with onion, DM and new relays through it. A build without Arti (Kotlin compiled off a
    // Mac, never an app) keeps Tor off: there is no engine to route through. "External" (Orbot's
    // SOCKS port) does not exist here, since Orbot on iOS is a VPN, so a stored one runs the built-in
    // Tor instead of nothing (TorType.supportedOn says why not OFF); IosAppPlatform hides the choice.
    val torPrefs: TorSettingsStore =
        TorSettingsStore(
            (runBlocking { TorSettingsStore.torPreferences(sharedSettingsStore) } ?: TorSettings())
                // A local-only test run keeps Tor off: Arti dials the Tor network by itself.
                .supportedOn(hasInternalTor = IosArti.AVAILABLE && !LocalOnlyNetwork.forcesTorOff, hasExternalTor = false),
            sharedSettingsStore,
            applicationIOScope,
        )

    // The built-in Tor: the shared lifecycle (TorService, TorManager) over Arti's C ABI, the same
    // engine and watchdogs Android runs (plans/2026-11-25-ios-tor.md, B12d). Arti keeps its state in
    // Application Support/amethyst/arti. TorManager starts it while its status is collected: the
    // relay pool's Tor route and the drawer's Tor icon do (IosAppRoot.AppEffects). The listener probe
    // is what lets a return from suspension find a reclaimed SOCKS listener (appLifecycle below).
    // Arti's directory is kept out of backups (ArtiCinteropBridge.initialize).
    private val torService =
        TorService(
            engine = IosArti.bridge,
            dataDir = filesPath / "arti",
            fileSystem = FileSystem.SYSTEM,
            scope = applicationIOScope,
            listenerProbe = { port -> LoopbackProbe.isSocks5Listening(port) },
        )
    val torManager = TorManager(torPrefs, torService, applicationIOScope)

    // The default network, from NWPathMonitor: what Android reads from ConnectivityManager. Its
    // metered flag drives the "on mobile data" media choices, and a move to another network
    // re-initializes Tor, as on Android (the old network's guards and circuits are dead).
    val connectivity = IosConnectivity(applicationIOScope)

    init {
        applicationIOScope.launch {
            connectivity.status
                .networkIdentityChanges()
                .collect {
                    Log.i("IosAppModules") { "Network changed (id $it): re-initializing Tor" }
                    torManager.onNetworkChange()
                    // An audio room's QUIC session sits on the old network's socket: recycle it now
                    // rather than after its idle timeout, as Android's NestForegroundService does.
                    NestNetworkChangeBus.publish()
                }
        }
    }

    // Which relays go through Tor: the user's settings plus each account's relay lists
    // (accountsTorStateConnector below), as on Android.
    val torRelayState = TorRelayState(torPrefs.value, applicationIOScope)

    val namecoinPrefs by lazy { NamecoinSettingsStore(sharedSettingsStore, applicationIOScope) }
    val otsPrefs by lazy { OtsSettingsStore(sharedSettingsStore, runBlocking { OtsSettingsStore.load(sharedSettingsStore) }) }
    val drawerSectionCollapsePrefs = DrawerSectionCollapsePreferences(sharedSettingsStore, applicationIOScope)
    val paneWidthPrefs = PaneWidthPreferences(sharedSettingsStore, applicationIOScope)
    val dockLayoutPrefs = DockLayoutPreferences(sharedSettingsStore, applicationIOScope)

    val uiState = UiSettingsState(uiPrefs, connectivity.isMobileOrFalse, applicationIOScope)

    val keyCache = EncryptionKeyCache()

    /**
     * Every HTTP and WebSocket connection the app makes, on NSURLSession: a direct client, and a
     * client through Tor's SOCKS port that is rebuilt when the port moves. A Tor-routed request
     * while Tor has no port fails instead of going direct (DualKtorClients). Nothing gets a client
     * except through a role below or the relay builder, so no path can skip the Tor decision.
     */
    val httpClients =
        DualKtorClients(
            proxyPort = torManager.activePortOrNull,
            sessionBypass = torManager.sessionBypass,
            scope = applicationIOScope,
            build = ::darwinHttpClient,
            listenerGeneration = torManager.listenerRestarts,
        )

    /** Each role's client (images, video, previews, money, NIP-05, uploads), by the shared Tor table. */
    val roleBasedHttpClientBuilder = RoleBasedKtorClients(httpClients, torPrefs.value)

    val namecoinRoutePolicy by lazy {
        IosNamecoinRoutePolicy(
            useTor = { server -> roleBasedHttpClientBuilder.torRouting.shouldUseTorForNIP05("https://${server.host}") },
            socksPort = { torManager.activePortOrNull.value },
            sessionBypass = { torManager.sessionBypass.value },
        )
    }

    @Suppress("DEPRECATION") // Quartz 2.x's dynamic pin store backs the existing shared settings UI.
    val namecoinElectrumXClient by lazy {
        ElectrumXClient(routeProvider = namecoinRoutePolicy).also { client ->
            applicationIOScope.launch {
                try {
                    client.setDynamicCerts(namecoinPrefs.loadPinnedCerts())
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Log.w("IosAppModules", "Could not load the pinned Namecoin certificates", e)
                }
            }
        }
    }

    val namecoinServices by lazy {
        IosNamecoinServices(
            settings = { namecoinPrefs.current },
            electrumXClient = namecoinElectrumXClient,
            useTor = { roleBasedHttpClientBuilder.torRouting.shouldUseTorForNIP05(ELECTRUMX_PROBE_URL) },
            testServer = { server -> namecoinElectrumXClient.testServer(server) },
            pinCertificate = { pem ->
                // The shared store, as on Android (NamecoinServices.addPinnedCert); per-server pins
                // replace it before quartz 3.0.
                @Suppress("DEPRECATION")
                namecoinElectrumXClient.addPinnedCert(pem)
            },
        )
    }

    // Apple's socket offers permessage-deflate and drops the connection with EPROTO when a relay
    // breaks the extension's rules (nostr.mom sets RSV1 on continuation frames). Such a relay is
    // dialed again without compression.
    // Relays that keep failing wait out a parking that outlives their relay client (see RelayDialParking).
    val relayDialParking = RelayDialParking()

    val websocketBuilder =
        KtorWebSocket.Builder(
            httpClient = { url -> httpClients.get(torRelayState.shouldUseTorForRelay(url)) },
            scope = applicationIOScope,
            compression = KtorWebSocket.Compression(isFailure = ::isDarwinProtocolError),
            // Don't dial Tor-routed relays until Tor can carry them, as Android's builder does:
            // a bootstrap would otherwise meet the whole Tor-routed set with doomed dials.
            // RelayProxyClientConnector dials them the moment Tor is up. A session bypass ("use a
            // regular connection") sends them direct, so they may dial then.
            // NSURLSession reports a Tor refusal as -1000 "bad URL"; Arti's log has the SOCKS reply,
            // which becomes the SocketException Java's SOCKS client gives OkHttp on Android, so a
            // dead domain is parked for minutes there and here alike.
            // A relay that answered the upgrade with HTTP (403, 502, a Cloudflare page) is parked
            // for minutes on Android, where OkHttp hands the relay client its status; NSURLSession
            // only says the handshake failed (-1011), so it is reported with status 0 ("refused,
            // status unknown") to get the same treatment.
            refusedStatus = { e -> if (isDarwinWebSocketHandshakeRefusal(e)) UNKNOWN_REFUSAL_STATUS else null },
            // NSURLSession's errors are renamed to what OkHttp raises for the same event (TLS
            // alert -> SSLHandshakeException, a hang-up -> EOFException), so the backoff and the
            // diagnostics treat a relay the same on both.
            explainFailure = { url, e ->
                val torReason =
                    if (torRelayState.shouldUseTorForRelay(url)) {
                        val address = Url(url.url)
                        torService.connectFailures.explain(address.host, address.port)?.let { SocketException(socksReplyMessage(it.socksReply)) }
                    } else {
                        null
                    }
                torReason ?: jvmNamedFailure(url, e)
            },
            // A local-only test run dials only its local relays.
            canDial = { url ->
                LocalOnlyNetwork.allowsRelay(url) &&
                    torManager.canDialRelay(url, torRelayState::shouldUseTorForRelay)
            },
        )

    // For the app's pool and side clients only; crawls and the user's own checks dial [websocketBuilder].
    private val parkingWebsocketBuilder = relayDialParking.wrap(websocketBuilder)

    /**
     * Every Blossom call (uploads, mirrors, the blob manager's list and delete, reports, Cordn's
     * migration blobs) over the upload role: one client serves every server, picking each request's
     * route by its URL.
     */
    val blossom by lazy { BlossomClient(KtorHttpPort(roleBasedHttpClientBuilder::ktorClientForUploads)) }

    /** Blossom uploads over the upload role; re-encoded pictures wait in the temp folder until they go up. */
    val mediaUploader by lazy {
        StillImageMediaUploader(
            blossom = blossom,
            nip96 = HttpPortNip96(KtorHttpPort(roleBasedHttpClientBuilder::ktorClientForUploads)),
            tempDir = (NSTemporaryDirectory().toPath() / "uploads"),
            transcoder = IosImageTranscoder,
        )
    }

    /** A file's bytes over [client], or null when it can't be fetched. */
    private suspend fun downloadBytes(
        url: String,
        client: HttpClient,
    ): ByteArray? =
        try {
            val response = client.get(url)
            if (response.status.isSuccess()) response.bodyAsBytes() else null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("IosAppModules", "Download of $url failed", e)
            null
        }

    /** An image's bytes over the image role: encrypted pictures, animated images, artwork. */
    suspend fun downloadImageBytes(url: String): ByteArray? = downloadBytes(url, roleBasedHttpClientBuilder.ktorClientForImage(url))

    /** A video's or its captions' bytes over the video role: encrypted and saved videos, captions. */
    suspend fun downloadVideoBytes(url: String): ByteArray? = downloadBytes(url, roleBasedHttpClientBuilder.ktorClientForVideo(url))

    /** Voice and video calls: WebRTC media and CallKit around each account's call manager. */
    val calls by lazy { IosCallCoordinator(IosWebRtc) }

    /** The audio room the user is in (NIP-53 nests): its audio session and its screen over the app. */
    val nestRooms by lazy { IosNestRoomCoordinator(roleBasedHttpClientBuilder, appAgent, applicationIOScope) }

    /** The shared player's iOS half. */
    val playbackPlatform by lazy {
        NowPlaying.artworkLoader = ::downloadImageBytes
        IosMediaSaver.install(keyCache, downloadImage = ::downloadImageBytes, downloadVideo = ::downloadVideoBytes, cachedImage = IosImageLoaderSetup::cachedBytes)
        IosVideoCache.install(
            httpClient = roleBasedHttpClientBuilder::ktorClientForVideo,
            requiresTor = roleBasedHttpClientBuilder::shouldUseTorForVideo,
            torStreamClient = roleBasedHttpClientBuilder::ktorClientForTorVideoStream,
        )
        IosPlaybackPlatform(download = ::downloadVideoBytes, keyCache = keyCache)
    }

    val nip05Client by lazy {
        Nip05Client(
            fetcher = KtorNip05Fetcher(roleBasedHttpClientBuilder::ktorClientForNip05),
            namecoinResolverBuilder = { namecoinServices.resolver },
        )
    }

    val lnurlTransport = KtorLnurlTransport(roleBasedHttpClientBuilder::ktorClientForMoney)

    // Images load over the image role, each URL's client picked per request. The Caches folder is
    // the one iOS may purge.
    init {
        IosImageLoaderSetup.setup(
            httpClient = roleBasedHttpClientBuilder::ktorClientForImage,
            keyCache = keyCache,
            download = ::downloadImageBytes,
            cacheDir = (NSSearchPathForDirectoriesInDomains(NSCachesDirectory, NSUserDomainMask, true).first() as String).toPath() / "images",
        )
        // GIFs and animated WebPs play through the shared Skia player, which fetches them itself.
        AnimatedImageFetcher.installed = DecryptingAnimatedImageFetcher(keyCache, ::downloadImageBytes) { NSURL.URLWithString(it)?.path }
    }

    val cache: LocalCache = LocalCache

    /**
     * The relays' NIP-11 documents, each fetched over the relay's own route (Tor when the relay
     * goes through Tor), as Android and the desktop fetch them: the relay screens, relay-signed
     * NIP-29 groups and the signer-traffic check all read it through the cache's host.
     */
    val nip11Cache by lazy {
        Nip11CachedRetriever { relay: NormalizedRelayUrl -> httpClients.get(torRelayState.shouldUseTorForRelay(relay)) }
    }

    // The cache's host (NIP-11, NIP-95, relay stats), the zap-receipt check and on-chain zaps are
    // attached by the shared graph below, before its relay client exists, as on Android and the desktop.

    // Read here, where `isDebug` still names the build's flag: inside the platform object below it
    // would name that object's own member.
    private val debugBuild = isDebug

    /**
     * What only iOS makes for the shared graph, or declines. Read when the graph builds the node that
     * needs it: the relay pieces now, the account pieces when [accountsCache] is built.
     */
    private val platform =
        object : PlatformFactories {
            override val scope get() = applicationIOScope
            override val isDebug get() = debugBuild
            override val appVersion get() = this@IosAppModules.appVersion
            override val filesDir get() = filesPath
            override val sharedSettingsStore get() = this@IosAppModules.sharedSettingsStore

            override fun canDialRelay(url: NormalizedRelayUrl) = websocketBuilder.canConnect(url)

            override fun baseRelayClient(): INostrClient =
                NostrClient(parkingWebsocketBuilder, applicationIOScope, relayFrameDecoder())
                    .also { it.expectsAuthChallenge = { relay -> nip11Cache.promisesAuthChallenge(relay) } }
                    .also { relayDialParking.attach(it) }

            override val dialParking get() = this@IosAppModules.relayDialParking

            // Same sockets as the app (Tor, blocked relays), but never filed into LocalCache.
            override val sideClientBuilder: () -> INostrClient = { NostrClient(parkingWebsocketBuilder) }
            override val torRelayState: TorRelayState get() = this@IosAppModules.torRelayState
            override val nip11Cache get() = this@IosAppModules.nip11Cache
            override val nip05Client get() = this@IosAppModules.nip05Client

            override fun nip95Directory() = filesPath / "nip95"

            // The resource-usage ledger is Android's.
            override val usageCounter = UsageCounter.None
            override val lnurlTransport get() = this@IosAppModules.lnurlTransport

            // The explorer OpenTimestamps uses (OTS settings): mempool.space when money goes through
            // Tor, blockstream.info when it does not, over the money role.
            override val esploraTransport = KtorEsploraTransport(roleBasedHttpClientBuilder::ktorClientForMoney)

            override fun customBitcoinExplorerUrl() = otsPrefs.current.normalizedUrl()

            override fun usesTorForMoney(url: String) = roleBasedHttpClientBuilder.shouldUseTorForMoneyOperations(url)

            // The live georelays directory over the relay-directory route, Tor-aware as on Android.
            override val geoRelayDirectoryLoader: suspend () -> List<GeoRelay> = { KtorGeoRelayCsvLoader(roleBasedHttpClientBuilder::ktorClientForRelayDirectory).fetch() }

            override val sessionStore get() = this@IosAppModules.sessionStore

            override suspend fun saveAccountSettings(settings: AccountSettings) = sessionStore.saveAccountSettings(settings)

            override val sessionHooks: AccountSessionHooks by lazy { SessionHooks() }

            override fun geolocation() = deviceLocation.geohashStateFlow

            override val cashuMintTransport = KtorMintTransport(roleBasedHttpClientBuilder::ktorClientForMoney)

            // NIP-55 signer apps are Android's.
            override fun externalSigner(
                pubKey: HexKey,
                packageName: String,
            ): NostrSigner? = null

            override val cordnBlobCipher: () -> CordnBlobCipher = { SecretEncryptionCordnBlobCipher() }

            override fun otsResolver() = otsResolverBuilder.build()

            override val encryptionKeyCache get() = keyCache

            // Marmot group messages raise no notification on iOS yet (IosSocialNotifications covers DMs and relay groups).
            override fun marmotNotifier(): MarmotGroupNotifier = MarmotGroupNotifier.None

            // Asks while the app is on screen: iOS suspends it, and its relays, in the background.
            override val nip46Consent get() = this@IosAppModules.nip46Consent

            override fun geohashIdentityStore(pubKey: HexKey) = sessionStore.geohashIdentityStore(pubKey)

            override val accountStores = EncryptedFileAccountStores

            override fun powQueue() = powPublishQueue

            // The resource-usage ledger is Android's.
            override fun meterSigner(signer: NostrSigner): NostrSigner = signer

            override val signerPermissionStore get() = this@IosAppModules.signerPermissionStore
            override val nip46ClientStore get() = this@IosAppModules.nip46ClientStore
            override val remoteSignerMetadata = REMOTE_SIGNER_METADATA

            // NIP-5F is a desktop socket.
            override val localSignerPort: LocalSignerPort? = null

            // UIApplication active (or about to be): cordn says online and typing only then.
            override val appForeground get() = AppForeground.of(appLifecycle.isForeground)

            // Long device-group histories go through the account's Blossom servers, on the app's HTTP routes.
            override val marmotHistoryBlobs: (Account) -> MarmotHistoryBlobs? = { account -> marmotHistoryBlobsOf(account, roleBasedHttpClientBuilder) }

            // The Marmot post-quantum identity seed, beside the account keys in the Keychain.
            override val marmotPqSeedStore get() = SecureAccountPqSeedStore.over(keyStorage)

            // Each account chooses with its post-quantum setting.
            override val marmotCiphersuites: List<Int>? = null

            override fun canDownloadLargeFiles() = !connectivity.isMeteredOrMobileNow()

            override fun onAccountCreated(account: Account) {}
        }

    // The service graph iOS, Android, the desktop and amy share: the relay pool (the active account's
    // blocked relays subtracted, everything copied to its local relays), the cache's shell, the relay
    // listeners (NOTIFY prompts and relay latency, which iOS never had before), the NIP-29 device
    // caches, the live georelays directory, and the accounts.
    val graph = AppGraph(platform)

    val client: INostrClient get() = graph.client

    // Feeds every event the relays send into the cache, as on Android and the desktop.
    val cacheClientConnector get() = graph.cacheClientConnector

    // Self-heals the "Tor up but every circuit dead" state the lifecycle watchdogs can't see, as
    // on Android: enough Tor-routed relay failures with no success restart Arti.
    val torCircuitHealthTracker =
        TorCircuitHealthTracker(
            client = client,
            isTorRouted = { torRelayState.shouldUseTorForRelay(it) },
            isTorActive = { torManager.isTorReady() },
            isConnectivityActive = { connectivity.status.value is ConnectivityStatus.Active },
            // iOS suspends a backgrounded app, and its sockets with it.
            isNetworkAllowed = { appLifecycle.isForeground.value },
            onCircuitsDead = { torManager.onTorCircuitsDead() },
        ).also { it.register() }

    // Sleeps Arti while no Tor-routed relay needs it, and after a circuit rotation dials at once the
    // Tor-routed relays that went down on the dead circuits, as on Android and the desktop. There
    // is no keep-alive signal: iOS suspends a backgrounded app instead of running it in a service.
    // NSURLSession keeps no pool for us to evict.
    init {
        torManager.useTorDemand(torRelayDemand(client, torRelayState.flow))
        applicationIOScope.launch {
            torManager.circuitRotations.drop(1).collect {
                client.redialTorRelays(torRelayState.flow.value, relayDialParking)
            }
        }
    }

    // Re-dials the relays whose route changed (Tor's port, a Tor setting, a relay moving between
    // classifications) and connects the pool while the app is on screen. Collected by
    // IosAppRoot.AppEffects, which is also what keeps Tor running.
    val relayProxyClientConnector =
        RelayProxyClientConnector(
            torEvaluator = torRelayState.flow,
            torConnection = httpClients.torRoute,
            clearConnection = httpClients.directRoute,
            connectivityStatus = connectivity.status,
            torBootstrapped = torManager.status.map { it.isFullyBootstrapped },
            client = client,
            scope = applicationIOScope,
            dialParking = relayDialParking,
        )

    // One DEBUG line per relay dial with its route (tor:<port>, direct, bypass) and its outcome, to
    // compare against Android's from the logs.
    val relayRouteLogger =
        RelayRouteLogger(client) { url ->
            when {
                !torRelayState.shouldUseTorForRelay(url) -> "direct"
                torManager.sessionBypass.value -> "bypass"
                else -> httpClients.currentProxyPort()?.let { "tor:$it" } ?: "tor (no port: refused)"
            }
        }.also { it.register() }

    /**
     * UIApplication's background and foreground, bridged into the shared Tor lifecycle. iOS
     * suspends a backgrounded app and may reclaim its listening sockets meanwhile, so on the way back
     * Tor's SOCKS listener and the media relay are checked and bound again if they died
     * (TorManager.onReturnToForeground), and so are the napplet stores' SOCKS routers. The relay pool redials what dropped on its own
     * (RedialRelaysOnReturn), and a network that changed meanwhile arrives through [connectivity].
     */
    val appLifecycle =
        IosAppLifecycle(
            onReturnToForeground = {
                torManager.onReturnToForeground()
                applicationIOScope.launch { IosVideoCache.recheckRelay() }
                // The napplet stores' SOCKS routers listen on loopback too.
                if (nappletHostLazy.isInitialized()) applicationIOScope.launch(Dispatchers.Main) { nappletHost.stores.recheckRouters() }
            },
            // iOS may end a suspended app without another call: the received Marmot epochs are
            // written now, as Android does in onStop and the desktop on window close.
            onEnterBackground = { withTimeoutOrNull(BACKGROUND_FLUSH_TIMEOUT_MS) { accountsCache.flushMarmotReceivedState() } },
            scope = applicationIOScope,
        ).also { it.start() }

    val relayStats get() = graph.relayStats

    val authCoordinator get() = graph.authCoordinator

    val failureTracker get() = graph.failureTracker

    val sources: RelaySubscriptionsCoordinator get() = graph.sources

    val notifyCoordinator get() = graph.notifyCoordinator

    val relayLatencyMonitor get() = graph.relayLatencyMonitor

    val signerPermissionStore by lazy { DataStoreNostrSignerPermissionStore(appStores) }

    /** What the NIP-46 bunker asks the user; [IosAppRoot] shows it. */
    val nip46Consent by lazy { QueuedNip46Consent(clientStore = { nip46ClientStore }) }

    val nip46ClientStore by lazy { DataStoreNip46ClientStore(appStores.getDataStore(DataStoreNip46ClientStore.FILE_NAME)) }

    val favoriteApps by lazy { FavoriteAppsRegistry(appStores.getDataStore(FavoriteAppsRegistry.FILE_NAME), applicationIOScope).also { it.init() } }

    val browserHistory by lazy { BrowserHistoryRegistry(appStores.getDataStore(BrowserHistoryRegistry.FILE_NAME), applicationIOScope).also { it.init() } }

    val browserIcons by lazy { BrowserIconRegistry({ filesPath / BrowserIconRegistry.DIR }, applicationIOScope).also { it.init() } }

    /** The in-app browser's camera / microphone answers per origin (shown on the Connected Apps screen). */
    val browserSitePermissions by lazy {
        BrowserSitePermissionRegistry(applicationIOScope).also { it.attach(appStores.getDataStore(BrowserSitePermissionRegistry.FILE_NAME)) }
    }

    val nappletPermissionLedger by lazy {
        val accountScope = { sessionManager.loggedInAccount()?.pubKey ?: "" }
        NappletPermissionLedger(DataStoreNappletPermissionStore(appStores.getDataStore("napplet_permissions"), accountScope), accountScope)
    }

    /** Napplets' and nSites' brokers, consent, network choices and blob cache. Built when one first opens. */
    private val nappletHostLazy = lazy { IosNappletHost(this) }
    val nappletHost by nappletHostLazy

    init {
        // At every start, before any napplet opens (and whether or not one does this run): the stores
        // a logout could only wipe because a web view still held them go now, and the request filters
        // a crash left in WebKit's rule store with them.
        applicationIOScope.launch(Dispatchers.Main) {
            IosNappletWebEngine.sweepContentRules()
            IosNappletStores.removePendingStores()
        }
    }

    // Scheduled posts are hidden on iOS (B13). AppServices needs a store, so it exists and stays empty:
    // IosAccountViewModelHost does not expose it, which hides scheduling in the composer, and
    // IosAppRoot withdraws the scheduled-posts screen. Nothing publishes from it.
    val scheduledPostStore = ScheduledPostStore(filesPath / "scheduled_posts.json")

    // Posts still mining when iOS ends the app go on at the next launch.
    private val powJobStore by lazy { PoWJobStore(filesPath / PoWJobStore.FILE_NAME, applicationIOScope) }

    val powPublishQueue by lazy {
        PoWPublishQueue(scope = applicationIOScope, maxConcurrent = 1, minerThreads = platformMinerWorkers(), persistence = powJobStore)
    }

    private val powJobRestorer by lazy { PowJobRestorer(powPublishQueue, powJobStore, scheduledPostStore) }

    val blossomMirrorQueue by lazy {
        BlossomMirrorQueue(scope = applicationIOScope, clientFor = { blossom })
    }

    /** OpenTimestamps: calendars and the block explorer over the money role, Tor-aware as on Android. */
    val otsResolverBuilder by lazy {
        TorAwareKtorOtsResolverBuilder(
            client = roleBasedHttpClientBuilder::ktorClientForMoney,
            isTorActive = roleBasedHttpClientBuilder::shouldUseTorForMoneyOperations,
            cache = OtsBlockHeightCache(),
            customExplorerUrl = { otsPrefs.current.normalizedUrl() },
        )
    }

    /** What key storage asks the user. */
    private val keyPrompts = KeyStoragePrompts()

    /** Private keys in the Keychain, on this device only. */
    private val keyStorage = SecureKeyStorage.create()

    /** Hosting tokens and server records, beside the keys. */
    val hostingSecrets by lazy { HostingSecrets(SecureKeyStorageVault(keyStorage)) }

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

    /** Core Location as geohashes, listening only while the app is on screen and allowed to. */
    val deviceLocation by lazy { iosDeviceLocation(applicationIOScope, appLifecycle.isForeground) }

    val remoteSignerAuthPrompts get() = graph.remoteSignerAuthPrompts

    // The payment rails resolve their default source outside a composition, where
    // IosAppPlatform.offersInAppWallets is not reachable: the same build fact, headless.
    init {
        InAppWallets.offered = IosBuildInfo.IN_APP_WALLETS
    }

    // Built here, once every piece the graph's platform object reads for it is set.
    val accountsCache: AccountCacheState = graph.accountsCache

    init {
        applicationIOScope.launch { powJobRestorer.restoreAsAccountsLoad(accountsCache.accounts) }
    }

    val sessionManager: AccountSessionManager = graph.sessionManager

    private val startupAccount =
        StartupAccountRunner(
            options = startupOptions,
            sessionManager = sessionManager,
            scope = applicationIOScope,
            transientAccount = false,
            openSavedAccount = { sessionManager.loginWithDefaultAccountIfLoggedOff() },
        )
    private var sessionStarted = false

    /**
     * Opens the saved account, or a debug run's startup login or sign-up (once per process: the
     * system may ask for more than one view controller), and adds its local relays to every account
     * that logs in.
     */
    fun startSession() {
        if (sessionStarted) {
            sessionManager.loginWithDefaultAccountIfLoggedOff()
            return
        }
        sessionStarted = true
        startupAccount.keepLocalRelaysAdded()
        applicationIOScope.launch { startupAccount.startSession() }
    }

    // Web of Trust: as on Android, bring the active account's network index up to date when the app
    // comes to the screen, and, since iOS runs no periodic job for it, every hour while it stays
    // there; a no-op unless a sync is due. Before this, iOS synced only when the provider list
    // loaded and from the settings screen. A failed run retries by itself (TrustNetworkState).
    init {
        applicationIOScope.launch {
            combine(appLifecycle.isForeground, sessionManager.accountContent) { foreground, state ->
                if (foreground) (state as? AccountState.LoggedIn)?.account else null
            }.distinctUntilChanged()
                .collectLatest { account -> account?.trustNetwork?.checkPeriodically() }
        }
    }

    // Catches the active account's local relays up on login and every few hours while the app is
    // open, as on the desktop (Android runs a periodic worker instead).
    init {
        applicationIOScope.launch {
            keepLocalRelaysSynced(sessionManager.accountContent.map { (it as? AccountState.LoggedIn)?.account })
        }
    }

    /**
     * A removed account's napplet and nSite storage goes with it: its screens close, then its data
     * store is deleted (also when no app opened this run, since the store is on disk).
     */
    private inner class SessionHooks : AccountSessionHooks {
        // A fresh login or sign-up gets the same durable NUT-13 counters as a saved account.
        override fun cashuCountersFor(npub: String) = this@IosAppModules.cashuCountersFor(npub)

        override suspend fun onAccountRemoved(pubkey: HexKey) {
            powPublishQueue.cancelForOwner(pubkey)
            powJobStore.removeForAccount(pubkey)
            IosNotificationSubjects.dismiss(NotificationDismissal.OfAccount(pubkey))
            // Even when nothing printed this run: its papers and schedule are on disk.
            frontPagePrinters.forget(pubkey)
            FileCopyCheckpoints.ofAccount(filesPath, pubkey).clear()
            if (nappletHostLazy.isInitialized()) {
                nappletHost.removeAccount(pubkey)
            } else {
                withContext(Dispatchers.Main) { IosNappletStores.removeStore(pubkey) }
            }
        }
    }

    // As accounts load, feeds their DM, trusted, money and signer relays into torRelayState, which
    // re-evaluates which relays go through Tor and re-dials those that moved.
    val accountsTorStateConnector = graph.accountsTorStateConnector

    /** Calendar "starting soon" reminders, booked ahead as local notifications. */
    val calendarReminders = IosCalendarReminders(appStores, accountsCache.accounts.map { it.keys }, applicationIOScope).also { it.start() }

    /** Local notifications for mentions, replies, zaps and messages while the process runs (off until the user turns them on). */
    val notifications =
        IosSocialNotifications(
            settings =
                DataStoreNotificationSettings(
                    initial = runBlocking { DataStoreNotificationSettings.read(sharedSettingsStore) },
                    store = sharedSettingsStore,
                    scope = applicationIOScope,
                    // No screen picks the kinds here, and a private message says only that it came.
                    kindDefaults = KindToggles(dm = true),
                ),
            accounts = accountsCache.accounts,
            onScreen = sessionManager.accountContent.map { (it as? AccountState.LoggedIn)?.account?.pubKey },
            isForeground = appLifecycle.isForeground,
            relayServices = relayProxyClientConnector.relayServices,
            messagesLocked = { privacyLockSettings.lockMessages.value || privacyLockSettings.lockApp.value },
            scope = applicationIOScope,
        ).also { it.start() }

    /**
     * The Observer: each account's front page, printed by hand while the app is in use. No install
     * info, so this device never takes a morning edition: iOS suspends a backgrounded app long
     * before a page is written.
     */
    val frontPagePrinters by
        lazy {
            FrontPagePrinters(
                http = roleBasedHttpClientBuilder,
                memory = DataStoreFrontPageModelMemory(appStores),
                store = FrontPageEditionStore(filesPath / FrontPageEditionStore.FOLDER),
                schedules = DataStoreFrontPageScheduleStore(appStores),
                notifier = FrontPageSystemNotifier(notifications.settings) { notifications.dispatcher },
                installs = DataStoreFrontPageInstallStore(appStores),
                installInfo = null,
                host = IosFrontPagePrintHost,
            )
        }

    private val trimmingService = MemoryTrimmingService(cache)

    private val memoryPressureEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Fires on each iOS memory warning; the account ViewModels drop what they can rebuild. */
    val memoryPressure: Flow<Unit> = memoryPressureEvents.asSharedFlow()

    // One reclaim at a time: requests that arrive while one runs fold into a single next pass, so a
    // burst of warnings costs one full collection, not one each. A pending warning wins over a
    // background sweep.
    private val reclaimRequests = Channel<Unit>(Channel.CONFLATED)

    @OptIn(ExperimentalAtomicApi::class)
    private val reclaimUnderPressure = AtomicBoolean(false)

    // The trims Android gets from onTrimMemory and the desktop from its heap watchdog. On a memory
    // warning the ViewModels trim their feeds and LocalCache is pruned, both tiers; going to the
    // background runs the cheap tier, as Android does when its UI is hidden. Without them the
    // cache's weakly held maps keep the key and node of every collected note, user and
    // addressable, and channel messages and DMs, which it holds strongly, are never pruned.
    init {
        memoryWarnings()
            .onEach {
                memoryPressureEvents.tryEmit(Unit)
                requestReclaim(underPressure = true)
            }.launchIn(applicationIOScope)

        appLifecycle.isForeground
            .drop(1)
            .filter { !it }
            .onEach { requestReclaim(underPressure = false) }
            .launchIn(applicationIOScope)

        // iOS's memory warning can come too late, or not at all, before it ends the app, so in the
        // foreground the app checks how close it is to its limit and reclaims on its own past
        // [MEMORY_HIGH_WATER], as Android and the desktop do with their heaps.
        applicationIOScope.launch {
            var lastSelfReclaim: TimeSource.Monotonic.ValueTimeMark? = null
            while (true) {
                delay(MEMORY_CHECK_INTERVAL)
                if (!appLifecycle.isForeground.value) continue
                val usage = memoryLimitUsage() ?: continue
                if (usage < MEMORY_HIGH_WATER) continue
                if (lastSelfReclaim != null && lastSelfReclaim.elapsedNow() < MIN_SELF_RECLAIM_INTERVAL) continue
                lastSelfReclaim = TimeSource.Monotonic.markNow()
                Log.w("IosAppModules") { "At ${(usage * 100).toInt()}% of the memory limit: reclaiming before iOS warns" }
                memoryPressureEvents.tryEmit(Unit)
                requestReclaim(underPressure = true)
            }
        }

        applicationIOScope.launch {
            for (ignored in reclaimRequests) {
                // One failed pass must not end the loop: every later warning would go unanswered.
                try {
                    reclaimMemory(takeReclaimPressure())
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Log.w("IosAppModules", "Memory reclaim failed", e)
                }
            }
        }
    }

    @OptIn(ExperimentalAtomicApi::class)
    private fun takeReclaimPressure(): Boolean = reclaimUnderPressure.exchange(false)

    @OptIn(ExperimentalAtomicApi::class)
    private fun requestReclaim(underPressure: Boolean) {
        if (underPressure) reclaimUnderPressure.store(true)
        reclaimRequests.trySend(Unit)
    }

    /**
     * Runs [MemoryTrimmingService]. Under pressure it first runs a full collection: Kotlin/Native's
     * collector runs on its own allocation schedule, not on iOS's memory warnings, and the cache
     * only drops an entry whose weak reference a collection has cleared.
     */
    @OptIn(NativeRuntimeApi::class)
    private suspend fun reclaimMemory(underPressure: Boolean) {
        IosImageLoaderSetup.trimMemory(underPressure)
        if (underPressure) GC.collect()
        trimmingService.run(accountsCache.accounts.value.values, underPressure)
    }

    companion object {
        /**
         * Share of the memory limit past which the app reclaims without waiting for a warning. Same
         * mark as Android's heap watcher: real headroom, since what the cache frees is only part of
         * the footprint (images and GPU memory count too).
         */
        private const val MEMORY_HIGH_WATER = 0.70

        /** One `task_info` call; cheap enough to run often, slow enough to be invisible. */
        private val MEMORY_CHECK_INTERVAL = 30.seconds

        /**
         * Floor between self-triggered reclaims: a screen that holds its events keeps the footprint
         * above the mark, and pruning again every check would burn CPU for nothing.
         */
        private val MIN_SELF_RECLAIM_INTERVAL = 2.minutes

        /** How a NIP-46 bunker shows this app when it asks the user to approve it. */
        val REMOTE_SIGNER_METADATA = BunkerClientMetadata(name = "Amethyst iOS", url = "https://amethyst.social", image = "https://raw.githubusercontent.com/vitorpamplona/amethyst/refs/heads/main/icon.png")
    }
}

/** NSURLSession's "the server answered the WebSocket upgrade with something other than 101". */
private fun isDarwinWebSocketHandshakeRefusal(e: Throwable): Boolean {
    val origin = (e as? DarwinHttpRequestException)?.origin ?: return false
    return origin.domain == NSURLErrorDomain &&
        origin.code == NSURLErrorBadServerResponse &&
        origin.userInfo.containsKey("_NSURLErrorWebSocketHandshakeFailureReasonKey")
}

/**
 * The exception OkHttp raises for the event behind an NSURLSession [e], or null to keep [e].
 * Matched on the error code, never the localized text.
 */
private fun jvmNamedFailure(
    url: NormalizedRelayUrl,
    e: Throwable,
): Throwable? {
    val origin = (e as? DarwinHttpRequestException)?.origin ?: return null
    val code = origin.code
    val host = Url(url.url).host
    return when (origin.domain) {
        NSURLErrorDomain -> {
            when {
                code == NSURLErrorCannotFindHost || code == NSURLErrorDNSLookupFailed -> UnknownHostException("Unable to resolve host \"$host\"")

                code == NSURLErrorTimedOut -> SocketTimeoutException("timeout")

                code == NSURLErrorCannotConnectToHost -> ConnectException("Failed to connect to $host")

                code == NSURLErrorNetworkConnectionLost -> EOFException()

                // -1200 secure connection failed, -1201..-1206 certificate problems.
                code in NSURLErrorClientCertificateRequired..NSURLErrorSecureConnectionFailed -> SSLHandshakeException(origin.localizedDescription)

                else -> null
            }
        }

        NSPOSIXErrorDomain -> {
            when (code) {
                ENOTCONN.toLong(), EPIPE.toLong() -> EOFException()
                ECONNRESET.toLong() -> SocketException("Connection reset")
                ECONNREFUSED.toLong() -> ConnectException("Failed to connect to $host")
                ETIMEDOUT.toLong() -> SocketTimeoutException("timeout")
                else -> null
            }
        }

        // Secure Transport's errSSL* codes (-9800 to -9899).
        NSOSStatusErrorDomain -> {
            if (code in -9899L..-9800L) SSLHandshakeException(origin.localizedDescription) else null
        }

        else -> {
            null
        }
    }
}

/** The HTTP status of a refused upgrade whose real status NSURLSession does not report. */
private const val UNKNOWN_REFUSAL_STATUS = 0

/** Any ordinary HTTPS URL: this asks for the NIP-05 role's clearnet Tor choice, not a server to fetch. */
private const val ELECTRUMX_PROBE_URL = "https://electrumx.example.com"

/** The error Apple's networking reports for a frame it cannot parse: POSIX EPROTO. */
private fun isDarwinProtocolError(e: Throwable): Boolean {
    val origin = (e as? DarwinHttpRequestException)?.origin ?: return false
    return origin.domain == NSPOSIXErrorDomain && origin.code == EPROTO.toLong()
}

/** How long UI settings wait for the user to stop changing them before they are written. */
private const val UI_PREFS_SAVE_DEBOUNCE_MS = 1_000L

/** Well inside the ~30 s iOS grants a background task. */
private const val BACKGROUND_FLUSH_TIMEOUT_MS = 10_000L

private const val ASSISTANT_FOLDER = "assistant"
private const val ASSISTANT_SESSIONS_FOLDER = "assistant-sessions"
