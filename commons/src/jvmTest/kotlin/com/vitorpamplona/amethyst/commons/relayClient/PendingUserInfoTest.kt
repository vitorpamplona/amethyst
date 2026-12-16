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
package com.vitorpamplona.amethyst.commons.relayClient

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PendingUserInfoTest {
    private val a = NormalizedRelayUrl("ws://a.local/")
    private val b = NormalizedRelayUrl("ws://b.local/")

    private fun event(
        kind: Int,
        pubKey: String,
        createdAt: Long,
    ) = Event(id = "$kind$pubKey$createdAt".padEnd(64, '0'), pubKey = pubKey, createdAt = createdAt, kind = kind, tags = emptyArray(), content = "", sig = "")

    @Test
    fun aUserKeepsOnlyTheirNewestVersion() {
        val pending = PendingUserInfo()
        val alice = "a".repeat(64)
        pending.hold(event(0, alice, 10), setOf(a))
        pending.hold(event(0, alice, 30), setOf(a))
        pending.hold(event(0, alice, 20), setOf(a))
        pending.hold(event(10002, alice, 5), setOf(a))

        val sent = pending.takeFor(a)

        assertEquals(listOf(30L, 5L), sent.map { it.createdAt })
        assertTrue(pending.isEmpty())
    }

    @Test
    fun eachRelayIsOwedItsOwnCopy() {
        val pending = PendingUserInfo()
        pending.hold(event(0, "b".repeat(64), 10), setOf(a, b))

        assertEquals(1, pending.takeFor(a).size)
        assertEquals(1, pending.size, "b still owed it")
        assertEquals(1, pending.takeFor(b).size)
        assertTrue(pending.isEmpty())
    }

    @Test
    fun aRelayNoLongerLocalIsOwedNothing() {
        val pending = PendingUserInfo()
        pending.hold(event(0, "c".repeat(64), 10), setOf(a))

        pending.retainOnly(setOf(b))

        assertTrue(pending.isEmpty())
    }

    @Test
    fun theLongestHeldGoFirstPastTheBound() {
        val pending = PendingUserInfo(max = 2)
        (1..3).forEach { pending.hold(event(0, "$it".repeat(64), it.toLong()), setOf(a)) }

        assertEquals(listOf(2L, 3L), pending.takeFor(a).map { it.createdAt })
    }
}
