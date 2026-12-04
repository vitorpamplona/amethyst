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
 * How many OS notifications strangers can post, so a flood of fresh keys cannot fill the tray up
 * to the platform's per-app cap (about 50 on Android, after which new ones, DMs and calls
 * included, are dropped).
 *
 * Every stranger has their own bucket, and all strangers also share one. People the account
 * follows are never held back: a conversation with a friend is not a flood, and a stranger flood
 * never silences them. What is held back is counted ([suppressedCount]) so the front end can show
 * one summary in its place.
 */
class NotificationRateLimiter(
    private val bucket: KeyedTokenBucket =
        KeyedTokenBucket(
            perKeyCapacity = PER_SENDER_BURST,
            perKeyRefillPerSecond = PER_SENDER_PER_SECOND,
            globalCapacity = STRANGERS_BURST,
            globalRefillPerSecond = STRANGERS_PER_SECOND,
        ),
    private val nowMs: () -> Long = TimeUtils::nowMillis,
) {
    private val lock = KmpLock()
    private var suppressed = 0
    private var lastSuppressedAtMs = 0L

    /**
     * True when a notification from [sender] may be posted now; always for a [followed] one. A
     * false answer is counted in [suppressedCount]. [sender] is the bucket key: a caller serving
     * several accounts prefixes it with the account, so one account's traffic doesn't spend
     * another's tokens.
     */
    fun admit(
        sender: String,
        followed: Boolean,
    ): Boolean {
        if (followed) return true
        if (bucket.tryAcquire(sender)) return true
        lock.withLock {
            val now = nowMs()
            // A quiet hour starts the count over: the summary describes the current burst.
            if (now - lastSuppressedAtMs > SUMMARY_RESET_MS) suppressed = 0
            suppressed++
            lastSuppressedAtMs = now
        }
        return false
    }

    /** How many notifications were held back in the current burst. */
    fun suppressedCount(): Int = lock.withLock { suppressed }

    companion object {
        const val PER_SENDER_BURST = 6.0
        const val PER_SENDER_PER_SECOND = 1.0 / 20.0
        const val STRANGERS_BURST = 20.0
        const val STRANGERS_PER_SECOND = 1.0 / 6.0
        const val SUMMARY_RESET_MS = 60 * 60 * 1000L
    }
}
