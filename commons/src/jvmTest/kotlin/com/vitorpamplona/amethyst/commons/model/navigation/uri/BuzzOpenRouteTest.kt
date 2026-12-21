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
package com.vitorpamplona.amethyst.commons.model.navigation.uri

import com.vitorpamplona.amethyst.commons.model.navigation.Route
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BuzzOpenRouteTest {
    private val channel = "4f1c2b8e-9a7d-4c3e-8b21-5d6f7a8b9c0d"

    @Test
    fun channelLinkOpensTheChannelOnItsRelay() {
        assertEquals(
            Route.RelayGroup(channel, "wss://buzz.example.com"),
            buzzOpenRoute("https://buzz.example.com/open/channel/$channel"),
        )
    }

    @Test
    fun messageLinkOpensItsChannel() {
        assertEquals(
            Route.RelayGroup(channel, "ws://127.0.0.1:7850"),
            buzzOpenRoute("http://127.0.0.1:7850/open/message?channel=$channel&id=${"c".repeat(64)}"),
        )
    }

    @Test
    fun otherLinksAreNotBuzzChannels() {
        assertNull(buzzOpenRoute("https://buzz.example.com/open/repo?owner=${"c".repeat(64)}&d=x"))
        assertNull(buzzOpenRoute("https://example.com/open/channel/latest-news"))
    }
}
