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
package com.vitorpamplona.amethyst.commons.relayClient.event.watchers

import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl

/** A watched note's cursors: per relay, the time up to which the watcher has its replies there. */
typealias NoteCursors = (Note) -> Map<NormalizedRelayUrl, Long>

/** Nothing caught up anywhere: every note is asked from scratch. */
val NoCursors: NoteCursors = { emptyMap() }

/** The only relays a watched addressable may be named to, or null when any will do. */
typealias RestrictedRelays = (AddressableNote) -> Set<NormalizedRelayUrl>?

/** Only what the note itself says ([Note.privateGitRelays]). */
val PrivateGitRelays: RestrictedRelays = { it.privateGitRelays() }

/**
 * What the reply watcher asks each relay about (note ids or addresses), split by the only two
 * states a note has on one relay: **from scratch**, when the watcher has no cursor for it there,
 * and **caught up**, when it has one. The caught up values share the oldest of their cursors on
 * that relay, the window that misses nothing for any of them, so each relay gets at most two sets
 * of filters however many notes are on screen and however their relay sets differ elsewhere.
 * Grouping notes by the set of relays they are caught up on gave a set per group instead: 49
 * filters in one REQ, which relays capped at 20 or 10 refuse whole.
 */
class WatchedPerRelay {
    private class Split {
        val fromScratch = HashSet<String>()
        val caughtUp = HashSet<String>()

        // The oldest cursor among [caughtUp].
        var since: Long? = null
    }

    private val byRelay = LinkedHashMap<NormalizedRelayUrl, Split>()

    /** Asks [relay] about [value] from scratch when [cursor] is null, else from no later than [cursor]. */
    fun add(
        relay: NormalizedRelayUrl,
        value: String,
        cursor: Long?,
    ) {
        val split = byRelay.getOrPut(relay) { Split() }
        if (cursor == null) {
            split.fromScratch.add(value)
        } else {
            split.caughtUp.add(value)
            split.since = split.since?.let { minOf(it, cursor) } ?: cursor
        }
    }

    /**
     * [build] once per relay and set, from scratch ([since] null) before caught up. Values are
     * sorted, so an unchanged screen builds equal filters and no REQ is sent again.
     */
    fun <T> flatMap(build: (relay: NormalizedRelayUrl, values: List<String>, since: Long?) -> List<T>): List<T> =
        buildList {
            byRelay.forEach { (relay, split) ->
                if (split.fromScratch.isNotEmpty()) addAll(build(relay, split.fromScratch.sorted(), null))
                if (split.caughtUp.isNotEmpty()) addAll(build(relay, split.caughtUp.sorted(), split.since))
            }
        }
}
