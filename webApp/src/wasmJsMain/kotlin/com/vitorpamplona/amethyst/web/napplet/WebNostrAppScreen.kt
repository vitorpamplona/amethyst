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
package com.vitorpamplona.amethyst.web.napplet

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import com.vitorpamplona.amethyst.commons.browser.BrowserChrome
import com.vitorpamplona.amethyst.commons.browser.ui.pill.AccessInfoSheet
import com.vitorpamplona.amethyst.commons.browser.ui.pill.BrowserPill
import com.vitorpamplona.amethyst.commons.browser.ui.pill.BrowserPillEvent
import com.vitorpamplona.amethyst.commons.browser.ui.pill.BrowserPillUi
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
import com.vitorpamplona.amethyst.commons.napplet.ui.labelRes
import com.vitorpamplona.amethyst.commons.relayClient.event.EventFinderFilterAssemblerSubscription
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.napplet_desktop_failed_engine
import com.vitorpamplona.amethyst.commons.resources.napplet_desktop_failed_fetch
import com.vitorpamplona.amethyst.commons.resources.napplet_desktop_open_failed
import com.vitorpamplona.amethyst.commons.ui.components.PlatformBackHandler
import com.vitorpamplona.amethyst.commons.ui.navigation.bottombars.AppBottomBar
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.shell.LocalAccountSwitcher
import com.vitorpamplona.amethyst.commons.ui.note.elements.NoteDropDownMenu
import com.vitorpamplona.amethyst.commons.ui.platform.LocalAppServices
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Owns the app of one [Route.NostrApp] screen, scoped to the screen's back-stack entry, as on iOS and the desktop. */
internal class WebNostrAppViewModel(
    private val host: WebNappletHost,
    private val route: Route.NostrApp,
) : ViewModel() {
    private val mutableSession = MutableStateFlow<WebNappletSession?>(null)

    /** The app; replaced when it starts again. Null until it starts. */
    val session: StateFlow<WebNappletSession?> = mutableSession.asStateFlow()

    private val mutableRefused = MutableStateFlow(false)

    /** Its event isn't a napplet this app can run, or nobody is logged in. */
    val refused: StateFlow<Boolean> = mutableRefused.asStateFlow()

    private val mutableTextZoom = MutableStateFlow(BrowserChrome.DEFAULT_TEXT_ZOOM)

    /** The pill's text size, in percent; kept across a restart of the app. */
    val textZoom: StateFlow<Int> = mutableTextZoom.asStateFlow()

    /** Starts the app once its event is known; later calls (a newer version of the event) change nothing. */
    fun start(event: Event) = startWith { host.openScreen(event, route.coordinate) }

    /** Starts the webxdc app the launcher readied for this screen. */
    fun startWebxdc() = startWith { host.openWebxdcScreen(route.coordinate) }

    private fun startWith(open: () -> Result<WebNappletSession>) {
        if (mutableSession.value != null || mutableRefused.value) return
        open()
            .onSuccess { mutableSession.value = it }
            .onFailure { mutableRefused.value = true }
    }

    fun retry() {
        val current = mutableSession.value ?: return
        host.reopenScreen(current)?.let { mutableSession.value = it }
    }

    fun setTextZoom(percent: Int) {
        mutableTextZoom.value = percent
    }

    override fun onCleared() {
        mutableSession.value?.let(host::closeScreen)
    }
}

/**
 * A napplet, nSite or webxdc app as a screen, with the trusted chrome the other apps give it: the
 * pull-down [BrowserPill] (reload, the star, text size, what it can access, its settings, Block /
 * Report), the shared panes while it loads or fails, and its consent questions over it. Back steps
 * through the app's own history first, then leaves.
 *
 * The app keeps clear of the pill's handle: the browser puts its frame over anything drawn there.
 */
@Composable
internal fun WebNostrAppScreen(
    route: Route.NostrApp,
    nav: INav,
    host: WebNappletHost,
    accountViewModel: AccountViewModel,
) {
    val viewModel = viewModel(key = route.coordinate) { WebNostrAppViewModel(host, route) }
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
    val reported = note ?: remember(route.coordinate) { host.webxdcPostOf(route.coordinate)?.let(LocalCache::getNoteIfExists) }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxWidth().weight(1f)) {
                var pillHeight by remember { mutableStateOf(0.dp) }
                val current = session
                Box(Modifier.fillMaxSize().padding(top = pillHeight)) {
                    when {
                        current != null -> NostrApp(current, viewModel, nav, host, accountViewModel)
                        (note == null && !webxdc) || refused -> NappletMessagePane(stringRes(Res.string.napplet_desktop_open_failed), onRetry = null)
                        else -> NappletFetchingPane(null, title)
                    }
                }
                AppPill(route, title, current, embedded, webxdc, reported, viewModel, nav, accountViewModel) { pillHeight = it }
            }
            if (embedded) AppBottomBar(route, nav, accountViewModel) { next -> nav.navBottomBar(next) }
        }
    }
}

