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
package com.vitorpamplona.amethyst.commons.relayClient.oneshot

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl

/**
 * This access with every question sent to [relay] alone, whatever relays the loader picks: a NIP-29
 * group's content is on its host, and asking others tells them what the user reads there.
 */
fun OneShotRelayAccess.onlyFrom(relay: NormalizedRelayUrl): OneShotRelayAccess {
    val all = this
    return object : OneShotRelayAccess by all {
        override suspend fun fetch(
            filters: Map<NormalizedRelayUrl, List<Filter>>,
            timeoutMs: Long,
        ): List<Pair<NormalizedRelayUrl, Event>> =
            filters.values
                .flatten()
                .distinctBy { it.toJson() }
                .let { if (it.isEmpty()) emptyList() else all.fetch(mapOf(relay to it), timeoutMs) }

        override suspend fun bootstrapRelays() = setOf(relay)

        override suspend fun indexRelays() = setOf(relay)
    }
}

/** This access asking [relays] too wherever it would look for something of unknown place. */
fun OneShotRelayAccess.alsoFrom(relays: Set<NormalizedRelayUrl>): OneShotRelayAccess {
    if (relays.isEmpty()) return this
    val all = this
    return object : OneShotRelayAccess by all {
        override suspend fun bootstrapRelays() = all.bootstrapRelays() + relays
    }
}
