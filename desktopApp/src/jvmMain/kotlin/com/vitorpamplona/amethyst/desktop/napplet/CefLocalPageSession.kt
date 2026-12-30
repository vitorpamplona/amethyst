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
package com.vitorpamplona.amethyst.desktop.napplet

import com.vitorpamplona.amethyst.commons.browser.BrowserNavigation
import com.vitorpamplona.amethyst.desktop.app.DesktopBrowser
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.cef.CefClient
import org.cef.browser.CefBrowser
import org.cef.browser.CefFrame
import org.cef.browser.OffscreenCefBrowser
import org.cef.handler.CefLifeSpanHandlerAdapter
import org.cef.handler.CefLoadHandlerAdapter
import org.cef.handler.CefRequestHandlerAdapter
import org.cef.handler.CefResourceRequestHandler
import org.cef.handler.CefResourceRequestHandlerAdapter
import org.cef.misc.BoolRef
import org.cef.network.CefRequest
import java.io.File
import java.net.URI
import java.net.URISyntaxException
import javax.swing.SwingUtilities

/**
 * A page a coding agent wrote on this computer (an HTML prototype, an SVG chart), drawn in
 * Chromium for the preview panel beside its chat. Unlike a [CefBrowserSession] it is no web
 * page: it gets no `window.nostr` and no message router, so it can't reach the account, and
 * it keeps to the folder it came from:
 *
 * - Its document and its frames load `file:` only from under [root] (the session's folder), and
 *   so do its images, styles and scripts. A link to a web page opens in the system browser, on a
 *   click; one to anything else is refused.
 * - What it fetches from the web (a font, a CDN script) goes the way the in-app browser's pages do
 *   ([DesktopNappletRoutes]): through Tor when Tor is on, and nowhere while Tor is on and not running.
 * - Its storage is the local pages' own in-memory jar ([DesktopCefEngine.localPageContext]).
 */
