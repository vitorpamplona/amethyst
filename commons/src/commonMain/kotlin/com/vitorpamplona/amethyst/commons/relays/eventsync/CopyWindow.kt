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
import kotlinx.coroutines.CompletableJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * The events of one copy that were sent and wait for their targets' answers. It is what keeps a
 * copy's memory flat: [admit] suspends the source while the window is full, and an event leaves
 * with everything known about it once its last target settled.
 *
 * A target settles an event by answering it, or when the client gave the event up there, or when
 * the target went silent for [silenceMs] with events outstanding. A silent target gets no more
 * events, so that it cannot hold the others back, until it answers something again.
 *
 * Neither can a slow one: a target that keeps the window full while another has nothing to do is
 * set aside after [lagMs] ([Listener.onTargetOut]). What it was already sent stays its own to answer,
 * outside the window; the copy sends it the rest later, by itself.
 */
internal class CopyWindow(
    private val silenceMs: Long,
    /** The relays the client still owes an event, from its outbox. */
    private val owedTo: (HexKey) -> Set<NormalizedRelayUrl>?,
    private val listener: Listener,
    private val maxEvents: Int = MAX_EVENTS,
    private val maxBytes: Long = MAX_BYTES,
    /** How long a target may keep the others waiting, over the copy. */
    private val lagMs: Long = LAG_MS,
    private val putOffPauseMs: Long = PUT_OFF_PAUSE_MS,
    private val clock: TimeSource = TimeSource.Monotonic,
) {
    /** Why a target gets no more events. */
    enum class Out {
        /** It answered nothing for [silenceMs], or can't be reached. */
        SILENT,

        /** It answers, much slower than the others. */
        BEHIND,

        /** Over a rate limit, and it took nothing for minutes. */
        THROTTLED,
    }

    /** How the wait for a target's answer to an event ended. */
    enum class End {
        /** With a verdict: taken, already there, or refused. */
        ANSWERED,

        /** The target put it off with a rate limit, and the client no longer tries. */
        PUT_OFF,

        /** Without a word about it. */
        LOST,
    }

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

        /**
         * [target] would not take an event, in its own words ([message]): for good, or just [forNow], over
         * a rate limit that outlasted the client's patience.
         */
        fun onTurnedDown(
            target: NormalizedRelayUrl,
            message: String,
            forNow: Boolean,
        ) {}

        /** No target of [id] will change anything any more. */
        fun onSettled(id: HexKey)

        /** [target] gets no more events. Its pending ones still settle, after this call. */
        fun onTargetOut(
            target: NormalizedRelayUrl,
            why: Out,
        ) {}
    }

    private class Delivery(
        val target: NormalizedRelayUrl,
    ) {
        var sent = false

        /** Refused until an AUTH the client may still get accepted: the verdict if it never is. */
        var refusedForNow = false

        /** Its last word was a rate limit. */
        var putOff = false

        /** The client dropped it over that, and [due] has not sent it again yet. */
        var waiting = false

        /** What it said when it last refused the event. */
        var said = ""

        /** When this delivery was first seen missing from the client's outbox, still without an answer. */
        var notOwedSince: TimeMark? = null
    }

    private class Entry(
        val event: Event,
        val source: NormalizedRelayUrl,
        val bytes: Long,
        val pending: ArrayList<Delivery>,
        val onEnd: ((target: NormalizedRelayUrl, end: End) -> Unit)?,
    ) {
        /** Takes up room: false once only targets that were set aside still owe it an answer. */
        var counted = true

        /**
         * What keeps the event in the window: its pending deliveries, and the listener calls still
         * running for it. So [drain] returns only after the listener heard of everything.
         */
        var holds = pending.size

        /** Completed once the event left. Only there when another walk waits for that. */
        var gone: CompletableJob? = null
    }

    private inner class Target {
        var outstanding = 0
        var lastSign = clock.markNow()

        /** Extra silence the relay asked for with a `rate-limited:` back-off. */
        var backOffMs = 0L
        var silent = false

        /** Set aside for being slow, until the end of the copy. */
        var aside = false

        /** How long it kept others waiting. */
        var held = Duration.ZERO

        /** Events the client gave up on, one after the other, without an answer in between. */
        var lostInARow = 0

        /** Events it put off over a rate limit, for [due] to send again. */
        val waiting = ArrayDeque<HexKey>()
        var lastPutOff: TimeMark? = null

        /** Verdicts since [due] last sent it some of those, and how often there were none. */
        var taken = 0
        var fruitless = 0

        /** Events it was sent and has not answered. */
        val onItsWay get() = outstanding - waiting.size
    }

    // Guards every field below. Never held while calling [listener] or [owedTo].
    private val lock = PlatformLock()
    private val entries = HashMap<HexKey, Entry>()
    private val targets = HashMap<NormalizedRelayUrl, Target>()
    private var room = 0
    private var bytes = 0L
    private var asideCount = 0
    private var firstAdmit: TimeMark? = null

    // One source at a time waits for room, in arrival order.
    private val admission = Mutex()
    private val roomFreed = Channel<Unit>(Channel.CONFLATED)

    /**
     * Waits until [event] fits and takes its place, for the relays of [to] that still answer.
     * Returns those: the event must then be published to them, or not at all when there are none.
     *
     * [onEnd] is called once for each of the relays returned, and tells how the event ended there.
     * An event that is still waiting for another walk's targets waits for them too.
     */
    suspend fun admit(
        event: Event,
        source: NormalizedRelayUrl,
        to: Set<NormalizedRelayUrl>,
        onEnd: ((target: NormalizedRelayUrl, end: End) -> Unit)? = null,
    ): Set<NormalizedRelayUrl> {
        val size = approximateSize(event)
        while (true) {
            // Out of the queue: a target that was set aside may take minutes to answer, and only this
            // event has to wait for it.
            awaitGone(event.id)
            admission.withLock {
                while (!isPending(event.id)) {
                    tryAdmit(event, size, source, to, onEnd)?.let { return it }
                    val holding = targetsHoldingOthersBack()
                    val since = clock.markNow()
                    awaitChange()
                    setAside(holding, since.elapsedNow())
                }
            }
        }
    }

    private fun isPending(id: HexKey) = lock.withLock { id in entries }

    /** Waits until [id], which another walk may have sent, has left the window. */
    private suspend fun awaitGone(id: HexKey) {
        while (true) {
            val gone = lock.withLock { entries[id]?.let { entry -> entry.gone ?: Job().also { entry.gone = it } } } ?: return
            // No one else may be waiting, and so looking for targets that will not answer.
            if (withTimeoutOrNull(TEND_MS) { gone.join() } == null) tend()
        }
    }

    /** Null when there is no room now. */
    private fun tryAdmit(
        event: Event,
        size: Long,
        source: NormalizedRelayUrl,
        to: Set<NormalizedRelayUrl>,
        onEnd: ((target: NormalizedRelayUrl, end: End) -> Unit)?,
    ): Set<NormalizedRelayUrl>? =
        lock.withLock {
            val answering = to.filterTo(mutableSetOf()) { targets[it]?.let { t -> t.silent || t.aside } != true }
            if (answering.isEmpty()) return@withLock answering
            // An event larger than the whole window goes alone.
            if (room > 0 && (room >= maxEvents || bytes + size > maxBytes)) return@withLock null
            val id = event.id
            if (id in entries) return@withLock null
            if (firstAdmit == null) firstAdmit = clock.markNow()
            entries[id] = Entry(event, source, size, answering.mapTo(ArrayList(answering.size)) { Delivery(it) }, onEnd)
            room++
            bytes += size
            answering.forEach {
                val target = targets.getOrPut(it) { Target() }
                // Nothing was outstanding, so its silence until now was ours. It still answered nothing:
                // the events it lost in a row keep counting.
                if (target.onItsWay == 0) {
                    target.lastSign = clock.markNow()
                    target.backOffMs = 0
                }
                target.outstanding++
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
        message: String = "",
    ) {
        lock.withLock {
            targets[target]?.let {
                it.heard()
                it.taken++
            }
            if (message.isNotEmpty()) entries[id]?.deliveryTo(target)?.said = message
        }
        settle(id, target, outcome)
    }

    /**
     * [target] refused [id] for now and the client will send it again, after [backOffMs] when the relay
     * said so. If that never works out, a refusal is its verdict, unless it was only [throttled].
     */
    fun refusedForNow(
        id: HexKey,
        target: NormalizedRelayUrl,
        backOffMs: Long,
        throttled: Boolean = false,
        message: String = "",
    ) {
        sent(id, target)
        lock.withLock {
            targets[target]?.heard(backOffMs.coerceIn(0, MAX_BACK_OFF_MS))
            entries[id]?.deliveryTo(target)?.let {
                it.refusedForNow = !throttled
                it.putOff = throttled
                it.said = message
            }
        }
    }

    /**
     * [target] is over a rate limit and the client won't send it [id] again. It says nothing about the
     * event, which waits here until [due] hands it out.
     */
    fun putOff(
        id: HexKey,
        target: NormalizedRelayUrl,
        message: String,
    ) {
        sent(id, target)
        val isWaiting =
            lock.withLock {
                val state = targets[target] ?: return
                state.heard()
                state.lastPutOff = clock.markNow()
                entries[id]?.deliveryTo(target)?.let {
                    it.refusedForNow = false
                    it.said = message
                    it.waitFor(state, id)
                } != null
            }
        if (isWaiting) listener.onTurnedDown(target, message, forNow = true)
    }

    /**
     * Of [to], which [admit] just let [id] in for, the ones that put off others already: sending them
     * more would only have it put off as well. It waits with those.
     */
    fun hold(
        id: HexKey,
        to: Set<NormalizedRelayUrl>,
    ): Set<NormalizedRelayUrl> =
        lock.withLock {
            to.filterTo(HashSet()) { target ->
                val state = targets[target]
                val delivery = entries[id]?.deliveryTo(target)
                (state != null && delivery != null && state.waiting.isNotEmpty()).also { if (it) delivery!!.waitFor(state!!, id) }
            }
        }

    /**
     * The events to send again now, to the targets that put them off. About as many as the target took
     * since the last time, and later each time it took none, until it is given up on ([Out.THROTTLED]).
     */
    fun due(): Map<NormalizedRelayUrl, List<Event>> {
        val due = HashMap<NormalizedRelayUrl, List<Event>>()
        val out = ArrayList<NormalizedRelayUrl>()
        val lost = ArrayList<Pair<HexKey, NormalizedRelayUrl>>()
        lock.withLock {
            targets.forEach { (url, target) ->
                if (target.waiting.isEmpty()) return@forEach
                // Until it answered everything else, how much it takes is not known.
                if (!target.silent && (target.onItsWay > 0 || (target.lastPutOff?.elapsedNow() ?: Duration.INFINITE) < pause(target.fruitless))) return@forEach
                target.fruitless = if (target.taken > 0) 0 else target.fruitless + 1
                if (target.silent || target.fruitless > MAX_FRUITLESS) {
                    if (!target.silent) out.add(url)
                    target.silent = true
                    target.waiting.forEach { lost.add(it to url) }
                    return@forEach
                }
                val batch = minOf(target.waiting.size, maxOf(PROBE, target.taken * 2))
                target.taken = 0
                target.lastSign = clock.markNow()
                due[url] =
                    List(batch) { target.waiting.removeFirst() }.mapNotNull { id ->
                        val entry = entries[id]
                        entry?.deliveryTo(url)?.waiting = false
                        entry?.event
                    }
            }
        }
        out.forEach { listener.onTargetOut(it, Out.THROTTLED) }
        lost.forEach { (id, target) -> settle(id, target, null) }
        return due
    }

    private fun pause(fruitless: Int): Duration = (putOffPauseMs shl fruitless).milliseconds

    // Under [lock].
    private fun Delivery.waitFor(
        state: Target,
        id: HexKey,
    ) {
        putOff = true
        notOwedSince = null
        if (!waiting) {
            waiting = true
            state.waiting.addLast(id)
        }
    }

    /** The client stopped trying to deliver [id] to [target]. */
    fun gaveUp(
        id: HexKey,
        target: NormalizedRelayUrl,
    ) {
        val unreachable =
            lock.withLock {
                val state = targets[target]
                val pending = entries[id]?.deliveryTo(target)
                if (state == null || pending == null || state.silent) return@withLock false
                // One event may be too much for a relay. A run of them, or one that never even reached
                // the socket, is a relay that is gone.
                (++state.lostInARow >= LOST_IN_A_ROW || !pending.sent).also { if (it) state.silent = true }
            }
        if (unreachable) listener.onTargetOut(target, Out.SILENT)
        settle(id, target, null)
    }

    /** Waits until every event is settled. Ends on its own: a target that stops answering is given up. */
    suspend fun drain() {
        while (lock.withLock { entries.isNotEmpty() }) awaitChange()
    }

    /** Waits for an event to leave the window; when none does, gives up on what never will. */
    private suspend fun awaitChange() {
        if (withTimeoutOrNull(TEND_MS) { roomFreed.receive() } == null) tend()
    }

    private fun tend() {
        giveUpSilentTargets()
        giveUpWhatTheClientForgot()
    }

    /**
     * The targets most of the full window waits for, while another target of the copy has next to
     * nothing left to answer.
     */
    private fun targetsHoldingOthersBack(): List<Target> =
        lock.withLock {
            val going = targets.values.filter { !it.silent && !it.aside }
            if (going.none { it.outstanding * 4 < room }) return@withLock emptyList()
            going.filter { it.outstanding * 2 > room }
        }

    /** Books [waited] to [holding], and sets aside the ones that have cost too much of it. */
    private fun setAside(
        holding: List<Target>,
        waited: Duration,
    ) {
        if (holding.isEmpty()) return
        val out = ArrayList<NormalizedRelayUrl>()
        lock.withLock {
            val soFar = firstAdmit?.elapsedNow() ?: Duration.ZERO
            holding.forEach { target ->
                target.held += waited
                if (target.aside || target.silent || asideCount >= MAX_ASIDE) return@forEach
                if (target.held < lagMs.milliseconds || target.held * 2 < soFar) return@forEach
                target.aside = true
                asideCount++
                targets.forEach { (url, t) -> if (t === target) out.add(url) }
            }
            if (out.isNotEmpty()) entries.values.forEach { it.freeRoomIfAside() }
        }
        out.forEach {
            Log.d(TAG) { "${it.url} is much slower than the others: the rest goes to it later" }
            listener.onTargetOut(it, Out.BEHIND)
        }
    }

    private fun giveUpSilentTargets() {
        val lost = ArrayList<Pair<HexKey, NormalizedRelayUrl>>()
        val out = ArrayList<NormalizedRelayUrl>()
        lock.withLock {
            targets.forEach { (url, target) ->
                if (target.onItsWay == 0 || target.lastSign.elapsedNow().inWholeMilliseconds < silenceMs + target.backOffMs) return@forEach
                Log.w(TAG) { "${url.url} answered nothing for ${silenceMs}ms with ${target.outstanding} events outstanding: sending it no more" }
                target.silent = true
                out.add(url)
                entries.forEach { (id, entry) -> if (entry.deliveryTo(url) != null) lost.add(id to url) }
            }
        }
        out.forEach { listener.onTargetOut(it, Out.SILENT) }
        lost.forEach { (id, target) -> settle(id, target, null) }
    }

    /**
     * Settles the pairs that are no longer in the client's outbox and got no answer. The client
     * clears its outbox before it tells its listeners why, so each gets [SETTLE_MS] for that.
     * One that was never sent either is a relay the client refuses to write to (a blocked one).
     */
    private fun giveUpWhatTheClientForgot() {
        val lost = ArrayList<Pair<HexKey, NormalizedRelayUrl>>()
        val refused = HashSet<NormalizedRelayUrl>()
        lock.withLock { entries.keys.toList() }.forEach { id ->
            val owed = owedTo(id).orEmpty()
            lock.withLock {
                entries[id]?.pending?.forEach { delivery ->
                    if (delivery.waiting || delivery.target in owed) {
                        delivery.notOwedSince = null
                        return@forEach
                    }
                    val since = delivery.notOwedSince ?: clock.markNow().also { delivery.notOwedSince = it }
                    if (since.elapsedNow().inWholeMilliseconds < SETTLE_MS) return@forEach
                    if (!delivery.sent) refused.add(delivery.target)
                    lost.add(id to delivery.target)
                }
            }
        }
        refused.forEach { target ->
            val first = lock.withLock { targets[target]?.let { t -> !t.silent.also { t.silent = true } } == true }
            if (first) listener.onTargetOut(target, Out.SILENT)
        }
        lost.forEach { (id, target) -> settle(id, target, null) }
    }

    /** Ends the pair, once: a pair already settled is left alone. A null [outcome] is no answer. */
    private fun settle(
        id: HexKey,
        target: NormalizedRelayUrl,
        outcome: CopyOutcome?,
    ) {
        var firstSent = false
        var verdict = outcome
        var end = End.ANSWERED
        var said = ""
        // The delivery's own hold is released below, after the listener calls.
        val entry =
            lock.withLock {
                val entry = entries[id] ?: return
                val delivery = entry.deliveryTo(target) ?: return
                // An answer can get here before the socket's writer reports the send.
                if (outcome != null) firstSent = delivery.markSent()
                if (verdict == null) {
                    if (delivery.refusedForNow) verdict = CopyOutcome.REFUSED else end = if (delivery.putOff) End.PUT_OFF else End.LOST
                }
                said = delivery.said
                entry.pending.remove(delivery)
                targets[target]?.let {
                    it.outstanding--
                    if (delivery.waiting) it.waiting.remove(id)
                }
                entry.freeRoomIfAside()
                entry
            }
        if (firstSent) listener.onSent(id, target)
        verdict?.let { listener.onAnswer(id, target, it, entry.source) }
        if (verdict == CopyOutcome.REFUSED || end == End.PUT_OFF) listener.onTurnedDown(target, said, forNow = end == End.PUT_OFF)
        entry.onEnd?.invoke(target, end)
        release(id, entry)
    }

    /** Drops one of [entry]'s holds; the last one takes it out of the window. */
    private fun release(
        id: HexKey,
        entry: Entry,
    ) {
        if (lock.withLock { --entry.holds > 0 }) return
        // Before the event leaves: it may come back in, for another walk's targets.
        listener.onSettled(id)
        lock.withLock {
            entries.remove(id)
            entry.freeRoom()
        }
        entry.gone?.complete()
        roomFreed.trySend(Unit)
    }

    // Under [lock].
    private fun Entry.freeRoomIfAside() {
        if (pending.isNotEmpty() && pending.all { targets[it.target]?.aside == true }) {
            freeRoom()
            roomFreed.trySend(Unit)
        }
    }

    // Under [lock].
    private fun Entry.freeRoom() {
        if (!counted) return
        counted = false
        room--
        this@CopyWindow.bytes -= bytes
    }

    // Under [lock].
    private fun Entry.deliveryTo(target: NormalizedRelayUrl) = pending.firstOrNull { it.target == target }

    // Under [lock]. True the first time.
    private fun Delivery.markSent(): Boolean = !sent.also { sent = true }

    // Under [lock].
    private fun Target.heard(backOff: Long = 0) {
        lastSign = clock.markNow()
        backOffMs = backOff
        lostInARow = 0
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

        /** How long a target may keep the others waiting before it is set aside. */
        const val LAG_MS = 10_000L

        /** Each target set aside keeps up to a window of its own in memory; past this many, the copy waits. */
        const val MAX_ASIDE = 3

        /** Events a relay may lose in a row before it counts as gone. */
        const val LOST_IN_A_ROW = 10

        /** How long a target that put events off is left alone, at first. Twice as long each time it takes none. */
        const val PUT_OFF_PAUSE_MS = 2_000L

        /** How often in a row: two minutes in all, as most rate limits are counted per minute. */
        const val MAX_FRUITLESS = 5

        /** Events sent to see whether it takes them again. */
        const val PROBE = 10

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
