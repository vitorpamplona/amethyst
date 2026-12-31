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
@file:OptIn(ExperimentalWasmJsInterop::class)

package com.vitorpamplona.amethyst.web

import kotlin.js.ExperimentalWasmJsInterop

/**
 * How this browser names itself in the front page's synced schedule: "Web (Firefox)",
 * "Web (Chrome)". A morning edition prints here only while the tab is open.
 */
internal fun webInstallName(): String {
    val agent = userAgent()
    val name =
        when {
            // Edge and Opera say Chrome too, and Chrome says Safari: the most specific first.
            "Edg/" in agent -> "Edge"
            "OPR/" in agent -> "Opera"
            "Firefox/" in agent -> "Firefox"
            "Chrome/" in agent -> "Chrome"
            "Safari/" in agent -> "Safari"
            else -> null
        }
    return if (name != null) "Web ($name)" else "Web"
}

private fun userAgent(): String = js("globalThis.navigator.userAgent || ''")
