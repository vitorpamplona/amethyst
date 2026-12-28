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
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.DEFAULT_STREAM_IN_FLIGHT
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.EventWithJson
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PublishResult
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.publishRawStream
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * One stream of events to many relays at once. The source is read once; each relay has a queue of its
 * own and its own quartz [publishRawStream], with up to [inFlight] events unanswered. A slow relay holds
 * the source back, so nothing piles up.
 *
 * A relay that can't be reached, or is silent for [idleMs] with events outstanding, is cut off and the
 * others go on. From a file that is final: what it lacks can be sent by another run. A [live] source is
 * read only once, so there the relay is tried again, after longer and longer waits, starting with the
 * events it never answered; one it did answer is never sent again. While it is away it keeps nobody
 * waiting: what its queue has no room for is dropped for it, and counted.
 *
 * All of its own work, and every call to [listener], happens one at a time.
 */
class EventFanOut(
    private val client: INostrClient,
    private val listener: Listener,
    private val inFlight: Int = DEFAULT_STREAM_IN_FLIGHT,
    private val idleMs: Long = 30_000,
    private val live: Boolean = false,
    /** How long to wait after so many failures in a row, before a relay of a [live] source is tried again. */
    private val backOffMs: (failures: Int) -> Long = { (1_000L shl (it - 1).coerceAtMost(6)).coerceAtMost(60_000) },
    /**
     * Sends the first event of a connection and waits for its verdict, logging in if the relay asks for
     * it: the stream takes an `auth-required:` refusal as final, and finds the connection authenticated
     * this way.
     */
    private val publishFirst: suspend (event: Event, relay: NormalizedRelayUrl, timeoutSecs: Long) -> PublishResult?,
) {
    interface Listener {
        /** The one verdict on an event sent to [relay]; a transport failure when it gave none. */
        fun onResult(
            relay: NormalizedRelayUrl,
            result: PublishResult,
        )

        /** [relay] was cut off for [reason]. It is tried again after [retryInMs], or not at all when that is null. */
        fun onCutOff(
            relay: NormalizedRelayUrl,
            reason: String,
            retryInMs: Long?,
        ) {}

        /** The queue of [relay], which is away, is full: from here on it misses events. */
        fun onMissing(relay: NormalizedRelayUrl) {}

        /** [relay] answers again. */
        fun onBack(relay: NormalizedRelayUrl) {}
    }

    /** One relay's part in the run. */
    inner class Lane internal constructor(
        val relay: NormalizedRelayUrl,
    ) {
        internal val queue = ByteBoundedQueue<EventWithJson>(QUEUE, QUEUE_BYTES, onRoom = { changed.trySend(Unit) }) { it.jsonBytes }

        /** Events taken from the queue that have no verdict yet, oldest first. */
        internal val unsettled = LinkedHashMap<HexKey, Unsettled>()

        /** Cut off, and to be tried again. */
        internal var away = false
        internal var failures = 0
        internal var answered = false
        internal var missing = false

        /** Events sent, each counted once however often it was; every one had its [Listener.onResult]. */
        var sent = 0
            internal set

        /** Events for this relay that were never sent, because it was cut off. */
        var unsent = 0L
            internal set

        /** Whether the relay was cut off for good. */
        var stalled = false
            internal set

        /** Why nothing could be sent: it can't be reached, or never answered an event. */
        var failure: String? = null
            internal set

        /** How often it was cut off and tried again. */
        var retries = 0
            internal set

        internal val working get() = !away && !stalled

        internal suspend fun next(stop: CompletableDeferred<String>? = null): EventWithJson? {
            val item = (if (stop == null) queue.receiveOrNull() else queue.receiveOrNull(stop)) ?: return null
            unsettled.getOrPut(item.event.id) { Unsettled(item) }.copies++
            return item
        }
    }

    /** An event with [copies] of it in the source, [handed] of which went out at least once. */
    internal class Unsettled(
        val item: EventWithJson,
    ) {
        var copies = 0
        var handed = 0

        /** Those that went out on the current connection. */
        var handedNow = 0
    }

    private val lanes = LinkedHashMap<NormalizedRelayUrl, Lane>()

    /** Signalled when a queue has room or a relay's state changed; the feeder waits on it. */
    private val changed = Channel<Unit>(Channel.CONFLATED)
    private val sourceEnded = CompletableDeferred<Unit>()
    private var only: Set<NormalizedRelayUrl>? = null
    private var feeder: Job? = null

    /** Every relay an event went to, in the order they were first named. Read it once [run] returned. */
    val used: List<Lane> get() = lanes.values.toList()

    /**
     * Sends each of [events] to the relays [route] names for it. Returns once all are answered. With
     * [only] those relays can be named, and it stops reading once every one of them is cut off. Once only.
     */
    suspend fun run(
        events: Flow<EventWithJson>,
        only: Set<NormalizedRelayUrl>?,
        route: (Event) -> Set<NormalizedRelayUrl>,
    ) = withContext(Dispatchers.Default.limitedParallelism(1)) {
        this@EventFanOut.only = only
        coroutineScope {
            val scope = this
            feeder =
                launch {
                    try {
                        only?.forEach { laneOf(scope, it) }
                        events.collect { item -> route(item.event).forEach { offer(laneOf(scope, it), item) } }
                    } finally {
                        sourceEnded.complete(Unit)
                        lanes.values.forEach { it.queue.close() }
                    }
                }
        }
    }

    private suspend fun offer(
        lane: Lane,
        item: EventWithJson,
    ) {
        while (true) {
            if (lane.stalled) {
                lane.unsent++
                return
            }
            if (lane.queue.trySend(item)) return
            // With every relay away there is nobody to go on for, so the source waits.
            if (lane.away && lanes.values.any { it.working }) {
                lane.unsent++
                if (!lane.missing) listener.onMissing(lane.relay)
                lane.missing = true
                return
            }
            changed.receive()
        }
    }

    private fun laneOf(
        scope: CoroutineScope,
        relay: NormalizedRelayUrl,
    ): Lane =
        lanes.getOrPut(relay) {
            Lane(relay).also { lane ->
                scope.launch {
                    // Held for the whole run: between two bursts of a live source the relay stays connected and authenticated.
                    client.keepConnected(relay)
                    try {
                        deliver(lane)
                    } finally {
                        client.releaseConnection(relay)
                    }
                    // The feeder may be waiting for room in this queue: keep it empty until the source ends.
                    while (lane.queue.receiveOrNull() != null) lane.unsent++
                }
            }
        }

    /** Until the source ends and all is answered, or the relay is cut off for good. */
    private suspend fun deliver(lane: Lane) {
        var lastTry = false
        while (true) {
            val sentBefore = lane.sent
            val reason = connection(lane) ?: return
            if (lane.sent > sentBefore) lastTry = false
            lane.failures++
            val wait = backOffMs(lane.failures)
            if (!live || lastTry || lane.failures > MAX_FAILURES || (sourceEnded.isCompleted && !lane.answered)) return giveUp(lane, reason)

            lane.away = true
            lane.retries++
            stateChanged()
            listener.onCutOff(lane.relay, reason, wait)
            if (withTimeoutOrNull(wait) { sourceEnded.await() } != null) {
                // Nothing more comes, so nothing is worth a long wait.
                if (!lane.answered) return giveUp(lane, reason)
                delay(wait.coerceAtMost(LAST_WAIT_MS))
                lastTry = true
            }
        }
    }

    /** Sends what the relay has not answered yet, then what comes. Null when that was all, else why it stopped. */
    private suspend fun connection(lane: Lane): String? {
        lane.unsettled.values.forEach { it.handedNow = 0 }
        val again = ArrayDeque(lane.unsettled.values.flatMap { left -> List(left.copies) { left.item } })
        val first = again.removeFirstOrNull() ?: lane.next() ?: return null
        val answer = publishFirst(first.event, lane.relay, (idleMs / 1000).coerceAtLeast(1)) ?: PublishResult(false, PublishResult.NO_RESPONSE)
        settle(lane, first.event.id, answer)
        if (answer.isTransportFailure) return answer.message
        if (lane.away) {
            lane.away = false
            lane.missing = false
            stateChanged()
            listener.onBack(lane.relay)
        }

        val gone = CompletableDeferred<String>()
        val rest =
            flow {
                while (!gone.isCompleted) emit(again.removeFirstOrNull() ?: lane.next(gone) ?: break)
            }
        val result =
            client.publishRawStream(lane.relay, rest, inFlight, idleMs) { event, verdict ->
                settle(lane, event.id, verdict)
                // The pool gave the event up: the connection is gone, and the rest would go the same way.
                if (live && verdict.isTransportFailure) gone.complete(verdict.message)
            }
        return when {
            result.stalled -> PublishResult.NO_RESPONSE
            gone.isCompleted -> PublishResult.DISCONNECTED
            else -> null
        }
    }

    private fun settle(
        lane: Lane,
        id: HexKey,
        verdict: PublishResult,
    ) {
        val event = lane.unsettled[id] ?: return
        if (verdict.isTransportFailure) {
            event.handedNow++
            event.handed = maxOf(event.handed, event.handedNow)
            // To be sent again, so it has no verdict yet.
            if (live) return
        } else {
            lane.answered = true
            lane.failures = 0
        }
        event.handed = (event.handed - 1).coerceAtLeast(0)
        if (--event.copies == 0) lane.unsettled.remove(id)
        lane.sent++
        listener.onResult(lane.relay, verdict)
    }

    private fun giveUp(
        lane: Lane,
        reason: String,
    ) {
        lane.unsettled.values.forEach { left ->
            repeat(left.handed) {
                lane.sent++
                listener.onResult(lane.relay, PublishResult(false, PublishResult.NO_RESPONSE))
            }
            // Taken from the queue, and the relay was cut off before it went out.
            lane.unsent += left.copies - left.handed
        }
        lane.unsettled.clear()
        lane.away = false
        lane.stalled = true
        if (!lane.answered) lane.failure = reason
        stateChanged()
        listener.onCutOff(lane.relay, reason, null)
    }

    /** Stops reading when no relay is left, or none ever answered: a wrong address is no outage to wait out. */
    private fun stateChanged() {
        changed.trySend(Unit)
        val named = only ?: return
        if (lanes.size == named.size && (lanes.values.all { it.stalled } || lanes.values.none { it.working || it.answered })) feeder?.cancel()
    }

    private companion object {
        /** Events waiting per relay, beyond those unanswered. */
        const val QUEUE = 1_024
        const val QUEUE_BYTES = 8L * 1024 * 1024

        /** Failures in a row, some five minutes of them, before a relay is given up on. */
        const val MAX_FAILURES = 10

        /** Between a relay's failure and its last try, once the source has ended. */
        const val LAST_WAIT_MS = 1_000L
    }
}
