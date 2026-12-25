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
package com.vitorpamplona.amethyst.commons.browser

import com.vitorpamplona.amethyst.commons.napplet.NappletWebContract

/**
 * What the in-app browser does with a navigation or a request, the same on every front end that runs
 * one in-process (the desktop's Chromium, iOS's WKWebView): web pages load, a few app schemes go to the
 * system, and nothing ever reaches the napplet hosts' own origin or a local file.
 */
object BrowserNavigation {
    enum class Kind {
        /** A web page: load it here. */
        LOAD,

        /** Another app's link: the system opens it, on a click. */
        SYSTEM,

        /** Never: napplet.local, files, the engine's own pages. */
        REFUSE,
    }

    /** The app schemes a page may hand to the system (on a click): payments, mail, calls, Nostr. */
    val SYSTEM_SCHEMES: Set<String> = setOf("nostr", "lightning", "bitcoin", "mailto", "tel", "magnet", "cashu", "nostrconnect", "bunker")

    /**
     * What a browser window does with a navigation to [url]. Web pages load, except the napplet
     * hosts' own origin; the page's own data:, blob: and about: documents stay; a few app schemes
     * go to the system; everything else (file:, chrome:, view-source:) is refused.
     */
    fun of(
        url: String,
        isMainFrame: Boolean,
    ): Kind {
        val scheme = url.substringBefore(':', "").lowercase()
        return when {
            scheme == "http" || scheme == "https" -> if (isInternalHost(url)) Kind.REFUSE else Kind.LOAD

            url == "about:blank" || url == "about:srcdoc" -> Kind.LOAD

            // A page's own documents; a top-level data: page is a phishing tool Chrome blocks too.
            scheme == "blob" || (scheme == "data" && !isMainFrame) -> Kind.LOAD

            scheme in SYSTEM_SCHEMES -> Kind.SYSTEM

            else -> Kind.REFUSE
        }
    }

    /** Whether a page's request for [url] may leave: the web, but never the napplet hosts' origin or a file. */
    fun mayFetch(url: String): Boolean {
        val scheme = url.substringBefore(':', "").lowercase()
        return when (scheme) {
            "http", "https" -> !isInternalHost(url)
            "data", "blob" -> true
            else -> false
        }
    }

    // napplet.local, by either scheme and whatever user info precedes it: no browser window serves
    // it, and none may reach it.
    private fun isInternalHost(url: String): Boolean = NappletWebContract.isInternalHost(OmniboxInput.hostOf(url)?.lowercase()?.trimEnd('.'))
}
