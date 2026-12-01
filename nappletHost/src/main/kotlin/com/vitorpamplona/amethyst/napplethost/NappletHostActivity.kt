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
package com.vitorpamplona.amethyst.napplethost

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Intent
import android.content.ServiceConnection
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.content.ContextCompat
import com.vitorpamplona.amethyst.commons.browser.BrowserChrome
import com.vitorpamplona.amethyst.commons.browser.BrowserSitePermission
import com.vitorpamplona.amethyst.commons.browser.ui.pill.BrowserPillEvent
import com.vitorpamplona.amethyst.commons.browser.ui.pill.BrowserPillUi
import com.vitorpamplona.amethyst.commons.browser.ui.pill.ConsoleLine
import com.vitorpamplona.amethyst.commons.napplet.HostProfile
import com.vitorpamplona.amethyst.commons.napplet.NappletDownloadProgress
import com.vitorpamplona.amethyst.commons.napplet.protocol.NappletProtocolJson
import com.vitorpamplona.amethyst.commons.napplet.session.NappletFailure
import com.vitorpamplona.amethyst.commons.napplet.session.NappletSessionState
import com.vitorpamplona.amethyst.commons.util.booleanOrNull
import com.vitorpamplona.amethyst.commons.util.stringOrNull
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import com.vitorpamplona.amethyst.commons.R as CommonsR

/**
 * Hosts a napplet/nsite WebView full screen in the isolated `:napplet` process — a process that holds
 * **no** account state, signer, or keys. The launch itself (route, verified files, guards, bridge, held
 * requests) is the shared session core's, run by a [NappletSandboxSession] whose trusted half is the
 * main-process broker; this activity is the screen around it: the loading and failure screens, the trusted
 * pull-down chrome, back, keys, the file picker and the foreground lease that keeps the main process's
 * network up while it is in front.
 */
class NappletHostActivity : ComponentActivity() {
    private var session: NappletSandboxSession? = null

    // ---- HTML file input (`<input type="file">`) ----
    // The applet picks the file through the system picker, so the user names exactly which file crosses
    // into the sandbox — the same user-mediated grant a browser gives a web page. Nothing extra is
    // brokered: the applet gets the bytes of the one file that was chosen and no path around it.
    // Registered as a field so it exists before onCreate returns (registerForActivityResult's contract).
    private val pendingFileChooser = PendingFileChooser()

    private val fileChooserLauncher = WebFileChooserLauncher(this) { uris -> pendingFileChooser.deliver(uris) }

    private var config: NappletSandboxLaunch? = null

    private val profile: HostProfile get() = config?.profile ?: HostProfile.NAPPLET
    private val proxyPort: Int get() = config?.proxyPort ?: -1
    private val launchToken: String get() = config?.launchToken.orEmpty()
    private val themeType: String get() = config?.themeType ?: "SYSTEM"
    private val capabilityLabels: List<String> get() = config?.capabilityLabels.orEmpty()
    private val title: String get() = config?.launch?.title.orEmpty()

    // Per-site network choice: route this site's traffic through Tor (default) or over the open web.
    // Toggled from the top-bar onion, which relaunches the screen with the new choice.
    private var useTor: Boolean = true

    /** Whether the process route is Tor right now, whatever this nSite asked for. */
    private var routedOverTor = false

    // Messenger to the main-process broker, bound lazily; requests queue until connected.
    private var brokerMessenger: Messenger? = null
    private val pendingRequests = mutableListOf<Message>()

    // Keyboard/command actions the applet bound via keys.registerAction; matched in dispatchKeyEvent.
    private val keyActions = NappletKeyActions()

    // Swaps between the loading screen, the applet WebView, and the "unavailable" screen.
    private val contentFrame by lazy { FrameLayout(this) }
    private val uiScope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    // The loading splash (monogram + spinner). Kept on top of the mounted WebView and removed only on
    // first paint, so there's never a blank/dark gap between the index probe and the shell's first frame.
    private var loadingView: View? = null

    // The splash's spinner, and the bar and sizes that take its place while a webxdc archive downloads.
    private var loadingSpinner: View? = null
    private var downloadBar: ProgressBar? = null
    private var downloadLabel: TextView? = null

