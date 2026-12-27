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

import com.vitorpamplona.amethyst.commons.browser.BrowserChrome
import com.vitorpamplona.amethyst.commons.browser.BrowserFaviconCapture
import com.vitorpamplona.amethyst.commons.browser.BrowserNavigation
import com.vitorpamplona.amethyst.commons.browser.BrowserSitePermissionRegistry
import com.vitorpamplona.amethyst.commons.browser.DownloadCooldown
import com.vitorpamplona.amethyst.commons.browser.OmniboxInput
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.napplet.NappletAttendance
import com.vitorpamplona.amethyst.commons.napplet.NappletBroker
import com.vitorpamplona.amethyst.commons.napplet.NappletIncBus
import com.vitorpamplona.amethyst.commons.napplet.NappletLiveSubscriptions
import com.vitorpamplona.amethyst.commons.napplet.NappletWebResources
import com.vitorpamplona.amethyst.commons.napplet.session.NappletRoute
import com.vitorpamplona.amethyst.commons.napplet.session.NappletSessionServices
import com.vitorpamplona.amethyst.ios.IosAppModules
import com.vitorpamplona.amethyst.ios.IosImageTranscoder
import com.vitorpamplona.amethyst.ios.napplet.IosNappletHost
import com.vitorpamplona.crypto.random.RandomInstance
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import platform.Foundation.NSURL
import platform.UIKit.UIApplication
import platform.WebKit.WKWebView
import platform.WebKit.WKWebViewConfiguration
import platform.WebKit.WKWebsiteDataStore

/**
 * The in-app browser of the iOS app, one per process: every open [IosBrowserPage], the windows pages
 * opened that wait for their screens, and what the pages share with the account's napplets and nSites
 * (the broker and its consent questions, the per-account web storage and its Tor route, the per-host
 * Tor choices) from [napplets]. The iOS counterpart of Android's browser broker side and the desktop's
 * `DesktopNappletHost.openBrowser`. Main thread, as WebKit is.
 */
