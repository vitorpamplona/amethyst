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
package com.vitorpamplona.amethyst.commons.service.zaps

import com.vitorpamplona.amethyst.commons.util.KmpLock
import com.vitorpamplona.amethyst.commons.util.WeakReference
import com.vitorpamplona.amethyst.commons.util.withLock
import com.vitorpamplona.quartz.nip57Zaps.validate.LnurlEndpointInfo
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * Zap receipts waiting for their recipient's LNURL provider to answer, one queue per provider URL.
 *
 * Every receipt to one person needs the same answer, so one failed request used to lose all the
 * receipts that waited on it: nothing asked again, and a relay that sent them again found them
 * already in the cache. Here one coroutine per URL asks, and asks again after a growing pause
 * ([RETRY_AFTER]) until it has the answer; then it gives every waiting receipt to [settle].
 *
 * A receipt that arrives meanwhile joins the queue and has the provider asked sooner, at most
 * once every [MAX_GAP] after the first few: a popular user's dead provider would be asked all day. When the
 * pauses run out the queue lets go of its receipts (it keeps them weakly, so a dead provider pins
 * no memory), and the next receipt for that URL starts over with whatever is still in the cache.
 */
internal class PendingZapReceipts<T : Any>(
    private val scope: () -> CoroutineScope,
    private val resolve: suspend (lnurlpUrl: String) -> LnurlEndpointInfo?,
    private val settle: (lnurlpUrl: String, waiting: List<T>, info: LnurlEndpointInfo) -> Unit,
) {
    private class Queue<T : Any> {
        /** Waiting receipts by event id; an insertion-ordered map, oldest first. */
        val waiting = LinkedHashMap<String, T>()
        val arrivals = Channel<Unit>(Channel.CONFLATED)
    }

    private val lock = KmpLock()

    /** The URLs being asked. */
    private val queues = HashMap<String, Queue<T>>()

    /** What the URLs given up on still lacked, the longest ago first. */
    private val givenUp = LinkedHashMap<String, Map<String, WeakReference<T>>>()

    /** How many URLs this holds anything for. */
    internal val remembered: Int get() = lock.withLock { queues.size + givenUp.size }

    fun add(
        lnurlpUrl: String,
        eventId: String,
        receipt: T,
    ) {
        val started =
            lock.withLock {
                val running = queues[lnurlpUrl]
                val queue = running ?: Queue<T>().also { queues[lnurlpUrl] = it }
                if (running == null) {
                    givenUp.remove(lnurlpUrl)?.forEach { (id, ref) -> ref.get()?.let { queue.waiting[id] = it } }
                } else {
                    queue.arrivals.trySend(Unit)
                }
                queue.waiting[eventId] = receipt
                if (queue.waiting.size > MAX_WAITING) queue.waiting.remove(queue.waiting.keys.first())
                if (running == null) queue else null
            } ?: return

        // Not a finally in the coroutine: in a scope that has ended its body never runs, and the
        // queue left behind would take every later receipt without asking anyone.
        scope().launch { ask(lnurlpUrl, started) }.invokeOnCompletion { giveUp(lnurlpUrl, started) }
    }

    private suspend fun ask(
        url: String,
        queue: Queue<T>,
    ) {
        var step = 0
        while (true) {
            // What arrived before this request is answered by it.
            queue.arrivals.tryReceive()
            val info =
                try {
                    resolve(url)
                } catch (t: Throwable) {
                    currentCoroutineContext().ensureActive()
                    Log.w(TAG, "LNURL lookup failed for $url", t)
                    null
                }

            if (info != null) {
                while (true) {
                    val batch = lock.withLock { takeOrClose(url, queue) } ?: return
                    try {
                        settle(url, batch, info)
                    } catch (t: Throwable) {
                        currentCoroutineContext().ensureActive()
                        Log.w(TAG, "could not settle ${batch.size} zap receipts", t)
                    }
                }
            }

            val pause = RETRY_AFTER.getOrNull(step) ?: return
            Log.w(TAG) { "could not fetch $url; asking again within $pause" }
            val least = RETRY_AFTER[maxOf(step - 1, 0)].coerceAtMost(MAX_GAP)
            delay(least)
            // A new receipt asks sooner, and keeps the queue from giving up.
            val arrived = withTimeoutOrNull(pause - least) { queue.arrivals.receive() } != null
            step = if (arrived) minOf(step + 1, RETRY_AFTER.lastIndex) else step + 1
        }
    }

    /** The receipts to settle now; null closes the queue, in the lock, so no arrival is missed. */
    private fun takeOrClose(
        url: String,
        queue: Queue<T>,
    ): List<T>? {
        if (queue.waiting.isEmpty()) {
            queues.remove(url)
            return null
        }
        return queue.waiting.values
            .toList()
            .also { queue.waiting.clear() }
    }

    private fun giveUp(
        url: String,
        queue: Queue<T>,
    ) = lock.withLock {
        // Closed by [takeOrClose]: the map may already hold another queue for this URL.
        if (queues[url] !== queue) return@withLock
        queues.remove(url)
        Log.w(TAG) { "gave up on $url for now; ${queue.waiting.size} zap receipts not credited" }
        givenUp[url] = queue.waiting.mapValues { WeakReference(it.value) }
        if (givenUp.size > MAX_GIVEN_UP) givenUp.remove(givenUp.keys.first())
    }

    companion object {
        private const val TAG = "ZP"

        /** A bound for a spammed recipient whose provider is down; the oldest go first. */
        const val MAX_WAITING = 2_000

        /** URLs given up on that are remembered, so their receipts can be credited after all. */
        const val MAX_GIVEN_UP = 500

        /** About three quarters of an hour in all. */
        val RETRY_AFTER = listOf(5.seconds, 30.seconds, 2.minutes, 10.minutes, 30.minutes)

        /** The longest a new receipt waits for the next request. */
        val MAX_GAP = 2.minutes
    }
}
