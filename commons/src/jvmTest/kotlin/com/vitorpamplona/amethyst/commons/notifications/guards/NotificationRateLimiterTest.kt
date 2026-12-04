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
package com.vitorpamplona.amethyst.commons.notifications.guards

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NotificationRateLimiterTest {
    private var now = 1_000_000L
    private val clock = { now }

    private fun limiter() =
        NotificationRateLimiter(
            KeyedTokenBucket(
                perKeyCapacity = 3.0,
                perKeyRefillPerSecond = 1.0 / 10.0,
                globalCapacity = 10.0,
                globalRefillPerSecond = 1.0 / 5.0,
                nowMs = clock,
            ),
            nowMs = clock,
        )

    private fun key(i: Int) = i.toString(16).padStart(64, '0')

    @Test
    fun oneSenderIsHeldToItsBurstThenRefills() {
        val limiter = limiter()
        repeat(3) { assertTrue(limiter.admit(key(1), followed = false)) }
        assertFalse(limiter.admit(key(1), followed = false))
        assertEquals(1, limiter.suppressedCount())
        now += 10_000
        assertTrue(limiter.admit(key(1), followed = false))
    }

    @Test
    fun aFloodOfFreshKeysStopsAtTheSharedCap() {
        val limiter = limiter()
        val admitted = (1..60).count { limiter.admit(key(it), followed = false) }
        assertEquals(10, admitted)
        assertEquals(50, limiter.suppressedCount())
    }

    @Test
    fun followsStillNotifyDuringAStrangerFlood() {
        val limiter = limiter()
        (1..60).forEach { limiter.admit(key(it), followed = false) }
        assertTrue(limiter.admit(key(1000), followed = true), "a followed sender is not charged to the strangers' bucket")
    }

    @Test
    fun aFollowedSendersConversationIsNeverHeldBack() {
        val limiter = limiter()
        // A friend sends a quick run of DMs: every one of them notifies.
        repeat(30) { assertTrue(limiter.admit(key(7), followed = true), "message ${it + 1}") }
        assertEquals(0, limiter.suppressedCount())
    }

    @Test
    fun theSuppressedCountStartsOverAfterAQuietHour() {
        val limiter = limiter()
        (1..20).forEach { limiter.admit(key(it), followed = false) }
        assertEquals(10, limiter.suppressedCount())
        now += NotificationRateLimiter.SUMMARY_RESET_MS + 1
        // The shared bucket refilled, so drain it first.
        (100..109).forEach { limiter.admit(key(it), followed = false) }
        assertFalse(limiter.admit(key(200), followed = false))
        assertEquals(1, limiter.suppressedCount())
    }

    @Test
    fun manyKeysAreBounded() {
        val bucket =
            KeyedTokenBucket(
                perKeyCapacity = 1.0,
                perKeyRefillPerSecond = 0.0,
                globalCapacity = 1e9,
                globalRefillPerSecond = 0.0,
                maxTrackedKeys = 100,
                nowMs = clock,
            )
        (1..10_000).forEach { bucket.tryAcquire(key(it)) }
        // Evicting forgets a key, which only ever hands it a fresh bucket.
        assertTrue(bucket.tryAcquire(key(1)))
    }
}
