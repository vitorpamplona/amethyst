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
package com.vitorpamplona.geode.server

import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class OnionLocationTest {
    private val onion = "a".repeat(56) + ".onion"

    @Test
    fun theRootIsTheFirstOnionAsHttp() {
        assertNull(OnionLocation.rootOf(emptyList()))
        assertNull(OnionLocation.rootOf(listOf("wss://relay.example.com/".normalizeRelayUrl())))
        assertEquals("http://$onion", OnionLocation.rootOf(listOf("wss://relay.example.com/".normalizeRelayUrl(), "ws://$onion/".normalizeRelayUrl())))
        assertEquals("http://$onion:7447", OnionLocation.rootOf(listOf("ws://$onion:7447/dm".normalizeRelayUrl())))
        assertEquals("https://$onion", OnionLocation.rootOf(listOf("wss://$onion/".normalizeRelayUrl())))
    }

    @Test
    fun theHeaderKeepsThePathAndQueryAndSkipsTheOnionItself() {
        val root = "http://$onion"
        assertEquals("$root/", OnionLocation.valueFor(root, "203.0.113.7", "/"))
        assertEquals("$root/dm?x=1&y=2", OnionLocation.valueFor(root, "relay.example.com", "/dm?x=1&y=2"))
        assertNull(OnionLocation.valueFor(root, onion, "/"))
        assertNull(OnionLocation.valueFor(root, onion.uppercase() + ".", "/"))
        // Only an origin-form target is copied.
        assertEquals("$root/", OnionLocation.valueFor(root, "relay.example.com", "http://evil.example.com/"))
        assertEquals("$root/", OnionLocation.valueFor(root, "relay.example.com", "*"))
        // A header value is ASCII: a raw byte in the target sends the root instead.
        assertEquals("$root/", OnionLocation.valueFor(root, "relay.example.com", "/\u00e9"))
    }
}