    // The trusted pull-down pill, find and the developer console — the shared Compose chrome.
    private var chrome: BrowserChromeHost? = null

    // Back goes "page back" inside the applet's WebView history first; only when it can't go back
    // further does this disable itself and let the system back exit the sandbox to Amethyst.
    private val backCallback =
        object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() {
                // The chrome first (open pill, find), then the applet's own history.
                if (chrome?.handleBack() == true) return
                val wv = liveWebView()
                if (wv != null && wv.canGoBack()) {
                    wv.goBack()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        }

    /** Keep the in-WebView back gesture enabled exactly while the applet has history to pop. */
    private fun syncBackState() {
        backCallback.isEnabled = liveWebView()?.canGoBack() == true || chrome?.wantsBack == true
    }

    // True between onResume and onPause. Sent to the broker (foreground hold) on connect too, in case
    // the broker binds after this surface is already resumed (bindService is async).
    private var resumed = false

    // Renews the broker's foreground lease while resumed. If this process dies, the heartbeat stops and
    // the broker reaps the stale lease, so a crash can't pin the main process's network up forever.
    private var foregroundHeartbeat: Job? = null

    private val brokerConnection =
        object : ServiceConnection {
            override fun onServiceConnected(
                name: ComponentName?,
                service: IBinder?,
            ) {
                brokerMessenger = Messenger(service)
                pendingRequests.forEach { sendToBroker(it) }
                pendingRequests.clear()
                // If we're already foreground by the time the broker binds, report it now so the
                // main-process resource hold is acquired for this session.
                if (resumed) setBrokerForeground(true)
                session?.onBrokerConnected()
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                brokerMessenger = null
            }
        }

