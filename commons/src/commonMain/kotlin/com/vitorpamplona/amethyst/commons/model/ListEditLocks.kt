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
package com.vitorpamplona.amethyst.commons.model

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * One edit at a time per replaceable list (the follow list, the mute list, bookmarks…).
 *
 * An edit reads the list from the cache, builds the next version and signs it, and a remote signer
 * can take seconds. Two edits started in that window (Follow on two cards, a mute while a bookmark
 * signs) would both build on the same version, and the second would overwrite the first, here and
 * on relays. [edit] holds the list's lock until the new version is in the cache, so the next edit
 * builds on it.
 *
 * Two versions signed in the same second tie, and NIP-01 keeps the one with the smaller id, so the
 * later edit would be dropped about half the time, even with a local key. An edit that starts in
 * the second of the one before it waits for the next second. Nobody sees the wait: the screen
 * already shows the edit from the tap ([PendingActions], [HiddenUsersState]).
 *
 * Keys are the list's state object: anything with a stable identity per list works.
 */
class ListEditLocks(
    private val nowSeconds: () -> Long = { TimeUtils.now() },
    private val sleep: suspend (Long) -> Unit = { delay(it) },
) {
    private class Slot {
        val lock = Mutex()

        /** `created_at` of the last version this account signed of the list; read under [lock]. */
        var lastCreatedAt = Long.MIN_VALUE
    }

    private val slotsLock = Mutex()
    private val slots = HashMap<Any, Slot>()

    private suspend fun slot(list: Any) = slotsLock.withLock { slots.getOrPut(list) { Slot() } }

    /**
     * Builds the next version of [list] with [build] and hands it to [store], which must put it in
     * the cache before returning, all under [list]'s lock. Returns the new version, or null when
     * [build] had nothing to change.
     *
     * [previousCreatedAt] reads, before [store], the `created_at` of the version the new one replaces.
     * It covers a version this lock didn't sign: one that arrived from a relay or another device,
     * or was loaded from the saved copy, in the same second. Then the edit is built again once that
     * second is past, which costs a second signature, only in that rare case.
     */
    suspend fun <T : Event> edit(
        list: Any,
        build: suspend () -> T?,
        previousCreatedAt: (T) -> Long? = { null },
        store: suspend (T) -> Unit,
    ): T? {
        val slot = slot(list)
        return slot.lock.withLock {
            waitPast(slot.lastCreatedAt)
            var event = build() ?: return@withLock null
            val previous = previousCreatedAt(event)
            if (previous != null && event.createdAt <= previous && waitPast(previous)) {
                event = build() ?: return@withLock null
            }
            store(event)
            slot.lastCreatedAt = event.createdAt
            event
        }
    }

    /**
     * Waits until the clock is past [lastCreatedAt], and says whether it got there. At most a second
     * in practice: versions are stamped with this clock. The cap covers a version from a device whose
     * clock runs ahead, which no wait here can beat.
     */
    private suspend fun waitPast(lastCreatedAt: Long): Boolean {
        var waited = 0L
        while (nowSeconds() <= lastCreatedAt && waited < MAX_WAIT_MS) {
            sleep(STEP_MS)
            waited += STEP_MS
        }
        return nowSeconds() > lastCreatedAt
    }

    companion object {
        private const val STEP_MS = 50L
        private const val MAX_WAIT_MS = 2_000L
    }
}
