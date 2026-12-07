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

import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import com.vitorpamplona.amethyst.commons.browser.BrowserFaviconCapture
import com.vitorpamplona.amethyst.commons.browser.OmniboxInput
import com.vitorpamplona.amethyst.commons.util.parseJsonObjectOrNull
import com.vitorpamplona.amethyst.commons.util.stringOrNull

/**
 * Declared-favicon capture for the sandboxed browser WebViews, complementing
 * `WebChromeClient.onReceivedIcon`.
 *
 * `onReceivedIcon` only ever hands back a **rasterized** `Bitmap`, and Android WebView simply does not
 * rasterize an SVG favicon into it. A site that declares *only* `<link rel="icon" type="image/svg+xml">`
 * (ditto.pub) therefore never fires the callback at all, while a site that also declares a PNG
 * alternative (brainstorm.nosfabrica.com) does. This closes that gap with the shared in-page capture
 * ([BrowserFaviconCapture], which iOS's browser runs too): the page itself fetches its declared icon,
 * on the page's own network path (Tor when Tor is on), and the bytes are validated before they are
 * relayed. The main process never touches an icon URL.
 */
internal object NappletFaviconSniffer {
    private val handler = Handler(Looper.getMainLooper())

    /**
     * Asks [webView]'s current page for its best declared icon and relays the bytes to [onIcon].
     *
     * No-ops unless the page is a real http(s) page with a parseable host. [onIcon] fires at most once
     * per call, on the main thread; it never fires when the page declares nothing usable, when every
     * candidate fails to load, or when the page navigates away mid-flight.
     */
    fun capture(
        webView: WebView,
        onIcon: (host: String, bytes: ByteArray) -> Unit,
    ) {
        val url = webView.url ?: return
        if (!url.startsWith("https://") && !url.startsWith("http://")) return
        val host = OmniboxInput.hostOf(url) ?: return

        // Scopes this attempt to this navigation: a poll that lands after the page moved on sees a
        // different (or absent) seq and drops out instead of attributing a stale icon to the new host.
        val seq = System.nanoTime().toString()
        runCatching { webView.evaluateJavascript(BrowserFaviconCapture.startScript(seq), null) }
            .onFailure { return }

        poll(webView, host, seq, url, 0, onIcon)
    }

    private fun poll(
        webView: WebView,
        host: String,
        seq: String,
        pageUrl: String,
        attempt: Int,
        onIcon: (String, ByteArray) -> Unit,
    ) {
        if (attempt >= BrowserFaviconCapture.POLL_DELAYS_MS.size) return
        handler.postDelayed({
            // The page navigated away — this navigation's icon is no longer interesting.
            if (webView.url != pageUrl) return@postDelayed
            val _ =
                runCatching {
                    webView.evaluateJavascript(BrowserFaviconCapture.pollScript(seq)) { raw ->
                        // WebView hands the polled object back JSON-encoded.
                        val json = raw?.takeIf { it != "null" }?.let(::parseJsonObjectOrNull)
                        when (val outcome = BrowserFaviconCapture.outcome(json?.stringOrNull("state"), json?.stringOrNull("data"))) {
                            BrowserFaviconCapture.Outcome.Pending -> poll(webView, host, seq, pageUrl, attempt + 1, onIcon)

                            is BrowserFaviconCapture.Outcome.Icon -> onIcon(host, outcome.bytes)

                            // The page has no icon we could load. Leave it undecorated.
                            BrowserFaviconCapture.Outcome.None -> Unit
                        }
                    }
                }
        }, BrowserFaviconCapture.POLL_DELAYS_MS[attempt])
    }
}
