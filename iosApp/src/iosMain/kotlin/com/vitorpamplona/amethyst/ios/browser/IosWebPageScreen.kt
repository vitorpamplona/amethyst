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
package com.vitorpamplona.amethyst.ios.browser

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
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
import com.vitorpamplona.amethyst.commons.browser.BrowserDownloadItem
import com.vitorpamplona.amethyst.commons.browser.OmniboxInput
import com.vitorpamplona.amethyst.commons.browser.OmniboxSuggestions
import com.vitorpamplona.amethyst.commons.browser.PageLoadFailure
import com.vitorpamplona.amethyst.commons.browser.SearchEngines
import com.vitorpamplona.amethyst.commons.browser.ui.PageLoadError
import com.vitorpamplona.amethyst.commons.browser.ui.pill.AddressSuggestion
import com.vitorpamplona.amethyst.commons.browser.ui.pill.BrowserPill
import com.vitorpamplona.amethyst.commons.browser.ui.pill.BrowserPillEvent
import com.vitorpamplona.amethyst.commons.browser.ui.pill.BrowserPillUi
import com.vitorpamplona.amethyst.commons.browser.ui.pill.ConsoleLine
import com.vitorpamplona.amethyst.commons.browser.ui.pill.ConsoleSheet
import com.vitorpamplona.amethyst.commons.browser.ui.pill.DownloadPromptCard
import com.vitorpamplona.amethyst.commons.browser.ui.pill.FindInPagePill
import com.vitorpamplona.amethyst.commons.browser.ui.pill.PageDialogCard
import com.vitorpamplona.amethyst.commons.browser.ui.pill.PageInfoSheet
import com.vitorpamplona.amethyst.commons.browser.ui.pill.PermissionPromptCard
import com.vitorpamplona.amethyst.commons.favorites.FavoriteApp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.model.navigation.uri.uriToRoute
import com.vitorpamplona.amethyst.commons.napplet.BrowserOriginPolicy
import com.vitorpamplona.amethyst.commons.napplet.ui.NappletConsentDialogs
import com.vitorpamplona.amethyst.commons.napplet.ui.NappletMessagePane
import com.vitorpamplona.amethyst.commons.napplet.ui.NappletWaitingPane
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.browser_download_done
import com.vitorpamplona.amethyst.commons.resources.browser_download_ready
import com.vitorpamplona.amethyst.commons.resources.browser_download_stopped
import com.vitorpamplona.amethyst.commons.resources.browser_downloading
import com.vitorpamplona.amethyst.commons.resources.cancel
import com.vitorpamplona.amethyst.commons.resources.copied_to_clipboard
import com.vitorpamplona.amethyst.commons.resources.dismiss
import com.vitorpamplona.amethyst.commons.resources.napplet_desktop_failed_engine
import com.vitorpamplona.amethyst.commons.resources.napplet_failed_page_gone
import com.vitorpamplona.amethyst.commons.resources.save
import com.vitorpamplona.amethyst.commons.resources.tor_waiting
import com.vitorpamplona.amethyst.commons.ui.components.PlatformBackHandler
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.shell.LocalAccountSwitcher
import com.vitorpamplona.amethyst.commons.ui.platform.LocalAppServices
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.cinterop.ExperimentalForeignApi

/**
 * Owns the page of one browser screen, scoped to the screen's back-stack entry: the page runs as long
 * as the screen exists, in sight or not, and closes with it.
 */
internal class IosWebPageViewModel(
    private val host: IosBrowserHost,
    routeId: String,
    url: String,
    preferTor: Boolean,
) : ViewModel() {
    /** The page; null when it could not open (nobody logged in, not a web page). */
    val page: IosBrowserPage? = host.openPage(routeId, url, preferTor).getOrNull()

    override fun onCleared() {
        page?.let(host::closePage)
    }
}

/**
 * A web page as a screen on iOS: the WKWebView with the shared browser chrome over it, the same
 * components Android's browser windows draw (the pull-down [BrowserPill], [FindInPagePill],
 * [ConsoleSheet], [PageLoadError], the page's dialog, permission and download cards, [PageInfoSheet]),
 * and the shared NIP-07 consent cards. A [Route.WebApp] pinned to the bottom bar is the same screen in
 * its embedded presentation, with the bar under it, as Android's in-app tab.
 */
