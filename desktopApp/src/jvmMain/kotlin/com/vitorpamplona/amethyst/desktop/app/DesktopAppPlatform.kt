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

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import com.vitorpamplona.amethyst.commons.favorites.FavoriteApp
import com.vitorpamplona.amethyst.commons.favorites.favoriteCoordinateOf
import com.vitorpamplona.amethyst.commons.feeds.FeedContentState
import com.vitorpamplona.amethyst.commons.localSigner.LocalSignerServerState
import com.vitorpamplona.amethyst.commons.model.NavigationLayoutType
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.napplet.webxdc.WebxdcApp
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.front_page_can_leave_desktop
import com.vitorpamplona.amethyst.commons.resources.napplet_desktop_open_failed
import com.vitorpamplona.amethyst.commons.resources.nsite_open_failed
import com.vitorpamplona.amethyst.commons.resources.webxdc_open_failed
import com.vitorpamplona.amethyst.commons.service.spellcheck.SpellCheckService
import com.vitorpamplona.amethyst.commons.speech.SpeechEngine
import com.vitorpamplona.amethyst.commons.ui.map.TileGeocacheMapTab
import com.vitorpamplona.amethyst.commons.ui.map.TileGeohashLocationPickerContent
import com.vitorpamplona.amethyst.commons.ui.map.TileGeohashLocationPickerDialog
import com.vitorpamplona.amethyst.commons.ui.navigation.host.ComposerDialogSizes
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.platform.AppLauncher
import com.vitorpamplona.amethyst.commons.ui.platform.AppPlatform
import com.vitorpamplona.amethyst.commons.ui.platform.DisplayServerChoice
import com.vitorpamplona.amethyst.commons.ui.platform.InlineNappletStatus
import com.vitorpamplona.amethyst.commons.ui.platform.ScheduledPostDelivery
import com.vitorpamplona.amethyst.commons.ui.platform.Toaster
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.publicChannels.concord.rememberDecryptedConcordImageModel
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.claudecode.codingAgentScreenTitle
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.qrcode.ScanOutcome
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.amethyst.desktop.napplet.DesktopNappletHost
import com.vitorpamplona.amethyst.desktop.napplet.HeldNappletPane
import com.vitorpamplona.amethyst.desktop.napplet.HeldPaperSession
import com.vitorpamplona.amethyst.desktop.napplet.InlineNappletPane
import com.vitorpamplona.amethyst.desktop.platform.WaylandDisplay
import com.vitorpamplona.amethyst.desktop.service.speech.DesktopSpeech
import com.vitorpamplona.amethyst.desktop.spellcheck.DesktopSpellCheck
import com.vitorpamplona.amethyst.desktop.ui.qrcode.DesktopQrScannerDialog
import com.vitorpamplona.quartz.concord.cord02Community.ImagePointer
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip5aStaticWebsites.NamedSiteEvent
import com.vitorpamplona.quartz.nip5aStaticWebsites.RootSiteEvent
import com.vitorpamplona.quartz.nip5aStaticWebsites.tags.PathTag
import com.vitorpamplona.quartz.nip5dNapplets.NappletManifest
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.runCatchingCancellable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import java.io.File
import java.util.concurrent.TimeUnit
import com.vitorpamplona.amethyst.commons.ui.navigation.bottombars.AppBottomBar as SharedAppBottomBar

/**
 * The desktop halves of the shared app's platform hooks. What is not overridden here keeps
 * [AppPlatform]'s default, which hides the feature (location pickers, calls).
 */