    /**
     * This activity is `singleTask`, so opening a napplet while another is still in the background
     * arrives here instead of starting a new one. The same napplet comes back as it was; a different
     * one rebuilds the screen around the new intent, since everything here is set up in onCreate.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val current = config
        val next = NappletSandboxLaunch.from(intent.extras)
        if (current != null && next != null && current.isSameLaunch(next)) return
        setIntent(intent)
        recreate()
    }

    // The chrome sees touches first, so a swipe down on its handle opens it over the page.
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean = chrome?.dispatchTouchEvent(ev) { super.dispatchTouchEvent(it) } ?: super.dispatchTouchEvent(ev)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SandboxComposeResources.ensure(this)

        val config = NappletSandboxLaunch.from(intent.extras)
        if (config == null) {
            Toast.makeText(this, getString(R.string.napplet_invalid), Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        this.config = config
        useTor = config.useTor

        if (!WebViewNappletEngine.isSupported()) {
            Toast.makeText(this, getString(R.string.napplet_webview_too_old), Toast.LENGTH_LONG).show()
            finish()
            return
        }

        // Create + warm the WebView NOW so its (slow, first-in-process) Chromium init runs on the main
        // thread concurrently with the index probe the core runs on a worker, instead of serially after
        // it. Binding the broker early overlaps too. The WebView is attached when the shell loads. Built
        // from a context forced to the app theme so its content follows DARK/LIGHT regardless of the
        // device theme (WebView reads the context's theme, not the window's — see nightThemedContext).
        val session =
            NappletSandboxSession(
                context = this,
                config = config,
                themedContext = nightThemedContext(this, themeType),
                client = HostClient(),
                chrome = HostChromeClient(),
                toBroker = ::toBroker,
                toBoundBroker = { brokerMessenger?.let { broker -> runCatching { broker.send(it) } } },
                host = SessionHost(),
            )
        this.session = session
        session.webView.setFindListener { active, total, _ -> chrome?.setFindResult(active, total) }
        // Theme the WebView's pre-paint background to the app's so it doesn't flash white when the shell
        // mounts. This activity has a themed context, so it resolves the color locally (no IPC needed).
        session.webView.setBackgroundColor(resolveThemeColor(android.R.attr.colorBackground))

        // Bind the main-process broker by explicit class name (same APK) rather than a compile-time
        // class reference, so this sandbox module needs no dependency on :amethyst.
        bindService(Intent().setClassName(this, NappletHostContract.BROKER_SERVICE_CLASS), brokerConnection, BIND_AUTO_CREATE)

        // Route the back gesture into the WebView's history first (see backCallback).
        onBackPressedDispatcher.addCallback(this, backCallback)

        // The applet titles itself, so instead of a full-width bar we hang a trusted top pull-down sheet
        // (the anti-phishing shield the applet can't draw over) over the content frame, which shows a
        // loading screen → the applet's WebView, or an "unavailable" screen.
        val root =
            FrameLayout(this).apply {
                addView(contentFrame, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            }
        chrome = buildChrome().also { it.attach(root) }
        setContentView(root)
        // Activities are edge-to-edge by default on recent Android; pad by the system bar, display-cutout
        // and IME insets so neither the chrome nor the applet draws under the system bars or the soft
        // keyboard (adjustResize no longer resizes an edge-to-edge window). See applyFullScreenHostInsets.
        root.applyFullScreenHostInsets()

        loadingView = buildLoadingView().also { contentFrame.addView(it) }
        session.start()
    }

    /** What the session's screen shows, from the shared core's state. */
    private inner class SessionHost : NappletSandboxSession.Host {
        override fun onLoadShell(webView: WebView) {
            (webView.parent as? ViewGroup)?.removeView(webView)
            // Mount the WebView UNDER the loading splash (index 0) instead of replacing it: the shell + applet
            // bundle still take time to paint (seconds over Tor), and the WebView shows only its dark
            // colorBackground until then. The splash stays until the first frame paints (onPageCommitVisible),
            // so the user never sees a blank/black screen with no sign that anything is loading.
            contentFrame.addView(webView, 0, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        }

        override fun onState(state: NappletSessionState) {
            if (state !is NappletSessionState.Failed || isDestroyed) return
            when (state.reason) {
                // Fail closed: Tor is on but isn't running (or its route can't be applied), so nothing may go out.
                NappletFailure.ROUTE_BLOCKED -> {
                    Toast.makeText(this@NappletHostActivity, R.string.napplet_route_blocked, Toast.LENGTH_LONG).show()
                    finish()
                }
                // A napplet or webxdc app (or a site on Tor) must lose WebRTC in every frame; a WebView that can't
                // do that would hand it a network around the proxy, so it doesn't run here at all.
                NappletFailure.ENGINE -> {
                    Toast.makeText(this@NappletHostActivity, getString(R.string.napplet_webview_too_old), Toast.LENGTH_LONG).show()
                    finish()
                }
                // No server returned the files, or the renderer died: a clear screen with a retry, never a blank page.
                NappletFailure.UNREACHABLE, NappletFailure.RENDERER_GONE -> {
                    chrome?.closeFind()
                    contentFrame.removeAllViews()
                    loadingView = null
                    contentFrame.addView(buildErrorView { recreate() })
                    syncBackState()
                }
            }
        }

        override fun onDownload(progress: NappletDownloadProgress?) = showDownload(progress)

        override fun onPageMessage(
            type: String?,
            envelope: JsonObject,
            raw: String,
        ): Boolean {
            // Unbind a keyboard action as soon as the applet drops it (the broker's Done reply carries no
            // actionId, so the binding is removed here from the envelope itself).
            if (type == "keys.unregisterAction") {
                envelope.stringOrNull("actionId")?.takeIf { it.isNotEmpty() }?.let { keyActions.unregister(it) }
            }
            return false
        }

        override fun onReply(result: JsonObject) {
            // The broker authorized a keyboard action: bind the honored key combo so dispatchKeyEvent
            // can fire it. Only ok'd registrations bind (a denied KEYS request never reaches here).
            if (result.stringOrNull("type") == "keys.registerAction.result" && result.booleanOrNull("ok") == true) {
                val actionId = result.stringOrNull("actionId").orEmpty()
                if (actionId.isNotEmpty()) keyActions.register(actionId, result.stringOrNull("binding")?.ifEmpty { null })
            }
            notifyIfSensitive(result)
        }

        override fun onAccountSwitched(
            launchToken: String,
            webViewProfile: String?,
        ) {
            if (isDestroyed) return
            intent.putExtra(NappletHostContract.EXTRA_LAUNCH_TOKEN, launchToken)
            intent.putExtra(NappletHostContract.EXTRA_WEBVIEW_PROFILE, webViewProfile)
            intent.putExtra(NappletHostContract.EXTRA_USE_TOR, useTor)
            recreate()
        }

        override fun onRoute(usesTor: Boolean) {
            routedOverTor = usesTor
            chrome?.let { c -> c.ui = c.ui.copy(chrome = c.ui.chrome.copy(torForced = !useTor && usesTor)) }
        }
    }

    private val backgroundPauseHandler = Handler(Looper.getMainLooper())

    // webView.onPause() pauses THIS WebView (animations, media, geolocation). Do NOT call pauseTimers(): it's
    // process-global and freezes EVERY WebView in `:napplet`, including the embedded browser/napplet surfaces,
    // which never resume.
    private val backgroundPause =
        Runnable {
            if (!isDestroyed) liveWebView()?.onPause()
        }

    override fun onResume() {
        super.onResume()
        liveWebView()?.onResume()
        // Launching this :napplet-process surface backgrounded the main process; tell the broker to
        // hold the main process resumed (Tor/relays/AUTH) while this napplet/nSite is in front, and
        // keep renewing that lease so a crash here can't pin the network up forever.
        resumed = true
        // Back in front: the requests held while it wasn't go to the broker now.
        session?.setAttended(true)
        startForegroundHeartbeat()
    }

    override fun onStart() {
        super.onStart()
        // Back within the grace: the page was never paused.
        backgroundPauseHandler.removeCallbacks(backgroundPause)
    }

    override fun onStop() {
        // Out of sight: pause the page after the same grace the rest of the app gets
        // (NappletHostContract.BACKGROUND_PAUSE_MS), so a quick trip to another app doesn't interrupt it.
        // Anything that acts for the user is already held (see [resumed]).
        backgroundPauseHandler.postDelayed(backgroundPause, NappletHostContract.BACKGROUND_PAUSE_MS)
        super.onStop()
    }

    override fun onPause() {
        // Foreground-only for requests: while not resumed, the applet's requests that act for the user
        // (sign/publish/pay…) are held until the user is back, so their consent prompt can't surface over
        // (and be confused with) Amethyst's own UI and an "allow always" napplet can't act unwatched. The page
        // itself keeps running until onStop's grace runs out.
        resumed = false
        session?.setAttended(false)
        stopForegroundHeartbeat()
        setBrokerForeground(false)
        super.onPause()
    }

    /** Reports foreground=true immediately and then re-reports on a heartbeat to renew the broker lease. */
    private fun startForegroundHeartbeat() {
        foregroundHeartbeat?.cancel()
        foregroundHeartbeat =
            uiScope.launch {
                while (true) {
                    setBrokerForeground(true)
                    delay(FOREGROUND_HEARTBEAT_MS)
                }
            }
    }

    private fun stopForegroundHeartbeat() {
        foregroundHeartbeat?.cancel()
        foregroundHeartbeat = null
    }

    /** Reports this surface's foreground state to the broker so it can hold the main process resumed. */
    private fun setBrokerForeground(foreground: Boolean) {
        val msg =
            Message.obtain(null, NappletIpc.MSG_SET_FOREGROUND).apply {
                data =
                    Bundle().apply {
                        putString(NappletIpc.KEY_LAUNCH_TOKEN, launchToken)
                        putBoolean(NappletIpc.KEY_FOREGROUND, foreground)
                    }
            }
        // Before the broker binds, the surface isn't really up yet; the matching onPause(false) is a
        // no-op on the broker's empty map, so dropping a pre-bind report is harmless — the heartbeat
        // re-reports once connected (and onServiceConnected seeds it too).
        if (brokerMessenger != null) sendToBroker(msg)
    }

    override fun onDestroy() {
        backgroundPauseHandler.removeCallbacks(backgroundPause)
        uiScope.cancel()
        // Drops the broker's references to the session's reply Messenger (and this surface's foreground
        // lease) BEFORE unbinding, then the route, the files and the WebView.
        session?.let { closing -> pendingRequests.removeAll { it.replyTo == closing.replyMessenger } }
        session?.close()
        session = null
        // unbind is in runCatching: a launch refused before binding never bound the broker.
        runCatching { unbindService(brokerConnection) }
        keyActions.clear()
        // A picker still up when the applet is torn down would otherwise leave its callback unanswered.
        pendingFileChooser.cancel()
        fileChooserLauncher.teardown()
        super.onDestroy()
    }

    /**
     * Intercepts hardware-key combos the applet bound via `keys.registerAction` and turns them into a
     * `keys.action` push — the applet never sees raw key events, only its own named action. Unmatched
     * keys fall through to the WebView (so the applet's own text inputs still work normally).
     *
     * RestrictedApi is a false positive: `Activity.dispatchKeyEvent` is a public framework
     * hook; lint flags it only because androidx.core's intermediate override carries a
     * library-group `@RestrictTo`. Unmatched keys still reach `super`, so androidx's
     * KeyEventDispatcher routing is preserved.
     */
    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val actionId = keyActions.actionFor(event)
        if (actionId != null) {
            session?.postToShell(NappletProtocolJson.encodeKeysAction(actionId))
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    /** The screen around the page: loading, history, failed loads and the console. */
    private inner class HostClient : NappletWebViewClient() {
        // The applet's in-page / in-iframe navigations (links + history.pushState) change the
        // WebView's back/forward list; keep the back gesture enabled exactly while it can pop.
        override fun doUpdateVisitedHistory(
            view: WebView,
            url: String,
            isReload: Boolean,
        ) {
            syncBackState()
        }

        override fun onPageFinished(
            view: WebView,
            url: String,
        ) {
            syncBackState()
        }

        // The shell has painted its first frame — drop the loading splash so the running app shows
        // through. Null-safe so a later in-app navigation/reload (splash already gone) is a no-op.
        override fun onPageCommitVisible(
            view: WebView,
            url: String,
        ) {
            loadingView?.let { contentFrame.removeView(it) }
            loadingView = null
        }

        // Surface failed resource fetches (a missing blob, a verify miss, an off-origin request the
        // default-deny CSP blocked) in the console so an nsite/napplet developer can see what broke.
        override fun onReceivedError(
            view: WebView,
            request: WebResourceRequest,
            error: WebResourceError,
        ) {
            logConsoleError(request, getString(R.string.napplet_console_load_error, error.errorCode, error.description?.toString().orEmpty()))
        }

        override fun onReceivedHttpError(
            view: WebView,
            request: WebResourceRequest,
            errorResponse: WebResourceResponse,
        ) {
            logConsoleError(request, getString(R.string.napplet_console_http_error, errorResponse.statusCode, errorResponse.reasonPhrase.orEmpty()))
        }

        override fun onBeforeRendererGone(view: WebView) {
            chrome?.closeFind()
        }
    }

    /** Feeds load progress to the pill, opens the file picker, and forwards `console.*` output to the panel. */
    private inner class HostChromeClient : NappletWebChromeClient() {
        /**
         * Without this override WebView's base implementation returns false and shows no picker at all, so
         * every `<input type="file">` in an applet or nSite is a dead tap. Always returns true: the
         * callback is ours, and [showFileChooser] answers it on every path.
         */
        override fun onShowFileChooser(
            webView: WebView,
            filePathCallback: ValueCallback<Array<Uri>>,
            fileChooserParams: FileChooserParams,
        ): Boolean = showFileChooser(filePathCallback, fileChooserParams)

        override fun onProgressChanged(
            view: WebView,
            newProgress: Int,
        ) {
            updateLoadProgress(newProgress)
        }

        override fun onConsole(consoleMessage: ConsoleMessage): Boolean {
            val host = chrome ?: return false
            host.appendConsole(
                ConsoleLine(BrowserChromeHost.levelOf(consoleMessage.messageLevel()), consoleMessage.message(), consoleMessage.sourceId(), consoleMessage.lineNumber()),
            )
            return true
        }
    }

    /**
     * Opens the system picker for the applet's file input and routes the pick back to it. Returns true
     * unconditionally: the callback is ours from here on, and it is answered on every path — a real pick,
     * a cancel, or a device with no app that can return a file.
     */
    private fun showFileChooser(
        filePathCallback: ValueCallback<Array<Uri>>,
        params: WebChromeClient.FileChooserParams,
    ): Boolean {
        pendingFileChooser.start(filePathCallback)
        fileChooserLauncher.launch(
            acceptTypes = params.acceptTypes?.toList().orEmpty(),
            allowMultiple = NappletFileChooser.allowsMultiple(params.mode),
            captureEnabled = params.isCaptureEnabled,
            pageTitle = params.title,
        )
        return true
    }

    /**
     * Feeds the page's load progress to the pill, which draws it under the grabber (and as a ring around
     * Stop when open); cleared at 100%.
     */
    private fun updateLoadProgress(progress: Int) {
        if (progress >= 100) {
            chrome?.let { it.ui = it.ui.copy(loadProgress = null, chrome = it.ui.chrome.copy(isLoading = false)) }
        } else {
            chrome?.let { it.ui = it.ui.copy(loadProgress = progress / 100f, chrome = it.ui.chrome.copy(isLoading = true)) }
        }
    }

    /** Appends a single ERROR line to the console panel and refreshes the chrome's unread count. */
    private fun logConsoleError(
        request: WebResourceRequest,
        message: String,
    ) {
        chrome?.appendConsole(ConsoleLine(ConsoleLine.Level.ERROR, message, request.url?.toString().orEmpty(), 0))
    }

    private fun toBroker(msg: Message) {
        if (brokerMessenger == null) pendingRequests.add(msg) else sendToBroker(msg)
    }

    private fun sendToBroker(msg: Message) {
        try {
            brokerMessenger?.send(msg)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to deliver request to broker", e)
        }
    }

    // ---- loading / unavailable screens ----

    /** A monogram tile (first letter of the title on a colored rounded square), matching the card. */
    private fun monogram(sizeDp: Int): TextView =
        TextView(this).apply {
            text = barTitle().trim().take(1).uppercase()
            setTextColor(resolveThemeColor(android.R.attr.textColorPrimaryInverse))
            textSize = (sizeDp / 2.4f)
            gravity = Gravity.CENTER
            val bg =
                android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = dp(18).toFloat()
                    setColor(resolveThemeColor(android.R.attr.colorPrimary))
                }
            background = bg
            layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
        }

    private fun centeredColumn(): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(32), dp(32), dp(32), dp(32))
            // Opaque so the splash/error screen fully covers the WebView it now overlays (mounted beneath
            // it until first paint) instead of letting the dark, not-yet-painted page show through.
            setBackgroundColor(resolveThemeColor(android.R.attr.colorBackground))
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        }

