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
package com.vitorpamplona.amethyst.commons.relays.eventsync

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.concurrent.PlatformLock
import com.vitorpamplona.quartz.utils.concurrent.withLock
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.TimeSource

/**
 * The events of one copy that were sent and wait for their targets' answers. It is what keeps a
 * copy's memory flat: [admit] suspends the source while the window is full, and an event leaves
 * with everything known about it once its last target settled.
 *
 * A target settles an event by answering it, or when the client gave the event up there, or when
 * the target went silent for [silenceMs] with events outstanding. A silent target gets no more
 * events, so that it cannot hold the others back, until it answers something again.
 */
internal class CopyWindow(
    private val silenceMs: Long,
    /** The relays the client still owes an event, from its outbox. */
    private val owedTo: (HexKey) -> Set<NormalizedRelayUrl>?,
    private val listener: Listener,
    private val maxEvents: Int = MAX_EVENTS,
    private val maxBytes: Long = MAX_BYTES,
) {
    interface Listener {
        /** Once per pair, the first time [id] is known to have reached [target]'s socket. */
        fun onSent(
            id: HexKey,
            target: NormalizedRelayUrl,
        )

        /** Once per pair that got an answer. */
        fun onAnswer(
            id: HexKey,
            target: NormalizedRelayUrl,
            outcome: CopyOutcome,
            source: NormalizedRelayUrl,
        )

        /** No target of [id] will change anything any more. */
        fun onSettled(id: HexKey)
    }

    private class Delivery(
        val target: NormalizedRelayUrl,
    ) {
        var sent = false

        /** Refused, but the client will send it again: after an AUTH, or a rate limit's back-off. */
        var refusedForNow = false

        /** When this delivery was first seen missing from the client's outbox, still without an answer. */
        var notOwedSince: TimeSource.Monotonic.ValueTimeMark? = null
    }

    private class Entry(
        val source: NormalizedRelayUrl,
        val bytes: Long,
        val pending: ArrayList<Delivery>,
    ) {
        /**
         * What keeps the event in the window: its pending deliveries, and the listener calls still
         * running for it. So [drain] returns only after the listener heard of everything.
         */
        var holds = pending.size
    }

    private class Target {
        var outstanding = 0
        var lastSign = TimeSource.Monotonic.markNow()

        /** Extra silence the relay asked for with a `rate-limited:` back-off. */
        var backOffMs = 0L
        var silent = false
    }

    // Guards every field below. Never held while calling [listener] or [owedTo].
    private val lock = PlatformLock()
    private val entries = HashMap<HexKey, Entry>()
    private val targets = HashMap<NormalizedRelayUrl, Target>()
    private var bytes = 0L

    // One source at a time waits for room, in arrival order.
    private val admission = Mutex()
    private val roomFreed = Channel<Unit>(Channel.CONFLATED)

    /**
     * Waits until [event] fits and takes its place, for the relays of [to] that still answer.
     * Returns those: the event must then be published to them, or not at all when there are none.
     */
    suspend fun admit(
        event: Event,
        source: NormalizedRelayUrl,
        to: Set<NormalizedRelayUrl>,
    ): Set<NormalizedRelayUrl> {
        val size = approximateSize(event)
        return admission.withLock {
            var admitted = tryAdmit(event.id, size, source, to)
            while (admitted == null) {
                awaitChange()
                admitted = tryAdmit(event.id, size, source, to)
            }
            admitted
        }
    }

    /** Null when there is no room now. */
    private fun tryAdmit(
        id: HexKey,
        size: Long,
        source: NormalizedRelayUrl,
        to: Set<NormalizedRelayUrl>,
    ): Set<NormalizedRelayUrl>? =
        lock.withLock {
            val answering = to.filterTo(mutableSetOf()) { targets[it]?.silent != true }
            if (answering.isEmpty()) return@withLock answering
            // An event larger than the whole window goes alone.
            if (entries.isNotEmpty() && (entries.size >= maxEvents || bytes + size > maxBytes)) return@withLock null
            entries[id] = Entry(source, size, answering.mapTo(ArrayList(answering.size)) { Delivery(it) })
            bytes += size
            answering.forEach {
                val target = targets.getOrPut(it) { Target() }
                // Nothing was outstanding, so its silence until now was ours.
                if (target.outstanding++ == 0) target.heard()
            }
            answering
        }

    /** [id] was written to [target]'s socket. The client may write it again after a reconnect. */
    fun sent(
        id: HexKey,
        target: NormalizedRelayUrl,
    ) {
        val entry =
            lock.withLock {
                entries[id]?.takeIf { it.deliveryTo(target)?.markSent() == true }?.also { it.holds++ }
            } ?: return
        listener.onSent(id, target)
        release(id, entry)
    }

    /** [target] gave its verdict on [id]. */
    fun answered(
        id: HexKey,
        target: NormalizedRelayUrl,
        outcome: CopyOutcome,
    ) {
        lock.withLock { targets[target]?.heard() }
        settle(id, target, outcome)
    }

    /** [target] refused [id] for now and the client will send it again, after [backOffMs] when the relay said so. */
    fun refusedForNow(
        id: HexKey,
        target: NormalizedRelayUrl,
        backOffMs: Long,
    ) {
        sent(id, target)
        lock.withLock {
            targets[target]?.heard(backOffMs.coerceIn(0, MAX_BACK_OFF_MS))
            entries[id]?.deliveryTo(target)?.refusedForNow = true
        }
    }

    /** The client stopped trying to deliver [id] to [target]. */
    fun gaveUp(
        id: HexKey,
        target: NormalizedRelayUrl,
    ) = settle(id, target, null)

    /** Waits until every event is settled. Ends on its own: a target that stops answering is given up. */
    suspend fun drain() {
        while (lock.withLock { entries.isNotEmpty() }) awaitChange()
    }

    /** Waits for an event to leave the window; when none does, gives up on what never will. */
    private suspend fun awaitChange() {
        if (withTimeoutOrNull(TEND_MS) { roomFreed.receive() } == null) {
            giveUpSilentTargets()
            giveUpWhatTheClientForgot()
        }
    }

    private fun giveUpSilentTargets() {
        val lost = ArrayList<Pair<HexKey, NormalizedRelayUrl>>()
        lock.withLock {
            targets.forEach { (url, target) ->
                if (target.outstanding == 0 || target.lastSign.elapsedNow().inWholeMilliseconds < silenceMs + target.backOffMs) return@forEach
                Log.w(TAG) { "${url.url} answered nothing for ${silenceMs}ms with ${target.outstanding} events outstanding: sending it no more" }
                target.silent = true
                entries.forEach { (id, entry) -> if (entry.deliveryTo(url) != null) lost.add(id to url) }
            }
        }
        lost.forEach { (id, target) -> gaveUp(id, target) }
    }

    /**
     * Settles the pairs that are no longer in the client's outbox and got no answer. The client
     * clears its outbox before it tells its listeners why, so each gets [SETTLE_MS] for that.
     * One that was never sent either is a relay the client refuses to write to (a blocked one).
     */
    private fun giveUpWhatTheClientForgot() {
        val lost = ArrayList<Pair<HexKey, NormalizedRelayUrl>>()
        lock.withLock { entries.keys.toList() }.forEach { id ->
            val owed = owedTo(id).orEmpty()
            lock.withLock {
                entries[id]?.pending?.forEach { delivery ->
                    if (delivery.target in owed) {
                        delivery.notOwedSince = null
                        return@forEach
                    }
                    val since = delivery.notOwedSince ?: TimeSource.Monotonic.markNow().also { delivery.notOwedSince = it }
                    if (since.elapsedNow().inWholeMilliseconds < SETTLE_MS) return@forEach
                    if (!delivery.sent) targets[delivery.target]?.silent = true
                    lost.add(id to delivery.target)
                }
            }
        }
        lost.forEach { (id, target) -> gaveUp(id, target) }
    }

    /** Ends the pair, once: a pair already settled is left alone. A null [outcome] is no answer. */
    private fun settle(
        id: HexKey,
        target: NormalizedRelayUrl,
        outcome: CopyOutcome?,
    ) {
        var firstSent = false
        var verdict = outcome
        // The delivery's own hold is released below, after the listener calls.
        val entry =
            lock.withLock {
                val entry = entries[id] ?: return
                val delivery = entry.deliveryTo(target) ?: return
                // An answer can get here before the socket's writer reports the send.
                if (outcome != null) firstSent = delivery.markSent()
                if (verdict == null && delivery.refusedForNow) verdict = CopyOutcome.REFUSED
                entry.pending.remove(delivery)
                targets[target]?.let { it.outstanding-- }
                entry
            }
        if (firstSent) listener.onSent(id, target)
        verdict?.let { listener.onAnswer(id, target, it, entry.source) }
        release(id, entry)
    }

    /** Drops one of [entry]'s holds; the last one takes it out of the window. */
    private fun release(
        id: HexKey,
        entry: Entry,
    ) {
        val last =
            lock.withLock {
                if (--entry.holds > 0) return@withLock false
                entries.remove(id)
                bytes -= entry.bytes
                true
            }
        if (last) {
            listener.onSettled(id)
            roomFreed.trySend(Unit)
        }
    }

    // Under [lock].
    private fun Entry.deliveryTo(target: NormalizedRelayUrl) = pending.firstOrNull { it.target == target }

    // Under [lock]. True the first time.
    private fun Delivery.markSent(): Boolean = !sent.also { sent = true }

    // Under [lock].
    private fun Target.heard(backOff: Long = 0) {
        lastSign = TimeSource.Monotonic.markNow()
        backOffMs = backOff
        silent = false
    }

    companion object {
        private const val TAG = "CopyWindow"

        /** Events waiting for an answer at once, over all targets. */
        const val MAX_EVENTS = 500

        /**
         * And about how many bytes of them: a follow list runs to hundreds of KB. Each target's
         * socket queues its own serialized copy, so this also stays well inside OkHttp's 16 MiB.
         */
        const val MAX_BYTES = 4L * 1024 * 1024

        /** How often a full window looks for targets that will not answer. */
        const val TEND_MS = 100L

        /** How long an answer the client already has may take to be reported. Local work, normally instant. */
        const val SETTLE_MS = 5_000L

        /** The longest rate-limit back-off waited out before a target counts as silent. */
        const val MAX_BACK_OFF_MS = 60_000L

        /** About [event]'s size on the wire. */
        fun approximateSize(event: Event): Long {
            var size = 300L + event.content.length
            event.tags.forEach { tag -> tag.forEach { size += it.length + 3 } }
            return size
        }
    }
}
