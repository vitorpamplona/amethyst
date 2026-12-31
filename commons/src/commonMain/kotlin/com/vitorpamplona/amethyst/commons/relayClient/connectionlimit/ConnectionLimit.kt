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
package com.vitorpamplona.amethyst.commons.relayClient.connectionlimit

import androidx.compose.runtime.Immutable

/**
 * What the platform lets the app have open at once, found out by being refused. Only a browser does
 * this today: Brave Shields stops a site at 30 WebSockets, Firefox at 200 and Chromium at 255.
 */
@Immutable
data class ConnectionLimit(
    /** The most relay connections the app gets. */
    val limit: Int,
    /** The relays the app wants now and holds back until a connection is free. */
    val waiting: Int,
    val cause: Cause,
) {
    enum class Cause {
        /** Brave's fingerprinting protection, which the user can turn off for the site. */
        BRAVE_SHIELDS,

        /** Firefox's `network.websocket.max-connections`, which the user can raise. */
        FIREFOX_SETTING,

        /** A browser's own limit, with nothing for the user to change. */
        BROWSER,
    }
}

/**
 * How many relays a crawl or a check should ask at once, out of the [most] it would without a limit. More
 * would wait for a place inside their sockets, while the crawl's own timeouts run and call them silent.
 */
fun ConnectionLimit?.relaysAtOnce(most: Int): Int = if (this == null) most else minOf(most, RelaySocketBudget.sidePlaces(limit))
