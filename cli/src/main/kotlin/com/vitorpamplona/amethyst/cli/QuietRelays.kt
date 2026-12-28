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

import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.FetchAllResult
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PublishResult
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import java.util.concurrent.ConcurrentHashMap

/**
 * The relays that let this run wait for nothing: they said nothing for a whole window, or could not
 * be connected to. One command asks the same relays several times over, and waited the full window
 * for the same dead one each time. Later requests still go to them, only with a short wait, apart
 * from the relays that work ([split]).
 *
 * A short wait proves nothing new, so what is held here only shortens waits: a relay that stays
 * quiet is reported as stalled or unreachable again, never as having answered. The way back is any
 * answer ([answered]), or [FORGET_MS] after the last full wait, so a command that runs for hours
 * (`watch`, `serve`, `bunker`) gives every relay a full wait again.
 */
internal class QuietRelays(
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private class Miss(
        val waitedMs: Long,
        /** Why no connection was made, or null when the relay was silent. */
        val unreachable: String?,
        val at: Long,
        val times: Int,
    )

    private val misses = ConcurrentHashMap<NormalizedRelayUrl, Miss>()

    /** How a request to several relays is split: each group waits on its own, so none holds up another. */
    class Split(
        val full: Set<NormalizedRelayUrl>,
        val silent: Set<NormalizedRelayUrl>,
        val unreachable: Set<NormalizedRelayUrl>,
    ) {
        val quiet get() = silent + unreachable
    }

    /**
     * Which of [relays] get the full [windowMs] and which only a short wait. A silent relay is
     * waited for again when [windowMs] is much longer than what it was given before. When no relay
     * would get the full wait, all do, unless one has already missed twice: the only relays a
     * request has are worth a second try.
     */
    fun split(
        relays: Set<NormalizedRelayUrl>,
        windowMs: Long,
    ): Split {
        val now = nowMs()
        val known = relays.mapNotNull { relay -> misses[relay]?.takeIf { now - it.at < FORGET_MS && (it.unreachable != null || it.waitedMs * 2 >= windowMs) }?.let { relay to it } }.toMap()
        if (known.isEmpty() || windowMs <= SHORT_WAIT_MS || (known.size == relays.size && known.values.none { it.times > 1 })) return Split(relays, emptySet(), emptySet())
        val (dead, silent) = known.keys.partition { known.getValue(it).unreachable != null }
        return Split(relays - known.keys, silent.toSet(), dead.toSet())
    }

    fun answered(relay: NormalizedRelayUrl) {
        misses.remove(relay)
    }

    /** [relay] was silent for [waitedMs], or could not be connected to ([unreachable] says why). */
    fun missed(
        relay: NormalizedRelayUrl,
        waitedMs: Long,
        unreachable: String? = null,
    ) {
        val now = nowMs()
        misses.compute(relay) { _, before -> Miss(waitedMs, unreachable, now, if (before != null && now - before.at < FORGET_MS) before.times + 1 else 1) }
    }

    /** Learns from a request whose relays all had the full [waitedMs]. */
    fun learn(
        result: FetchAllResult,
        waitedMs: Long,
    ) {
        result.doneReasons.forEach { (relay, reason) -> if (reason.startsWith(CANNOT)) missed(relay, waitedMs, reason) else answered(relay) }
        result.stalled.forEach { missed(it, waitedMs) }
    }

    fun learn(
        acks: Map<NormalizedRelayUrl, PublishResult>,
        waitedMs: Long,
    ) = acks.forEach { (relay, ack) ->
        when {
            !ack.isTransportFailure -> answered(relay)
            ack.message == PublishResult.NO_RESPONSE -> missed(relay, waitedMs)
            ack.message.startsWith(PublishResult.CANNOT_CONNECT_PREFIX) -> missed(relay, waitedMs, CANNOT + ack.message.removePrefix(PublishResult.CANNOT_CONNECT_PREFIX))
        }
    }

    /**
     * What a short wait for relays already held here says: an answer clears a relay; one still quiet
     * stays as it was, dated from its last full wait. A relay that could not be connected to and did
     * not even fail this time keeps that reason.
     */
    fun afterShortWait(result: FetchAllResult): FetchAllResult {
        result.doneReasons.forEach { (relay, reason) -> if (!reason.startsWith(CANNOT)) answered(relay) }
        val stillDead = result.stalled.mapNotNull { relay -> misses[relay]?.unreachable?.let { relay to it } }.toMap()
        return if (stillDead.isEmpty()) result else FetchAllResult(result.events, result.doneReasons + stillDead, result.stalled - stillDead.keys)
    }

    fun afterShortWait(acks: Map<NormalizedRelayUrl, PublishResult>) = acks.forEach { (relay, ack) -> if (!ack.isTransportFailure) answered(relay) }

    companion object {
        /** What a relay that was quiet before gets: enough for a live one to answer. */
        const val SHORT_WAIT_MS = 2_000L

        /** The same for a publish, whose relay may have to store first. */
        const val SHORT_PUBLISH_SECS = 3L

        const val FORGET_MS = 60_000L

        /** How [FetchAllResult.doneReasons] marks a relay no connection was made to. */
        private const val CANNOT = "cannot:"

        fun merge(results: List<FetchAllResult>): FetchAllResult =
            results.singleOrNull()
                ?: FetchAllResult(
                    results.flatMap { it.events },
                    buildMap { results.forEach { putAll(it.doneReasons) } },
                    results.flatMapTo(LinkedHashSet()) { it.stalled },
                )
    }
}
