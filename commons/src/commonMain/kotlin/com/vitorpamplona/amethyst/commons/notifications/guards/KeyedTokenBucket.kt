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

import com.vitorpamplona.amethyst.commons.util.KmpLock
import com.vitorpamplona.amethyst.commons.util.withLock
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * A token bucket per key plus one shared by every key: [tryAcquire] takes a token from both, or
 * from neither. A key that bursts empties only its own bucket; many keys bursting together empty
 * the shared one. The buckets refill continuously at their own rate up to their capacity.
 *
 * Keys are bounded by [maxTrackedKeys]: when full, the fullest (idle longest) buckets are
 * forgotten, which only ever gives a key a fresh full bucket, never fewer tokens than allowed.
 */
class KeyedTokenBucket(
    private val perKeyCapacity: Double,
    private val perKeyRefillPerSecond: Double,
    private val globalCapacity: Double,
    private val globalRefillPerSecond: Double,
    private val maxTrackedKeys: Int = 1024,
    private val nowMs: () -> Long = TimeUtils::nowMillis,
) {
    private class Bucket(
        var tokens: Double,
        var updatedAtMs: Long,
        var lastChargedMs: Long = updatedAtMs,
    )

    private val lock = KmpLock()
    private val buckets = HashMap<String, Bucket>()
    private val global = Bucket(globalCapacity, nowMs())

    private fun Bucket.refill(
        now: Long,
        capacity: Double,
        perSecond: Double,
    ) {
        val elapsed = (now - updatedAtMs).coerceAtLeast(0)
        tokens = minOf(capacity, tokens + elapsed * perSecond / 1000.0)
        updatedAtMs = now
    }

    /**
     * Takes one token for [key] (and one from the shared bucket unless [exemptFromGlobal]).
     * Returns false, taking nothing, when either bucket is empty.
     */
    fun tryAcquire(
        key: String,
        exemptFromGlobal: Boolean = false,
    ): Boolean =
        lock.withLock {
            val now = nowMs()
            global.refill(now, globalCapacity, globalRefillPerSecond)
            val bucket = buckets.getOrPut(key) { Bucket(perKeyCapacity, now) }
            bucket.refill(now, perKeyCapacity, perKeyRefillPerSecond)

            val globalOk = exemptFromGlobal || global.tokens >= 1.0
            if (bucket.tokens < 1.0 || !globalOk) return@withLock false

            bucket.tokens -= 1.0
            bucket.lastChargedMs = now
            if (!exemptFromGlobal) global.tokens -= 1.0
            if (buckets.size > maxTrackedKeys) evictFullest()
            true
        }

    private fun evictFullest() {
        val now = nowMs()
        buckets.values.forEach { it.refill(now, perKeyCapacity, perKeyRefillPerSecond) }
        val full = buckets.entries.filter { it.value.tokens >= perKeyCapacity }.map { it.key }
        full.forEach { buckets.remove(it) }
        // Still over: drop the least recently charged half, the closest to full again.
        if (buckets.size > maxTrackedKeys) {
            buckets.entries
                .sortedBy { it.value.lastChargedMs }
                .take(buckets.size / 2)
                .map { it.key }
                .forEach { buckets.remove(it) }
        }
    }
}
