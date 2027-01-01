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

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHost
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.IntOffset
import com.vitorpamplona.amethyst.commons.account.AccountSessionManager
import com.vitorpamplona.amethyst.commons.appupdate.AppUpdateController
import com.vitorpamplona.amethyst.commons.claudecode.ClaudeCodeService
import com.vitorpamplona.amethyst.commons.claudecode.GitAgents
import com.vitorpamplona.amethyst.commons.claudecode.NostrMerger
import com.vitorpamplona.amethyst.commons.devices.Devices
import com.vitorpamplona.amethyst.commons.devices.ui.DevicesDockPanel
import com.vitorpamplona.amethyst.commons.keystorage.KeyStorageController
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.model.navigation.uri.findQueryParameterValue
import com.vitorpamplona.amethyst.commons.model.navigation.uri.uriToRoute
import com.vitorpamplona.amethyst.commons.nip34Git.gitHttpTransport
import com.vitorpamplona.amethyst.commons.nip34Git.ui.agents.WatchGitAgentPolicyRepositories
import com.vitorpamplona.amethyst.commons.notifications.NotificationClickPlan
import com.vitorpamplona.amethyst.commons.notifications.NotificationClickRules
import com.vitorpamplona.amethyst.commons.privacylock.PrivacyLockSettings
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.desktop_key_not_kept_description
import com.vitorpamplona.amethyst.commons.scheduledposts.ScheduledPostStatus
import com.vitorpamplona.amethyst.commons.ui.app.AppRoot
import com.vitorpamplona.amethyst.commons.ui.app.RedialRelaysOnReturn
import com.vitorpamplona.amethyst.commons.ui.components.KeyboardNavigationHost
import com.vitorpamplona.amethyst.commons.ui.keystorage.KeyNotKeptDialog
import com.vitorpamplona.amethyst.commons.ui.keystorage.LocalKeyStorage
import com.vitorpamplona.amethyst.commons.ui.navigation.dock.DockPanelSpec
import com.vitorpamplona.amethyst.commons.ui.navigation.dock.LocalDockController
import com.vitorpamplona.amethyst.commons.ui.navigation.dock.PanelWindowSpec
import com.vitorpamplona.amethyst.commons.ui.navigation.host.LocalNavDestinations
import com.vitorpamplona.amethyst.commons.ui.navigation.host.NavDestinations
import com.vitorpamplona.amethyst.commons.ui.navigation.host.UnavailableScreen
import com.vitorpamplona.amethyst.commons.ui.navigation.host.composableFromEndArgs
import com.vitorpamplona.amethyst.commons.ui.navigation.host.desktopOnlyDestinations
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.Nav
import com.vitorpamplona.amethyst.commons.ui.navigation.windows.ScreenWindowSpec
import com.vitorpamplona.amethyst.commons.ui.platform.LocalAppPlatform
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.claudecode.AssistantDockPanel
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.claudecode.PagePreview
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.claudecode.PagePreviewDockPanel
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.buildSettingsCatalog
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.tor.TorConnectionFailureDialog
import com.vitorpamplona.amethyst.commons.ui.translations.ScreenGrabber
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.amethyst.desktop.napplet.DesktopNappletHost
import com.vitorpamplona.amethyst.desktop.napplet.LocalPagePreview
import com.vitorpamplona.amethyst.desktop.napplet.NostrAppScreen
import com.vitorpamplona.amethyst.desktop.napplet.WebPageScreen
import com.vitorpamplona.amethyst.desktop.platform.AppWindow
import com.vitorpamplona.amethyst.desktop.platform.IconResources
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip19Bech32.toNpub
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.withContext
import org.jetbrains.skiko.SkiaLayer
import java.awt.Container
import java.awt.Window
import java.io.File

/**
 * The desktop's answers to the shared app root. The window size comes from the default
 * ([AppRoot.rememberScreenLayoutSpec] reads the window), so a narrow window gets the bottom bar and a
 * wide one the rail or the drawer, as on a phone or a laptop.
 */
