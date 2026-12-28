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
import com.vitorpamplona.amethyst.commons.browser.BrowserDownloadItem
import com.vitorpamplona.amethyst.commons.browser.BrowserDownloadOffer
import com.vitorpamplona.amethyst.commons.browser.BrowserFaviconCapture
import com.vitorpamplona.amethyst.commons.browser.BrowserNavigation
import com.vitorpamplona.amethyst.commons.browser.BrowserSitePermission
import com.vitorpamplona.amethyst.commons.browser.BrowserSitePermissionPolicy
import com.vitorpamplona.amethyst.commons.browser.BrowserVisitTracker
import com.vitorpamplona.amethyst.commons.browser.OmniboxInput
import com.vitorpamplona.amethyst.commons.browser.PageDialogGate
import com.vitorpamplona.amethyst.commons.browser.PageLoadFailure
import com.vitorpamplona.amethyst.commons.browser.ui.pill.CertificateInfo
import com.vitorpamplona.amethyst.commons.browser.ui.pill.ConsoleLine
import com.vitorpamplona.amethyst.commons.browser.ui.pill.PageDialogType
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.napplet.BrowserOriginPolicy
import com.vitorpamplona.amethyst.commons.napplet.NappletCapability
import com.vitorpamplona.amethyst.commons.napplet.NappletWebContract
import com.vitorpamplona.amethyst.commons.napplet.protocol.NappletProtocolJson
import com.vitorpamplona.amethyst.commons.napplet.protocol.NappletResponse
import com.vitorpamplona.amethyst.commons.napplet.session.NappletPageBridge
import com.vitorpamplona.amethyst.commons.napplet.session.NappletRoute
import com.vitorpamplona.amethyst.commons.napplet.session.NappletSessionRouting
import com.vitorpamplona.amethyst.commons.napplet.session.withReplyId
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.utils.Log
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.DoubleVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCSignatureOverride
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readValue
import kotlinx.cinterop.value
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.JsonPrimitive
import platform.CoreGraphics.CGRectZero
import platform.Foundation.NSData
import platform.Foundation.NSDate
import platform.Foundation.NSError
import platform.Foundation.NSFileManager
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.NSURLErrorDomain
import platform.Foundation.NSURLRequest
import platform.Foundation.NSURLResponse
import platform.Foundation.NSUUID
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.UIKit.UIColor
import platform.UIKit.UIDevice
import platform.UIKit.UIScrollViewContentInsetAdjustmentBehavior
import platform.WebKit.WKContentMode
import platform.WebKit.WKContentWorld
import platform.WebKit.WKDownload
import platform.WebKit.WKDownloadDelegateProtocol
import platform.WebKit.WKFindConfiguration
import platform.WebKit.WKFrameInfo
import platform.WebKit.WKMediaCaptureType
import platform.WebKit.WKNavigation
import platform.WebKit.WKNavigationAction
import platform.WebKit.WKNavigationActionPolicy
import platform.WebKit.WKNavigationDelegateProtocol
import platform.WebKit.WKNavigationResponse
import platform.WebKit.WKNavigationResponsePolicy
import platform.WebKit.WKNavigationTypeFormSubmitted
import platform.WebKit.WKNavigationTypeLinkActivated
import platform.WebKit.WKPermissionDecision
import platform.WebKit.WKScriptMessage
import platform.WebKit.WKScriptMessageHandlerProtocol
import platform.WebKit.WKSecurityOrigin
import platform.WebKit.WKUIDelegateProtocol
import platform.WebKit.WKUserContentController
import platform.WebKit.WKUserScript
import platform.WebKit.WKUserScriptInjectionTime
import platform.WebKit.WKWebView
import platform.WebKit.WKWebViewConfiguration
import platform.WebKit.WKWebpagePreferences
import platform.WebKit.WKWebsiteDataRecord
import platform.WebKit.WKWebsiteDataStore
import platform.WebKit.WKWindowFeatures
import platform.darwin.NSObject
import kotlin.concurrent.Volatile
import kotlin.coroutines.resume
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.Platform
import kotlin.time.TimeSource

/**
 * One in-app browser page on iOS: a WKWebView showing an ordinary web site, the content of a
 * [Route.WebPage] (or a pinned [Route.WebApp]) screen. The iOS counterpart of Android's
 * `NappletBrowserActivity` and the desktop's `CefBrowserSession`, with what they give a page:
 *
 * - **Route.** The page lives in its account's web storage ([IosBrowserHost.stores], the same per-account
 *   jar Android's browser shares with the account's nSites) and goes through that store's SOCKS router:
 *   Tor when this page or another web surface of the account wants it (Tor always wins, as in
 *   Android's `:napplet` process), the open web otherwise. A page that wants Tor while Tor has no port
 *   loads nothing and shows the proxy-down error: it never goes direct.
 * - **NIP-07.** `window.nostr` from the shared shim, over a script message handler. Each document is
 *   one broker app, `browser:<origin>` (the key Android's and the desktop's permission ledgers use), routed
 *   by the shared [NappletSessionRouting] through the account's broker, with the shared consent cards.
 *   Only a secure origin may ask ([BrowserOriginPolicy]); acting requests wait while the page is out of
 *   sight ([NappletPageBridge]). A document's answers never reach the document that replaces it.
 * - **The page's own UI**: JS dialogs, camera and microphone requests (remembered per origin in the
 *   shared site settings), downloads (asked first, then saved where the user picks), new windows
 *   (each its own screen), console capture, find in page, desktop mode and page zoom.
 *
 * Main thread only, as WebKit is.
 */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class, ExperimentalNativeApi::class)
