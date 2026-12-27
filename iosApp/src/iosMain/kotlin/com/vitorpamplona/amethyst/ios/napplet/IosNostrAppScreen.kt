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
package com.vitorpamplona.amethyst.ios.napplet

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.lifecycle.viewmodel.compose.viewModel
import com.vitorpamplona.amethyst.commons.browser.BrowserChrome
import com.vitorpamplona.amethyst.commons.browser.ui.pill.AccessInfoSheet
import com.vitorpamplona.amethyst.commons.browser.ui.pill.BrowserPill
import com.vitorpamplona.amethyst.commons.browser.ui.pill.BrowserPillEvent
import com.vitorpamplona.amethyst.commons.browser.ui.pill.BrowserPillUi
import com.vitorpamplona.amethyst.commons.browser.ui.pill.ConsoleLine
import com.vitorpamplona.amethyst.commons.browser.ui.pill.ConsoleSheet
import com.vitorpamplona.amethyst.commons.browser.ui.pill.FindInPagePill
import com.vitorpamplona.amethyst.commons.favorites.FavoriteApp
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.model.navigation.uri.uriToRoute
import com.vitorpamplona.amethyst.commons.napplet.HostProfile
import com.vitorpamplona.amethyst.commons.napplet.NappletThemeColors
import com.vitorpamplona.amethyst.commons.napplet.session.NappletFailure
import com.vitorpamplona.amethyst.commons.napplet.session.NappletSessionState
import com.vitorpamplona.amethyst.commons.napplet.ui.NappletConsentDialogs
import com.vitorpamplona.amethyst.commons.napplet.ui.NappletFetchingPane
import com.vitorpamplona.amethyst.commons.napplet.ui.NappletMessagePane
import com.vitorpamplona.amethyst.commons.napplet.ui.NappletWaitingPane
import com.vitorpamplona.amethyst.commons.napplet.ui.labelRes
import com.vitorpamplona.amethyst.commons.relayClient.event.EventFinderFilterAssemblerSubscription
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.cancel
import com.vitorpamplona.amethyst.commons.resources.napplet_desktop_failed_engine
import com.vitorpamplona.amethyst.commons.resources.napplet_desktop_failed_fetch
import com.vitorpamplona.amethyst.commons.resources.napplet_desktop_open_failed
import com.vitorpamplona.amethyst.commons.resources.napplet_failed_page_gone
import com.vitorpamplona.amethyst.commons.resources.napplet_failed_route_device
import com.vitorpamplona.amethyst.commons.resources.napplet_js_dialog_ok
import com.vitorpamplona.amethyst.commons.resources.tor_waiting
import com.vitorpamplona.amethyst.commons.ui.components.PlatformBackHandler
import com.vitorpamplona.amethyst.commons.ui.navigation.bottombars.AppBottomBar
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.shell.LocalAccountSwitcher
import com.vitorpamplona.amethyst.commons.ui.note.elements.NoteDropDownMenu
import com.vitorpamplona.amethyst.commons.ui.platform.LocalAppServices
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.amethyst.ios.browser.IosBrowserFiles
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import platform.UIKit.UIAlertAction
import platform.UIKit.UIAlertActionStyleCancel
import platform.UIKit.UIAlertActionStyleDefault
import platform.UIKit.UIAlertController
import platform.UIKit.UIAlertControllerStyleAlert
import platform.UIKit.UIApplication
import platform.UIKit.UITextField
import platform.UIKit.UIViewController

/**
 * Owns the napplet of one [Route.NostrApp] screen, scoped to the screen's back-stack entry: it runs
 * for as long as the screen exists, in sight or not (unattended while hidden), and closes with it.
 * The desktop's `NostrAppViewModel`.
 */
