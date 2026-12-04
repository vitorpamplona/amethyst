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
import com.vitorpamplona.quartz.experimental.notifications.wake.WakeUpEvent
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.tags.events.ETag
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * Decides which WakeUp events (kind 23903) may hold the device awake and open relay windows.
 *
 * The only producer is the push server, which signs each WakeUp with a fresh random key and
 * delivers it inside a gift wrap sealed to the account (when the real event is too large for a
 * push payload). So no author key can be trusted; the transport is what proves it. The push
 * receivers call [markFromPush] with the id of each WakeUp they unwrap, and [isTrustedSource]
 * accepts only those, plus WakeUps signed by one of the device's own accounts. A WakeUp that
 * arrives any other way (a relay pushing it into a subscription, another app's broadcast) is
 * ignored.
 *
 * Accepted ones are then rate limited: at most one wake window per account at a time
 * ([tryBeginWindow]); a WakeUp landing while one is open is coalesced into it, because that
 * window already keeps the account's relays connected. Each window looks up at most
 * [MAX_REFERENCED] events and authors.
 */
class WakeUpGate(
    private val nowMs: () -> Long = TimeUtils::nowMillis,
    private val pushOriginTtlMs: Long = PUSH_ORIGIN_TTL_MS,
    private val maxRemembered: Int = MAX_REMEMBERED,
) {
    private val lock = KmpLock()

    // WakeUp id -> when the push path unwrapped it.
    private val fromPush = LinkedHashMap<HexKey, Long>()

    // WakeUp ids that already opened (or were coalesced into) a window, per account.
    private val handled = LinkedHashMap<String, Long>()

    // Account -> when its open window started.
    private val openWindows = HashMap<HexKey, Long>()

    /** Records that the WakeUp [wakeUpId] was unwrapped from a push sealed to one of our accounts. */
    fun markFromPush(wakeUpId: HexKey) =
        lock.withLock {
            val now = nowMs()
            fromPush[wakeUpId] = now
            trim(fromPush, now, pushOriginTtlMs)
        }

    /** True when [event] came through the push path, or was signed by one of [ownKeys]. */
    fun isTrustedSource(
        event: WakeUpEvent,
        ownKeys: Set<HexKey>,
    ): Boolean {
        if (event.pubKey in ownKeys) return true
        return lock.withLock {
            val at = fromPush[event.id] ?: return@withLock false
            nowMs() - at <= pushOriginTtlMs
        }
    }

    /**
     * Claims the wake window of [account] for [wakeUpId]. False when this WakeUp was already
     * handled for the account, or when the account has a window open (the WakeUp is coalesced
     * into it). A true answer must be paired with [endWindow].
     */
    fun tryBeginWindow(
        account: HexKey,
        wakeUpId: HexKey,
    ): Boolean =
        lock.withLock {
            val now = nowMs()
            val key = "$account:$wakeUpId"
            if (handled.containsKey(key)) return@withLock false
            handled[key] = now
            trim(handled, now, HANDLED_TTL_MS)

            val openSince = openWindows[account]
            // A window that never ended (a crashed caller) stops blocking after its timeout.
            if (openSince != null && now - openSince < WINDOW_LEASE_MS) return@withLock false
            openWindows[account] = now
            true
        }

    fun endWindow(account: HexKey) {
        lock.withLock { openWindows.remove(account) }
    }

    private fun trim(
        map: LinkedHashMap<String, Long>,
        now: Long,
        ttlMs: Long,
    ) {
        val iterator = map.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (map.size > maxRemembered || now - entry.value > ttlMs) iterator.remove() else break
        }
    }

    companion object {
        /** Most events, and most authors, one WakeUp makes the device look up. */
        const val MAX_REFERENCED = 20

        const val MAX_REMEMBERED = 512
        const val PUSH_ORIGIN_TTL_MS = 10 * 60 * 1000L
        const val HANDLED_TTL_MS = 60 * 60 * 1000L

        /** Longer than any wake window; only matters if a window is never ended. */
        const val WINDOW_LEASE_MS = 2 * 60 * 1000L

        /** The distinct events [event] asks to look up, at most [MAX_REFERENCED]. */
        fun referencedEvents(event: WakeUpEvent): List<ETag> = event.events().distinctBy { it.eventId }.take(MAX_REFERENCED)

        /** The distinct authors [event] asks to look up, at most [MAX_REFERENCED]. */
        fun referencedAuthors(
            event: WakeUpEvent,
            events: List<ETag> = referencedEvents(event),
        ): List<HexKey> = (event.authorKeys() + events.mapNotNull { it.author }).distinct().take(MAX_REFERENCED)
    }
}