    private fun buildLoadingView(): View =
        centeredColumn().apply {
            addView(monogram(72))
            addView(spacer(dp(20)))
            addView(
                TextView(this@NappletHostActivity).apply {
                    text = barTitle()
                    setTextColor(resolveThemeColor(android.R.attr.textColorPrimary))
                    textSize = 20f
                    gravity = Gravity.CENTER
                },
            )
            addView(spacer(dp(20)))
            addView(ProgressBar(this@NappletHostActivity).also { loadingSpinner = it })
            addView(
                ProgressBar(this@NappletHostActivity, null, android.R.attr.progressBarStyleHorizontal)
                    .apply {
                        max = DOWNLOAD_BAR_MAX
                        visibility = View.GONE
                        layoutParams = LinearLayout.LayoutParams(dp(240), LinearLayout.LayoutParams.WRAP_CONTENT)
                    }.also { downloadBar = it },
            )
            addView(
                TextView(this@NappletHostActivity)
                    .apply {
                        setTextColor(resolveThemeColor(android.R.attr.textColorSecondary))
                        textSize = 13f
                        gravity = Gravity.CENTER
                        visibility = View.GONE
                        setPadding(0, dp(8), 0, 0)
                    }.also { downloadLabel = it },
            )
        }

    /** The bar and its sizes while a download runs; the spinner before and after it. */
    private fun showDownload(download: NappletDownloadProgress?) {
        val bar = downloadBar ?: return
        val fraction = download?.fraction
        loadingSpinner?.visibility = if (download == null) View.VISIBLE else View.GONE
        bar.visibility = if (download == null) View.GONE else View.VISIBLE
        // No size from the server: the bar still moves, and the label counts the bytes.
        bar.isIndeterminate = download != null && fraction == null
        if (fraction != null) bar.progress = (fraction * DOWNLOAD_BAR_MAX).toInt()
        downloadLabel?.let {
            it.visibility = if (download == null) View.GONE else View.VISIBLE
            it.text = download?.label()
        }
    }