internal class IosNostrAppViewModel(
    private val host: IosNappletHost,
    private val route: Route.NostrApp,
) : ViewModel() {
    private val mutableSession = MutableStateFlow<IosNappletSession?>(null)

    /** The app; replaced when it starts again (a retry). Null until it starts. */
    val session: StateFlow<IosNappletSession?> = mutableSession.asStateFlow()

    private val mutableRefused = MutableStateFlow(false)

    /** Its event isn't a napplet this app can run, or nobody is logged in. */
    val refused: StateFlow<Boolean> = mutableRefused.asStateFlow()

    /** Starts the app once its event is known; later calls (a newer version of the event) change nothing. */
    fun start(event: Event) {
        if (mutableSession.value != null || mutableRefused.value) return
        host
            .openScreen(event, route.coordinate)
            .onSuccess { mutableSession.value = it }
            .onFailure { mutableRefused.value = true }
    }

    /** Starts the webxdc app the launcher readied for this screen. */
    fun startWebxdc() {
        if (mutableSession.value != null || mutableRefused.value) return
        host
            .openWebxdcScreen(route.coordinate)
            .onSuccess { mutableSession.value = it }
            .onFailure { mutableRefused.value = true }
    }

    fun retry() {
        val current = mutableSession.value ?: return
        host.reopenScreen(current)?.let { mutableSession.value = it }
    }

    private val mutableTextZoom = MutableStateFlow(100)

    /** The pill's text size, as a page zoom in percent; kept across a restart of the app. */
    val textZoom: StateFlow<Int> = mutableTextZoom.asStateFlow()

    fun setTextZoom(percent: Int) {
        mutableTextZoom.value = percent
    }

    /** Moves the site to Tor or the open web: it starts again there. */
    fun setNetworkMode(useTor: Boolean) {
        val current = mutableSession.value ?: return
        if (current.useTor == useTor) return
        host.setScreenNetworkMode(current, useTor)?.let { mutableSession.value = it }
    }

    override fun onCleared() {
        mutableSession.value?.let(host::closeScreen)
    }
}

/**
 * A napplet, nSite or webxdc app as a screen, with the trusted chrome Android's app screens have: the
 * pull-down [BrowserPill] over the app (reload, the star, text size, Tor for a site, what it can access,
 * its site settings, Block / Report), the shared panes while it loads, waits for Tor or fails, and its
 * consent questions in the shared cards over it. Pinned to the bottom bar it is a tab, with the bar under
 * it and "Open full screen" in the menu, as on Android. Back steps through the page's history first, then
 * leaves, as Android's host does.
 */
@Composable
internal fun IosNostrAppScreen(
    route: Route.NostrApp,
    nav: INav,
    host: IosNappletHost,
    accountViewModel: AccountViewModel,
) {
    val viewModel = viewModel(key = route.coordinate) { IosNostrAppViewModel(host, route) }
    val session by viewModel.session.collectAsState()
    val refused by viewModel.refused.collectAsState()

    // A webxdc app has no event: the launcher readied it for this screen.
    val webxdc = remember(route.coordinate) { host.isWebxdcRoute(route.coordinate) }
    if (webxdc) LaunchedEffect(Unit) { viewModel.startWebxdc() }

    // The app's event, from the cache, or fetched from relays while the screen waits for it.
    val note = remember(route.coordinate) { if (webxdc) null else LocalCache.checkGetOrCreateAddressableNote(route.coordinate) }
    if (note != null && session == null && !refused) {
        if (note.event == null) EventFinderFilterAssemblerSubscription(note)
        val state by note
            .flow()
            .metadata.stateFlow
            .collectAsState()
        LaunchedEffect(state.note.event) { state.note.event?.let(viewModel::start) }
    }

    val colors = MaterialTheme.colorScheme
    LaunchedEffect(colors.background, colors.onBackground, colors.primary) {
        host.updateTheme(NappletThemeColors(colors.background.hex(), colors.onBackground.hex(), colors.primary.hex()))
    }

    // The root of a bottom-bar tab (a pinned app) is embedded, with the bar under it; pushed, full screen.
    val embedded = !nav.canPop()
    val title = session?.launch?.title ?: route.coordinate.substringAfter(':').substringAfter(':')
    // App Store 4.7: the app, site or webxdc post can be reported and its author blocked from its screen,
    // with the note's own menu (Block / Report and the rest), as in the feed.
    val reported = note ?: remember(route.coordinate) { host.webxdcPostOf(route.coordinate)?.let(LocalCache::getNoteIfExists) }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize()) {
            // The app starts under the status bar; the pill hangs from this edge.
            Spacer(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars))
            Box(Modifier.fillMaxWidth().weight(1f)) {
                val current = session
                when {
                    current != null -> NostrApp(current, viewModel, nav, host, accountViewModel)
                    (note == null && !webxdc) || refused -> NappletMessagePane(stringRes(Res.string.napplet_desktop_open_failed), onRetry = null)
                    else -> NappletFetchingPane(null, title)
                }
                AppPill(route, title, current, embedded, webxdc, reported, viewModel, nav, host, accountViewModel)
            }
            if (embedded) AppBottomBar(route, nav, accountViewModel) { next -> nav.navBottomBar(next) }
        }
    }
}