@Composable
internal fun IosWebPageScreen(
    routeId: String,
    url: String,
    preferTor: Boolean,
    presentation: BrowserChrome.Presentation,
    nav: INav,
    host: IosBrowserHost,
    accountViewModel: AccountViewModel,
    bottomBar: @Composable () -> Unit = {},
) {
    val viewModel = viewModel(key = "web:$routeId") { IosWebPageViewModel(host, routeId, url, preferTor) }
    val page = viewModel.page
    Scaffold(bottomBar = bottomBar, contentWindowInsets = WindowInsets(0, 0, 0, 0)) { padding ->
        Surface(Modifier.fillMaxSize().padding(padding), color = MaterialTheme.colorScheme.background) {
            if (page == null) {
                NappletMessagePane(stringRes(Res.string.napplet_desktop_failed_engine), onRetry = null)
            } else {
                WebPage(page, presentation, nav, host, accountViewModel)
            }
        }
    }
}

@OptIn(ExperimentalForeignApi::class)
@Composable
private fun WebPage(
    page: IosBrowserPage,
    presentation: BrowserChrome.Presentation,
    nav: INav,
    host: IosBrowserHost,
    accountViewModel: AccountViewModel,
) {
    // Attended while the screen is in front: out of sight, its acting requests wait and its dialogs
    // and permission questions are answered no.
    val lifecycle by LocalLifecycleOwner.current.lifecycle
        .currentStateAsState()
    val inFront = lifecycle.isAtLeast(Lifecycle.State.RESUMED)
    DisposableEffect(page, inFront) {
        page.setAttended(inFront)
        onDispose { page.setAttended(false) }
    }

    // A window the page opened is a screen of its own; window.close() leaves this one.
    LaunchedEffect(page, nav) { page.popups.collect { nav.nav(it) } }
    LaunchedEffect(page, nav) { page.closeRequests.collect { nav.popBack() } }
    LaunchedEffect(page, nav) { page.nostrLinks.collect { uri -> uriToRoute(uri, accountViewModel.account)?.let(nav::nav) } }

    val state by page.state.collectAsState()
    val info by page.page.collectAsState()
    val loadError by page.loadError.collectAsState()
    val webView by page.webView.collectAsState()
    val console by page.console.collectAsState()
    val useTor by page.useTorState.collectAsState()
    val torEnabled by host.torEnabledState.collectAsState()
    val routeChanges by host.routeChanges.collectAsState()
    val routedOverTor = remember(page, routeChanges, useTor) { page.routedOverTor() }

    val appServices = LocalAppServices.current
    val favorites by appServices.favoriteApps.favorites.collectAsState()
    val history by appServices.browserHistory.history.collectAsState()
    val siteDecisions by host.sitePermissions.decisions.collectAsState()
    val searchEngineId by accountViewModel.settings.uiSettingsFlow.searchEngine
        .collectAsState()

    var expanded by remember { mutableStateOf(false) }
    var findOpen by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }
    var consoleShowing by remember { mutableStateOf(false) }
    var pageInfoOpen by remember { mutableStateOf(false) }

    val currentUrl = info.url
    val origin = BrowserChrome.originOf(currentUrl)
    val isFavorite = remember(favorites, currentUrl) { favorites.any { it is FavoriteApp.WebApp && it.url == currentUrl } }
    val sitePermissions = remember(siteDecisions, origin) { origin?.let { siteDecisions[it] }.orEmpty() }
    val errors = remember(console) { console.count { it.level == ConsoleLine.Level.ERROR } }

    val accountSwitcher = LocalAccountSwitcher.current
    val ui =
        BrowserPillUi(
            title = info.title ?: BrowserChrome.displayHost(currentUrl),
            chrome =
                BrowserChrome.State(
                    surface = BrowserChrome.Surface.WEB,
                    presentation = presentation,
                    url = currentUrl,
                    startUrl = page.startUrl,
                    canGoBack = info.canGoBack,
                    canGoForward = info.canGoForward,
                    isLoading = info.isLoading,
                    torOn = if (torEnabled) useTor else null,
                    torForced = !useTor && routedOverTor,
                    hasSiteSettings = origin != null,
                    // iOS gives apps no way to put a web page on the home screen.
                    hasAddToHomeScreen = false,
                    hasAccountSwitch = accountSwitcher?.hasMultipleAccounts == true,
                ),
            isFavorite = isFavorite,
            desktopSite = info.desktopSite,
            textZoom = info.textZoom,
            loadProgress = info.progress,
            consoleShowing = consoleShowing,
            consoleErrors = errors,
            sitePermissions = sitePermissions,
        )

    val candidates =
        remember(favorites, history) {
            buildList {
                favorites.forEach { if (it is FavoriteApp.WebApp) add(OmniboxSuggestions.Candidate(it.url, it.label, isFavorite = true)) }
                history.forEach {
                    add(OmniboxSuggestions.Candidate(it.url, it.title.ifBlank { it.host }, isFavorite = false, visitCount = it.visitCount, lastVisitedAt = it.lastVisitedAt))
                }
            }
        }

    val copied = stringRes(Res.string.copied_to_clipboard)

    fun navigate(text: String) {
        val resolved = OmniboxInput.resolve(text, SearchEngines.byId(searchEngineId).queryPrefix) ?: return
        page.confirmLeave { page.navigate(resolved.url, resolved.forceTor) }
    }

    fun toggleFavorite() {
        val id = "url:$currentUrl"
        if (appServices.favoriteApps.isFavorite(id)) {
            appServices.favoriteApps.remove(id)
        } else {
            appServices.favoriteApps.add(FavoriteApp.WebApp(currentUrl, info.title ?: BrowserChrome.displayHost(currentUrl), TimeUtils.nowMillis()))
        }
    }

    fun copyLink() {
        IosBrowserFiles.copy(page.currentUrl())
        accountViewModel.toastManager.toast(copied, BrowserChrome.displayHost(page.currentUrl()))
    }

    fun onAction(action: BrowserChrome.Action) {
        when (action) {
            // What leaves the page asks it first (its beforeunload), as a browser does.
            BrowserChrome.Action.BACK -> {
                page.confirmLeave { page.goBack() }
            }

            BrowserChrome.Action.FORWARD -> {
                page.confirmLeave { page.goForward() }
            }

            BrowserChrome.Action.RELOAD -> {
                page.confirmLeave { page.reload() }
            }

            BrowserChrome.Action.STOP -> {
                page.stop()
            }

            BrowserChrome.Action.FAVORITE -> {
                toggleFavorite()
            }

            BrowserChrome.Action.SHARE -> {
                IosBrowserFiles.share(page.currentUrl(), info.title)
            }

            BrowserChrome.Action.BACK_TO_APP -> {
                page.confirmLeave { page.backToScope() }
            }

            BrowserChrome.Action.COPY_LINK -> {
                copyLink()
            }

            BrowserChrome.Action.FIND_IN_PAGE -> {
                consoleShowing = false
                findOpen = true
            }

            BrowserChrome.Action.DESKTOP_SITE -> {
                page.setDesktopSite(!info.desktopSite)
            }

            BrowserChrome.Action.OPEN_IN_BROWSER_APP -> {
                IosBrowserFiles.openInSystemBrowser(page.currentUrl())
            }

            // The page the user is looking at, not the one the tab was pinned with.
            BrowserChrome.Action.OPEN_FULL_SCREEN -> {
                nav.nav(Route.WebPage(page.currentUrl(), useTor, IosBrowserHost.newPageId()))
            }

            BrowserChrome.Action.SWITCH_ACCOUNT -> {
                val target =
                    if (presentation == BrowserChrome.Presentation.EMBEDDED) {
                        Route.WebApp(page.currentUrl())
                    } else {
                        Route.WebPage(page.currentUrl(), useTor, IosBrowserHost.newPageId())
                    }
                accountSwitcher?.open(target)
            }

            BrowserChrome.Action.TOR -> {
                page.setNetworkMode(!useTor)
            }

            // NIP-07 grants for a web page are kept per origin as `browser:<origin>`, as on Android.
            BrowserChrome.Action.SITE_SETTINGS -> {
                origin?.let { nav.nav(Route.ConnectedAppDetail(BrowserOriginPolicy.identityOf(it).coordinate)) }
            }

            BrowserChrome.Action.CONSOLE -> {
                if (!consoleShowing) findOpen = false
                consoleShowing = !consoleShowing
            }

            else -> {}
        }
    }

    // Back closes, in order: the open pill, find, the console, then the page's history, then the screen.
    PlatformBackHandler(enabled = expanded || findOpen || consoleShowing || info.canGoBack) {
        when {
            expanded -> {
                expanded = false
            }

            findOpen -> {
                findOpen = false
                page.clearFind()
            }

            consoleShowing -> {
                consoleShowing = false
            }

            else -> {
                page.confirmLeave { page.goBack() }
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            // The page's theme colour under the status bar, as Safari and Android's windows tint it.
            val themeColor = info.themeColor?.let { Color(it) } ?: MaterialTheme.colorScheme.background
            Spacer(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(themeColor))
            Box(Modifier.fillMaxWidth().weight(1f)) {
                when (val current = state) {
                    IosBrowserPage.State.Starting -> {}

                    IosBrowserPage.State.WaitingForTor -> {
                        NappletWaitingPane(stringRes(Res.string.tor_waiting))
                    }

                    IosBrowserPage.State.Showing -> {
                        val view = webView
                        if (view != null) {
                            UIKitView(
                                factory = { view },
                                modifier = Modifier.fillMaxSize(),
                                onRelease = { it.removeFromSuperview() },
                                properties = UIKitInteropProperties(isInteractive = true, isNativeAccessibilityEnabled = true),
                            )
                        }
                        // Over WebKit's own error page, which only prints the error.
                        loadError?.let { error ->
                            PageLoadError(
                                failure = error.failure,
                                host = error.host,
                                detail = error.detail,
                                viaTor = error.viaTor,
                                retrying = error.retrying,
                                onRetry = page::reload,
                                onSwitchTor = if (error.canSwitchTor) ({ page.setNetworkMode(!useTor) }) else null,
                            )
                        }
                    }

                    is IosBrowserPage.State.Failed -> {
                        when (current.reason) {
                            // Tor is needed and not running: the shared proxy-down page, never a direct load.
                            IosBrowserPage.Failure.ROUTE_BLOCKED -> {
                                PageLoadError(
                                    failure = PageLoadFailure.PROXY_DOWN,
                                    host = BrowserChrome.displayHost(currentUrl),
                                    detail = null,
                                    viaTor = true,
                                    retrying = false,
                                    onRetry = page::retry,
                                    onSwitchTor = if (!OmniboxInput.isOnion(currentUrl) && !host.torWantedByOthers(page)) ({ page.setNetworkMode(false) }) else null,
                                )
                            }

                            IosBrowserPage.Failure.RENDERER_GONE -> {
                                NappletMessagePane(stringRes(Res.string.napplet_failed_page_gone, BrowserChrome.displayHost(currentUrl)), onRetry = page::reload)
                            }

                            IosBrowserPage.Failure.ENGINE -> {
                                NappletMessagePane(stringRes(Res.string.napplet_desktop_failed_engine), onRetry = page::retry)
                            }
                        }
                    }
                }
            }
            Downloads(page)
        }

        // The pill: a grabber at the top centre; pulled down, the menu, closed by a tap outside it.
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
                    is BrowserPillEvent.Action -> onAction(event.action)
                    is BrowserPillEvent.Navigate -> navigate(event.input)
                    is BrowserPillEvent.TextZoom -> page.setTextZoom(event.percent)
                    BrowserPillEvent.CopyOrigin -> copyLink()
                    BrowserPillEvent.PageInfo -> pageInfoOpen = true
                    BrowserPillEvent.Close -> page.confirmLeave { nav.popBack() }
                }
            },
            showClose = presentation == BrowserChrome.Presentation.FULL_SCREEN,
            suggestionsFor = { typed -> OmniboxSuggestions.rank(typed, candidates, limit = 5).map { AddressSuggestion(it.label, it.url, it.isFavorite) } },
            onPasteAndGo =
                if (IosBrowserFiles.pasteboardHasText()) {
                    {
                        expanded = false
                        IosBrowserFiles.pasteboardText()?.let(::navigate)
                    }
                } else {
                    null
                },
            modifier = Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.statusBars).widthIn(max = 640.dp),
        )

        // Find and the console at the bottom, above the keyboard.
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().imePadding()) {
            when {
                findOpen -> {
                    val find by page.find.collectAsState()
                    FindInPagePill(
                        query = findQuery,
                        onQueryChange = {
                            findQuery = it
                            page.find(it)
                        },
                        active = find.active,
                        total = find.total,
                        onNext = page::findNext,
                        onClose = {
                            findOpen = false
                            findQuery = ""
                            page.clearFind()
                        },
                    )
                }

                consoleShowing -> {
                    ConsoleSheet(
                        lines = console,
                        onCopy = { lines -> IosBrowserFiles.copy(lines.joinToString("\n") { it.formatted() }) },
                        onClear = page::clearConsole,
                        onCopyLine = { IosBrowserFiles.copy(it.formatted()) },
                        onClose = { consoleShowing = false },
                    )
                }
            }
        }
    }

    PageCards(page, ui, pageInfoOpen, onPageInfoDismiss = { pageInfoOpen = false }, host)

    // The page's NIP-07 questions, one at a time, the oldest first, over the page.
    val apps by page.apps.collectAsState()
    NappletConsentDialogs(host.consent, apps = { it in apps }, accountViewModel = accountViewModel)
}