    private fun buildErrorView(onRetry: () -> Unit): View =
        centeredColumn().apply {
            addView(
                TextView(this@NappletHostActivity).apply {
                    text = "⚠"
                    textSize = 44f
                    gravity = Gravity.CENTER
                },
            )
            addView(spacer(dp(12)))
            addView(
                TextView(this@NappletHostActivity).apply {
                    text = getString(R.string.napplet_unavailable_title, barTitle())
                    setTextColor(resolveThemeColor(android.R.attr.textColorPrimary))
                    textSize = 18f
                    gravity = Gravity.CENTER
                },
            )
            addView(spacer(dp(8)))
            addView(
                TextView(this@NappletHostActivity).apply {
                    text = getString(R.string.napplet_unavailable_subtitle)
                    setTextColor(resolveThemeColor(android.R.attr.textColorSecondary))
                    textSize = 14f
                    gravity = Gravity.CENTER
                },
            )
            addView(spacer(dp(20)))
            addView(
                Button(this@NappletHostActivity).apply {
                    text = getString(R.string.napplet_unavailable_retry)
                    setOnClickListener { onRetry() }
                },
            )
        }

    private fun spacer(heightPx: Int): View = View(this).apply { layoutParams = LinearLayout.LayoutParams(1, heightPx) }

