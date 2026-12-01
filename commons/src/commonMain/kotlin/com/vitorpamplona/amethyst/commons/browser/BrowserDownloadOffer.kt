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
 * A download a page started, as the consent card shows it before anything is fetched: the name it
 * would be saved under (made safe by [BrowserDownloadRules]), its size, where it comes from, and
 * whether the name is one that installs or runs.
 */
data class BrowserDownloadOffer(
    val fileName: String,
    /** -1 when the server did not say. */
    val sizeBytes: Long,
    val sourceHost: String?,
    val risky: Boolean,
) {
    companion object {
        const val FALLBACK_NAME = "download"

        /** The offer for a download the engine names [suggested] (else [fallback]), of [size] bytes from [sourceUrl]. */
        fun of(
            suggested: String?,
            fallback: String?,
            size: Long,
            sourceUrl: String?,
        ): BrowserDownloadOffer {
            val name = BrowserDownloadRules.safeFileName(suggested) ?: BrowserDownloadRules.safeFileName(fallback) ?: FALLBACK_NAME
            return BrowserDownloadOffer(
                fileName = name,
                sizeBytes = if (size > 0) size else -1,
                sourceHost = sourceUrl?.let(OmniboxInput::hostOf),
                risky = BrowserDownloadRules.isRisky(name),
            )
        }
    }
}

/** One download the user allowed, from fetch to where it went, for the row under the page. */
data class BrowserDownloadItem(
    val id: Int,
    val name: String,
    val state: State,
    /** 0..1, or null when the size is unknown. */
    val progress: Float? = null,
    /** Where the bytes are while the app holds them; null once they are gone. */
    val path: String? = null,
) {
    enum class State {
        /** Being fetched. */
        DOWNLOADING,

        /** Fetched; not saved anywhere the user chose yet. */
        READY,

        /** Saved where the user chose. */
        SAVED,

        /** Failed or cancelled: nothing was saved. */
        STOPPED,
    }
}