class DesktopAppPlatform(
    override val appVersionName: String,
    override val isDebugBuild: Boolean,
    private val notifications: DesktopNotifications,
    // Decrypted community pictures: an owner-only folder in the app's data directory.
    private val concordImageDir: File,
    private val desktopSpellCheck: DesktopSpellCheck? = null,
    // Opens napplets (NIP-5D) and nSites (NIP-5A) in their own sandboxed window; null where Chromium can't run.
    private val nappletHost: DesktopNappletHost? = null,
    // The composer dialog sizes the user dragged to, kept between runs.
    override val composerDialogSizes: ComposerDialogSizes = ComposerDialogSizes.InMemory,
    // NIP-5F: Amethyst as the signer of the other programs on this computer.
    override val localSignerServer: LocalSignerServerState? = null,
    // Whether the OS can run the scheduled-post job with the app closed (OsScheduler); may read snapshot state.
    private val scheduledPostsPublishWhileClosed: () -> Boolean = { true },
) : AppPlatform {
    override val appFlavor: String get() = "desktop"

    // A desktop window is desktop-size: it offers tabs and one window per screen next to the stack.
    override val navigationLayouts: List<NavigationLayoutType>
        get() = listOf(NavigationLayoutType.STACK, NavigationLayoutType.TABS, NavigationLayoutType.WINDOWS)

    /** Where the shared app's toasts show up: a snackbar at the bottom of the window. */
    val snackbarHostState = SnackbarHostState()

    @Composable
    override fun rememberToaster(): Toaster {
        val scope = rememberCoroutineScope()
        return remember(scope) {
            Toaster { message, long ->
                scope.launch {
                    snackbarHostState.showSnackbar(message, duration = if (long) SnackbarDuration.Long else SnackbarDuration.Short)
                }
            }
        }
    }

    // Desktop has no signer app to hand keys to; a NIP-46 remote signer plays that role.
    override val supportsRemoteSignerLogin: Boolean get() = true

    // NIP-5F: a signer on this computer, over its Unix socket.
    override val supportsLocalSignerLogin: Boolean get() = true

    override val hasFinePointer: Boolean get() = true

    override suspend fun revokeNappletSessionGrants(coordinate: String) {
        nappletHost?.revokeSessionGrants(coordinate)
    }

    // Only the addresses the login screen makes: never a scheme a page or note could slip in.
    override fun openNostrConnect(
        uri: String,
        appId: String?,
    ): Boolean {
        if (!uri.startsWith("nostrconnect://") || !hasNostrConnectHandler()) return false
        // Amethyst takes nostrconnect: links too (an app pairing with its signer): if the OS hands
        // this code back to us, the deep-link queue knows it for ours and drops it.
        DesktopDeepLinks.markOwnHandoff(uri)
        return DesktopBrowser.open(uri)
    }

    // DesktopAppModules reports every connection as unmetered.
    override val detectsMeteredConnections: Boolean get() = false

    // The engine loads when a composer first asks for it (SpellCheckService.activate).
    override val spellCheck: SpellCheckService? get() = desktopSpellCheck?.service

    override val speech: SpeechEngine = DesktopSpeech()

    override val displayServerChoice: DisplayServerChoice? get() = WaylandDisplay.choice

    // The shared bar, imported under another name: inside this override the bare name is the override.
    @Composable
    override fun AppBottomBar(
        selectedRoute: Route?,
        nav: INav,
        accountViewModel: AccountViewModel,
        onClick: (Route) -> Unit,
    ) = SharedAppBottomBar(selectedRoute, nav, accountViewModel, onClick)

    @Composable
    override fun rememberConcordImageModel(
        pointer: ImagePointer?,
        accountViewModel: AccountViewModel,
    ): String? = rememberDecryptedConcordImageModel(pointer, accountViewModel, concordImageDir)

    // No camera scanner: a picture of the code from a file or the clipboard.
    @Composable
    override fun QrCodeScannerDialog(
        onDismiss: () -> Unit,
        onScan: (String) -> ScanOutcome,
    ) = DesktopQrScannerDialog(onDismiss, onScan)

    @Composable
    override fun rememberAppLauncher(): AppLauncher {
        val toaster = rememberToaster()
        val nappletFailed = stringRes(Res.string.napplet_desktop_open_failed)
        val siteFailed = stringRes(Res.string.nsite_open_failed)
        val webxdcFailed = stringRes(Res.string.webxdc_open_failed)
        return remember(toaster, nappletFailed, siteFailed, webxdcFailed) { DesktopAppLauncher(nappletHost, toaster, nappletFailed, siteFailed, webxdcFailed) }
    }

    @Composable
    override fun PrefetchNappletFiles(
        author: String,
        identifier: String,
        paths: List<PathTag>,
        servers: List<String>,
    ) {
        val host = nappletHost ?: return
        LaunchedEffect(host, author, identifier, paths, servers) { runCatchingCancellable { host.prefetch(author, identifier, paths, servers) } }
    }

    // Off-screen Chromium, drawn by the note: wherever napplets can run at all.
    override val runsNappletsInline: Boolean get() = nappletHost != null

    // Closing the window while a print runs asks first (AmethystDesktop), so the reader stays.
    override val printLeaveNote: StringResource get() = Res.string.front_page_can_leave_desktop

    @Composable
    override fun InlineNappletSurface(
        manifest: NappletManifest,
        instanceId: String,
        onStatus: (InlineNappletStatus) -> Unit,
        modifier: Modifier,
    ) {
        val host = nappletHost ?: return
        InlineNappletPane(host, manifest, instanceId, onStatus, modifier)
    }

    @Composable
    override fun InlinePaperSurface(
        html: String,
        title: String,
        instanceId: String,
        onStatus: (InlineNappletStatus) -> Unit,
        modifier: Modifier,
        takesWheel: Boolean,
    ) {
        val host = nappletHost ?: return
        // The bundled Chromium, off screen, as for an inline nSite: drawn by the screen, no script runs.
        // Held by the screen's back-stack entry, not the composition: a tab switch and back keeps the
        // page, scrolled where the reader left it, instead of loading it again from the top.
        val holder = viewModel(key = "front-page-paper") { HeldPaperSession(host) }
        val session = remember(holder, instanceId, html, title) { holder.open(instanceId, html, title) }
        HeldNappletPane(session, instanceId, onStatus, modifier, wheelNeedsFocus = !takesWheel)
    }

    @Composable
    override fun WarmPaperSurface() {
        val host = nappletHost ?: return
        // Chromium takes seconds to boot; the paper on it opens in a fraction of one. Only an installed one
        // is started: the first download waits for an open. A start that fails is the paper's to report.
        LaunchedEffect(host) {
            try {
                host.engine.warmUp()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.d("DesktopAppPlatform") { "Chromium did not warm up: ${e.message}" }
            }
        }
    }

    @Composable
    override fun InlineWebxdcSurface(
        app: WebxdcApp,
        postId: HexKey,
        poster: HexKey,
        instanceId: String,
        onStatus: (InlineNappletStatus) -> Unit,
        modifier: Modifier,
    ) {
        val host = nappletHost ?: return
        InlineNappletPane(host, app.stageKey(poster, postId), instanceId, onStatus, modifier) {
            host.openInlineWebxdc(app, postId, poster, instanceId)
        }
    }

    override val hasGeocacheMap: Boolean get() = true

    @Composable
    override fun GeocacheMapTab(
        feedContentState: FeedContentState,
        accountViewModel: AccountViewModel,
        nav: INav,
    ) = TileGeocacheMapTab(feedContentState, accountViewModel, nav)

    // The tile map with a pin at its centre; no place search or GPS, which need what the desktop lacks.
    @Composable
    override fun GeohashLocationPickerDialog(
        initialGeohash: String?,
        onDismiss: () -> Unit,
        onConfirm: (String) -> Unit,
        precision: Int?,
    ) = TileGeohashLocationPickerDialog(initialGeohash, onDismiss, onConfirm, precision)

    @Composable
    override fun GeohashLocationPickerContent(
        initialGeohash: String?,
        confirmLabel: String,
        onConfirm: (String) -> Unit,
        modifier: Modifier,
    ) = TileGeohashLocationPickerContent(initialGeohash, confirmLabel, onConfirm, modifier)

    @Composable
    override fun platformScreenTitle(route: Route): String? {
        codingAgentScreenTitle(route)?.let { return it }
        val host = nappletHost ?: return null
        return when (route) {
            is Route.WebPage -> {
                val pages by host.browsers.collectAsState()
                val session = pages.lastOrNull { it.routeId == route.id } ?: return null
                val page by session.page.collectAsState()
                page.title.ifBlank { null }
            }

            is Route.WebApp -> {
                platformScreenTitle(Route.WebPage(route.url, id = PINNED_WEB_APP + route.url))
            }

            is Route.NostrApp -> {
                val screens by host.screens.collectAsState()
                screens.lastOrNull { it.routeId == route.coordinate }?.launch?.title
            }

            else -> {
                null
            }
        }
    }

    @Composable
    override fun NotificationDeliverySettings(accountViewModel: AccountViewModel) = DesktopNotificationDeliverySettings(notifications)

    override val scheduledPostDelivery: ScheduledPostDelivery
        get() = if (scheduledPostsPublishWhileClosed()) ScheduledPostDelivery.BACKGROUND else ScheduledPostDelivery.WHILE_OPEN
}