/** The trusted pull-down pill over the app: the app can't draw over it. */
@Composable
private fun BoxScope.AppPill(
    route: Route.NostrApp,
    title: String,
    session: WebNappletSession?,
    embedded: Boolean,
    webxdc: Boolean,
    reported: Note?,
    viewModel: WebNostrAppViewModel,
    nav: INav,
    accountViewModel: AccountViewModel,
    onHandleHeight: (Dp) -> Unit,
) {
    val favoriteApps = LocalAppServices.current.favoriteApps
    val favorites by favoriteApps.favorites.collectAsState()
    val favoriteId = "nostr:${route.coordinate}"
    val isFavorite = remember(favorites, favoriteId) { favorites.any { it.id == favoriteId } }

    val isSite = session?.launch?.profile == HostProfile.WEBSITE
    val state = session?.state?.collectAsState()?.value
    val textZoom by viewModel.textZoom.collectAsState()

    var expanded by remember { mutableStateOf(false) }
    var accessShowing by remember { mutableStateOf(false) }
    var reportShowing by remember { mutableStateOf(false) }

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
                    // A webxdc app came in a post: it has no address of its own to pin.
                    canFavorite = !webxdc,
                    hasSiteSettings = session != null,
                    hasAccessInfo = session != null,
                    // The browser's own tools do both; this page can't look into the frame.
                    hasConsole = false,
                    hasFind = false,
                    hasAddToHomeScreen = false,
                    hasReport = reported != null,
                    hasAccountSwitch = accountSwitcher?.hasMultipleAccounts == true && !webxdc,
                ),
            isFavorite = isFavorite,
            textZoom = textZoom,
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

            BrowserChrome.Action.ACCESS_INFO -> {
                accessShowing = true
            }

            BrowserChrome.Action.SITE_SETTINGS -> {
                session?.let { nav.nav(Route.ConnectedAppDetail(it.launch.identity.coordinate)) }
            }

            BrowserChrome.Action.REPORT -> {
                reportShowing = true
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
    val density = LocalDensity.current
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
        modifier =
            Modifier
                .align(Alignment.TopCenter)
                .widthIn(max = 640.dp)
                .onSizeChanged { size ->
                    // Open, or on its way: the app stays where it was, under it.
                    val height = with(density) { size.height.toDp() }
                    if (!expanded && height <= MAX_HANDLE_HEIGHT) onHandleHeight(height)
                },
    )

    PlatformBackHandler(enabled = expanded) { expanded = false }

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
                    torOn = null,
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

@Composable
private fun NostrApp(
    session: WebNappletSession,
    viewModel: WebNostrAppViewModel,
    nav: INav,
    host: WebNappletHost,
    accountViewModel: AccountViewModel,
) {
    AttendWhileShown(session)
    SideEffect { session.onNostrLink = { uri -> uriToRoute(uri, accountViewModel.account)?.let(nav::nav) } }

    val state by session.state.collectAsState()
    val painted by session.engine.painted.collectAsState()
    val depth by session.engine.depth.collectAsState()
    val textZoom by viewModel.textZoom.collectAsState()
    val title = session.launch.title

    PlatformBackHandler(enabled = depth > 0 && state is NappletSessionState.Showing) { session.goBack() }

    when (val current = state) {
        is NappletSessionState.Showing -> {
            SandboxSurface(session.engine, alwaysUp = true, Modifier.fillMaxSize(), zoom = textZoom / 100.0)
            if (!painted) NappletFetchingPane(null, title)
        }

        is NappletSessionState.Failed -> {
            when (current.reason) {
                NappletFailure.UNREACHABLE -> NappletMessagePane(stringRes(Res.string.napplet_desktop_failed_fetch, title), onRetry = viewModel::retry)
                else -> NappletMessagePane(stringRes(Res.string.napplet_desktop_failed_engine), onRetry = viewModel::retry)
            }
        }

        // There is no Tor to wait for here.
        else -> {
            val download by session.download.collectAsState()
            NappletFetchingPane(download, title)
        }
    }

    // One question at a time, the oldest first, over the app.
    val app = session.launch.identity.coordinate
    NappletConsentDialogs(host.consent, apps = { it == app }, accountViewModel = accountViewModel)
}

// Taller than this the pill is open.
private val MAX_HANDLE_HEIGHT = 56.dp

// The color as the `#RRGGBB` a page's CSS reads.
private fun Color.hex(): String = "#" + (toArgb() and 0xFFFFFF).toString(16).padStart(6, '0').uppercase()