internal class IosBrowserHost(
    private val modules: IosAppModules,
    private val napplets: IosNappletHost,
) {
    private val mutablePages = MutableStateFlow<List<IosBrowserPage>>(emptyList())

    /** The pages open now, each the content of a screen (or of a window waiting for one). */
    val pages: StateFlow<List<IosBrowserPage>> = mutablePages.asStateFlow()

    // What the browser's documents share: attendance (decrypting reads wait on it), their live relay
    // subscriptions. Browser pages declare neither NAP-INC nor intents.
    private val attendance = NappletAttendance<Any>()
    val services =
        NappletSessionServices(
            attendance = attendance,
            liveSubscriptions = NappletLiveSubscriptions(modules.applicationIOScope, attendance),
            incBus = NappletIncBus(),
            intents = { null },
        )

    /** The user's camera / microphone answers per origin, the ones the Connected Apps screen shows. */
    val sitePermissions: BrowserSitePermissionRegistry get() = modules.browserSitePermissions

    /** The questions the broker asks for the pages, as for the napplets: the screen shows its own. */
    val consent get() = napplets.consent

    /** Backs off a site that keeps asking to download after being told no. */
    val downloadCooldown = DownloadCooldown()

    // Windows pages opened, by their screen's route id, until the screen takes them.
    private val pendingPopups = HashMap<String, IosBrowserPage>()

    private var cachedStartScript: String? = null

    /**
     * Whether [url] can open as an in-app page: a web page, with someone logged in to sign for it.
     * Otherwise the caller hands the link to the system.
     */
    fun canBrowse(url: String): Boolean =
        modules.sessionManager.loggedInAccount() != null &&
            BrowserChrome.originOf(url) != null &&
            BrowserNavigation.of(url, isMainFrame = true) == BrowserNavigation.Kind.LOAD

    /**
     * The page of the screen [routeId]: the window a page opened for it, or a new page of [url] for the
     * logged-in account, on Tor when Tor is on, unless the user moved its host to the open web;
     * [preferTor] keeps it on Tor whatever that choice (an onion, a page a Tor page opened).
     */
    fun openPage(
        routeId: String,
        url: String,
        preferTor: Boolean,
    ): Result<IosBrowserPage> {
        pendingPopups.remove(routeId)?.let { return Result.success(it) }
        val account = modules.sessionManager.loggedInAccount() ?: return Result.failure(IllegalStateException("Log in to browse"))
        if (!canBrowse(url)) return Result.failure(IllegalArgumentException("Not a web page"))
        val useTor = torEnabled() && (preferTor || OmniboxInput.isOnion(url) || napplets.networkChoices.useTor(webKey(url)))
        val page = IosBrowserPage(routeId, url, account.pubKey, useTor, this)
        mutablePages.update { it + page }
        page.start()
        return Result.success(page)
    }

    /** Closes [page]: its questions go with it unless another page of the same site still asks. */
    fun closePage(page: IosBrowserPage) {
        mutablePages.update { it - page }
        page.close()
        val asked =
            pages.value
                .flatMap { it.apps.value }
                .toSet()
        page.apps.value
            .filter { it !in asked }
            .forEach(napplets.consent::dismissApp)
        if (pages.value.isEmpty() && napplets.screens.value.isEmpty()) modules.nappletPermissionLedger.endSession()
    }

    /** Closes the pages of every account but [pubKey] (an account switch or a logout). */
    fun closeAllBut(pubKey: HexKey?) {
        pages.value.filter { it.accountPubKey != pubKey }.forEach(::closePage)
        pendingPopups.entries.removeAll { it.value.accountPubKey != pubKey }
    }

    /**
     * A page asked for a new window: its own page in its opener's store and route, made now (WebKit
     * waits for the web view), with the screen [Route.WebPage] that will show it. Null when it can't open.
     */
    internal fun openPopup(
        opener: IosBrowserPage,
        configuration: WKWebViewConfiguration,
        url: String,
    ): Pair<Route.WebPage, WKWebView>? {
        val shim = cachedStartScript ?: return null
        if (modules.sessionManager.loggedInAccount()?.pubKey != opener.accountPubKey) return null
        val route = Route.WebPage(url, preferTor = opener.useTor, id = newPageId())
        val page = IosBrowserPage(route.id, url, opener.accountPubKey, opener.useTor, this, popupConfiguration = configuration)
        val view = page.makePopupWebView(shim)
        mutablePages.update { it + page }
        pendingPopups[route.id] = page
        // Its claim on the store's route, which the opener's already put in place.
        modules.applicationIOScope.launch(Dispatchers.Main) { claimRoute(page, page.useTor) }
        // A window whose screen never opened (the navigation went elsewhere) doesn't run on unseen.
        modules.applicationIOScope.launch(Dispatchers.Main) {
            delay(POPUP_ADOPT_MS)
            if (pendingPopups.remove(route.id) != null) closePage(page)
        }
        return route to view
    }

    /** The NIP-07 start script, from the shared shim, read once. */
    internal suspend fun startScript(): String? {
        cachedStartScript?.let { return it }
        return try {
            IosBrowserPage.startScript(NappletWebResources.shimJs().decodeToString()).also { cachedStartScript = it }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "The NIP-07 shim did not load", e)
            null
        }
    }

    // ---- route ----

    /** [page]'s account's web storage: the jar its nSites share, as Android's browser shares it. */
    internal fun storeFor(pubKey: HexKey): WKWebsiteDataStore = napplets.dataStoreFor(pubKey)

    /** Files [page]'s Tor / open-web choice with its store; the store's route comes back, or null for none. */
    internal suspend fun claimRoute(
        page: IosBrowserPage,
        useTor: Boolean,
    ): NappletRoute? =
        withContext(Dispatchers.Main) {
            val route = napplets.stores.claim(page.accountPubKey, page, useTor)
            if (route != null && useTor) napplets.stores.reapplyAll()
            route?.let { napplets.stores.routeOf(page.accountPubKey) ?: it }
        }

    /** Waits for Tor's port (as long as a site waits before it fails closed), then re-points the store. */
    internal suspend fun awaitTor(page: IosBrowserPage): Boolean {
        val running = napplets.awaitTorPort()
        withContext(Dispatchers.Main) { napplets.stores.reapplyAll() }
        return running && napplets.stores.routeOf(page.accountPubKey) is NappletRoute.Tor
    }

    internal fun releaseRoute(page: IosBrowserPage) = napplets.stores.release(page.accountPubKey, page)

    internal fun routeOf(pubKey: HexKey): NappletRoute? = napplets.stores.routeOf(pubKey)

    /** Ticks whenever a store's route changes, for a page's onion switch to follow. */
    val routeChanges: StateFlow<Int> get() = napplets.stores.changes

    internal fun torWantedByOthers(page: IosBrowserPage): Boolean = napplets.stores.torWantedByOthers(page.accountPubKey, page)

    fun torEnabled(): Boolean = napplets.torEnabled()

    /** [torEnabled] as it changes. */
    val torEnabledState: StateFlow<Boolean> get() = napplets.torEnabledState

    internal fun torPort(): Int? = napplets.torPort()

    /** Remembers the Tor / open-web choice for [url]'s host, beside the nSites' (the desktop's key). */
    internal fun rememberTorChoice(
        url: String,
        useTor: Boolean,
    ) {
        if (OmniboxInput.isOnion(url)) return
        napplets.networkChoices.set(webKey(url), useTor)
    }

    // ---- the account ----

    /** The account [pubKey], while it is the one logged in. */
    internal fun accountFor(pubKey: HexKey): Account? = modules.sessionManager.loggedInAccount()?.takeIf { it.pubKey == pubKey }

    /** The broker that signs as [pubKey], while that account is logged in. */
    internal fun brokerFor(pubKey: HexKey): NappletBroker? = accountFor(pubKey)?.let(napplets::brokerFor)

    // ---- history, favicons, the system ----

    internal fun recordVisit(
        url: String,
        title: String,
        replaces: String?,
    ) = modules.browserHistory.record(url, title, replaces)

    /**
     * Files [bytes], an icon a page of [host] fetched for itself ([BrowserFaviconCapture]), for the
     * Browser tab's lists: a raster scaled to a small PNG, as Android files the icons its WebView draws;
     * SVG text as it is.
     */
    internal fun recordIcon(
        host: String,
        bytes: ByteArray,
    ) {
        val stored =
            if (BrowserFaviconCapture.isRaster(bytes)) {
                IosImageTranscoder.reencode(bytes, "image/png", BrowserFaviconCapture.ICON_MAX_PX, ICON_QUALITY)?.bytes ?: return
            } else {
                bytes
            }
        modules.browserIcons.record(host, stored)
    }

    /** An app link a page opened (`lightning:`, `mailto:`, …): to the app iOS has for it, if any. */
    internal fun openExternal(url: String) {
        val nsUrl = NSURL.URLWithString(url) ?: return
        UIApplication.sharedApplication.openURL(nsUrl, options = emptyMap<Any?, Any?>(), completionHandler = null)
    }

    // A web host's network choice, kept beside the nSites' in the same store (the desktop's key).
    private fun webKey(url: String): String = "web:" + (OmniboxInput.hostOf(url)?.lowercase() ?: url)

    companion object {
        private const val TAG = "IosBrowserHost"
        private const val POPUP_ADOPT_MS = 15_000L
        private const val ICON_QUALITY = 90

        /** A new [Route.WebPage.id]. */
        fun newPageId(): String = RandomInstance.bytes(16).toHexKey()
    }
}