/**
 * Web apps and links opened from the Browser tab, favorites and the screens that launch a site open
 * as [Route.WebPage] screens, with NIP-07, which the navigation layout places (stack, deck, tab or
 * window); napplets and nSites open in [DesktopNappletHost]'s sandboxed windows. Without Chromium,
 * without a screen to open from, or with nobody logged in, a web link goes to the system browser.
 */
private class DesktopAppLauncher(
    private val napplets: DesktopNappletHost?,
    private val toaster: Toaster,
    private val nappletFailed: String,
    private val siteFailed: String,
    private val webxdcFailed: String,
) : AppLauncher {
    override fun launch(
        app: FavoriteApp,
        stillLoading: String,
        nav: INav?,
    ) {
        when (app) {
            is FavoriteApp.WebApp -> {
                launchUrl(app.url, preferTor = false, nav = nav)
            }

            is FavoriteApp.NostrApp -> {
                when (val event = LocalCache.getAddressableNoteIfExists(app.coordinate)?.event) {
                    null -> toaster.show(stillLoading, false)
                    is NappletManifest -> openNapplet(event, nav)
                    is RootSiteEvent, is NamedSiteEvent -> openSite(event, nav)
                    else -> Unit
                }
            }
        }
    }

    override fun launchUrl(
        url: String,
        preferTor: Boolean,
        nav: INav?,
    ) {
        val host = napplets
        if (host == null || nav == null || !host.canBrowse(url)) {
            Log.d(TAG) { "Opening a link in the system browser" }
            DesktopBrowser.open(url)
            return
        }
        nav.nav(Route.WebPage(url, preferTor, DesktopNappletHost.newPageId()))
    }

    // Without Chromium (it couldn't be set up here) the cards offer no Open.
    override val opensNapplets: Boolean get() = napplets != null

    override fun openNapplet(
        manifest: NappletManifest,
        nav: INav?,
    ) {
        val host = napplets ?: return
        if (openAsScreen(host, manifest as Event, nav)) return
        host.open(manifest).onFailure {
            Log.w(TAG, "Refusing to open napplet ${(manifest as? Event)?.id}", it)
            toaster.show(nappletFailed, false)
        }
    }

    override fun openSite(
        site: Event,
        nav: INav?,
    ) {
        val host = napplets ?: return
        if (openAsScreen(host, site, nav)) return
        host.openSite(site).onFailure {
            Log.w(TAG, "Refusing to open nSite ${site.id}", it)
            toaster.show(siteFailed, false)
        }
    }

    /**
     * Opens [event]'s app as a [Route.NostrApp] screen on [nav], which the navigation layout places.
     * False, for the caller to open a window or say why, when there's no screen to open from or the
     * app can't run as one (an invalid manifest, nobody logged in): its window says why.
     */
    private fun openAsScreen(
        host: DesktopNappletHost,
        event: Event,
        nav: INav?,
    ): Boolean {
        if (nav == null || !host.canRunAsScreen(event)) return false
        nav.nav(Route.NostrApp(favoriteCoordinateOf(event)))
        return true
    }

    override fun openWebxdc(
        app: WebxdcApp,
        postId: HexKey,
        poster: HexKey,
    ) {
        val host = napplets ?: return
        host.openWebxdc(app, postId, poster).onFailure {
            Log.w(TAG, "Refusing to open webxdc app ${app.url}", it)
            toaster.show(webxdcFailed, false)
        }
    }

    private companion object {
        const val TAG = "DesktopAppLauncher"
    }
}

