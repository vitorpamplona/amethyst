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
package com.vitorpamplona.geode

import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ServedAddressesTest {
    @Test
    fun loopbackIsKnownInItsThreeSpellings() {
        val addresses = ServedAddresses.of("127.0.0.1", 7447, "/")
        assertEquals(listOf("ws://127.0.0.1:7447/", "ws://localhost:7447/", "ws://[::1]:7447/"), addresses.all.map { it.url })
        assertEquals(setOf("http://127.0.0.1:7447", "http://localhost:7447", "http://[::1]:7447"), addresses.httpRoots)
    }

    @Test
    fun theHostGivenComesFirstAndNamedAddressesLast() {
        val onion = RelayUrlNormalizer.normalize("ws://abcdef.onion")
        val addresses = ServedAddresses.of("[::1]", 1, "/chat", listOf(onion))
        assertEquals("ws://[::1]:1/chat", addresses.primary.url)
        assertEquals(onion, addresses.all.last())
        assertContains(addresses.httpRoots, "http://[::1]:1")
    }

    @Test
    fun aWildcardIsNoAddressAnyoneDials() {
        for (host in listOf("0.0.0.0", "::", "[::]")) {
            val addresses = ServedAddresses.of(host, 7447, "/")
            assertEquals("ws://127.0.0.1:7447/", addresses.primary.url)
            assertFalse(addresses.all.any { "0.0.0.0" in it.url || "[::]" in it.url })
            assertTrue(addresses.all.size >= 3)
        }
    }
}
