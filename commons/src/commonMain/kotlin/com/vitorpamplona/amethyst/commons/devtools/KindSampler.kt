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
package com.vitorpamplona.amethyst.commons.devtools

import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAllWithHooks
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Samples recent events of one kind from a set of relays and folds them into the ways the kind is
 * written ([KindVariantCollector]). The app's Kind Lookup and `amy kind usage` run it.
 */
object KindSampler {
    /** Recent events asked of each relay: a few dozen relays, so each is asked for a real sample. */
    const val PER_RELAY = 200

    /** Enough to see every common encoding; past this the sample stops asking new relays. */
    const val MAX_EVENTS = 5_000

    const val PUBLISH_EVERY_MS = 300L

    /** Samples [kind] from [relays]; [onProgress] hears the state a few times a second and at the end. */
    suspend fun sample(
        kind: Int,
        client: INostrClient,
        relays: List<NormalizedRelayUrl>,
        relaysAtOnce: Int = RelayProbeViewModel.PARALLEL_RELAYS,
        onProgress: (KindSamplerState) -> Unit = {},
    ): KindSamplerState {
        val collector = KindVariantCollector()
        val lock = Mutex()
        var answered = 0
        var withEvents = 0
        var lastPublish = 0L

        fun state(phase: KindSamplerPhase) =
            KindSamplerState(
                kind = kind,
                phase = phase,
                relaysTotal = relays.size,
                relaysAnswered = answered,
                relaysWithEvents = withEvents,
                events = collector.total,
                byClient = collector.variants(KindVariantGrouping.CLIENT),
                byShape = collector.variants(KindVariantGrouping.SHAPE),
            )

        val filter = Filter(kinds = listOf(kind), limit = PER_RELAY)
        val permits = Semaphore(relaysAtOnce)
        coroutineScope {
            relays.forEach { relay ->
                launch {
                    permits.withPermit {
                        if (lock.withLock { collector.total } >= MAX_EVENTS) return@withPermit
                        var got = 0
                        try {
                            withTimeoutOrNull(RelayProbeViewModel.RELAY_DEADLINE_MS) {
                                client.fetchAllWithHooks(mapOf(relay to listOf(filter)), idleTimeoutMs = RelayProbeViewModel.IDLE_MS) { _, event ->
                                    if (event.kind == kind) {
                                        lock.withLock { collector.add(event) }
                                        got++
                                    }
                                    true
                                }
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            // An unreachable relay is just one fewer sample.
                        }
                        lock.withLock {
                            answered++
                            if (got > 0) withEvents++
                            // Folding every group is the expensive part; a few times a second is
                            // all a screen can show, so most relay answers only count.
                            val now = TimeUtils.nowMillis()
                            if (now - lastPublish >= PUBLISH_EVERY_MS) {
                                lastPublish = now
                                onProgress(state(KindSamplerPhase.SAMPLING))
                            }
                        }
                    }
                }
            }
        }
        return lock.withLock { state(KindSamplerPhase.DONE) }.also(onProgress)
    }
}
