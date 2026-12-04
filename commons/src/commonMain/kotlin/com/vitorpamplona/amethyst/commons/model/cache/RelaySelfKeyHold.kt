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
package com.vitorpamplona.amethyst.commons.model.cache

import com.vitorpamplona.amethyst.commons.util.KmpLock
import com.vitorpamplona.amethyst.commons.util.withLock
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl

/**
 * Relay-signed NIP-29 events (group metadata, roster, roles, pins) that arrived from a relay whose
 * NIP-11 `self` key is not known yet. They cannot be told apart from a user's forgery until it
 * is, so they wait here instead of being applied, and are handed back by [release] once the key
 * is known. Bounded: [maxRelays] relays, [maxPerRelay] events each, oldest dropped first (a
 * dropped one is still in the cache and comes back with the relay's next answer).
 */
class RelaySelfKeyHold(
    private val maxRelays: Int = 64,
    private val maxPerRelay: Int = 512,
) {
    private val lock = KmpLock()
    private val held = LinkedHashMap<NormalizedRelayUrl, LinkedHashMap<HexKey, Event>>()
    private val lookingUp = HashSet<NormalizedRelayUrl>()

    /**
     * Holds [event] until [relay]'s key is known. True when nobody is looking the key up yet,
     * so the caller should start one (and later call [lookupEnded]).
     */
    fun hold(
        event: Event,
        relay: NormalizedRelayUrl,
    ): Boolean =
        lock.withLock {
            val events = held.getOrPut(relay) { LinkedHashMap() }
            events.remove(event.id)
            events[event.id] = event
            while (events.size > maxPerRelay) events.remove(events.keys.first())
            while (held.size > maxRelays) held.remove(held.keys.first())
            lookingUp.add(relay)
        }

    /** Starts a key lookup for [relay] when none is running; false if one already is. */
    fun claimLookup(relay: NormalizedRelayUrl): Boolean = lock.withLock { lookingUp.add(relay) }

    fun lookupEnded(relay: NormalizedRelayUrl) {
        lock.withLock { lookingUp.remove(relay) }
    }

    /** Every event held for [relay], now that its key is known; they are no longer held. */
    fun release(relay: NormalizedRelayUrl): List<Event> = lock.withLock { held.remove(relay)?.values?.toList() ?: emptyList() }

    fun heldCount(relay: NormalizedRelayUrl): Int = lock.withLock { held[relay]?.size ?: 0 }
}
