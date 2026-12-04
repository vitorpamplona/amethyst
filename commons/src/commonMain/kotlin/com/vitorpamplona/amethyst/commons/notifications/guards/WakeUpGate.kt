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
 * ([tryBeginWindow]). A WakeUp landing while one is open waits for it ([finishWindow]) and then
 * runs, with any others that queued up, in one more window: the open one only looks up the
 * events its own WakeUp named. Each window looks up at most [MAX_REFERENCED] events and authors
 * per WakeUp, and at most [MAX_QUEUED] WakeUps wait per account.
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

    // Account -> WakeUps that arrived while its window was open, in arrival order.
    private val queued = HashMap<HexKey, ArrayList<WakeUpEvent>>()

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
     * Claims the wake window of [account] for [wakeUp]. False when this WakeUp was already
     * handled for the account, or when the account has a window open: then it is queued, and the
     * open window's owner gets it from [finishWindow]. A true answer must be paired with
     * [finishWindow] until that returns nothing, or with [endWindow] on failure.
     */
    fun tryBeginWindow(
        account: HexKey,
        wakeUp: WakeUpEvent,
    ): Boolean =
        lock.withLock {
            val now = nowMs()
            val key = "$account:${wakeUp.id}"
            if (handled.containsKey(key)) return@withLock false
            handled[key] = now
            trim(handled, now, HANDLED_TTL_MS)

            val openSince = openWindows[account]
            // A window that never ended (a crashed caller) stops blocking after its timeout.
            if (openSince != null && now - openSince < WINDOW_LEASE_MS) {
                val waiting = queued.getOrPut(account) { ArrayList() }
                waiting.add(wakeUp)
                while (waiting.size > MAX_QUEUED) waiting.removeAt(0)
                return@withLock false
            }
            openWindows[account] = now
            queued.remove(account)
            true
        }

    /**
     * Ends [account]'s window, or hands over the WakeUps that queued up while it was open: then
     * the window stays claimed (its lease restarts) and the caller runs one more window for them,
     * calling this again after it.
     */
    fun finishWindow(account: HexKey): List<WakeUpEvent> =
        lock.withLock {
            val waiting = queued.remove(account)
            if (waiting.isNullOrEmpty()) {
                openWindows.remove(account)
                emptyList()
            } else {
                openWindows[account] = nowMs()
                waiting
            }
        }

    /** Ends [account]'s window and drops what queued up for it, when the caller can't go on. */
    fun endWindow(account: HexKey) {
        lock.withLock {
            openWindows.remove(account)
            queued.remove(account)
        }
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

        /** WakeUps that may wait for one account's open window; the oldest gives way. */
        const val MAX_QUEUED = 16

        /** The distinct events [event] asks to look up, at most [MAX_REFERENCED]. */
        fun referencedEvents(event: WakeUpEvent): List<ETag> = event.events().distinctBy { it.eventId }.take(MAX_REFERENCED)

        /** The events a window for [wakeUps] looks up: each one's [referencedEvents], once. */
        fun referencedEventsOf(wakeUps: List<WakeUpEvent>): List<ETag> = wakeUps.flatMap { referencedEvents(it) }.distinctBy { it.eventId }

        /** The authors a window for [wakeUps] looks up: each one's [referencedAuthors], once. */
        fun referencedAuthorsOf(wakeUps: List<WakeUpEvent>): List<HexKey> = wakeUps.flatMap { referencedAuthors(it) }.distinct()

        /** The distinct authors [event] asks to look up, at most [MAX_REFERENCED]. */
        fun referencedAuthors(
            event: WakeUpEvent,
            events: List<ETag> = referencedEvents(event),
        ): List<HexKey> = (event.authorKeys() + events.mapNotNull { it.author }).distinct().take(MAX_REFERENCED)
    }
}