/**
 * False where the desktop says for certain that no *other* app takes `nostrconnect://`. Amethyst
 * registers the scheme for apps pairing with its signer, so a handler that is Amethyst itself (its
 * desktop entry on Linux, its launcher on Windows) counts as none: the code would only come back.
 * On Linux, xdg-open starts (and so reports success) whether or not a handler exists, which left
 * "Open signer" doing nothing on a Linux desktop without one. macOS can't be asked; there the
 * deep-link queue drops our own code if it comes back. A failed query lets the open go ahead.
 */
private fun hasNostrConnectHandler(): Boolean {
    if (!System
            .getProperty("os.name")
            .orEmpty()
            .lowercase()
            .contains("linux")
    ) {
        return !DesktopDeepLinks.windowsHandlesWithThisApp("nostrconnect")
    }
    return try {
        val query =
            ProcessBuilder("xdg-mime", "query", "default", "x-scheme-handler/nostrconnect")
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start()
        if (!query.waitFor(2, TimeUnit.SECONDS)) {
            query.destroy()
            return true
        }
        val handler =
            query.inputStream
                .bufferedReader()
                .readText()
                .trim()
        // Every Amethyst package names its desktop entry after the app (amethyst.desktop,
        // com.vitorpamplona.amethyst.Amethyst.desktop, the deb's amethyst-Amethyst.desktop).
        handler.isNotBlank() && !handler.contains("amethyst", ignoreCase = true)
    } catch (e: Exception) {
        Log.w("DesktopAppPlatform", "Could not ask xdg-mime for a nostrconnect handler", e)
        true
    }
}
