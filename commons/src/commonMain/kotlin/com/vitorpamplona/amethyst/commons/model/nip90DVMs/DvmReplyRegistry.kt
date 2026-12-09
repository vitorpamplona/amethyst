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
package com.vitorpamplona.amethyst.commons.model.nip90DVMs

import com.vitorpamplona.amethyst.commons.model.isWithinDvmLivenessWindow
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.utils.TimeUtils
import com.vitorpamplona.quartz.utils.concurrent.ConcurrentMap
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.getAndUpdate

/**
 * Strong, process-wide record of when each DVM key last answered a request: the newest
 * `created_at` of a content-discovery result (kind 6300) signed by that key.
 *
 * The second sign of life beside [DvmHeartbeatRegistry], for DVMs that send no heartbeat. A
 * result names its DVM only by its key, so the record is keyed by pubkey and vouches for every
 * content-discovery announcement of that key.
 *
 * Fed by results the cache consumes anyway and by the reply probe on the Discover screen, which
 * records and drops what it fetches. Timestamps only, so it stays tiny. `0` means "no reply".
 */
object DvmReplyRegistry {
    private val latestReplyCreatedAt = ConcurrentMap<HexKey, MutableStateFlow<Long>>()

    private val revivalEvents = MutableSharedFlow<HexKey>(extraBufferCapacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /**
     * Keys whose record went from absent or stale to fresh. A reply never lands in a feed, so the
     * Discover list cannot learn from the additive path that a hidden DVM came back: it listens here
     * and rebuilds, once per revival rather than once per reply.
     */
    val revivals: SharedFlow<HexKey> = revivalEvents.asSharedFlow()

    private fun flowFor(pubKey: HexKey): MutableStateFlow<Long> = latestReplyCreatedAt.getOrPut(pubKey) { MutableStateFlow(0L) }

    /** Observable latest-reply timestamp for this key; `0` means "no reply seen yet". */
    fun flowForPublic(pubKey: HexKey): StateFlow<Long> = flowFor(pubKey)

    /**
     * Records a reply's [createdAt], clamped to [now] so a DVM with a fast clock cannot keep itself
     * alive for hours. Older replies never move the entry backwards. Returns true when this reply
     * made the key alive (the record was absent or stale, and is fresh now).
     */
    fun record(
        pubKey: HexKey,
        createdAt: Long,
        now: Long = TimeUtils.now(),
    ): Boolean {
        val at = minOf(createdAt, now)
        val before = flowFor(pubKey).getAndUpdate { current -> maxOf(current, at) }
        val revived = !isWithinDvmLivenessWindow(before, now) && isWithinDvmLivenessWindow(at, now)
        if (revived) revivalEvents.tryEmit(pubKey)
        return revived
    }

    /** The latest recorded reply's createdAt for this key, or null when no reply was ever seen. */
    fun latestAt(pubKey: HexKey): Long? = flowFor(pubKey).value.takeIf { it > 0L }
}