/** What the page asks the user: its JS dialogs, camera and microphone, downloads; and page info. */
@Composable
private fun PageCards(
    page: IosBrowserPage,
    ui: BrowserPillUi,
    pageInfoOpen: Boolean,
    onPageInfoDismiss: () -> Unit,
    host: IosBrowserHost,
) {
    val dialog by page.dialog.collectAsState()
    dialog?.let { pending ->
        Dialog(onDismissRequest = { pending.answer(false, null, false) }) {
            PageDialogCard(
                type = pending.type,
                host = pending.host,
                security = ui.security,
                message = pending.message,
                defaultValue = pending.defaultValue,
                offerBlock = pending.offerBlock,
                onResult = { confirmed, text, block -> pending.answer(confirmed, text, block) },
            )
        }
    }

    val permission by page.permissionPrompt.collectAsState()
    permission?.let { pending ->
        Dialog(onDismissRequest = { pending.answer(false, false) }) {
            PermissionPromptCard(
                host = BrowserChrome.displayHost(pending.origin),
                security = ui.security,
                permissions = pending.permissions,
                onAllow = { pending.answer(true, true) },
                onAllowOnce = { pending.answer(true, false) },
                onDeny = { pending.answer(false, true) },
            )
        }
    }

    val download by page.downloadPrompt.collectAsState()
    download?.let { pending ->
        Dialog(onDismissRequest = { pending.answer(false) }) {
            DownloadPromptCard(
                host = pending.origin?.let(BrowserChrome::displayHost),
                security = ui.security,
                fileName = pending.offer.fileName,
                sizeBytes = pending.offer.sizeBytes,
                sourceHost = pending.offer.sourceHost,
                risky = pending.offer.risky,
                onAllow = { pending.answer(true) },
                onDeny = { pending.answer(false) },
            )
        }
    }

    if (pageInfoOpen) {
        val origin = BrowserChrome.originOf(ui.chrome.url)
        Dialog(onDismissRequest = onPageInfoDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                PageInfoSheet(
                    ui = ui,
                    // Read when page info opens, from the trust WebKit kept for the page on screen.
                    certificate = remember(ui.chrome.url) { page.certificate() },
                    onPermissionChange = { permission, decision -> origin?.let { host.sitePermissions.set(it, permission, decision) } },
                    onClearSiteData = {
                        onPageInfoDismiss()
                        page.clearSiteData()
                    },
                    onClearAllSiteData = {
                        onPageInfoDismiss()
                        page.clearAllSiteData()
                    },
                    modifier = Modifier.widthIn(max = 560.dp),
                )
            }
        }
    }
}

