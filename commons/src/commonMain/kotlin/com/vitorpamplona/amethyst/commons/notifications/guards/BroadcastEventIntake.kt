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

import com.vitorpamplona.quartz.experimental.notifications.wake.WakeUpEvent
import com.vitorpamplona.quartz.nip01Core.core.Event

/**
 * What another app may hand us as a Nostr event over an unauthenticated channel (Pokey's
 * `com.shared.NOSTR` broadcast). Android cannot tell who sent an implicit broadcast unless the
 * sender opts in, and Pokey does not, so the sender is treated like an unknown relay: the event
 * still has to carry a valid signature and passes every notification gate a relay's event does.
 * On top of that, this caps how big each payload and how frequent the payloads can be, and keeps
 * out the kinds that would steer the app itself rather than show content (WakeUps).
 */
class BroadcastEventIntake(
    private val maxPayloadChars: Int = MAX_PAYLOAD_CHARS,
    private val bucket: KeyedTokenBucket =
        KeyedTokenBucket(
            perKeyCapacity = BURST,
            perKeyRefillPerSecond = PER_SECOND,
            globalCapacity = BURST,
            globalRefillPerSecond = PER_SECOND,
        ),
) {
    /** True when [payload] may be parsed: present, under the size cap, and within the rate. */
    fun admitPayload(payload: String?): Boolean {
        if (payload.isNullOrBlank()) return false
        if (payload.length > maxPayloadChars) return false
        return bucket.tryAcquire(SOURCE)
    }

    /** True when the parsed [event] may enter the cache. */
    fun admitEvent(event: Event): Boolean = event.kind !in BLOCKED_KINDS

    companion object {
        /** Far above any note, reaction, zap or gift wrap Pokey forwards. */
        const val MAX_PAYLOAD_CHARS = 64 * 1024
        const val BURST = 30.0
        const val PER_SECOND = 1.0
        private const val SOURCE = "broadcast"
        val BLOCKED_KINDS = setOf(WakeUpEvent.KIND)
    }
}