    // ---- trusted sandbox chrome ----

    private fun barTitle(): String = title.ifBlank { getString(CommonsR.string.napplet_untitled) }

    /**
     * The trusted pull-down pill: a small grabber at the top edge (out of the corner where the app shows its
     * own avatar) that expands to the sandbox **shield**, the nSite network/Tor row (website mode only, taps
     * through to a relaunch), reload, find, text size and "what it can access". The applet can't draw over
     * it. The same Compose components as the embedded tabs and the web browser.
     */
    private fun buildChrome(): BrowserChromeHost =
        BrowserChromeHost(
            activity = this,
            dark = isDarkTheme(),
            initial =
                BrowserPillUi(
                    title = barTitle(),
                    chrome =
                        BrowserChrome.State(
                            surface = if (profile == HostProfile.WEBSITE) BrowserChrome.Surface.NSITE else BrowserChrome.Surface.NAPPLET,
                            presentation = BrowserChrome.Presentation.FULL_SCREEN,
                            url = "",
                            startUrl = "",
                            // Website-mode nSites can re-route over Tor; switching rebuilds the session, so the
                            // row taps through to a full relaunch rather than toggling inline.
                            torOn = if (profile.exposesNetwork && proxyPort > 0) useTor else null,
                            torForced = !useTor && routedOverTor,
                            canFavorite = false,
                            hasAccessInfo = true,
                            hasAccountSwitch = config?.hasAccountSwitch == true && profile != HostProfile.WEBXDC && profile != HostProfile.PAPER,
                        ),
                ),
            listener = chromeListener,
        )

