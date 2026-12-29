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

import com.vitorpamplona.amethyst.commons.util.ConcurrentSet
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * One command's reads of the same [relays] when they take many requests: a few at a time, and a
 * relay that let one time out ([giveUpOn]) isn't asked again, so a dead one costs its timeout once.
 */
class ChunkedRelayReader(
    private val relays: Set<NormalizedRelayUrl>,
    concurrency: Int = 4,
) {
    private val slots = Semaphore(concurrency)
    private val silent = ConcurrentSet<NormalizedRelayUrl>()

    /** The relays still worth asking. */
    val answering: Set<NormalizedRelayUrl> get() = relays.filterTo(LinkedHashSet()) { it !in silent }

    /** Those that were given up on: what only they have is missing from what was read. */
    val gaveUpOn: Set<NormalizedRelayUrl> get() = silent.snapshot()

    fun giveUpOn(relay: NormalizedRelayUrl) {
        silent.add(relay)
    }

    /** Everything [read] returns for each of [chunks], which it asks of the relays it is given. */
    suspend fun read(
        chunks: List<List<Filter>>,
        read: suspend (Map<NormalizedRelayUrl, List<Filter>>) -> List<Event>,
    ): List<Event> =
        coroutineScope {
            chunks
                .map { filters ->
                    async {
                        slots.withPermit {
                            // Read here, not when the chunk was queued: the ones before it may have found a dead relay.
                            val asked = answering
                            if (asked.isEmpty()) emptyList() else read(asked.associateWith { filters })
                        }
                    }
                }.awaitAll()
                .flatten()
        }
}
