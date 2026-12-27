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
package com.vitorpamplona.amethyst.cli.commands

import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.commons.relays.dialableWriteRelays
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.EventWithJson
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PublishResult
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.publishRawStream
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

/**
 * One stream of events to many relays at once. The source is read once; each relay has its own queue and
 * its own quartz [publishRawStream], up to [inFlight] events unanswered. A slow relay holds the source
 * back, so nothing piles up; one that stops answering for [idleMs] is cut off, and the others go on.
 */
internal class PublishFanOut(
    private val ctx: Context,
    private val inFlight: Int,
    private val idleMs: Long,
    /** Every relay's answers together, for the totals. */
    private val total: PublishTally,
) {
    class Lane(
        val relay: NormalizedRelayUrl,
    ) {
        val queue = Channel<EventWithJson>(QUEUE)
        val tally = PublishTally()

        /** Events that came for this relay after it was cut off. */
        val unsent = AtomicLong()

        @Volatile var sent = 0

        @Volatile var stalled = false

        /** Why nothing could be sent: it can't be reached, or never answered the first event. */
        @Volatile var failure: String? = null
    }

    private val lanes = LinkedHashMap<NormalizedRelayUrl, Lane>()

    /** Every relay an event went to, in the order they were first named. */
    val used: List<Lane> get() = synchronized(lanes) { lanes.values.toList() }

    /**
     * Sends each of [events] to the relays [route] names for it. Returns once all are answered. With
     * [only] those relays can be named, it stops reading once every one of them is cut off.
     */
    suspend fun run(
        events: Flow<EventWithJson>,
        only: Set<NormalizedRelayUrl>?,
        route: (Event) -> Set<NormalizedRelayUrl>,
    ) = coroutineScope {
        lateinit var feeder: Job
        val cutOff = { if (only != null && used.all { it.stalled }) feeder.cancel() }
        feeder =
            launch {
                try {
                    only?.forEach { laneOf(this@coroutineScope, it, cutOff) }
                    events.collect { item ->
                        route(item.event).forEach { relay ->
                            val lane = laneOf(this@coroutineScope, relay, cutOff)
                            if (lane.stalled) lane.unsent.incrementAndGet() else lane.queue.send(item)
                        }
                    }
                } finally {
                    used.forEach { it.queue.close() }
                }
            }
    }

    private fun laneOf(
        scope: CoroutineScope,
        relay: NormalizedRelayUrl,
        cutOff: () -> Unit,
    ): Lane =
        synchronized(lanes) {
            lanes.getOrPut(relay) {
                Lane(relay).also { lane ->
                    val _ =
                        scope.launch {
                            // Held for the whole run: between two bursts of a live source the relay stays connected and authenticated.
                            ctx.client.keepConnected(relay)
                            try {
                                deliver(lane)
                            } finally {
                                ctx.client.releaseConnection(relay)
                            }
                            if (lane.stalled) {
                                cutOff()
                                // The feeder may be waiting for room in this queue: keep it empty until the source ends.
                                for (late in lane.queue) lane.unsent.incrementAndGet()
                            }
                        }
                }
            }
        }

    private suspend fun deliver(lane: Lane) {
        // The first event goes the way `publish` sends one, which answers a relay's `auth-required:` and
        // waits for the verdict after it. The stream counts that refusal as final, and finds the
        // connection authenticated this way.
        val first = lane.queue.receiveCatching().getOrNull() ?: return
        val answer = ctx.publishThroughAuth(first.event, setOf(lane.relay), (idleMs / 1000).coerceAtLeast(1))[lane.relay] ?: PublishResult(false, PublishResult.NO_RESPONSE)
        lane.sent = 1
        record(lane, answer)
        if (answer.isTransportFailure) {
            lane.stalled = true
            lane.failure = answer.message
            return
        }
        val result = ctx.client.publishRawStream(lane.relay, lane.queue.receiveAsFlow(), inFlight, idleMs) { _, ok -> record(lane, ok) }
        lane.sent += result.sent
        lane.stalled = result.stalled
    }

    private fun record(
        lane: Lane,
        answer: PublishResult,
    ) {
        lane.tally.record(answer)
        total.record(answer)
    }

    private companion object {
        /** Events waiting per relay, beyond those unanswered. */
        const val QUEUE = 1_024
    }
}

/**
 * Where `publish --outbox` sends an event: the write relays of its author's NIP-65 list, as anyone who
 * follows them reads it. Lists amy has stored are used; the others are looked up, for all the authors
 * that arrived together at once.
 */
internal class OutboxRoutes(
    private val ctx: Context,
    /** For an author without a list, or without a relay in it that may be dialed. */
    private val fallback: Set<NormalizedRelayUrl>,
) {
    private val known = HashMap<HexKey, Set<NormalizedRelayUrl>>()

    /** Events with nowhere to go. */
    val unrouted = AtomicLong()

    suspend fun learn(events: List<EventWithJson>) {
        val unknown = events.mapTo(HashSet()) { it.event.pubKey }.filterNot { it in known || stored(it) }
        if (unknown.isEmpty()) return
        val _ = ctx.drain((ctx.indexRelays() + ctx.bootstrapRelays()).associateWith { AccountSync.relayListFilters(unknown) }, LOOKUP_IDLE_MS)
        unknown.forEach { if (!stored(it)) known[it] = fallback }
    }

    fun of(event: Event): Set<NormalizedRelayUrl> {
        val relays = known[event.pubKey].orEmpty()
        if (relays.isEmpty()) unrouted.incrementAndGet()
        return relays
    }

    private suspend fun stored(author: HexKey): Boolean {
        val list = ctx.relaysOf(author) ?: return false
        val relays = if (author == ctx.identity.pubKeyHex) list.allWriteRelaysNorm() else list.dialableWriteRelays()
        known[author] = ctx.dialable(relays.orEmpty()).ifEmpty { fallback }
        return true
    }

    private companion object {
        const val LOOKUP_IDLE_MS = 5_000L
    }
}
