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
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.relays.dialableWriteRelays
import com.vitorpamplona.amethyst.commons.relays.eventsync.EventFanOut
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.EventWithJson
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PublishResult
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlinx.coroutines.flow.Flow
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * The app's [EventFanOut] with amy's side of it: every answer counted, per relay and in [total], and a
 * line on stderr the moment a relay is cut off, since a live bridge may not print its summary for days.
 */
internal class PublishFanOut(
    ctx: Context,
    inFlight: Int,
    idleMs: Long,
    live: Boolean,
    /** Every relay's answers together, for the totals. */
    private val total: PublishTally,
) : EventFanOut.Listener {
    private val tallies = ConcurrentHashMap<NormalizedRelayUrl, PublishTally>()
    private val fanOut =
        EventFanOut(ctx.client, this, inFlight, idleMs, live) { event, relay, timeoutSecs ->
            ctx.publishThroughAuth(event, setOf(relay), timeoutSecs)[relay]
        }

    /** Every relay an event went to, in the order they were first named. */
    val used: List<EventFanOut.Lane> get() = fanOut.used

    fun tallyOf(lane: EventFanOut.Lane): PublishTally = tallies.getOrPut(lane.relay) { PublishTally() }

    suspend fun run(
        events: Flow<EventWithJson>,
        only: Set<NormalizedRelayUrl>?,
        route: (Event) -> Set<NormalizedRelayUrl>,
    ) = fanOut.run(events, only, route)

    override fun onResult(
        relay: NormalizedRelayUrl,
        result: PublishResult,
    ) {
        tallies.getOrPut(relay) { PublishTally() }.record(result)
        total.record(result)
    }

    override fun onCutOff(
        relay: NormalizedRelayUrl,
        reason: String,
        retryInMs: Long?,
    ) = Output.warn("${relay.url} was cut off: $reason. " + if (retryInMs == null) "Nothing more is sent to it" else "Trying again in ${retryInMs / 1000}s")

    override fun onMissing(relay: NormalizedRelayUrl) = Output.warn("${relay.url} is still away and now misses events, counted as unsent")

    override fun onBack(relay: NormalizedRelayUrl) = Output.warn("${relay.url} answers again")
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
