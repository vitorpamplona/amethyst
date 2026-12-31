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
package com.vitorpamplona.amethyst.commons.relayClient.connectionlimit

import com.vitorpamplona.amethyst.commons.util.KmpLock
import com.vitorpamplona.amethyst.commons.util.withLock
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocket
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebSocketListener
import com.vitorpamplona.quartz.nip01Core.relay.sockets.WebsocketBuilder
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Finds out how many sockets a browser lets the page have, and shares them out among the relays.
 *
 * A browser never says that it refused a socket: the dial fails like one to a dead relay (Brave Shields
 * does it from the 31st). Taken for that, healthy relays were backed off and parked, and which relays the
 * user got was chance.
 *
 * **Finding it.** A dial that fails soon, with more sockets in use than were ever open together, is
 * suspect. A second socket to a relay that is connected right now settles it ([probe]): when that is
 * refused too, while the relay still answers another way, it is the browser. Until then nothing is held
 * back: where there is no limit the only trace of this class is that second socket now and then, and a
 * failed dial that is reported once it answered.
 *
 * **Sharing it.** Under a limit, relays of the pool dial in turn ([pump]). The [RelayPriorities] fill most
 * places for good. The others go round: a relay keeps one for [LEASE_MS], then the one that waited longest
 * gets it, so every relay is read sooner or later. What the user sent and the relays they just opened
 * something on don't wait that long. A relay held back is one whose builder says it can't connect yet:
 * no failure, no backoff, no parking.
 *
 * [forPool] is for the app's relay client. [onDemand] is for side clients, crawls and the user's own
 * checks: never told to wait through `canConnect`, their dials queue inside the socket instead.
 */
