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

/**
 * Which page loads go to the browser history ([BrowserHistoryRegistry]), the same on every front end:
 * only a clean http(s) main-frame load (never a typed address that failed), one visit per history
 * entry, and a load that replaced the entry's address in place (a redirect after load, a search engine
 * rewriting its own query, `replaceState`) filed as the same visit moved, not a second one.
 */
class BrowserVisitTracker {
    private var lastEntry: Any? = null
    private var lastUrl: String? = null

    /**
     * A load of [url] finished on the history entry [entry] (the engine's back-forward item, or anything
     * that equals itself only for the same entry). Returns the address this visit replaced in place, or
     * null when it is a visit of its own.
     */
    fun replaced(
        entry: Any?,
        url: String,
    ): String? {
        val replaces = lastUrl?.takeIf { entry != null && entry == lastEntry && it != url }
        lastEntry = entry
        lastUrl = url
        return replaces
    }

    companion object {
        /** Whether a finished load of [url] can be a visit at all: the web, never about:, data: or a failure. */
        fun isRecordable(
            url: String,
            failed: Boolean,
        ): Boolean = !failed && (url.startsWith("https://") || url.startsWith("http://"))
    }
}

/**
 * Chrome's rule for a page's `alert` / `confirm` / `prompt`: from the second one on a page, the dialog
 * offers to block the rest, and a blocked page's dialogs are answered at once (cancel, or leave for a
 * `beforeunload`) until the next main-frame load.
 */
class PageDialogGate {
    private var shown = 0

    /** The user chose "don't let this page show more dialogs". */
    var blocked = false
        private set

    /** A new main-frame load: the block and the count are the old page's. */
    fun reset() {
        shown = 0
        blocked = false
    }

    /** A dialog is about to show; returns whether it should offer to block the page's dialogs. */
    fun showing(): Boolean = ++shown > 1

    fun block() {
        blocked = true
    }
}