class CefLocalPageSession(
    val file: File,
    val root: File,
    private val runtime: DesktopNappletRuntime,
    private val useTor: Boolean,
) {
    sealed interface State {
        data object Loading : State

        data object Showing : State

        /** Chromium did not download or start. */
        data object Failed : State
    }

    private val mutableState = MutableStateFlow<State>(State.Loading)
    val state: StateFlow<State> = mutableState.asStateFlow()

    /** The page's frames and input: the panel draws it. */
    val view = OffscreenNappletView()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val rootPath = root.canonicalPath
    private var client: CefClient? = null
    private var browser: CefBrowser? = null
    private var created = false
    private var pendingTeardown: (() -> Unit)? = null
    private val lifecycle = Any()

    @Volatile
    private var closed = false

    fun start() {
        scope.launch {
            try {
                // Not waited for: the file shows at once, and what it fetches from the web waits for Tor.
                val _ = runtime.routes.claim(this@CefLocalPageSession, useTor, timeoutMs = 0)
                // Closed while it claimed: close() may have released before the claim was filed.
                if (closed) return@launch runtime.routes.release(this@CefLocalPageSession)
                val app = runtime.engine.app()
                synchronized(lifecycle) {
                    if (closed) return@launch runtime.routes.release(this@CefLocalPageSession)
                    val client = app.createClient()
                    this@CefLocalPageSession.client = client
                    installHandlers(client)
                    OffscreenCefBrowser(client, file.toURI().toString(), runtime.engine.localPageContext(), FRAME_RATE, view).also {
                        browser = it
                        view.browser = it
                        it.createImmediately()
                    }
                }
                mutableState.compareAndSet(State.Loading, State.Showing)
            } catch (e: Throwable) {
                if (e is CancellationException) throw e
                Log.w(TAG, "The page preview did not open", e)
                mutableState.value = State.Failed
            }
        }
    }

    /** Loads the file again, past the cache: the agent rewrote it, or the user asked. */
    fun reload() {
        browser?.reloadIgnoreCache()
    }

    /** Whether [url] is a file under [root]. */
    private fun inRoot(url: String): Boolean = isInRoot(url, rootPath)

    private fun installHandlers(client: CefClient) {
        client.addRequestHandler(
            object : CefRequestHandlerAdapter() {
                override fun onBeforeBrowse(
                    browser: CefBrowser,
                    frame: CefFrame,
                    request: CefRequest,
                    userGesture: Boolean,
                    isRedirect: Boolean,
                ): Boolean {
                    val url = request.url
                    if (inRoot(url)) return false
                    val kind = BrowserNavigation.of(url, frame.isMain)
                    // A frame may show a page from the web, or a blank one; the document itself stays a file.
                    if (!frame.isMain && kind == BrowserNavigation.Kind.LOAD) return false
                    if (frame.isMain && url == BLANK) return false
                    // A link out, on a click only: a page can't send the user away on load.
                    if (userGesture && (kind == BrowserNavigation.Kind.LOAD || kind == BrowserNavigation.Kind.SYSTEM)) DesktopBrowser.open(url)
                    return true
                }

                override fun getResourceRequestHandler(
                    browser: CefBrowser,
                    frame: CefFrame,
                    request: CefRequest,
                    isNavigation: Boolean,
                    isDownload: Boolean,
                    requestInitiator: String?,
                    disableDefaultHandling: BoolRef,
                ): CefResourceRequestHandler? = if (inRoot(request.url) || BrowserNavigation.mayFetch(request.url)) null else cancelHandler
            },
        )
        client.addLifeSpanHandler(
            object : CefLifeSpanHandlerAdapter() {
                override fun onAfterCreated(browser: CefBrowser) {
                    val teardown =
                        synchronized(lifecycle) {
                            created = true
                            pendingTeardown.also { pendingTeardown = null }
                        }
                    if (teardown != null) {
                        SwingUtilities.invokeLater(teardown)
                    } else {
                        // The profile's rules (third-party cookies off), as on every page.
                        runtime.engine.applyPolicies(browser.requestContext)
                    }
                }

                // A link with target=_blank: the system browser, when it goes to the web.
                override fun onBeforePopup(
                    browser: CefBrowser,
                    frame: CefFrame,
                    targetUrl: String,
                    targetFrameName: String?,
                ): Boolean {
                    if (BrowserNavigation.of(targetUrl, isMainFrame = true) == BrowserNavigation.Kind.LOAD && targetUrl != BLANK) DesktopBrowser.open(targetUrl)
                    return true
                }
            },
        )
        client.addLoadHandler(
            object : CefLoadHandlerAdapter() {
                override fun onLoadStart(
                    browser: CefBrowser,
                    frame: CefFrame,
                    transitionType: CefRequest.TransitionType,
                ) = PageScrollbars.apply(frame)

                override fun onLoadEnd(
                    browser: CefBrowser,
                    frame: CefFrame,
                    httpStatusCode: Int,
                ) {
                    PageScrollbars.apply(frame)
                    if (frame.isMain) view.refocus()
                }
            },
        )
    }

    /** Cancels a request before it is made. */
    private val cancelHandler =
        object : CefResourceRequestHandlerAdapter() {
            override fun onBeforeResourceLoad(
                browser: CefBrowser,
                frame: CefFrame,
                request: CefRequest,
            ): Boolean = true
        }

    fun close() {
        val client: CefClient?
        val browser: CefBrowser?
        val made: Boolean
        synchronized(lifecycle) {
            if (closed) return
            closed = true
            client = this.client
            browser = this.browser
            this.client = null
            this.browser = null
            made = created
        }
        view.browser = null
        runtime.routes.release(this)
        scope.cancel()
        val teardown = {
            runCatching {
                browser?.setCloseAllowed()
                browser?.close(true)
            }.onFailure { Log.w(TAG, "The page preview did not close cleanly", it) }
            runCatching { client?.dispose() }.onFailure { Log.w(TAG, "The page preview did not dispose cleanly", it) }
            Unit
        }
        if (browser != null && !made) {
            val now =
                synchronized(lifecycle) {
                    if (created) {
                        true
                    } else {
                        pendingTeardown = teardown
                        false
                    }
                }
            if (!now) return
        }
        if (SwingUtilities.isEventDispatchThread()) teardown() else SwingUtilities.invokeLater(teardown)
    }

    companion object {
        private const val TAG = "CefLocalPageSession"
        private const val FRAME_RATE = 60
        private const val BLANK = "about:blank"

        /**
         * Whether [url] is a `file:` URL of a file under [rootPath] (canonical): judged by the file
         * it leads to, so `..` and links out of the folder are not.
         */
        internal fun isInRoot(
            url: String,
            rootPath: String,
        ): Boolean {
            if (!url.startsWith("file:", ignoreCase = true)) return false
            val path =
                try {
                    URI(url).path ?: return false
                } catch (e: URISyntaxException) {
                    return false
                }
            val target = runCatching { File(path).canonicalPath }.getOrNull() ?: return false
            return target == rootPath || target.startsWith(rootPath + File.separator)
        }
    }
}