/**
 * The trusted pull-down pill over the app, as Android's app screens and tabs draw it: the app can't draw
 * over it. A site gets the Tor row while Tor is on (switching starts it again on the new route).
 */
@Composable
private fun BoxScope.AppPill(
    route: Route.NostrApp,
    title: String,
    session: IosNappletSession?,
    embedded: Boolean,
    webxdc: Boolean,
    reported: Note?,
    viewModel: IosNostrAppViewModel,
    nav: INav,
    host: IosNappletHost,
    accountViewModel: AccountViewModel,
) {
    val favoriteApps = LocalAppServices.current.favoriteApps
    val favorites by favoriteApps.favorites.collectAsState()
    val favoriteId = "nostr:${route.coordinate}"
    val isFavorite = remember(favorites, favoriteId) { favorites.any { it.id == favoriteId } }

    val torEnabled by host.torEnabledState.collectAsState()
    // Recomputed as the account's store changes route (another of its sites opening on Tor).
    val routeChanges by host.stores.changes.collectAsState()
    val isSite = session?.launch?.profile == HostProfile.WEBSITE
    val useTor = session?.useTor == true
    val routedOverTor = remember(session, routeChanges) { session?.routedOverTor() == true }
    val state = session?.state?.collectAsState()?.value
    val textZoom by viewModel.textZoom.collectAsState()

    var expanded by remember { mutableStateOf(false) }
    var accessShowing by remember { mutableStateOf(false) }
    var reportShowing by remember { mutableStateOf(false) }
    var findOpen by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }
    var consoleShowing by remember { mutableStateOf(false) }
    val console =
        session
            ?.console
            ?.collectAsState()
            ?.value
            .orEmpty()
    val consoleErrors = remember(console) { console.count { it.level == ConsoleLine.Level.ERROR } }

    val accountSwitcher = LocalAccountSwitcher.current
    val ui =
        BrowserPillUi(
            title = title,
            chrome =
                BrowserChrome.State(
                    surface = if (isSite) BrowserChrome.Surface.NSITE else BrowserChrome.Surface.NAPPLET,
                    presentation = if (embedded) BrowserChrome.Presentation.EMBEDDED else BrowserChrome.Presentation.FULL_SCREEN,
                    url = "",
                    startUrl = "",
                    isLoading = state is NappletSessionState.Loading,
                    torOn = if (isSite && torEnabled) useTor else null,
                    torForced = !useTor && routedOverTor,
                    // A webxdc app came in a post: it has no address of its own to pin.
                    canFavorite = !webxdc,
                    hasSiteSettings = session != null,
                    hasAccessInfo = session != null,
                    // Both through the engine's tools world, never the bridge's.
                    hasConsole = session != null,
                    hasFind = session != null,
                    hasAddToHomeScreen = false,
                    hasReport = reported != null,
                    hasAccountSwitch = accountSwitcher?.hasMultipleAccounts == true && !webxdc,
                ),
            isFavorite = isFavorite,
            textZoom = textZoom,
            consoleShowing = consoleShowing,
            consoleErrors = consoleErrors,
        )

    fun onAction(action: BrowserChrome.Action) {
        expanded = false
        when (action) {
            BrowserChrome.Action.RELOAD, BrowserChrome.Action.STOP -> {
                viewModel.retry()
            }

            BrowserChrome.Action.FAVORITE -> {
                if (isFavorite) {
                    favoriteApps.remove(favoriteId)
                } else {
                    favoriteApps.add(FavoriteApp.NostrApp(route.coordinate, title, TimeUtils.nowMillis()))
                }
            }

            BrowserChrome.Action.OPEN_FULL_SCREEN -> {
                nav.nav(Route.NostrApp(route.coordinate))
            }

            BrowserChrome.Action.SWITCH_ACCOUNT -> {
                accountSwitcher?.open(Route.NostrApp(route.coordinate))
            }

            BrowserChrome.Action.TOR -> {
                viewModel.setNetworkMode(!useTor)
            }

            BrowserChrome.Action.ACCESS_INFO -> {
                accessShowing = true
            }

            BrowserChrome.Action.SITE_SETTINGS -> {
                session?.let { nav.nav(Route.ConnectedAppDetail(it.launch.identity.coordinate)) }
            }

            BrowserChrome.Action.REPORT -> {
                reportShowing = true
            }

            BrowserChrome.Action.FIND_IN_PAGE -> {
                consoleShowing = false
                findOpen = true
            }

            BrowserChrome.Action.CONSOLE -> {
                if (!consoleShowing) findOpen = false
                consoleShowing = !consoleShowing
            }

            else -> {}
        }
    }

    if (expanded) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.42f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { expanded = false },
        )
    }
    BrowserPill(
        ui = ui,
        expanded = expanded,
        onExpandedChange = { expanded = it },
        onEvent = { event ->
            when (event) {
                is BrowserPillEvent.Action -> {
                    onAction(event.action)
                }

                is BrowserPillEvent.TextZoom -> {
                    viewModel.setTextZoom(event.percent)
                }

                BrowserPillEvent.PageInfo -> {
                    expanded = false
                    if (session != null) accessShowing = true
                }

                BrowserPillEvent.Close -> {
                    nav.popBack()
                }

                else -> {}
            }
        },
        showClose = !embedded,
        modifier = Modifier.align(Alignment.TopCenter).widthIn(max = 640.dp),
    )

    // Back closes the open pill, find and the console before it reaches the app's history.
    PlatformBackHandler(enabled = expanded || findOpen || consoleShowing) {
        when {
            expanded -> {
                expanded = false
            }

            findOpen -> {
                findOpen = false
                findQuery = ""
                session?.clearFind()
            }

            else -> {
                consoleShowing = false
            }
        }
    }

    // Find and the console at the bottom, above the keyboard, as in the browser.
    if (session != null) {
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().imePadding()) {
            when {
                findOpen -> {
                    val find by session.find.collectAsState()
                    FindInPagePill(
                        query = findQuery,
                        onQueryChange = {
                            findQuery = it
                            session.find(it)
                        },
                        active = find.active,
                        total = find.total,
                        onNext = session::findNext,
                        onClose = {
                            findOpen = false
                            findQuery = ""
                            session.clearFind()
                        },
                    )
                }

                consoleShowing -> {
                    ConsoleSheet(
                        lines = console,
                        onCopy = { lines -> IosBrowserFiles.copy(lines.joinToString("\n") { it.formatted() }) },
                        onClear = session::clearConsole,
                        onCopyLine = { IosBrowserFiles.copy(it.formatted()) },
                        onClose = { consoleShowing = false },
                    )
                }
            }
        }
    }

    if (accessShowing && session != null) {
        val capabilities =
            session.launch.declared
                .map { stringRes(it.labelRes()) }
                .sorted()
        Dialog(onDismissRequest = { accessShowing = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                AccessInfoSheet(
                    title = title,
                    isWebsite = isSite,
                    capabilities = capabilities,
                    torOn = if (isSite && torEnabled) useTor else null,
                    onManagePermissions = {
                        accessShowing = false
                        nav.nav(Route.ConnectedAppDetail(session.launch.identity.coordinate))
                    },
                    onDone = { accessShowing = false },
                    modifier = Modifier.widthIn(max = 560.dp),
                )
            }
        }
    }

    if (reportShowing && reported != null) {
        NoteDropDownMenu(
            note = reported,
            onDismiss = { reportShowing = false },
            accountViewModel = accountViewModel,
            nav = nav,
        )
    }
}