class DesktopAppRoot(
    private val modules: DesktopAppModules,
    /** Runs napplets, nSites and web pages; null where Chromium isn't offered. */
    private val nappletHost: DesktopNappletHost? = null,
) : AppRoot {
    override val privacyLockSettings: PrivacyLockSettings get() = modules.privacyLockSettings

    override val blurWalletWhenUnfocused: Boolean = true

    // The window as Skia drew it, its popups and dialogs in it: the root's own layer misses those.
    override val screenGrabber: ScreenGrabber = ScreenGrabber { withContext(Dispatchers.Main) { focusedWindowPicture() } }

    override val keyStorage: KeyStorageController get() = modules.keyStorageController

    override val appUpdates: StateFlow<AppUpdateController?> get() = modules.appUpdates

    private val host by lazy { DesktopAccountViewModelHost(modules) }

    init {
        // Pages a coding agent writes show beside its chat, in the Chromium web pages use.
        nappletHost?.let { napplets ->
            PagePreview.view = { page, reloads, modifier -> LocalPagePreview(page, reloads, modifier, napplets) }
        }
    }

    /** Hands the logged-in shell's navigator to the menu bar, which lives outside the shared app. */
    val navigator = DesktopNavigator(DesktopWindowManager { File(modules.filesDir, "screen-windows.properties") })

    override fun createAccountViewModel(account: Account): AccountViewModel =
        AccountViewModel(
            account = account,
            settings = modules.uiState,
            torSettings = modules.torPrefs.value,
            dataSources = modules.sources,
            httpClientBuilder = modules.roleBasedHttpClientBuilder,
            nip05ClientBuilder = { modules.nip05Client },
            host = host,
        ).also { host.notices.target = it.toastManager }

    /**
     * Keeps the relay pool and the HTTP clients alive while the window is open, and redials the
     * relays that dropped while it was minimized once it is restored.
     */
    @Composable
    override fun AppEffects() {
        modules.relayProxyClientConnector.relayServices.collectAsState()
        RedialRelaysOnReturn(modules.relayProxyClientConnector.foreground)
        modules.okHttpClients.defaultHttpClient.collectAsState()
        modules.okHttpClients.defaultHttpClientWithoutProxy.collectAsState()

        TorConnectionFailureDialog(modules.torManager)

        KeyNotKeptDialog(modules.sessionStore.keyVaultFailure, stringRes(Res.string.desktop_key_not_kept_description), modules.sessionStore::clearKeyVaultFailure)

        // Keeps the OS timer registered only while posts wait to go out, so they publish even
        // when the app is closed. A no-op from `gradle run`, where there is no app binary.
        LaunchedEffect(Unit) {
            var lastHadPending: Boolean? = null
            modules.scheduledPostStore.flow.collect { posts ->
                val hasPending = posts.any { it.status == ScheduledPostStatus.PENDING || it.status == ScheduledPostStatus.PUBLISHING }
                if (hasPending != lastHadPending) {
                    lastHadPending = hasPending
                    withContext(Dispatchers.IO) {
                        if (hasPending) modules.osScheduler.ensureRegistered() else modules.osScheduler.unregister()
                    }
                }
            }
        }
    }

    /** Tells the account notifications whether the main window has the focus. */
    @Composable
    override fun LoggedInEffects(accountViewModel: AccountViewModel) {
        // Every account is notified (DesktopAccountsNotified); the one on screen holds its toasts
        // back while this window has the focus.
        val windowInfo = LocalWindowInfo.current
        LaunchedEffect(windowInfo) {
            snapshotFlow { windowInfo.isWindowFocused }.collect { modules.mainWindowFocused.value = it }
        }
        DisposableEffect(Unit) {
            val job = modules.notifications.watchClaudeCode(modules.mainWindowFocused)
            onDispose { job.cancel() }
        }

        // A coding agent's merge of a Nostr pull request is signed by the account on screen, once the user approves it.
        DisposableEffect(accountViewModel) {
            val session = NostrMerger.Session(accountViewModel.account, accountViewModel.httpClientBuilder.gitHttpTransport())
            ClaudeCodeService.shared.bindNostr(session)
            onDispose { ClaudeCodeService.shared.unbindNostr(session) }
        }

        // Repository agent policies go by the account on screen (its follows), and watch their repositories' relays.
        DisposableEffect(accountViewModel.account) {
            val account = accountViewModel.account
            GitAgents.shared.bind(account)
            onDispose { GitAgents.shared.unbind(account) }
        }
        WatchGitAgentPolicyRepositories(GitAgents.shared, accountViewModel)

        // Each account publishes only its own scheduled posts, to its outbox relays.
        DisposableEffect(accountViewModel.account) {
            val account = accountViewModel.account
            val loop =
                modules.scheduledPostScheduler.start(
                    client = modules.client,
                    accountPubkey = account.signer.pubKey,
                    resolveRelays = { account.outboxRelays.flow.value },
                )
            onDispose { modules.scheduledPostScheduler.stop(loop) }
        }
    }

    /**
     * A screen window: placed and sized by [DesktopWindowManager]. It carries the app's shortcuts
     * and, on macOS, its menu bar, and shows the toasts while it has the focus.
     */
    @Composable
    override fun ScreenWindow(
        window: ScreenWindowSpec,
        content: @Composable () -> Unit,
    ) {
        val windows = navigator.windows
        val state = remember(window.id) { windows.initialState(window) }
        val quit = { modules.quitRequests.tryEmit(Unit) }
        AppWindow(
            onCloseRequest = window.onClose,
            state = state,
            title = window.title,
            icon = IconResources.adaptedBitmapPainter,
            onPreviewKeyEvent = { navigator.handleShortcut(it, onQuit = { val _ = quit() }) },
        ) {
            val focused = LocalWindowInfo.current.isWindowFocused
            windows.ScreenWindowEffects(window, this.window, state, focused)
            frameScope?.DesktopMenuBar(navigator, onQuit = { val _ = quit() }, installAppMenu = false)

            val snackbars = (LocalAppPlatform.current as? DesktopAppPlatform)?.snackbarHostState
            Box(Modifier.fillMaxSize()) {
                // Its own keyboard navigation: the keys go to the window that has them.
                KeyboardNavigationHost { content() }
                // Toasts show in the window the user is in.
                if (focused && snackbars != null) SnackbarHost(snackbars, Modifier.align(Alignment.BottomCenter))
            }
        }
    }

    /** The assistant beside the screen, as an IDE's tool window. */
    override fun dockPanels(accountViewModel: AccountViewModel): List<DockPanelSpec> =
        // The device panel only where there are devices to drive: an Android SDK, or Xcode's simulators.
        // The page preview only where Chromium is offered to draw the pages.
        listOfNotNull(AssistantDockPanel, DevicesDockPanel.takeIf { hasDevices }, PagePreviewDockPanel.takeIf { nappletHost != null })

    override val supportsPanelWindows: Boolean = true

    override fun mainWindowScreenOrigin(): IntOffset? = navigator.windows.mainContentOrigin()

    /**
     * A dock panel in a window of its own: placed where it was dropped, or beside the main window.
     * Its header moves the window, and docks the panel back when dropped on the main window.
     */
    @Composable
    override fun PanelWindow(
        window: PanelWindowSpec,
        content: @Composable (headerDrag: Modifier) -> Unit,
    ) {
        val windows = navigator.windows
        val state = remember(window.id) { windows.initialState(window) }
        val quit = { modules.quitRequests.tryEmit(Unit) }
        AppWindow(
            onCloseRequest = window.onClose,
            state = state,
            title = window.title,
            icon = IconResources.adaptedBitmapPainter,
            onPreviewKeyEvent = { navigator.handleShortcut(it, onQuit = { val _ = quit() }) },
        ) {
            windows.PanelWindowEffects(window, this.window, state)
            frameScope?.DesktopMenuBar(navigator, onQuit = { val _ = quit() }, installAppMenu = false)
            val dock = LocalDockController.current
            val frame = this.window
            val drag = remember(frame, dock, window.id) { if (dock != null) Modifier.panelWindowDrag(frame, window.id, windows, dock) else Modifier }
            KeyboardNavigationHost { content(drag) }
        }
    }

    override fun registerDestinations(
        destinations: NavDestinations,
        accountViewModel: AccountViewModel,
    ) {
        destinations.desktopOnlyDestinations(accountViewModel)
        // A web page, a napplet and an nSite are screens like any other: the layout puts each on the
        // stack, in a deck column, a tab or a window.
        nappletHost?.let { host ->
            destinations.composableFromEndArgs<Route.WebPage>(capWidth = false) { route -> WebPageScreen(route, nav, host) }
            destinations.composableFromEndArgs<Route.NostrApp>(capWidth = false) { route -> NostrAppScreen(route, nav, host) }
            // A web app pinned to the bar: its page, one per app.
            destinations.composableFromEndArgs<Route.WebApp>(capWidth = false) { route ->
                WebPageScreen(Route.WebPage(route.url, id = PINNED_WEB_APP + route.url), nav, host)
            }
        }
        // Screens only Android has (Health Connect, the QR camera, share-as-image...) still have
        // ways in here: synced bar items, links, shared menus. Show the closest screen there is
        // (the note, the system browser) or a notice, not a crash.
        destinations.unavailable { route -> UnavailableScreen(route, accountViewModel, nav) }
    }

    @Composable
    override fun NavigationEffects(
        accountViewModel: AccountViewModel,
        nav: Nav,
        sessionManager: AccountSessionManager,
    ) {
        // The menu bar mirrors the drawer and the Settings screen, so it takes what they read here.
        val destinations = LocalNavDestinations.current
        val uriHandler = LocalUriHandler.current
        val platform = LocalAppPlatform.current
        val hasKeyStorage = LocalKeyStorage.current != null
        // Built when first read: only the macOS menu bar reads it, and building it reads every
        // Settings label, which cost the first frame ~9% of its UI-thread time elsewhere for nothing.
        val settingsCatalog =
            remember(accountViewModel, nav, destinations, uriHandler, platform, hasKeyStorage) {
                lazy {
                    buildSettingsCatalog(
                        nav = nav,
                        uriHandler = uriHandler,
                        hasPrivateKey = accountViewModel.account.settings.keyPair.privKey != null,
                        canSign = accountViewModel.isWriteable(),
                        legal = platform.legalSettingsCategory(uriHandler),
                        // Its confirmation dialog belongs to the Settings screen; a menu has none.
                        onResetMarmot = null,
                        canOpen = { route -> destinations?.has(route) ?: true },
                        hasKeyStorage = hasKeyStorage,
                    )
                }
            }

        // A section asked for from a screen window, or a layout switch, brings the main window back.
        LaunchedEffect(nav) {
            snapshotFlow { nav.stacks.model.windowFocus }.collect { focus ->
                val model = nav.stacks.model
                if (focus != null && model.entries.any { it.id == focus.id && model.isMainScreen(it) }) navigator.windows.showMainWindow()
            }
        }
        LaunchedEffect(nav.stacks.arrangement) { navigator.windows.showMainWindow(raise = false) }

        val dock = LocalDockController.current
        DisposableEffect(dock) {
            navigator.dock = dock
            onDispose { if (navigator.dock === dock) navigator.dock = null }
        }

        DisposableEffect(nav, accountViewModel, destinations, settingsCatalog) {
            navigator.nav = nav
            navigator.userPubKeyHex = accountViewModel.account.signer.pubKey
            navigator.accountViewModel = accountViewModel
            navigator.destinations = destinations
            navigator.settingsCatalog = settingsCatalog
            onDispose {
                if (navigator.nav === nav) {
                    navigator.nav = null
                    navigator.userPubKeyHex = null
                    navigator.accountViewModel = null
                    navigator.destinations = null
                    navigator.settingsCatalog = lazyOf(emptyList())
                }
            }
        }

        // OS-opened nostr:/amethyst: links, queued by DesktopDeepLinks (main()'s argv, the macOS
        // open-URI event, or a second launch forwarded over the instance bus), routed through the
        // shared parser once a logged-in shell exists. A link for another saved account
        // (`?account=`, as Android's notification links carry) switches to it first and opens there;
        // this shell then goes away with its account.
        LaunchedEffect(nav, accountViewModel) {
            DesktopDeepLinks.pending.filterNotNull().collect { uri ->
                DesktopDeepLinks.pending.value = null
                val npub = uri.findQueryParameterValue("account")
                if (npub != null && npub != sessionManager.currentAccountNPub()) {
                    sessionManager.checkAndSwitchUserSync(npub) { account -> uriToRoute(uri, account) }
                } else {
                    // A new stack, as Android opens a link: a push would leave a second Notifications
                    // screen (back arrow, no bar) over the tab the link meant, one more per link.
                    uriToRoute(uri, accountViewModel.account)?.let { route -> nav.newStack(route) }
                }
                // A link opens where it can be seen: a main window hidden (kept for a print, or closed
                // beside screen windows) comes back.
                navigator.windows.showMainWindow()
            }
        }

        // A click on an OS notification (the window came forward already, NotificationClickRouter):
        // open what it was about, in the account it was for.
        LaunchedEffect(nav, accountViewModel) {
            val clicks = modules.notifications.clicks
            clicks.pending.filterNotNull().collect { click ->
                clicks.pending.value = null
                val account = accountViewModel.account
                val savedNpubs = sessionManager.localPreferences.allSavedAccounts().mapTo(HashSet()) { it.npub }
                val plan = NotificationClickRules.plan(click, account.signer.pubKey) { hex -> hex.hexToByteArray().toNpub() in savedNpubs }
                when (plan) {
                    is NotificationClickPlan.Open -> {
                        // The Observer already on top, on a past edition: opening its route again does
                        // nothing, so it is told to show today, the paper the notification is about.
                        if (NotificationClickRules.showsToday(plan.target)) modules.frontPagePrinters.existing(account.signer.pubKey)?.showToday()
                        // A new stack, like a deep link above and a tapped Android notification.
                        NotificationClickRules.routeFor(plan.target, account)?.let { nav.newStack(it) }
                    }

                    is NotificationClickPlan.SwitchAndOpen -> {
                        sessionManager.checkAndSwitchUserSync(plan.account.hexToByteArray().toNpub()) { switched ->
                            plan.target?.let { NotificationClickRules.routeFor(it, switched) }
                        }
                    }

                    NotificationClickPlan.ShowOnly -> {}
                }
            }
        }
    }
}

// The id of a pinned web app's page: one per app, so its tab finds its title.
internal const val PINNED_WEB_APP = "pinned:"

/** Looked up once: the dock's panel list is asked for on every composition of the shell. */
private val hasDevices: Boolean by lazy { Devices.supported }

/** The focused Amethyst window (else the first showing one) as Skia last drew it; null before its first frame. */
private fun focusedWindowPicture(): ImageBitmap? =
    Window
        .getWindows()
        .filter { it.isShowing }
        .sortedByDescending { it.isFocused }
        .firstNotNullOfOrNull { skiaLayerIn(it) }
        ?.screenshot()
        ?.asComposeImageBitmap()

private fun skiaLayerIn(container: Container): SkiaLayer? {
    if (container is SkiaLayer) return container
    for (child in container.components) {
        if (child is Container) skiaLayerIn(child)?.let { return it }
    }
    return null
}