class RelaySocketBudget(
    private val gauge: SocketGauge,
    private val scope: CoroutineScope,
    private val cause: (limit: Int) -> ConnectionLimit.Cause,
    /** Whether the page has a network: without one every dial fails at once, and says nothing. */
    private val isOnline: () -> Boolean = { true },
    /** Whether a relay is worth a permanent place now: false for one that keeps failing. */
    private val isUsable: (NormalizedRelayUrl) -> Boolean = { true },
    /** The same for a relay that only the follows write on: false too for one that was only ever seen failing. */
    private val isProven: (NormalizedRelayUrl) -> Boolean = isUsable,
    /** Whether the relay's server answers without a socket: when it doesn't either, the network is gone and not the places. */
    private val answers: suspend (NormalizedRelayUrl) -> Boolean = { true },
    /** Whether the pool still wants this relay. */
    private val isWanted: (NormalizedRelayUrl) -> Boolean = { true },
    /** Whether something the user sent waits for this relay. */
    private val hasUnsent: (NormalizedRelayUrl) -> Boolean = { false },
    /** These relays may dial now: forget their backoffs and reconnect the pool. */
    private val redial: (List<NormalizedRelayUrl>) -> Unit,
    private val nowMs: () -> Long = { TimeUtils.nowMillis() },
) {
    private val lock = KmpLock()

    // Everything below is under [lock]; listeners and sockets are called outside of it.
    private val holders = LinkedHashSet<BudgetedSocket>()
    private var limit: Int? = null
    private var mostOpen = 0
    private var probedInUse = 0
    private var probedAtMs = 0L
    private var probing: Deferred<Boolean?>? = null

    /** The places taken when the last second socket was answered, its own among them. */
    private var inUseAtAnswer = 0

    /** The pool's relays held back: when each first asked, and when it last did. */
    private val waiting = LinkedHashMap<NormalizedRelayUrl, Waiting>()
    private val granted = HashMap<NormalizedRelayUrl, Long>()
    private val lastServed = HashMap<NormalizedRelayUrl, Long>()
    private val queue = ArrayDeque<BudgetedSocket>()

    /** The pool's relays that dropped a connection soon after it opened. */
    private val rests = HashMap<NormalizedRelayUrl, Rest>()

    private var priorities = RelayPriorities.EMPTY
    private var permanent: Set<NormalizedRelayUrl> = emptySet()
    private var permanentAtMs: Long? = null
    private var recheckAtMs = 0L

    private var ticker: Job? = null
    private var pumpAsked = false

    private val found = MutableStateFlow<ConnectionLimit?>(null)

    /** The limit once found, for the user; null while there is none. */
    val connectionLimit: StateFlow<ConnectionLimit?> = found.asStateFlow()

    private class Waiting(
        val sinceMs: Long,
        var askedMs: Long,
    )

    private class Rest(
        val untilMs: Long,
        val lengthMs: Long,
    )

    /** Whose relays come first. Only read under a limit. */
    fun setPriorities(new: RelayPriorities) {
        lock.withLock {
            priorities = new
            permanentAtMs = null
        }
        askPump()
    }

    fun forPool(inner: WebsocketBuilder): WebsocketBuilder =
        object : WebsocketBuilder {
            override fun build(
                url: NormalizedRelayUrl,
                out: WebSocketListener,
            ): WebSocket = BudgetedSocket(url, inner, out, inPool = true)

            override fun canConnect(url: NormalizedRelayUrl) = inner.canConnect(url) && mayDial(url)
        }

    fun onDemand(inner: WebsocketBuilder): WebsocketBuilder =
        object : WebsocketBuilder {
            override fun build(
                url: NormalizedRelayUrl,
                out: WebSocketListener,
            ): WebSocket = BudgetedSocket(url, inner, out, inPool = false)

            override fun canConnect(url: NormalizedRelayUrl) = inner.canConnect(url)
        }

    private fun mayDial(url: NormalizedRelayUrl): Boolean {
        val may =
            lock.withLock {
                if (limit == null || url in granted) return true
                val now = nowMs()
                val asked = waiting[url]
                if (asked == null) waiting[url] = Waiting(now, now) else asked.askedMs = now
                false
            }
        askPump()
        return may
    }

    // ---- Sharing the places ----

    /** Runs [pump] in a moment, once for all who ask meanwhile. */
    private fun askPump() {
        lock.withLock {
            if (limit == null || pumpAsked) return
            pumpAsked = true
        }
        scope.launch {
            delay(PUMP_DELAY_MS)
            lock.withLock { pumpAsked = false }
            pump()
        }
    }

    /** Hands out the free places, and takes back those whose turn is over. */
    private fun pump() {
        val dials = ArrayList<NormalizedRelayUrl>()
        val starts = ArrayList<BudgetedSocket>()
        val evicted = ArrayList<BudgetedSocket>()
        lock.withLock {
            val limit = limit ?: return
            val now = nowMs()
            granted.entries.removeAll { now - it.value > GRANT_MS }
            waiting.entries.removeAll { now - it.value.askedMs > FORGET_WAITING_MS || !isWanted(it.key) }
            refreshPermanent(limit, now)

            // A dial on its way into the browser is not in its count yet, so the larger of the two.
            var free = limit - maxOf(gauge.inUse(), holders.size) - granted.size
            var closing = gauge.closing()

            /** Makes room by ending the oldest turn of those that [mayEnd]; false when there is none, and no place on its way. */
            fun takeBack(mayEnd: (BudgetedSocket) -> Boolean): Boolean {
                if (closing > 0) {
                    closing--
                    return true
                }
                val victim = rotating().filter(mayEnd).minByOrNull { it.sinceMs } ?: return false
                holders.remove(victim)
                evicted.add(victim)
                return true
            }

            fun isPastDelivery(socket: BudgetedSocket) = now - socket.sinceMs >= DELIVERY_MS

            fun hasDelivered(socket: BudgetedSocket) = isPastDelivery(socket) || !hasUnsent(socket.url)

            fun give(url: NormalizedRelayUrl) {
                free--
                granted[url] = now
                waiting.remove(url)
                dials.add(url)
            }

            for (url in permanent) {
                if (url !in waiting || isResting(url, now)) continue
                if (free > 0) give(url) else takeBack { true }
            }
            // Urls and not entries: outside the JVM an entry can't be read once the map has changed.
            val (toDeliver, toRead) = waiting.keys.filter { it !in permanent && !isResting(it, now) }.partition(hasUnsent)
            // What the user sent doesn't wait for a turn, only for others like it to be delivered.
            for (url in toDeliver) {
                if (free > 0) give(url) else takeBack(::hasDelivered)
            }
            // Side clients share what the permanent relays leave, even while some of those are down. One place
            // stays with the pool while it needs any: a crawl keeps all it can get for minutes.
            val forPool = if (toDeliver.isNotEmpty() || toRead.isNotEmpty() || rotating().any()) 1 else 0
            var side = (limit - permanent.size - forPool).coerceAtLeast(1) - holders.count { !it.inPool }
            while (queue.isNotEmpty() && side > 0) {
                if (free <= 0) {
                    repeat(minOf(queue.size, side)) { takeBack(::hasDelivered) }
                    break
                }
                free--
                side--
                val next = queue.removeFirst()
                holders.add(next)
                starts.add(next)
            }
            // Then a relay asked for just now, the last one first: most likely the user opened something on it.
            val (justAsked, inTurn) = toRead.partition { it !in lastServed && now - (waiting[it]?.sinceMs ?: 0L) < JUST_ASKED_MS }
            for (url in justAsked.asReversed()) {
                if (free > 0) {
                    give(url)
                } else if (!takeBack(::isPastDelivery)) {
                    break
                }
            }
            // Hundreds may wait, so they are put in order only when a place can change hands.
            if (free > 0 || closing > 0 || rotating().any { now - it.sinceMs >= LEASE_MS }) {
                for (url in inTurn.sortedWith(compareBy({ lastServed[it] ?: 0L }, { waiting[it]?.sinceMs }))) {
                    if (free > 0) {
                        give(url)
                    } else if (!takeBack { now - it.sinceMs >= LEASE_MS }) {
                        break
                    }
                }
            }
        }
        // The browser frees a place when the close is over: that asks for the next round.
        evicted.forEach { it.endTurn() }
        starts.forEach { it.dial() }
        if (dials.isNotEmpty()) redial(dials)
    }

    private fun isResting(
        url: NormalizedRelayUrl,
        now: Long,
    ) = rests[url]?.let { now < it.untilMs } == true

    /**
     * Leaves a relay alone that dropped its connection after [livedMs], for longer each time. The relay
     * client has a backoff for that, but asks here before it looks at it, and a turn clears it.
     */
    private fun restAfter(
        url: NormalizedRelayUrl,
        livedMs: Long,
    ) = lock.withLock {
        if (limit == null || livedMs >= STABLE_MS) {
            rests.remove(url)
        } else {
            val length = rests[url]?.let { minOf(it.lengthMs * 2, LONGEST_REST_MS) } ?: FIRST_REST_MS
            rests[url] = Rest(nowMs() + length, length)
        }
    }

    /** Forgets what is only kept for relays the pool wants: one it asks for again later is new again. */
    private fun forgetUnwanted() =
        lock.withLock {
            lastServed.keys.removeAll { !isWanted(it) }
            rests.entries.removeAll { nowMs() >= it.value.untilMs && !isWanted(it.key) }
        }

    /** The pool's sockets that hold a place for a while only. */
    private fun rotating() = holders.asSequence().filter { it.inPool && it.url !in permanent }

    private fun refreshPermanent(
        limit: Int,
        now: Long,
    ) {
        val last = permanentAtMs
        if (last != null && now - last < PERMANENT_REFRESH_MS) return
        permanentAtMs = now
        val places = limit - rotatingPlaces(limit)
        // However many relays the user lists, a third of the places is for the people they follow.
        val essential = priorities.essential.filter(isUsable).take(places * 2 / 3)
        val worthIt = RelayPriorities(LinkedHashSet(essential), priorities.coverage.filterKeys(isProven))
        permanent = LinkedHashSet(worthIt.permanentRelays(places))
    }

    /** Every few seconds at most: the count follows every place that changes hands, and nobody can read that. */
    private fun report() {
        found.value =
            lock.withLock {
                limit?.let { ConnectionLimit(it, waiting.keys.count { url -> isUsable(url) } + queue.size, cause(it)) }
            }
    }

    /** The browser is done with a socket: its place is free. */
    fun placeFreed() = askPump()

    private fun applyLimit(new: Int) {
        lock.withLock {
            if (limit == new) return
            Log.i(TAG) { "The browser allows $new sockets" }
            if (limit == null) recheckAtMs = nowMs() + FIRST_RECHECK_MS
            limit = new
            permanentAtMs = null
            if (ticker == null) {
                ticker =
                    scope.launch {
                        while (true) {
                            delay(TICK_MS)
                            recheck()
                            forgetUnwanted()
                            pump()
                            report()
                        }
                    }
            }
        }
        report()
        askPump()
    }

    private fun liftLimit() {
        val held =
            lock.withLock {
                limit = null
                ticker?.cancel()
                ticker = null
                granted.clear()
                rests.clear()
                waiting.keys.toList().also { waiting.clear() }
            }
        Log.i(TAG) { "The browser allows more sockets now" }
        report()
        val queued = lock.withLock { queue.toList().also { holders.addAll(it) }.also { queue.clear() } }
        queued.forEach { it.dial() }
        if (held.isNotEmpty()) redial(held)
    }

    /** Now and then, with every place taken, asks again: the limit may be gone, or never have been one. */
    private suspend fun recheck() {
        val limit =
            lock.withLock {
                val now = nowMs()
                if (now < recheckAtMs) return
                // Not while a place is about to be free: the second socket would get that one.
                limit?.takeIf { gauge.inUse() >= it && gauge.closing() == 0 }.also { if (it != null) recheckAtMs = now + RECHECK_MS }
            } ?: return
        if (isOnline() && probe() == false && inUseAtAnswer > limit) liftLimit()
    }

    // ---- Finding the limit ----

    /** Whether the browser refused [socket], whose dial just failed. Suspends only where that is possible. */
    private suspend fun wasRefused(socket: BudgetedSocket): Boolean {
        val tookMs = nowMs() - (socket.dialedAtMs ?: return false)
        if (tookMs > REFUSED_WITHIN_MS || !isOnline()) return false
        // The browser counts the failed socket for a moment longer.
        delay(SETTLE_MS)
        val others = gauge.inUse()
        val suspect =
            lock.withLock {
                val limit = limit
                when {
                    others < SMALLEST_LIMIT -> false
                    limit != null -> others >= limit - SUSPECT_MARGIN
                    else -> others + 1 > mostOpen
                } && (others > probedInUse || nowMs() - probedAtMs > PROBE_AGAIN_MS)
            }
        if (!suspect) return false
        val limitBefore = lock.withLock { limit }
        val refused = probe()
        if (refused == true && limitBefore != null) {
            // Under a known limit the places are full again right away, so that alone says nothing about
            // this dial: it was refused if they were full when it was made, or are fewer than was thought.
            return socket.inUseAtDial >= limitBefore || lock.withLock { limit?.let { it < limitBefore } == true }
        }
        if (refused == false) {
            lock.withLock {
                probedInUse = maxOf(gauge.inUse(), others)
                probedAtMs = nowMs()
            }
        }
        return refused == true
    }

    /**
     * Opens a second socket to a relay that is connected: true when it is refused, which only the browser
     * would do, and false when it opens. Asks two relays before it says so, since one may allow each
     * reader a single connection. Null when there was no connected relay to ask. One runs at a time, in
     * the budget's own scope: whoever asked first may be gone before the answer.
     */
    private suspend fun probe(): Boolean? =
        lock
            .withLock {
                probing ?: scope.async(start = CoroutineStart.LAZY) { askConnectedRelays() }.also { probing = it }
            }.await()

    private suspend fun askConnectedRelays(): Boolean? {
        try {
            withTimeoutOrNull(PROBE_WAIT_MS) {
                while (openHolders().size < PROBES) delay(PROBE_POLL_MS)
            }
            val asked = openHolders().shuffled().take(PROBES)
            if (asked.isEmpty()) return null
            val before = gauge.inUse()
            if (asked.any { opensAgain(it) }) return false
            if (asked.none { answers(it.url) }) return null
            val inUse = gauge.inUse()
            // Under a known limit places come and go all the time: full is the most it held around the refusal.
            applyLimit(maxOf(inUse, lock.withLock { if (limit == null) mostOpen else before }))
            return true
        } finally {
            lock.withLock { probing = null }
        }
    }

    private fun openHolders() = lock.withLock { holders.filter { it.isOpen } }

    private suspend fun opensAgain(connected: BudgetedSocket): Boolean {
        val opened = CompletableDeferred<Boolean>()
        val socket =
            connected.builder.build(
                connected.url,
                object : WebSocketListener {
                    override fun onOpen(
                        pingMillis: Int,
                        compression: Boolean,
                    ) {
                        opened.complete(true)
                    }

                    override suspend fun onMessage(text: String) = Unit

                    override fun onClosed(
                        code: Int,
                        reason: String,
                    ) {
                        opened.complete(false)
                    }

                    override fun onFailure(
                        t: Throwable,
                        code: Int?,
                        response: String?,
                    ) {
                        opened.complete(false)
                    }
                },
            )
        socket.connect()
        // One that neither opens nor fails was let through by the browser.
        val answer = withTimeoutOrNull(PROBE_ANSWER_MS) { opened.await() } ?: true
        inUseAtAnswer = gauge.inUse()
        socket.disconnect()
        return answer
    }

    /** A socket of the budget: it holds a place from its dial to its end. */
    private inner class BudgetedSocket(
        val url: NormalizedRelayUrl,
        val builder: WebsocketBuilder,
        private val out: WebSocketListener,
        val inPool: Boolean,
    ) : WebSocket,
        WebSocketListener {
        private var inner: WebSocket? = null
        private var ended = false
        private var closedHere = false
        private var openedAtMs = 0L
        private var judging: Job? = null
        private var deadline: Job? = null

        /** When it was dialed; null while it waits for a place. */
        var dialedAtMs: Long? = null
            private set
        var sinceMs = 0L
            private set

        /** The places the others took when it was dialed. */
        var inUseAtDial = 0
            private set
        var isOpen = false
            private set

        override fun connect() {
            val wait =
                lock.withLock {
                    if (inPool) granted.remove(url)
                    // Only the pump hands out places: one just freed may be a permanent relay's.
                    if (!inPool && limit != null) {
                        queue.addLast(this)
                        true
                    } else {
                        holders.add(this)
                        false
                    }
                }
            if (wait) {
                deadline =
                    scope.launch {
                        delay(QUEUE_MS)
                        if (lock.withLock { queue.remove(this@BudgetedSocket) }) {
                            fail(IllegalStateException("No free connection: the browser allows ${limit ?: 0}"), null, null)
                        }
                    }
                askPump()
            } else {
                dial()
            }
        }

        fun dial() {
            deadline?.cancel()
            if (ended) return
            val now = nowMs()
            dialedAtMs = now
            sinceMs = now
            inUseAtDial = gauge.inUse()
            lock.withLock {
                inUseAtDial = maxOf(inUseAtDial, holders.size - 1)
                if (inPool) lastServed[url] = now
            }
            inner = builder.build(url, this).also { it.connect() }
        }

        override fun needsReconnect() = !ended && judging == null && inner?.needsReconnect() == true

        override fun send(msg: String) = inner?.send(msg) ?: false

        override fun endedByPeer() = inner?.endedByPeer() ?: false

        override fun disconnect() {
            if (ended) return
            closedHere = true
            val dialed = inner
            if (dialed == null || judging != null) {
                // It never opened: queued, or its failure is being judged.
                end { out.onClosed(CLOSED_NORMALLY, "client disconnect") }
            } else {
                dialed.disconnect()
                // A socket that had already ended without saying so.
                end { out.onClosed(CLOSED_NORMALLY, "client disconnect") }
            }
        }

        /** Another relay's turn: to the relay client this is a close, after which it asks to dial again. */
        fun endTurn() {
            Log.d(TAG) { "${url.url} gives its place to another relay" }
            disconnect()
        }

        private inline fun end(report: () -> Unit) {
            if (ended) return
            ended = true
            if (inPool && isOpen && !closedHere) restAfter(url, nowMs() - openedAtMs)
            isOpen = false
            judging?.cancel()
            deadline?.cancel()
            lock.withLock {
                holders.remove(this)
                queue.remove(this)
            }
            report()
            askPump()
        }

        private fun fail(
            t: Throwable,
            code: Int?,
            response: String?,
        ) = end { out.onFailure(t, code, response) }

        override fun onOpen(
            pingMillis: Int,
            compression: Boolean,
        ) {
            if (ended) return
            isOpen = true
            openedAtMs = nowMs()
            val open = gauge.open()
            lock.withLock { mostOpen = maxOf(mostOpen, open) }
            out.onOpen(pingMillis, compression)
        }

        override suspend fun onMessage(text: String) = out.onMessage(text)

        override fun onClosed(
            code: Int,
            reason: String,
        ) = end { out.onClosed(code, reason) }

        override fun onFailure(
            t: Throwable,
            code: Int?,
            response: String?,
        ) {
            if (ended) return
            if (isOpen || code != null || response != null || gauge.inUse() < SMALLEST_LIMIT) {
                fail(t, code, response)
                return
            }
            lock.withLock { holders.remove(this) }
            judging =
                scope.launch {
                    val refused = wasRefused(this@BudgetedSocket)
                    judging = null
                    when {
                        ended -> {}

                        !refused -> {
                            fail(t, code, response)
                        }

                        inPool -> {
                            end { out.onClosed(CLOSED_NORMALLY, "the browser refused another connection") }
                        }

                        else -> {
                            inner = null
                            dialedAtMs = null
                            connect()
                        }
                    }
                }
        }
    }

    companion object {
        private const val TAG = "RelaySocketBudget"
        private const val CLOSED_NORMALLY = 1000

        /** No browser stops a page below this, so a failure with fewer sockets is the relay's. */
        const val SMALLEST_LIMIT = 10

        /** A refusal comes in a few milliseconds; the rest is for a page busy with something else. */
        const val REFUSED_WITHIN_MS = 3_000L

        /** How close to a known limit a failure is still suspect: the limit may have been read too high. */
        private const val SUSPECT_MARGIN = 5

        private const val SETTLE_MS = 50L
        private const val PROBES = 2
        private const val PROBE_POLL_MS = 100L
        private const val PROBE_WAIT_MS = 5_000L
        private const val PROBE_ANSWER_MS = 5_000L
        const val PROBE_AGAIN_MS = 60_000L

        private const val PUMP_DELAY_MS = 100L
        private const val GRANT_MS = 5_000L
        private const val TICK_MS = 5_000L

        /** Longer than the pool's keep-alive sweep, which asks for every relay it still wants. */
        private const val FORGET_WAITING_MS = 130_000L

        /** A turn. Longer than the minute after which the relay client takes a connection for a stable one. */
        const val LEASE_MS = 65_000L
        private const val PERMANENT_REFRESH_MS = 30_000L

        /** How long a relay keeps its place to take what the user sent, before another delivery needs it. */
        private const val DELIVERY_MS = 10_000L

        /** How long a relay counts as just asked for. */
        private const val JUST_ASKED_MS = 20_000L

        /** A connection that lasted this long was a good one, as the relay client sees it too. */
        private const val STABLE_MS = 60_000L
        private const val FIRST_REST_MS = 5_000L
        private const val LONGEST_REST_MS = 5 * 60_000L

        /** Sooner than the later ones: a limit that never was should not last. */
        private const val FIRST_RECHECK_MS = 60_000L
        const val RECHECK_MS = 5 * 60_000L
        private const val QUEUE_MS = 30_000L

        /** The places that go round: a fifth, for the relays that are not worth one for good. */
        fun rotatingPlaces(limit: Int): Int = (limit / 5).coerceAtLeast(2)

        /** What side clients can count on while the pool is busy: the places that go round, but for the pool's own. */
        fun sidePlaces(limit: Int): Int = rotatingPlaces(limit) - 1
    }
}