@OptIn(ExperimentalForeignApi::class)
@Composable
private fun NostrApp(
    session: IosNappletSession,
    viewModel: IosNostrAppViewModel,
    nav: INav,
    host: IosNappletHost,
    accountViewModel: AccountViewModel,
) {
    // Attended while the screen is in the composition and the app is in front: hidden, its requests
    // that act for the user wait, and its dialogs are answered without showing.
    val lifecycle by LocalLifecycleOwner.current.lifecycle
        .currentStateAsState()
    val inFront = lifecycle.isAtLeast(Lifecycle.State.RESUMED)
    DisposableEffect(session, inFront) {
        session.setAttended(inFront)
        onDispose { session.setAttended(false) }
    }

    val ok = stringRes(Res.string.napplet_js_dialog_ok)
    val cancel = stringRes(Res.string.cancel)
    DisposableEffect(session, ok, cancel) {
        session.dialogs = AlertDialogs(session.launch.title, ok, cancel)
        session.onNostrLink = { uri -> uriToRoute(uri, accountViewModel.account)?.let(nav::nav) }
        onDispose { session.dialogs = null }
    }

    val state by session.state.collectAsState()
    val webView by session.webView.collectAsState()
    val title = session.launch.title

    PlatformBackHandler(enabled = state is NappletSessionState.Showing) {
        if (!session.goBack()) nav.popBack()
    }

    when (val current = state) {
        is NappletSessionState.Showing -> {
            val view = webView
            val textZoom by viewModel.textZoom.collectAsState()
            // Scales the shell and the app in its frame together, as the browser's text size does.
            LaunchedEffect(view, textZoom) { view?.pageZoom = textZoom / 100.0 }
            if (view != null) {
                UIKitView(
                    factory = { view },
                    modifier = Modifier.fillMaxSize(),
                    onRelease = { it.removeFromSuperview() },
                    properties = UIKitInteropProperties(isInteractive = true, isNativeAccessibilityEnabled = true),
                )
            }
        }

        is NappletSessionState.Loading -> {
            val download by session.download.collectAsState()
            NappletFetchingPane(download, title)
        }

        is NappletSessionState.WaitingForTor -> {
            NappletWaitingPane(stringRes(Res.string.tor_waiting))
        }

        is NappletSessionState.Failed -> {
            when (current.reason) {
                NappletFailure.UNREACHABLE -> NappletMessagePane(stringRes(Res.string.napplet_desktop_failed_fetch, title), onRetry = viewModel::retry)
                NappletFailure.ENGINE -> NappletMessagePane(stringRes(Res.string.napplet_desktop_failed_engine), onRetry = viewModel::retry)
                NappletFailure.RENDERER_GONE -> NappletMessagePane(stringRes(Res.string.napplet_failed_page_gone, title), onRetry = viewModel::retry)
                NappletFailure.ROUTE_BLOCKED -> NappletMessagePane(stringRes(Res.string.napplet_failed_route_device, title), onRetry = viewModel::retry)
            }
        }
    }

    // One question at a time, the oldest first, over the app.
    val app = session.launch.identity.coordinate
    NappletConsentDialogs(host.consent, apps = { it == app }, accountViewModel = accountViewModel)
}