internal class IosBrowserPage internal constructor(
    /** The [Route.WebPage.id] (or a pinned app's id) of the screen this page is the content of. */
    val routeId: String,
    /** What the page opened with: its "scope", for the menu's back-to-app. */
    val startUrl: String,
    /** The account it signs as, whoever is logged in later. */
    val accountPubKey: HexKey,
    useTor: Boolean,
    private val host: IosBrowserHost,
    /** A window another page opened: WebKit's configuration for it, which the web view must be made with. */
    private val popupConfiguration: WKWebViewConfiguration? = null,
) {
    enum class Failure {
        /** Tor is needed and not running: nothing left the device. */
        ROUTE_BLOCKED,

        /** The web view could not be set up (no route for the store, nobody logged in). */
        ENGINE,

        /** The page's web content process died. */
        RENDERER_GONE,
    }

    sealed interface State {
        data object Starting : State

        data object WaitingForTor : State

        data object Showing : State

        data class Failed(
            val reason: Failure,
        ) : State
    }

    /** What the chrome shows about the page on screen. */
    data class Page(
        val url: String,
        val title: String? = null,
        val canGoBack: Boolean = false,
        val canGoForward: Boolean = false,
        val isLoading: Boolean = false,
        /** 0..1 while the main frame loads; null when idle. */
        val progress: Float? = null,
        val desktopSite: Boolean = false,
        val textZoom: Int = BrowserChrome.DEFAULT_TEXT_ZOOM,
        /** The page's `<meta name="theme-color">` as `0xAARRGGBB`, for the bar above it; null for none. */
        val themeColor: Int? = null,
    )

    /** Why the main frame did not load, for the shared error page. */
    data class LoadError(
        val failure: PageLoadFailure,
        val host: String,
        val detail: String?,
        val viaTor: Boolean,
        val canSwitchTor: Boolean,
        val retrying: Boolean = false,
    )

    /** A page's JS dialog waiting for an answer. */
    class PendingDialog(
        val type: PageDialogType,
        val host: String?,
        val message: String,
        val defaultValue: String,
        val offerBlock: Boolean,
        val answer: (confirmed: Boolean, text: String?, block: Boolean) -> Unit,
    )

    /** A camera / microphone request waiting for an answer: allow or not, and whether to remember it. */
    class PendingPermission(
        val origin: String,
        val permissions: Set<BrowserSitePermission>,
        val answer: (allow: Boolean, remember: Boolean) -> Unit,
    )

    /** A download the page started, asked as [origin]: nothing is fetched until [answer] runs with true. */
    class PendingDownload(
        val origin: String?,
        val offer: BrowserDownloadOffer,
        val answer: (allow: Boolean) -> Unit,
    )

    /** Whether this page asked for Tor (its host's choice, or an onion). The store may be on Tor anyway. */
    var useTor: Boolean = useTor
        private set(value) {
            field = value
            mutableUseTor.value = value
        }

    private val mutableUseTor = MutableStateFlow(useTor)

    /** [useTor] as it changes, for the onion switch. */
    val useTorState: StateFlow<Boolean> = mutableUseTor.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val mutableState = MutableStateFlow<State>(State.Starting)
    val state: StateFlow<State> = mutableState.asStateFlow()

    private val mutablePage = MutableStateFlow(Page(url = startUrl))
    val page: StateFlow<Page> = mutablePage.asStateFlow()

    private val mutableLoadError = MutableStateFlow<LoadError?>(null)
    val loadError: StateFlow<LoadError?> = mutableLoadError.asStateFlow()

    private val mutableWebView = MutableStateFlow<WKWebView?>(null)

    /** The page's web view, once it is made. */
    val webView: StateFlow<WKWebView?> = mutableWebView.asStateFlow()

    private val mutableConsole = MutableStateFlow<List<ConsoleLine>>(emptyList())
    val console: StateFlow<List<ConsoleLine>> = mutableConsole.asStateFlow()

    private val mutableDialog = MutableStateFlow<PendingDialog?>(null)
    val dialog: StateFlow<PendingDialog?> = mutableDialog.asStateFlow()

    private val mutablePermission = MutableStateFlow<PendingPermission?>(null)
    val permissionPrompt: StateFlow<PendingPermission?> = mutablePermission.asStateFlow()

    private val mutableDownloadPrompt = MutableStateFlow<PendingDownload?>(null)
    val downloadPrompt: StateFlow<PendingDownload?> = mutableDownloadPrompt.asStateFlow()

    private val mutableDownloads = MutableStateFlow<List<BrowserDownloadItem>>(emptyList())
    val downloads: StateFlow<List<BrowserDownloadItem>> = mutableDownloads.asStateFlow()

    private val mutableApps = MutableStateFlow<Set<String>>(emptySet())

    /** Every `browser:<origin>` this page asked the broker as: its screen shows their questions. */
    val apps: StateFlow<Set<String>> = mutableApps.asStateFlow()

    private val popupQueue = Channel<Route.WebPage>(POPUP_QUEUE)

    /** Windows this page opened, each a screen to open. */
    val popups: Flow<Route.WebPage> = popupQueue.receiveAsFlow()

    private val closeQueue = Channel<Unit>(Channel.CONFLATED)

    /** The page asked to close its window (`window.close()`). */
    val closeRequests: Flow<Unit> = closeQueue.receiveAsFlow()

    private val nostrLinkQueue = Channel<String>(LINK_QUEUE)

    /** `nostr:` links the page opened: the app shows them. */
    val nostrLinks: Flow<String> = nostrLinkQueue.receiveAsFlow()

    @Volatile
    var closed = false
        private set

    private var attended = false

    // The document the bridge answers now; replaced on every main-frame commit.
    private var document: BrowserDocument? = null

    private val handler = MessageHandler(this)
    private val navigation = NavigationDelegate(this)
    private val ui = UiDelegate(this)
    private val downloadDelegate = DownloadDelegate(this)

    private var ticker: Job? = null

    // History: one visit per back-forward item, and the address a redirect or replaceState replaced.
    private val visits = BrowserVisitTracker()
    private var lastIconHost: String? = null

    // Chrome scopes "block this page's dialogs" to the page: a new main-frame load lifts it.
    private val dialogGate = PageDialogGate()

    // The page's location requests, from Core Location once the site may have it.
    private val geolocation = IosBrowserGeolocation()

    // An app link the page opened on its own (no click): at most one in this window.
    private var lastExternalOpen: TimeSource.Monotonic.ValueTimeMark? = null
    private var firstLoadDone = false

    // Find in page: what is searched, the match count and which one is selected.
    private var findQuery = ""
    private val mutableFind = MutableStateFlow(FindState())
    val find: StateFlow<FindState> = mutableFind.asStateFlow()

    data class FindState(
        val active: Int = 0,
        val total: Int? = null,
    )

    private var downloadSeq = 0
    private val liveDownloads = HashMap<WKDownload, Int>()
    private var popupCount = 0

    // ---- lifecycle ----

    /** Claims the route, waits for Tor when this page needs it, then makes the web view and loads. */
    fun start() {
        scope.launch { open(startUrl, reuseView = false) }
    }

    private suspend fun open(
        url: String,
        reuseView: Boolean,
    ) {
        if (closed) return
        val route = host.claimRoute(this, useTor)
        if (route == null) {
            mutableState.value = State.Failed(Failure.ENGINE)
            return
        }
        if (useTor && route !is NappletRoute.Tor) {
            mutableState.value = State.WaitingForTor
            if (!host.awaitTor(this)) {
                if (!closed) mutableState.value = State.Failed(Failure.ROUTE_BLOCKED)
                return
            }
        }
        if (closed) return
        val view = mutableWebView.value?.takeIf { reuseView } ?: makeWebView() ?: return
        mutableState.value = State.Showing
        // A popup's first page is WebKit's to load: it already started it.
        if (popupConfiguration != null && !reuseView) return
        load(url, view)
    }

    private suspend fun makeWebView(): WKWebView? {
        val shim =
            host.startScript() ?: run {
                mutableState.value = State.Failed(Failure.ENGINE)
                return null
            }
        val view = WKWebView(CGRectZero.readValue(), configure(popupConfiguration ?: WKWebViewConfiguration(), shim))
        prepare(view)
        return view
    }

    /** The web view for a window another page opened, made now: WebKit waits for it synchronously. */
    internal fun makePopupWebView(shim: String): WKWebView {
        val view = WKWebView(CGRectZero.readValue(), configure(checkNotNull(popupConfiguration), shim))
        prepare(view)
        mutableState.value = State.Showing
        return view
    }

    private fun configure(
        config: WKWebViewConfiguration,
        shim: String,
    ): WKWebViewConfiguration =
        config.apply {
            // A popup's configuration already names its opener's store; it must stay the same one.
            if (popupConfiguration == null) websiteDataStore = host.storeFor(accountPubKey)
            // Windows only on a click, as Chrome's popup blocker allows them.
            preferences.javaScriptCanOpenWindowsAutomatically = false
            preferences.fraudulentWebsiteWarningEnabled = true
            // A video's or a game's own full-screen button works, as in Safari.
            preferences.elementFullscreenEnabled = true
            defaultWebpagePreferences.allowsContentJavaScript = true
            allowsInlineMediaPlayback = true
            allowsPictureInPictureMediaPlayback = true
            // Safari's own user agent ("… Version/17.4 Mobile/15E148 Safari/604.1"): sites that sniff for
            // Safari would otherwise send a reduced page to an unnamed WebKit.
            applicationNameForUserAgent = safariApplicationName()
            // Fresh scripts and handlers for this page alone, even for a popup whose configuration was
            // copied from its opener's (its opener's handlers would answer it).
            userContentController =
                WKUserContentController().apply {
                    installScripts(this, shim)
                    addScriptMessageHandler(handler, WKContentWorld.pageWorld, BRIDGE_HANDLER)
                    addScriptMessageHandler(handler, WKContentWorld.pageWorld, CONSOLE_HANDLER)
                    addScriptMessageHandler(handler, WKContentWorld.pageWorld, GEOLOCATION_HANDLER)
                }
        }

    /**
     * The page's document-start scripts: the console hook in every frame, the NIP-07 shim in the page
     * itself, and, on Tor, the WebRTC guard in every frame, which takes away the peer connections whose
     * UDP would go around Tor's SOCKS port and tell the site the device's real address (Android's
     * `NappletWebRtcGuard`). Set again when the page moves to or from Tor, before it loads again.
     */
    private fun installScripts(
        controller: WKUserContentController,
        shim: String,
    ) {
        controller.removeAllUserScripts()
        if (useTor) controller.addUserScript(WKUserScript(NappletWebContract.WEBRTC_GUARD_JS, WKUserScriptInjectionTime.WKUserScriptInjectionTimeAtDocumentStart, false, WKContentWorld.pageWorld))
        controller.addUserScript(WKUserScript(CONSOLE_HOOK_JS, WKUserScriptInjectionTime.WKUserScriptInjectionTimeAtDocumentStart, false, WKContentWorld.pageWorld))
        controller.addUserScript(WKUserScript(GEOLOCATION_JS, WKUserScriptInjectionTime.WKUserScriptInjectionTimeAtDocumentStart, false, WKContentWorld.pageWorld))
        controller.addUserScript(WKUserScript(UNLOAD_GUARD_JS, WKUserScriptInjectionTime.WKUserScriptInjectionTimeAtDocumentStart, true, WKContentWorld.pageWorld))
        controller.addUserScript(WKUserScript(shim, WKUserScriptInjectionTime.WKUserScriptInjectionTimeAtDocumentStart, true, WKContentWorld.pageWorld))
    }

    private fun prepare(view: WKWebView) {
        view.navigationDelegate = navigation
        view.UIDelegate = ui
        view.allowsBackForwardNavigationGestures = true
        view.allowsLinkPreview = true
        view.inspectable = Platform.isDebugBinary
        view.findInteractionEnabled = true
        view.scrollView.contentInsetAdjustmentBehavior = UIScrollViewContentInsetAdjustmentBehavior.UIScrollViewContentInsetAdjustmentAutomatic
        view.pageZoom = mutablePage.value.textZoom / 100.0
        mutableWebView.value = view
        startTicker(view)
    }

    private fun load(
        url: String,
        view: WKWebView,
    ) {
        val nsUrl = NSURL.URLWithString(url) ?: return
        view.loadRequest(NSURLRequest(nsUrl))
    }

    /** Closes the page: its web view, its documents' bridges and its claim on the store's route. */
    fun close() {
        if (closed) return
        closed = true
        closeDocument()
        geolocation.stopAll()
        ticker?.cancel()
        mutableDialog.value?.answer?.invoke(false, null, false)
        mutableDialog.value = null
        mutablePermission.value?.answer?.invoke(false, false)
        mutablePermission.value = null
        mutableDownloadPrompt.value?.answer?.invoke(false)
        mutableDownloadPrompt.value = null
        liveDownloads.keys.toList().forEach { it.cancel(null) }
        liveDownloads.clear()
        mutableDownloads.value.mapNotNull { it.path }.forEach(::deleteDownload)
        val view = mutableWebView.value
        mutableWebView.value = null
        if (view != null) {
            view.stopLoading()
            view.navigationDelegate = null
            view.UIDelegate = null
            view.configuration.userContentController.let {
                it.removeAllScriptMessageHandlers()
                it.removeAllUserScripts()
            }
            view.loadHTMLString("", null)
            view.removeFromSuperview()
        }
        handler.page = null
        navigation.page = null
        ui.page = null
        downloadDelegate.page = null
        host.releaseRoute(this)
        scope.cancel()
    }

    /** Whether the user is looking at the page: its acting requests and dialogs wait until they are. */
    fun setAttended(isAttended: Boolean) {
        if (attended == isAttended) return
        attended = isAttended
        document?.setAttended(isAttended)
        geolocation.setActive(isAttended)
    }

    // ---- what the chrome asks ----

    fun goBack(): Boolean {
        val view = mutableWebView.value ?: return false
        if (!view.canGoBack) return false
        view.goBack()
        return true
    }

    fun goForward() {
        mutableWebView.value?.goForward()
    }

    fun reload() {
        val view = mutableWebView.value
        when {
            view == null -> retry()
            mutableState.value is State.Failed -> retry()
            view.URL == null -> load(currentUrl(), view)
            else -> view.reload()
        }
    }

    fun stop() {
        mutableWebView.value?.stopLoading()
    }

    /** Starts again after a failure: the route, Tor, and the page it was on. */
    fun retry() {
        if (closed) return
        mutableLoadError.update { it?.copy(retrying = true) }
        val reuse = mutableWebView.value != null
        scope.launch { open(currentUrl(), reuseView = reuse) }
        if (reuse && mutableState.value is State.Failed) mutableState.value = State.Starting
    }

    /** Goes to [url], an address the user typed (already resolved), on Tor first when it needs Tor. */
    fun navigate(
        url: String,
        forceTor: Boolean,
    ) {
        if (BrowserNavigation.of(url, isMainFrame = true) != BrowserNavigation.Kind.LOAD) return
        if (forceTor && !useTor && host.torEnabled()) {
            switchRoute(true, rememberChoice = false) { view -> load(url, view) }
            return
        }
        mutableWebView.value?.let { load(url, it) }
    }

    /** Back to the page this one opened with. */
    fun backToScope() = navigate(startUrl, forceTor = false)

    /** The address on screen now. */
    fun currentUrl(): String =
        mutableWebView.value
            ?.URL
            ?.absoluteString
            ?.takeIf { it.isNotBlank() } ?: mutablePage.value.url

    /** Moves this page's host to Tor or the open web: remembered for the host, then reloaded on the new route. */
    fun setNetworkMode(newUseTor: Boolean) {
        if (newUseTor == useTor) return
        switchRoute(newUseTor, rememberChoice = true) { view ->
            if (view.URL == null) load(currentUrl(), view) else view.reload()
        }
    }

    private fun switchRoute(
        newUseTor: Boolean,
        rememberChoice: Boolean,
        then: (WKWebView) -> Unit,
    ) {
        if (rememberChoice) host.rememberTorChoice(currentUrl(), newUseTor)
        useTor = newUseTor
        scope.launch {
            val route = host.claimRoute(this@IosBrowserPage, newUseTor)
            if (route == null) {
                mutableState.value = State.Failed(Failure.ENGINE)
                return@launch
            }
            if (newUseTor && route !is NappletRoute.Tor) {
                mutableState.value = State.WaitingForTor
                if (!host.awaitTor(this@IosBrowserPage)) {
                    if (!closed) mutableState.value = State.Failed(Failure.ROUTE_BLOCKED)
                    return@launch
                }
            }
            if (closed) return@launch
            val existing = mutableWebView.value
            if (existing != null) host.startScript()?.let { installScripts(existing.configuration.userContentController, it) }
            val view = existing ?: makeWebView() ?: return@launch
            mutableState.value = State.Showing
            then(view)
        }
    }

    /** Whether the store this page is in goes through Tor now, whatever this page asked for. */
    fun routedOverTor(): Boolean = host.routeOf(accountPubKey) is NappletRoute.Tor

    /** Whether the page's error may offer to flip its Tor choice: the shared rule Android's window uses. */
    private fun canSwitchTor(
        failure: PageLoadFailure,
        url: String,
    ): Boolean = PageLoadFailure.offersTorSwitch(failure, url, torAvailable = host.torEnabled(), useTor = useTor) { host.torWantedByOthers(this) }

    fun setDesktopSite(desktop: Boolean) {
        mutablePage.update { it.copy(desktopSite = desktop) }
        // The next navigation asks for the other layout (decidePolicy below); this one is it.
        mutableWebView.value?.reload()
    }

    fun setTextZoom(percent: Int) {
        mutablePage.update { it.copy(textZoom = percent) }
        mutableWebView.value?.pageZoom = percent / 100.0
    }

    // ---- find in page ----

    /** Searches the page for [query] and selects the first match. */
    fun find(query: String) {
        findQuery = query
        val view = mutableWebView.value ?: return
        if (query.isEmpty()) {
            clearFind()
            return
        }
        view.evaluateJavaScript(CLEAR_SELECTION_JS, null, WKContentWorld.pageWorld, null)
        view.evaluateJavaScript(countScript(query), null, WKContentWorld.pageWorld) { result, _ ->
            if (findQuery != query) return@evaluateJavaScript
            val total = (result as? Number)?.toInt() ?: 0
            mutableFind.value = FindState(active = 0, total = total)
            if (total > 0) select(view, query, forward = true) { found -> if (found) mutableFind.update { it.copy(active = 1) } }
        }
    }

    fun findNext(forward: Boolean) {
        val view = mutableWebView.value ?: return
        val query = findQuery.takeIf { it.isNotEmpty() } ?: return
        val total = mutableFind.value.total ?: return
        if (total <= 0) return
        select(view, query, forward) { found ->
            if (!found) return@select
            mutableFind.update {
                val next =
                    when {
                        forward -> if (it.active >= total) 1 else it.active + 1
                        else -> if (it.active <= 1) total else it.active - 1
                    }
                it.copy(active = next)
            }
        }
    }

    fun clearFind() {
        findQuery = ""
        mutableFind.value = FindState()
        mutableWebView.value?.evaluateJavaScript(CLEAR_SELECTION_JS, null, WKContentWorld.pageWorld, null)
    }

    private fun select(
        view: WKWebView,
        query: String,
        forward: Boolean,
        done: (Boolean) -> Unit,
    ) {
        val config =
            WKFindConfiguration().apply {
                backwards = !forward
                caseSensitive = false
                wraps = true
            }
        view.findString(query, config) { result -> done(result?.matchFound == true) }
    }

    // ---- page info ----

    /** The page's certificate for page info: none over plain http, or before WebKit has one. */
    fun certificate(): CertificateInfo? {
        val view = mutableWebView.value ?: return null
        if (view.URL?.scheme?.lowercase() != "https") return null
        return IosCertificates.infoOf(view.serverTrust)
    }

    // ---- site data ----

    /** Deletes the site's cookies, storage and caches, in this account's store, then reloads. */
    fun clearSiteData() {
        val host = OmniboxInput.hostOf(currentUrl())?.lowercase() ?: return
        val store = this.host.storeFor(accountPubKey)
        val types = WKWebsiteDataStore.allWebsiteDataTypes()
        store.fetchDataRecordsOfTypes(types) { records ->
            val mine =
                records.orEmpty().filterIsInstance<WKWebsiteDataRecord>().filter { record ->
                    val name = record.displayName.lowercase()
                    host == name || host.endsWith(".$name")
                }
            if (mine.isEmpty()) {
                mutableWebView.value?.reload()
                return@fetchDataRecordsOfTypes
            }
            store.removeDataOfTypes(types, forDataRecords = mine) { mutableWebView.value?.reload() }
        }
    }

    /** Deletes every site's data in this account's web storage (the jar its nSites share, as on Android). */
    fun clearAllSiteData() {
        val store = host.storeFor(accountPubKey)
        store.removeDataOfTypes(WKWebsiteDataStore.allWebsiteDataTypes(), modifiedSince = NSDate.dateWithTimeIntervalSince1970(0.0)) {
            mutableWebView.value?.reload()
        }
    }

    // ---- console ----

    fun clearConsole() {
        mutableConsole.value = emptyList()
    }

    private fun appendConsole(line: ConsoleLine) {
        mutableConsole.update { lines -> ConsoleLine.append(lines, line) }
    }

    // ---- downloads ----

    fun dismissDownload(id: Int) {
        val gone = mutableDownloads.value.firstOrNull { it.id == id } ?: return
        if (gone.state == BrowserDownloadItem.State.DOWNLOADING) {
            liveDownloads.entries
                .firstOrNull { it.value == id }
                ?.key
                ?.cancel(null)
            return
        }
        gone.path?.let(::deleteDownload)
        mutableDownloads.update { list -> list.filterNot { it.id == id } }
    }

    /** Offers the finished download [id] to the system's "Save to Files". */
    fun saveDownload(id: Int) {
        val download = mutableDownloads.value.firstOrNull { it.id == id } ?: return
        val file = download.path ?: return
        IosBrowserFiles.export(file) { saved ->
            if (saved) updateDownload(id) { it.copy(state = BrowserDownloadItem.State.SAVED) }
        }
    }

    private fun updateDownload(
        id: Int,
        change: (BrowserDownloadItem) -> BrowserDownloadItem,
    ) {
        mutableDownloads.update { list -> list.map { if (it.id == id) change(it) else it } }
    }

    private fun deleteDownload(path: String) {
        val folder = path.substringBeforeLast('/')
        if (!NSFileManager.defaultManager.removeItemAtPath(folder, null)) Log.d(TAG) { "could not delete a download's folder" }
    }

    private fun startDownload(download: WKDownload) {
        if (closed) {
            download.cancel(null)
            return
        }
        download.delegate = downloadDelegate
    }

    private fun decideDownload(
        download: WKDownload,
        response: NSURLResponse,
        suggested: String,
        completion: (NSURL?) -> Unit,
    ) {
        val origin = originOf(download.originatingFrame.securityOrigin)
        val webOrigin = BrowserChrome.originOf(origin)
        // Never over another prompt, never while one is up, and not within the site's cooldown.
        if (closed || !attended || mutableDownloadPrompt.value != null || mutableDialog.value != null || mutablePermission.value != null || !host.downloadCooldown.allows(origin)) {
            completion(null)
            return
        }
        val offer = BrowserDownloadOffer.of(suggested, response.suggestedFilename, response.expectedContentLength, response.URL?.absoluteString)
        val name = offer.fileName
        mutableDownloadPrompt.value =
            PendingDownload(webOrigin, offer) { allowed ->
                mutableDownloadPrompt.value = null
                host.downloadCooldown.answered(origin, allowed)
                if (!allowed || closed) {
                    completion(null)
                    return@PendingDownload
                }
                val folder = NSTemporaryDirectory() + "browser-downloads/" + NSUUID().UUIDString
                if (!NSFileManager.defaultManager.createDirectoryAtPath(folder, true, null, null)) {
                    Log.w(TAG) { "could not make a download folder" }
                    completion(null)
                    return@PendingDownload
                }
                val path = "$folder/$name"
                val id = ++downloadSeq
                liveDownloads[download] = id
                mutableDownloads.update { it + BrowserDownloadItem(id, name, BrowserDownloadItem.State.DOWNLOADING, path = path) }
                completion(NSURL.fileURLWithPath(path))
                followProgress(download, id)
            }
    }

    private fun followProgress(
        download: WKDownload,
        id: Int,
    ) {
        scope.launch {
            while (isActive && liveDownloads[download] == id) {
                val progress = download.progress
                val fraction = if (progress.totalUnitCount > 0) progress.fractionCompleted.toFloat() else null
                updateDownload(id) { it.copy(progress = fraction) }
                delay(PROGRESS_POLL_MS)
            }
        }
    }

    private fun downloadFinished(download: WKDownload) {
        val id = liveDownloads.remove(download) ?: return
        updateDownload(id) { it.copy(state = BrowserDownloadItem.State.READY, progress = 1f) }
        // Saved where the user picks, as Safari's downloads are: the app's own folders are not theirs.
        saveDownload(id)
    }

    private fun downloadFailed(download: WKDownload) {
        val id = liveDownloads.remove(download) ?: return
        mutableDownloads.value
            .firstOrNull { it.id == id }
            ?.path
            ?.let(::deleteDownload)
        updateDownload(id) { it.copy(state = BrowserDownloadItem.State.STOPPED, progress = null, path = null) }
    }

    // ---- the bridge ----

    private fun onScriptMessage(message: WKScriptMessage) {
        // `!=`, not `!==`: a WebKit callback can hand Kotlin a new wrapper for the same web view, so reference
        // identity said every message came from another view and dropped it (window.nostr never answered).
        // On Objective-C objects `==` is `isEqual:`, which for a view is the object itself.
        if (closed || message.webView != mutableWebView.value) return
        when (message.name) {
            CONSOLE_HANDLER -> onConsoleMessage(message)
            BRIDGE_HANDLER -> onBridgeMessage(message)
            GEOLOCATION_HANDLER -> onGeolocationMessage(message)
        }
    }

    // ---- location ----

    /**
     * A frame's `navigator.geolocation` call ([GEOLOCATION_JS] stands in for WebKit's, which asks with a
     * prompt of its own and keeps no answer the app can show): the requesting frame's origin is decided as
     * a camera request is, with the user's remembered answer or the shared permission card, then Core
     * Location answers it.
     */
    private fun onGeolocationMessage(message: WKScriptMessage) {
        val body = message.body as? Map<*, *> ?: return
        val id = (body["id"] as? String)?.take(MAX_GEOLOCATION_ID) ?: return
        val frame = message.frameInfo
        when (body["op"] as? String) {
            "clear" -> {
                geolocation.stop(id)
            }

            "get", "watch" -> {
                val watch = body["op"] == "watch"
                val maxAgeMs = (body["maxAge"] as? Number)?.toLong()?.coerceAtLeast(0) ?: 0
                requestLocation(frame, id, watch, maxAgeMs)
            }
        }
    }

    private fun requestLocation(
        frame: WKFrameInfo,
        id: String,
        watch: Boolean,
        maxAgeMs: Long,
    ) {
        val denied = IosBrowserGeolocation.Fix.Error(IosBrowserGeolocation.PERMISSION_DENIED, "User denied Geolocation")
        val siteOrigin = BrowserChrome.originOf(originOf(frame.securityOrigin))
        if (siteOrigin == null || closed || !attended) {
            replyLocation(frame, id, denied)
            return
        }

        fun start() = geolocation.request(id, watch, maxAgeMs) { fix -> replyLocation(frame, id, fix) }
        val resolution = BrowserSitePermissionPolicy.resolve(setOf(BrowserSitePermission.LOCATION)) { host.sitePermissions.decision(siteOrigin, it) }
        when {
            resolution.blocked.isNotEmpty() -> {
                replyLocation(frame, id, denied)
            }

            resolution.ask.isEmpty() -> {
                start()
            }

            mutablePermission.value != null -> {
                replyLocation(frame, id, denied)
            }

            else -> {
                mutablePermission.value =
                    PendingPermission(siteOrigin, resolution.ask) { allow, remember ->
                        mutablePermission.value = null
                        if (remember) host.sitePermissions.set(siteOrigin, BrowserSitePermission.LOCATION, BrowserSitePermissionPolicy.remembered(allow))
                        if (allow && !closed) start() else replyLocation(frame, id, denied)
                    }
            }
        }
    }

    private fun replyLocation(
        frame: WKFrameInfo,
        id: String,
        fix: IosBrowserGeolocation.Fix,
    ) {
        val view = mutableWebView.value ?: return
        val payload =
            when (fix) {
                is IosBrowserGeolocation.Fix.Position -> "true,{lat:${fix.latitude},lon:${fix.longitude},acc:${fix.accuracyM},ts:${fix.timestampMs}}"
                is IosBrowserGeolocation.Fix.Error -> "false,{code:${fix.code},message:${JsonPrimitive(fix.message)}}"
            }
        view.evaluateJavaScript("window.__amethystGeoReply&&window.__amethystGeoReply(${JsonPrimitive(id)},$payload)", frame, WKContentWorld.pageWorld, null)
    }

    // ---- leaving the page ----

    /**
     * Runs [leave] unless the page wants to keep the user on it. WebKit has no `beforeunload` delegate (and
     * shows no prompt of its own), so a leave the user starts from the chrome (back, forward, reload, an
     * address, closing) first dispatches `beforeunload` to the page: a handler that cancels it or sets
     * `returnValue`, on a page the user has interacted with, brings up the shared "Leave page?" card, as
     * Android's `onJsBeforeUnload` does. A navigation the page starts itself is not asked.
     *
     * The page's handlers run once: the leave that follows the question arms [UNLOAD_GUARD_JS], which
     * stops the real `beforeunload` of that leave from reaching them again.
     */
    fun confirmLeave(leave: () -> Unit) {
        val view = mutableWebView.value
        if (view == null || closed || !attended || dialogGate.blocked || mutableDialog.value != null || mutableState.value != State.Showing) {
            leave()
            return
        }
        view.evaluateJavaScript(BEFORE_UNLOAD_JS, null, WKContentWorld.pageWorld) { result, _ ->
            // 0: no question, and the probe already armed the guard for the leave that runs now.
            if ((result as? Number)?.toInt() != 1 || closed || mutableDialog.value != null) {
                leave()
                return@evaluateJavaScript
            }
            mutableDialog.value =
                PendingDialog(
                    type = PageDialogType.BEFORE_UNLOAD,
                    host = BrowserChrome.displayHost(currentUrl()),
                    message = "",
                    defaultValue = "",
                    offerBlock = dialogGate.showing(),
                ) { confirmed, _, block ->
                    mutableDialog.value = null
                    if (block) dialogGate.block()
                    if (confirmed) {
                        // Armed first, so the leave's real beforeunload doesn't run the page's handlers again.
                        val current = mutableWebView.value
                        if (current == null) {
                            leave()
                        } else {
                            current.evaluateJavaScript(ARM_UNLOAD_GUARD_JS, null, WKContentWorld.pageWorld) { _, _ -> leave() }
                        }
                    }
                }
        }
    }

    private fun onConsoleMessage(message: WKScriptMessage) {
        val body = message.body as? Map<*, *> ?: return
        val level =
            when (body["level"] as? String) {
                "error" -> ConsoleLine.Level.ERROR
                "warn" -> ConsoleLine.Level.WARNING
                "info" -> ConsoleLine.Level.INFO
                "debug" -> ConsoleLine.Level.DEBUG
                else -> ConsoleLine.Level.LOG
            }
        val text = (body["message"] as? String)?.take(MAX_CONSOLE_CHARS) ?: return
        val source = (body["source"] as? String).orEmpty().take(MAX_CONSOLE_CHARS)
        val line = (body["line"] as? Number)?.toInt() ?: 0
        appendConsole(ConsoleLine(level, text, source, line))
    }

    private fun onBridgeMessage(message: WKScriptMessage) {
        val raw = message.body as? String ?: return
        val frame = message.frameInfo
        // Only the page itself, never a frame inside it.
        if (!frame.mainFrame) return
        // The origin WebKit reports, which the page can't forge, keys every decision below.
        val origin = originOf(frame.securityOrigin)
        val doc = document?.takeIf { it.origin == origin } ?: openDocument(origin)
        if (!BrowserOriginPolicy.offersNostr(origin)) {
            doc.fail(raw, BrowserOriginPolicy.INSECURE_PAGE)
            return
        }
        if (host.accountFor(accountPubKey) == null) {
            doc.fail(raw, BrowserOriginPolicy.NOT_SIGNED_IN)
            return
        }
        if (doc.identity.coordinate !in mutableApps.value) mutableApps.update { it + doc.identity.coordinate }
        doc.bridge.receive(raw)
    }

    private fun openDocument(origin: String): BrowserDocument {
        closeDocument()
        return BrowserDocument(origin).also {
            document = it
            it.setAttended(attended)
        }
    }

    private fun closeDocument() {
        document?.close()
        document = null
    }

    /** Hands [batch] to [doc]'s page, while it is still the one on screen. */
    private fun deliver(
        doc: BrowserDocument,
        batch: List<String>,
    ) {
        scope.launch {
            if (document !== doc || closed) return@launch
            // The check in the page too: a script WebKit runs after the next document committed (but before
            // this side heard of it) finds another origin and does nothing.
            val js = "if(location.origin===${JsonPrimitive(doc.origin)}){${NappletPageBridge.deliveryScript(batch)}}"
            mutableWebView.value?.evaluateJavaScript(js, null, WKContentWorld.pageWorld, null)
        }
    }

    /**
     * One document's bridge: the shared page bridge (held requests while out of sight, batched
     * delivery) in front of the shared routing, as `browser:<origin>`, until the next commit.
     */
    private inner class BrowserDocument(
        val origin: String,
    ) {
        val identity = BrowserOriginPolicy.identityOf(origin)
        private val docScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        val bridge: NappletPageBridge =
            NappletPageBridge(
                scope = docScope,
                toTrusted = { routing.handle(it) },
                evaluateInShell = {},
                toPage = { batch -> deliver(this, batch) },
            )

        private val routing: NappletSessionRouting<Any> =
            NappletSessionRouting(
                owner = this,
                identity = identity,
                declared = NappletCapability.WEBSITE_CAPABILITIES,
                accountPubKey = accountPubKey,
                account = { host.accountFor(accountPubKey) },
                broker = { host.brokerFor(accountPubKey) },
                services = host.services,
                fsSession = null,
                scope = docScope,
                reply = { id, payload -> bridge.deliver(withReplyId(payload, id)) },
                push = { bridge.deliver(it) },
                readsWaitForAttendance = true,
            )

        fun setAttended(isAttended: Boolean) {
            routing.setAttended(isAttended)
            bridge.setAttended(isAttended)
        }

        /** Answers [raw] with a failure, without the broker. */
        fun fail(
            raw: String,
            reason: String,
        ) {
            val type = NappletPageBridge.typeOf(raw) ?: return
            bridge.deliver(withReplyId(NappletProtocolJson.encodeResponse(type, NappletResponse.Failed(reason)), NappletPageBridge.idOf(raw)))
        }

        fun close() {
            bridge.close()
            routing.close()
            docScope.cancel()
        }
    }

    // ---- WebKit's questions ----

    private fun decideNavigation(
        action: WKNavigationAction,
        preferences: WKWebpagePreferences,
    ): Boolean {
        if (action.shouldPerformDownload) return true
        val url = action.request.URL?.absoluteString ?: return false
        val isMainFrame = action.targetFrame?.mainFrame ?: true
        when (BrowserNavigation.of(url, isMainFrame)) {
            BrowserNavigation.Kind.LOAD -> {
                if (isMainFrame && guardOnion(url)) return false
                preferences.preferredContentMode = if (mutablePage.value.desktopSite) WKContentMode.WKContentModeDesktop else WKContentMode.WKContentModeMobile
                return true
            }

            BrowserNavigation.Kind.SYSTEM -> {
                val clicked = action.navigationType == WKNavigationTypeLinkActivated || action.navigationType == WKNavigationTypeFormSubmitted
                if (clicked || mayOpenUnclicked(isMainFrame)) {
                    lastExternalOpen = TimeSource.Monotonic.markNow()
                    if (url.startsWith(NOSTR_SCHEME, ignoreCase = true)) nostrLinkQueue.trySend(url) else host.openExternal(url)
                }
                return false
            }

            BrowserNavigation.Kind.REFUSE -> {
                return false
            }
        }
    }

    // A wallet button often sets `location` from its click handler, which WebKit reports as no click: let
    // one through while the user is on the page and it has finished loading, but never more than one in a
    // few seconds, so a page can't bounce the user into another app as it opens.
    private fun mayOpenUnclicked(isMainFrame: Boolean): Boolean {
        if (!isMainFrame || !attended || !firstLoadDone) return false
        val last = lastExternalOpen ?: return true
        return last.elapsedNow().inWholeMilliseconds > EXTERNAL_OPEN_SPACING_MS
    }

    /**
     * Keeps a `.onion` from leaving on the open web, where its name would go to the regular resolver: a
     * page with Tor off switches to Tor first (as a typed onion does), or, with no Tor to switch to,
     * shows why it can't open. Returns whether the navigation was taken over.
     */
    private fun guardOnion(url: String): Boolean {
        if (useTor || !OmniboxInput.isOnion(url)) return false
        if (host.torEnabled()) {
            switchRoute(true, rememberChoice = false) { view -> load(url, view) }
        } else {
            mutableLoadError.value = LoadError(PageLoadFailure.ONION_NEEDS_TOR, BrowserChrome.displayHost(url), null, viaTor = false, canSwitchTor = false)
        }
        return true
    }

    private fun decideResponse(response: WKNavigationResponse): Boolean {
        val http = response.response as? NSHTTPURLResponse
        if (response.forMainFrame && http != null && http.statusCode >= HTTP_ERROR) {
            appendConsole(ConsoleLine(ConsoleLine.Level.ERROR, "HTTP ${http.statusCode}", http.URL?.absoluteString.orEmpty()))
        }
        val attachment = http?.valueForHTTPHeaderField("Content-Disposition")?.trim()?.startsWith("attachment", ignoreCase = true) == true
        return !attachment && response.canShowMIMEType
    }

    private fun onStarted() {
        mutableLoadError.update { it?.copy(retrying = true) }
        mutablePage.update { it.copy(isLoading = true, progress = 0.1f) }
    }

    private fun onCommitted(view: WKWebView) {
        // A new document: whatever the old one had open with the broker goes with it.
        closeDocument()
        dialogGate.reset()
        geolocation.stopAll()
        mutableLoadError.value = null
        clearFind()
        sync(view)
    }

    private fun onFinished(view: WKWebView) {
        firstLoadDone = true
        sync(view)
        mutablePage.update { it.copy(isLoading = false, progress = null) }
        val url = view.URL?.absoluteString ?: return
        if (!BrowserVisitTracker.isRecordable(url, failed = mutableLoadError.value != null)) return
        recordVisit(view, url)
        val host = OmniboxInput.hostOf(url)
        if (host != null && host != lastIconHost) {
            lastIconHost = host
            captureFavicon(view, url, host)
        }
    }

    /**
     * The page's declared favicon, fetched by the page itself (on its own route, without cookies) with
     * the shared capture ([BrowserFaviconCapture]), as a small PNG when it is a raster WebKit can draw.
     */
    private fun captureFavicon(
        view: WKWebView,
        pageUrl: String,
        iconHost: String,
    ) {
        val seq = NSUUID().UUIDString
        view.evaluateJavaScript(BrowserFaviconCapture.startScript(seq), null, WKContentWorld.pageWorld, null)
        scope.launch {
            for (wait in BrowserFaviconCapture.POLL_DELAYS_MS) {
                delay(wait)
                // The page moved on: its icon is no longer this host's to file.
                // `!=`: [view] came from a WebKit callback (didFinishNavigation), a different wrapper of the same view.
                if (closed || mutableWebView.value != view || view.URL?.absoluteString != pageUrl) return@launch
                val polled = evaluate(view, BrowserFaviconCapture.pollScript(seq)) as? Map<*, *>
                when (val outcome = BrowserFaviconCapture.outcome(polled?.get("state") as? String, polled?.get("data") as? String)) {
                    BrowserFaviconCapture.Outcome.Pending -> {
                        continue
                    }

                    BrowserFaviconCapture.Outcome.None -> {
                        return@launch
                    }

                    is BrowserFaviconCapture.Outcome.Icon -> {
                        host.recordIcon(iconHost, outcome.bytes)
                        return@launch
                    }
                }
            }
        }
    }

    private suspend fun evaluate(
        view: WKWebView,
        js: String,
    ): Any? =
        suspendCancellableCoroutine { cont ->
            view.evaluateJavaScript(js, null, WKContentWorld.pageWorld) { result, _ -> if (cont.isActive) cont.resume(result) }
        }

    // A title often arrives after the load: give it a moment before the visit is filed without one.
    private fun recordVisit(
        view: WKWebView,
        url: String,
    ) {
        // A WKBackForwardListItem is the same object for as long as its entry is in the list.
        val replaces = visits.replaced(view.backForwardList.currentItem, url)
        scope.launch {
            var waited = 0L
            while (view.title.isNullOrBlank() && waited < TITLE_WAIT_MS && !closed) {
                delay(TITLE_POLL_MS)
                waited += TITLE_POLL_MS
            }
            if (closed) return@launch
            host.recordVisit(url, view.title?.trim().orEmpty(), replaces)
        }
    }

    private fun onFailed(
        view: WKWebView,
        error: NSError,
        provisional: Boolean,
    ) {
        mutablePage.update { it.copy(isLoading = false, progress = null) }
        sync(view)
        // A load the page or a policy stopped (a download, a link handed to the system): no error page.
        if (error.domain == WEBKIT_ERROR_DOMAIN && error.code in WEBKIT_IGNORED) return
        val url = (error.userInfo[FAILING_URL_KEY] as? String) ?: (error.userInfo[FAILING_URL_OBJECT_KEY] as? NSURL)?.absoluteString ?: currentUrl()
        appendConsole(ConsoleLine(ConsoleLine.Level.ERROR, error.localizedDescription, url))
        if (!provisional) return
        val viaTor = useTor || routedOverTor()
        val code = if (error.domain == NSURLErrorDomain) error.code else UNKNOWN_ERROR
        // The store's router refused everything: Tor was wanted (by this page or another) without a port.
        val proxyDown = (useTor && host.torPort() == null) || host.routeOf(accountPubKey) == NappletRoute.Blocked
        val failure = PageLoadFailure.fromUrlError(code, url, viaTor, proxyDown) ?: return
        mutableLoadError.value = LoadError(failure, BrowserChrome.displayHost(url).ifBlank { url }, error.localizedDescription, viaTor, canSwitchTor(failure, url))
    }

    private fun onRendererGone() {
        closeDocument()
        mutableState.value = State.Failed(Failure.RENDERER_GONE)
    }

    private fun popup(
        configuration: WKWebViewConfiguration,
        action: WKNavigationAction,
    ): WKWebView? {
        if (closed || !attended || popupCount >= MAX_POPUPS) return null
        val url =
            action.request.URL
                ?.absoluteString
                ?.takeIf { BrowserNavigation.of(it, isMainFrame = true) == BrowserNavigation.Kind.LOAD } ?: BLANK
        val (route, view) = host.openPopup(this, configuration, url) ?: return null
        popupCount++
        popupQueue.trySend(route)
        return view
    }

    private fun showDialog(
        type: PageDialogType,
        frame: WKFrameInfo,
        message: String,
        defaultValue: String?,
        answer: (confirmed: Boolean, text: String?) -> Unit,
    ) {
        if (dialogGate.blocked) {
            // A blocked page may no longer hold the user on it: everything cancels.
            answer(false, null)
            return
        }
        if (closed || !attended || mutableDialog.value != null) {
            answer(false, null)
            return
        }
        mutableDialog.value =
            PendingDialog(
                type = type,
                host = BrowserChrome.originOf(originOf(frame.securityOrigin))?.let(BrowserChrome::displayHost),
                message = message,
                defaultValue = defaultValue.orEmpty(),
                offerBlock = dialogGate.showing(),
            ) { confirmed, text, block ->
                mutableDialog.value = null
                if (block) dialogGate.block()
                answer(confirmed, text)
            }
    }

    private fun requestMedia(
        origin: WKSecurityOrigin,
        frame: WKFrameInfo,
        type: WKMediaCaptureType,
        decide: (WKPermissionDecision) -> Unit,
    ) {
        val siteOrigin = BrowserChrome.originOf(originOf(origin))
        if (siteOrigin == null || closed || !attended) {
            decide(WKPermissionDecision.WKPermissionDecisionDeny)
            return
        }
        val wanted =
            when (type) {
                WKMediaCaptureType.WKMediaCaptureTypeCamera -> setOf(BrowserSitePermission.CAMERA)
                WKMediaCaptureType.WKMediaCaptureTypeMicrophone -> setOf(BrowserSitePermission.MICROPHONE)
                else -> setOf(BrowserSitePermission.CAMERA, BrowserSitePermission.MICROPHONE)
            }
        // The shared policy; WebKit grants a capture type whole, so a part the site may not have is a no.
        val resolution = BrowserSitePermissionPolicy.resolve(wanted) { host.sitePermissions.decision(siteOrigin, it) }
        if (resolution.blocked.isNotEmpty()) {
            decide(WKPermissionDecision.WKPermissionDecisionDeny)
            return
        }
        val ask = resolution.ask
        if (ask.isEmpty()) {
            // Allowed before: WebKit asks iOS for the camera or microphone itself, the first time.
            decide(WKPermissionDecision.WKPermissionDecisionGrant)
            return
        }
        if (mutablePermission.value != null) {
            decide(WKPermissionDecision.WKPermissionDecisionDeny)
            return
        }
        mutablePermission.value =
            PendingPermission(siteOrigin, ask) { allow, remember ->
                mutablePermission.value = null
                if (remember) ask.forEach { host.sitePermissions.set(siteOrigin, it, BrowserSitePermissionPolicy.remembered(allow)) }
                val granted = !closed && resolution.granted(allow).containsAll(wanted)
                decide(if (granted) WKPermissionDecision.WKPermissionDecisionGrant else WKPermissionDecision.WKPermissionDecisionDeny)
            }
    }

    // ---- what changes without a delegate call (in-page navigation, titles, progress) ----

    private fun startTicker(view: WKWebView) {
        ticker?.cancel()
        ticker =
            scope.launch {
                while (isActive && mutableWebView.value == view) {
                    sync(view)
                    delay(
                        when {
                            view.loading -> LOADING_POLL_MS
                            attended -> IDLE_POLL_MS
                            else -> HIDDEN_POLL_MS
                        },
                    )
                }
            }
    }

    private fun sync(view: WKWebView) {
        if (closed) return
        val url = view.URL?.absoluteString?.takeIf { it.isNotBlank() && it != BLANK } ?: mutablePage.value.url
        val loading = view.loading
        mutablePage.update {
            it.copy(
                url = url,
                title = view.title?.trim()?.takeIf { title -> title.isNotEmpty() && title != url },
                canGoBack = view.canGoBack,
                canGoForward = view.canGoForward,
                isLoading = loading,
                progress = if (loading) view.estimatedProgress.toFloat().coerceIn(0.05f, 0.99f) else null,
                themeColor = view.themeColor?.let(::argbOf),
            )
        }
    }

    // ---- WebKit's delegates (they hold the page weakly in effect: cleared on close) ----

    private class MessageHandler(
        @Volatile var page: IosBrowserPage?,
    ) : NSObject(),
        WKScriptMessageHandlerProtocol {
        override fun userContentController(
            userContentController: WKUserContentController,
            didReceiveScriptMessage: WKScriptMessage,
        ) {
            page?.onScriptMessage(didReceiveScriptMessage)
        }
    }

    private class NavigationDelegate(
        @Volatile var page: IosBrowserPage?,
    ) : NSObject(),
        WKNavigationDelegateProtocol {
        override fun webView(
            webView: WKWebView,
            decidePolicyForNavigationAction: WKNavigationAction,
            preferences: WKWebpagePreferences,
            decisionHandler: (WKNavigationActionPolicy, WKWebpagePreferences?) -> Unit,
        ) {
            val page = page
            val policy =
                when {
                    page == null -> WKNavigationActionPolicy.WKNavigationActionPolicyCancel
                    decidePolicyForNavigationAction.shouldPerformDownload -> WKNavigationActionPolicy.WKNavigationActionPolicyDownload
                    page.decideNavigation(decidePolicyForNavigationAction, preferences) -> WKNavigationActionPolicy.WKNavigationActionPolicyAllow
                    else -> WKNavigationActionPolicy.WKNavigationActionPolicyCancel
                }
            decisionHandler(policy, preferences)
        }

        override fun webView(
            webView: WKWebView,
            decidePolicyForNavigationResponse: WKNavigationResponse,
            decisionHandler: (WKNavigationResponsePolicy) -> Unit,
        ) {
            val page = page
            val policy =
                when {
                    page == null -> WKNavigationResponsePolicy.WKNavigationResponsePolicyCancel

                    page.decideResponse(decidePolicyForNavigationResponse) -> WKNavigationResponsePolicy.WKNavigationResponsePolicyAllow

                    // What the page can't show (a file, an attachment) is a download, asked first.
                    else -> WKNavigationResponsePolicy.WKNavigationResponsePolicyDownload
                }
            decisionHandler(policy)
        }

        @ObjCSignatureOverride
        override fun webView(
            webView: WKWebView,
            didStartProvisionalNavigation: WKNavigation?,
        ) {
            page?.onStarted()
        }

        @ObjCSignatureOverride
        override fun webView(
            webView: WKWebView,
            didCommitNavigation: WKNavigation?,
        ) {
            page?.onCommitted(webView)
        }

        @ObjCSignatureOverride
        override fun webView(
            webView: WKWebView,
            didFinishNavigation: WKNavigation?,
        ) {
            page?.onFinished(webView)
        }

        @ObjCSignatureOverride
        override fun webView(
            webView: WKWebView,
            didFailProvisionalNavigation: WKNavigation?,
            withError: NSError,
        ) {
            page?.onFailed(webView, withError, provisional = true)
        }

        @ObjCSignatureOverride
        override fun webView(
            webView: WKWebView,
            didFailNavigation: WKNavigation?,
            withError: NSError,
        ) {
            page?.onFailed(webView, withError, provisional = false)
        }

        override fun webViewWebContentProcessDidTerminate(webView: WKWebView) {
            page?.onRendererGone()
        }

        override fun webView(
            webView: WKWebView,
            navigationAction: WKNavigationAction,
            didBecomeDownload: WKDownload,
        ) {
            page?.startDownload(didBecomeDownload) ?: didBecomeDownload.cancel(null)
        }

        override fun webView(
            webView: WKWebView,
            navigationResponse: WKNavigationResponse,
            didBecomeDownload: WKDownload,
        ) {
            page?.startDownload(didBecomeDownload) ?: didBecomeDownload.cancel(null)
        }
    }

    private class UiDelegate(
        @Volatile var page: IosBrowserPage?,
    ) : NSObject(),
        WKUIDelegateProtocol {
        override fun webView(
            webView: WKWebView,
            createWebViewWithConfiguration: WKWebViewConfiguration,
            forNavigationAction: WKNavigationAction,
            windowFeatures: WKWindowFeatures,
        ): WKWebView? = page?.popup(createWebViewWithConfiguration, forNavigationAction)

        override fun webViewDidClose(webView: WKWebView) {
            page?.closeQueue?.trySend(Unit)
        }

        override fun webView(
            webView: WKWebView,
            runJavaScriptAlertPanelWithMessage: String,
            initiatedByFrame: WKFrameInfo,
            completionHandler: () -> Unit,
        ) {
            val page = page ?: return completionHandler()
            page.showDialog(PageDialogType.ALERT, initiatedByFrame, runJavaScriptAlertPanelWithMessage, null) { _, _ -> completionHandler() }
        }

        override fun webView(
            webView: WKWebView,
            runJavaScriptConfirmPanelWithMessage: String,
            initiatedByFrame: WKFrameInfo,
            completionHandler: (Boolean) -> Unit,
        ) {
            val page = page ?: return completionHandler(false)
            page.showDialog(PageDialogType.CONFIRM, initiatedByFrame, runJavaScriptConfirmPanelWithMessage, null) { confirmed, _ -> completionHandler(confirmed) }
        }

        override fun webView(
            webView: WKWebView,
            runJavaScriptTextInputPanelWithPrompt: String,
            defaultText: String?,
            initiatedByFrame: WKFrameInfo,
            completionHandler: (String?) -> Unit,
        ) {
            val page = page ?: return completionHandler(null)
            page.showDialog(PageDialogType.PROMPT, initiatedByFrame, runJavaScriptTextInputPanelWithPrompt, defaultText) { confirmed, text ->
                completionHandler(if (confirmed) text.orEmpty() else null)
            }
        }

        override fun webView(
            webView: WKWebView,
            requestMediaCapturePermissionForOrigin: WKSecurityOrigin,
            initiatedByFrame: WKFrameInfo,
            type: WKMediaCaptureType,
            decisionHandler: (WKPermissionDecision) -> Unit,
        ) {
            val page = page ?: return decisionHandler(WKPermissionDecision.WKPermissionDecisionDeny)
            page.requestMedia(requestMediaCapturePermissionForOrigin, initiatedByFrame, type, decisionHandler)
        }

        // Motion sensors: WebKit's own per-site question, as Safari asks it.
        override fun webView(
            webView: WKWebView,
            requestDeviceOrientationAndMotionPermissionForOrigin: WKSecurityOrigin,
            initiatedByFrame: WKFrameInfo,
            decisionHandler: (WKPermissionDecision) -> Unit,
        ) = decisionHandler(if (page?.attended == true) WKPermissionDecision.WKPermissionDecisionPrompt else WKPermissionDecision.WKPermissionDecisionDeny)
    }

    private class DownloadDelegate(
        @Volatile var page: IosBrowserPage?,
    ) : NSObject(),
        WKDownloadDelegateProtocol {
        override fun download(
            download: WKDownload,
            decideDestinationUsingResponse: NSURLResponse,
            suggestedFilename: String,
            completionHandler: (NSURL?) -> Unit,
        ) {
            val page = page ?: return completionHandler(null)
            page.decideDownload(download, decideDestinationUsingResponse, suggestedFilename, completionHandler)
        }

        override fun downloadDidFinish(download: WKDownload) {
            page?.downloadFinished(download)
        }

        override fun download(
            download: WKDownload,
            didFailWithError: NSError,
            resumeData: NSData?,
        ) {
            page?.downloadFailed(download)
        }
    }

    companion object {
        private const val TAG = "IosBrowserPage"
        private const val BLANK = "about:blank"
        private const val NOSTR_SCHEME = "nostr:"

        const val BRIDGE_HANDLER = "amethystNostr"
        const val CONSOLE_HANDLER = "amethystConsole"
        const val GEOLOCATION_HANDLER = "amethystGeo"
        private const val MAX_GEOLOCATION_ID = 64

        /**
         * Asks the page whether it wants to keep the user (1) or not (0): a synthetic `beforeunload`, which
         * its handlers answer as they would a real one, counted only after the user interacted with the
         * page (sticky activation), as browsers require before they ask.
         */
        val BEFORE_UNLOAD_JS: String =
            """
            (function(){
              function arm() { try { window.__amethystUnloadGuard && window.__amethystUnloadGuard($UNLOAD_GUARD_MS); } catch (_) {} }
              try {
                if (navigator.userActivation && !navigator.userActivation.hasBeenActive) return 0;
                var e = document.createEvent('BeforeUnloadEvent');
                e.initEvent('beforeunload', false, true);
                window.dispatchEvent(e);
                var stay = e.defaultPrevented || (typeof e.returnValue === 'string' && e.returnValue !== '') || e.returnValue === false;
                if (!stay) arm();
                return stay ? 1 : 0;
              } catch (_) { return 0; }
            })();
            """.trimIndent()

        /** How long an armed guard waits for the leave's real `beforeunload` before it lets go. */
        private const val UNLOAD_GUARD_MS = 2_000

        /** Arms the guard for the leave the user just confirmed. */
        const val ARM_UNLOAD_GUARD_JS = "window.__amethystUnloadGuard&&window.__amethystUnloadGuard($UNLOAD_GUARD_MS);"

        /**
         * The top document's first `beforeunload` listener, from its start: once armed by [BEFORE_UNLOAD_JS]
         * or [ARM_UNLOAD_GUARD_JS], it stops the next real (trusted) `beforeunload` within the time given from
         * reaching the page's own listeners and `onbeforeunload`, which already answered the probe. The
         * probe's own synthetic event passes. A leave that unloads nothing (no history to go back to) lets
         * the guard expire.
         */
        val UNLOAD_GUARD_JS: String =
            """
            (function(){
              if (window.top !== window || window.__amethystUnloadGuard) return;
              var until = 0;
              Object.defineProperty(window, '__amethystUnloadGuard', { configurable: false, enumerable: false, writable: false, value: function(ms) { until = Date.now() + ms; } });
              window.addEventListener('beforeunload', function(e) {
                if (!e.isTrusted || Date.now() >= until) return;
                until = 0;
                e.stopImmediatePropagation();
              }, true);
            })();
            """.trimIndent()

        /**
         * `navigator.geolocation` in every frame, over [GEOLOCATION_HANDLER], so a site's location request goes
         * through the shared site settings instead of WebKit's own prompt. Replies come back through
         * `__amethystGeoReply`, which a frame can call only for its own requests. Installed on the prototype,
         * so every way to reach the methods lands here.
         */
        val GEOLOCATION_JS: String =
            """
            (function(){
              var hs = window.webkit && window.webkit.messageHandlers, h = hs && hs.$GEOLOCATION_HANDLER;
              if (!h || typeof Geolocation === 'undefined' || window.__amethystGeoReply) return;
              var post = h.postMessage.bind(h);
              var token = Math.random().toString(36).slice(2), seq = 0, calls = {}, watches = {}, nextWatch = 0;
              function errorOf(code, message) { return { code: code, message: message, PERMISSION_DENIED: 1, POSITION_UNAVAILABLE: 2, TIMEOUT: 3 }; }
              function positionOf(p) {
                return { coords: { latitude: p.lat, longitude: p.lon, accuracy: p.acc, altitude: null, altitudeAccuracy: null, heading: null, speed: null }, timestamp: p.ts };
              }
              Object.defineProperty(window, '__amethystGeoReply', { configurable: false, enumerable: false, writable: false, value: function(id, ok, p) {
                var c = calls[id]; if (!c) return;
                if (!c.watch) delete calls[id];
                if (c.timer) { clearTimeout(c.timer); c.timer = null; }
                try { if (ok) c.success(positionOf(p)); else if (c.error) c.error(errorOf(p.code, p.message)); } catch (e) { setTimeout(function(){ throw e; }); }
              }});
              function start(op, success, error, options) {
                if (typeof success !== 'function') throw new TypeError("Failed to execute '" + op + "' on 'Geolocation': parameter 1 is not of type 'Function'.");
                var id = token + ':' + (++seq), watch = op === 'watchPosition';
                var c = calls[id] = { success: success, error: typeof error === 'function' ? error : null, watch: watch, timer: null };
                var timeout = options && typeof options.timeout === 'number' && isFinite(options.timeout) && options.timeout >= 0 ? options.timeout : null;
                if (timeout !== null && !watch) c.timer = setTimeout(function(){
                  if (!calls[id]) return; delete calls[id]; post({ op: 'clear', id: id });
                  if (c.error) c.error(errorOf(3, 'Timeout expired'));
                }, timeout);
                var maxAge = options && typeof options.maximumAge === 'number' && isFinite(options.maximumAge) ? Math.max(0, options.maximumAge) : 0;
                post({ op: watch ? 'watch' : 'get', id: id, maxAge: maxAge });
                return id;
              }
              var proto = Geolocation.prototype;
              Object.defineProperty(proto, 'getCurrentPosition', { configurable: false, writable: false, value: function(s, e, o) { start('getCurrentPosition', s, e, o); } });
              Object.defineProperty(proto, 'watchPosition', { configurable: false, writable: false, value: function(s, e, o) { var n = ++nextWatch; watches[n] = start('watchPosition', s, e, o); return n; } });
              Object.defineProperty(proto, 'clearWatch', { configurable: false, writable: false, value: function(n) {
                var id = watches[n]; if (!id) return; delete watches[n]; delete calls[id]; post({ op: 'clear', id: id });
              } });
            })();
            """.trimIndent()

        private const val POPUP_QUEUE = 8
        private const val LINK_QUEUE = 4
        private const val MAX_POPUPS = 8
        private const val MAX_CONSOLE_CHARS = 4000
        private const val HTTP_ERROR = 400L
        private const val EXTERNAL_OPEN_SPACING_MS = 3_000L

        private const val LOADING_POLL_MS = 120L
        private const val IDLE_POLL_MS = 600L
        private const val HIDDEN_POLL_MS = 2_000L
        private const val PROGRESS_POLL_MS = 250L
        private const val TITLE_POLL_MS = 150L
        private const val TITLE_WAIT_MS = 1_500L

        private const val WEBKIT_ERROR_DOMAIN = "WebKitErrorDomain"

        // 102: frame load interrupted (a policy change, as a download is); 101: a URL WebKit can't show.
        private val WEBKIT_IGNORED = setOf(101L, 102L, 204L)
        private const val UNKNOWN_ERROR = 1L
        private const val FAILING_URL_KEY = "NSErrorFailingURLStringKey"
        private const val FAILING_URL_OBJECT_KEY = "NSErrorFailingURLKey"

        private const val CLEAR_SELECTION_JS = "try{window.getSelection&&window.getSelection().removeAllRanges();}catch(_){}"

        /** How many times [query] appears in the page's text, case-insensitively (the find pill's count). */
        fun countScript(query: String): String =
            "(function(q){var t=((document.body&&document.body.innerText)||'').toLowerCase();if(!q)return 0;var n=0,i=0;" +
                "while((i=t.indexOf(q,i))!==-1){n++;i+=q.length;if(n>9999)break;}return n;})(${JsonPrimitive(query.lowercase())})"

        /**
         * The page's console, to the chrome's console sheet: every frame's `console.*`, uncaught errors and
         * unhandled rejections (WebKit has no delegate call for them, as Android's WebChromeClient has).
         */
        val CONSOLE_HOOK_JS: String =
            """
            (function(){
              var hs = window.webkit && window.webkit.messageHandlers, h = hs && hs.$CONSOLE_HANDLER;
              if (!h || window.__amethystConsole) return; window.__amethystConsole = true;
              var post = h.postMessage.bind(h);
              function str(a){ try { if (typeof a === 'string') return a; if (a instanceof Error) return a.name + ': ' + a.message; var s = JSON.stringify(a); return s === undefined ? String(a) : s; } catch (_) { return String(a); } }
              ['log','info','warn','error','debug'].forEach(function(level){
                var original = console[level];
                console[level] = function(){
                  try { post({ level: level, message: Array.prototype.map.call(arguments, str).join(' ').slice(0, 4000) }); } catch (_) {}
                  return original.apply(console, arguments);
                };
              });
              window.addEventListener('error', function(e){
                if (!(e instanceof ErrorEvent)) return;
                try { post({ level: 'error', message: String(e.message || 'Error').slice(0, 4000), source: String(e.filename || ''), line: e.lineno | 0 }); } catch (_) {}
              });
              window.addEventListener('unhandledrejection', function(e){
                try { post({ level: 'error', message: ('Uncaught (in promise) ' + str(e.reason)).slice(0, 4000) }); } catch (_) {}
              });
            })();
            """.trimIndent()

        /**
         * NIP-07 for the page itself (never a frame in it): the shared shim over its direct-bridge transport,
         * whose `postMessage` goes to [BRIDGE_HANDLER] and whose replies come back through `onmessage`.
         */
        fun startScript(shimJs: String): String =
            "(function(){if(window.top!==window)return;var hs=window.webkit&&window.webkit.messageHandlers,h=hs&&hs.$BRIDGE_HANDLER;if(!h)return;" +
                "var post=h.postMessage.bind(h);window.__nappletDirectBridge=true;window.__nappletNip07=true;" +
                "Object.defineProperty(window,'__nappletBridge',{value:{onmessage:null,postMessage:function(s){post(String(s));}},configurable:false,writable:false});})();\n" +
                "if (window.top === window && window.__nappletBridge) {\n$shimJs\n}\n"

        /** A frame's security origin as a page's `location.origin` writes it; an opaque one is `null`. */
        fun originOf(origin: WKSecurityOrigin): String {
            val scheme = origin.protocol
            val host = origin.host
            if (scheme.isEmpty() || host.isEmpty()) return "null"
            val shown = if (host.contains(':') && !host.startsWith('[')) "[$host]" else host
            val port = origin.port
            return if (port > 0) "$scheme://$shown:$port" else "$scheme://$shown"
        }

        /** [color] as an opaque `0xFFRRGGBB`, or null for one more than half transparent (as Android's window reads it). */
        fun argbOf(color: UIColor): Int? =
            memScoped {
                val r = alloc<DoubleVar>()
                val g = alloc<DoubleVar>()
                val b = alloc<DoubleVar>()
                val a = alloc<DoubleVar>()
                if (!color.getRed(r.ptr, g.ptr, b.ptr, a.ptr) || a.value < 0.5) return@memScoped null

                fun channel(v: Double) = (v.coerceIn(0.0, 1.0) * 255 + 0.5).toInt()
                (0xFF shl 24) or (channel(r.value) shl 16) or (channel(g.value) shl 8) or channel(b.value)
            }

        /** What Safari puts after WebKit's own tokens in its user agent, for this iOS version. */
        fun safariApplicationName(): String {
            val version =
                UIDevice.currentDevice.systemVersion
                    .split('.')
                    .take(2)
                    .joinToString(".")
            return "Version/$version Mobile/15E148 Safari/604.1"
        }
    }
}
