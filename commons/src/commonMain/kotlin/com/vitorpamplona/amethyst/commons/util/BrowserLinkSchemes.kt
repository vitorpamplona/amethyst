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
package com.vitorpamplona.amethyst.commons.util

import com.vitorpamplona.amethyst.commons.model.payments.PaymentTargetTypes

/**
 * The links the web app lets the browser open. Their addresses come from other people's events, and a
 * browser runs a `javascript:` one as the page that opened it, with the user's keys in reach. So this
 * names what may open, never what may not: anything else, a scheme of the future included, is refused.
 */
object BrowserLinkSchemes {
    private val OPENABLE: Set<String> =
        setOf(
            "http",
            "https",
            "mailto",
            "tel",
            "sms",
            "geo",
            "magnet",
            "webcal",
            "nostr",
            "nostrconnect",
            "nostrnwc",
            "nostr+walletconnect",
            "blossom",
            "vscode",
            "jetbrains",
        ) + PaymentTargetTypes.URI_SCHEMES

    /** Whether a link of [scheme], as the browser's own parser names it, with or without its colon, may open. */
    fun isOpenable(scheme: String): Boolean = scheme.removeSuffix(":").lowercase() in OPENABLE
}
