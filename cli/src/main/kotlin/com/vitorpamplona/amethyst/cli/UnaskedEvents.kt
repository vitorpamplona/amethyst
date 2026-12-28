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
package com.vitorpamplona.amethyst.cli

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import java.util.concurrent.ConcurrentHashMap

/**
 * Drops what a relay sends without having been asked: an event that matches none of [filters]. Its
 * signature may be fine, so nothing else would stop a relay from slipping it into a result or the local
 * store. A NIP-50 `search` can't be checked here; every other field is.
 */
class UnaskedEvents(
    private val filters: List<Filter>,
    /** For a stream without an end: say so at a relay's first one, instead of [warn] with a count. */
    private val live: Boolean = false,
) {
    private val dropped = ConcurrentHashMap<NormalizedRelayUrl, Int>()

    /** False, and counted, when [relay] was not asked for [event]. */
    fun asked(
        relay: NormalizedRelayUrl,
        event: Event,
    ): Boolean {
        if (filters.any { it.match(event) }) return true
        val count = dropped.merge(relay, 1, Int::plus)
        if (live && count == 1) Output.warn("${relay.url} sends events that don't match the filter: they are dropped")
        return false
    }

    /** One warning for each relay that sent any, with how many. */
    fun warn() = dropped.entries.sortedBy { it.key.url }.forEach { (relay, count) -> Output.warn("${relay.url} sent $count events that don't match the filter: dropped") }
}
