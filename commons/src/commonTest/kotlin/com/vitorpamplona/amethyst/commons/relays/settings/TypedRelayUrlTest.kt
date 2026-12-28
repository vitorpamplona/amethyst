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
package com.vitorpamplona.amethyst.commons.relays.settings

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TypedRelayUrlTest {
    private fun typed(text: String) = typedRelayUrlOrNull(text)?.url

    @Test
    fun theSchemeMayComeInAnyCase() {
        assertEquals("wss://relay.example.com/", typed("  WSS://Relay.EXAMPLE.com/  "))
        assertEquals("wss://relay.example.com/", typed("wSs://relay.example.com"))
        assertEquals("wss://relay.example.com/", typed("HTTPS://relay.example.com"))
    }

    @Test
    fun ordinaryAddressesStillWork() {
        assertEquals("wss://relay.example.com/", typed("relay.example.com"))
        assertEquals("ws://127.0.0.1:7798/", typed("ws://127.0.0.1:7798"))
        assertEquals("ws://localhost:8080/", typed("localhost:8080"))
        assertEquals("ws://my_nas/", typed("ws://my_nas"))
        assertEquals("ws://[201:d0e:9ba5:8bbc::1]:8080/", typed("ws://[201:d0e:9ba5:8bbc::1]:8080"))
        assertEquals("wss://relay.example.com/npub1abc?key=1", typed("wss://relay.example.com/npub1abc?key=1"))
    }

    @Test
    fun hostsNoResolverTakesAreRefused() {
        assertNull(typed("http://<script>"))
        assertNull(typed("wss://" + "x".repeat(300) + ".example.com"))
        assertNull(typed("wss://" + "x".repeat(64) + ".example.com"))
        assertNull(typed("wss://relay..example.com"))
        assertNull(typed("relay..example.com:8080"))
        assertNull(typed("wss://.example.com"))
        assertNull(typed("wss://"))
        assertNull(typed("not a url at all"))
        assertNull(typed("wss://a.example wss://b.example"))
    }
}