/**
 * The page's `alert`, `confirm` and `prompt`, as the system's alerts over the app, titled with the
 * app's name so a page can't pass one off as Amethyst's own. Android's full-screen host shows its
 * WebView's default dialogs the same way.
 */
private class AlertDialogs(
    private val title: String,
    private val ok: String,
    private val cancel: String,
) : NappletJsDialogs {
    override fun alert(
        message: String,
        done: () -> Unit,
    ) = present(message, done, onCancel = null) {}

    override fun confirm(
        message: String,
        done: (Boolean) -> Unit,
    ) = present(message, { done(true) }, onCancel = { done(false) }) {}

    override fun prompt(
        message: String,
        defaultText: String?,
        done: (String?) -> Unit,
    ) {
        var field: UITextField? = null
        present(message, { done(field?.text ?: "") }, onCancel = { done(null) }) { alert ->
            alert.addTextFieldWithConfigurationHandler {
                it?.text = defaultText
                field = it
            }
        }
    }

    private fun present(
        message: String,
        onOk: () -> Unit,
        onCancel: (() -> Unit)?,
        configure: (UIAlertController) -> Unit,
    ) {
        val presenter = topViewController()
        if (presenter == null) {
            if (onCancel != null) onCancel() else onOk()
            return
        }
        val alert = UIAlertController.alertControllerWithTitle(title, message, UIAlertControllerStyleAlert)
        configure(alert)
        if (onCancel != null) alert.addAction(UIAlertAction.actionWithTitle(cancel, UIAlertActionStyleCancel) { onCancel() })
        alert.addAction(UIAlertAction.actionWithTitle(ok, UIAlertActionStyleDefault) { onOk() })
        presenter.presentViewController(alert, animated = true, completion = null)
    }

    @Suppress("DEPRECATION")
    private fun topViewController(): UIViewController? {
        var top = UIApplication.sharedApplication.keyWindow?.rootViewController ?: return null
        while (true) top = top.presentedViewController ?: return top
    }
}

// The color as the `#RRGGBB` a page's CSS reads.
private fun Color.hex(): String = "#" + (toArgb() and 0xFFFFFF).toString(16).padStart(6, '0').uppercase()