/** The page's downloads under it, newest last: fetching, then ready to save, then where it went. */
@Composable
private fun Downloads(page: IosBrowserPage) {
    val downloads by page.downloads.collectAsState()
    if (downloads.isEmpty()) return
    Column(Modifier.fillMaxWidth()) {
        downloads.forEach { download ->
            key(download.id) {
                HorizontalDivider()
                Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(
                            if (download.state == BrowserDownloadItem.State.DOWNLOADING) MaterialSymbols.Downloading else MaterialSymbols.Download,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        val text =
                            when (download.state) {
                                BrowserDownloadItem.State.DOWNLOADING -> stringRes(Res.string.browser_downloading, download.name)
                                BrowserDownloadItem.State.READY -> stringRes(Res.string.browser_download_ready, download.name)
                                BrowserDownloadItem.State.SAVED -> stringRes(Res.string.browser_download_done, download.name)
                                BrowserDownloadItem.State.STOPPED -> stringRes(Res.string.browser_download_stopped, download.name)
                            }
                        Text(text, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        when (download.state) {
                            BrowserDownloadItem.State.DOWNLOADING -> TextButton(onClick = { page.dismissDownload(download.id) }) { Text(stringRes(Res.string.cancel)) }
                            BrowserDownloadItem.State.READY -> TextButton(onClick = { page.saveDownload(download.id) }) { Text(stringRes(Res.string.save)) }
                            else -> Unit
                        }
                        if (download.state != BrowserDownloadItem.State.DOWNLOADING) {
                            IconButton(onClick = { page.dismissDownload(download.id) }, modifier = Modifier.size(32.dp)) {
                                Icon(MaterialSymbols.Close, contentDescription = stringRes(Res.string.dismiss), modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                    if (download.state == BrowserDownloadItem.State.DOWNLOADING) {
                        val progress = download.progress
                        if (progress != null) {
                            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
                        }
                    }
                }
            }
        }
    }
}