    private fun isDarkTheme(): Boolean =
        when (themeType) {
            "DARK" -> true
            "LIGHT" -> false
            else -> (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        }

    private fun liveWebView(): WebView? = session?.engine?.takeIf { !it.isGone }?.webView

    private val chromeListener =
        object : BrowserChromeHost.Listener {
            override fun onPillEvent(event: BrowserPillEvent) {
                when (event) {
                    is BrowserPillEvent.Action ->
                        when (event.action) {
                            BrowserChrome.Action.RELOAD -> liveWebView()?.reload()
                            BrowserChrome.Action.STOP -> liveWebView()?.stopLoading()
                            BrowserChrome.Action.TOR -> setNetworkMode(!useTor)
                            BrowserChrome.Action.ACCESS_INFO -> showAccessDialog()
                            BrowserChrome.Action.SWITCH_ACCOUNT -> requestAccountSwitch()
                            BrowserChrome.Action.SITE_SETTINGS -> openPermissions()
                            else -> Unit
                        }
                    is BrowserPillEvent.TextZoom -> {
                        liveWebView()?.let { BrowserWebTools.setTextZoom(it, event.percent) }
                        chrome?.let { it.ui = it.ui.copy(textZoom = event.percent) }
                    }
                    BrowserPillEvent.PageInfo -> showAccessDialog()
                    BrowserPillEvent.Close -> finish()
                    else -> Unit
                }
            }

            override fun onFind(query: String) {
                val wv = liveWebView() ?: return
                if (query.isEmpty()) wv.clearMatches() else wv.findAllAsync(query)
            }

            override fun onFindNext(forward: Boolean) {
                liveWebView()?.findNext(forward)
            }

            override fun onFindClosed() {
                liveWebView()?.clearMatches()
            }

            override fun onPermissionChange(
                permission: BrowserSitePermission,
                decision: BrowserSitePermission.Decision,
            ) = Unit

            override fun onClearSiteData() = Unit

            override fun onPanelsChanged() = syncBackState()
        }

    /** Asks the main-process broker to show the account picker and reload this app if the user switches. */
    private fun requestAccountSwitch() {
        val replyTo = session?.replyMessenger ?: return
        val msg =
            Message.obtain(null, NappletIpc.MSG_SWITCH_ACCOUNT).apply {
                this.replyTo = replyTo
                data = Bundle().apply { putString(NappletIpc.KEY_LAUNCH_TOKEN, launchToken) }
            }
        if (brokerMessenger != null) sendToBroker(msg)
    }

    /**
     * Ask the broker to open this napplet's editable permission screen. The sandbox can't state its own
     * coordinate, so we send only the launch token; the broker resolves it to the trusted coordinate and
     * launches the main activity at the Connected Apps detail.
     */
    private fun openPermissions() {
        val msg =
            Message.obtain(null, NappletIpc.MSG_OPEN_PERMISSIONS).apply {
                data = Bundle().apply { putString(NappletIpc.KEY_LAUNCH_TOKEN, launchToken) }
            }
        if (brokerMessenger != null) sendToBroker(msg)
    }

    /** Persists the new routing choice in the main process, then relaunches this screen to apply it. */
    private fun setNetworkMode(newUseTor: Boolean) {
        val msg =
            Message.obtain(null, NappletIpc.MSG_SET_NETWORK_MODE).apply {
                data =
                    Bundle().apply {
                        putString(NappletIpc.KEY_LAUNCH_TOKEN, launchToken)
                        putBoolean(NappletIpc.KEY_NETWORK_USE_TOR, newUseTor)
                    }
            }
        sendToBroker(msg)
        useTor = newUseTor
        intent.putExtra(NappletHostContract.EXTRA_USE_TOR, newUseTor)
        recreate()
    }

    /** Lists, in plain language, exactly which capabilities this napplet was launched with. */
    private fun showAccessDialog() {
        chrome?.showAccessInfo(
            BrowserChromeHost.AccessInfo(
                title = barTitle(),
                isWebsite = profile == HostProfile.WEBSITE,
                capabilities = capabilityLabels,
                torOn = if (profile.exposesNetwork && proxyPort > 0) useTor else null,
                onManagePermissions = if (brokerMessenger != null) ::openPermissions else null,
            ),
        )
    }

    /**
     * Surfaces an "allow always" capability acting on the user's behalf, so a granted RELAY/UPLOAD/VALUE
     * op can never run completely silently. Read-only ops (identity/storage/resource) don't toast.
     */
    private fun notifyIfSensitive(result: JsonObject) {
        if (result.booleanOrNull("ok") != true) return
        val message =
            when (result.stringOrNull("type")) {
                "relay.publish.result", "relay.publishEncrypted.result" -> getString(R.string.napplet_action_published, barTitle())
                "upload.upload.result" -> getString(R.string.napplet_action_uploaded, barTitle())
                "value.payInvoice.result" -> getString(R.string.napplet_action_paid, barTitle())
                else -> return
            }
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun resolveThemeColor(attr: Int): Int {
        val tv = TypedValue()
        theme.resolveAttribute(attr, tv, true)
        return if (tv.resourceId != 0) ContextCompat.getColor(this, tv.resourceId) else tv.data
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val TAG = "NappletHostActivity"

        // The bar's resolution: a step per 0.1%.
        private const val DOWNLOAD_BAR_MAX = 1000

        /**
         * How often a resumed host renews its foreground lease with the broker. Comfortably shorter than
         * the broker's lease TTL so a couple of dropped/delayed beats don't expire a still-foreground
         * surface, while a dead process (heartbeat stopped) is reaped within the TTL.
         */
        const val FOREGROUND_HEARTBEAT_MS = 30_000L
    }
}
