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
 * A receipt that arrives meanwhile joins the queue and has the provider asked sooner. When the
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
        var givenUp: Map<String, WeakReference<T>> = emptyMap()
        var running = false
        val arrivals = Channel<Unit>(Channel.CONFLATED)
    }

    private val lock = KmpLock()
    private val queues = HashMap<String, Queue<T>>()

    fun add(
        lnurlpUrl: String,
        eventId: String,
        receipt: T,
    ) {
        val started =
            lock.withLock {
                val queue = queues.getOrPut(lnurlpUrl) { Queue() }
                val starts = !queue.running
                if (starts) {
                    queue.running = true
                    queue.givenUp.forEach { (id, ref) -> ref.get()?.let { queue.waiting[id] = it } }
                    queue.givenUp = emptyMap()
                }
                queue.waiting[eventId] = receipt
                if (queue.waiting.size > MAX_WAITING) queue.waiting.remove(queue.waiting.keys.first())
                if (!starts) queue.arrivals.trySend(Unit)
                if (starts) queue else null
            } ?: return

        scope().launch {
            try {
                ask(lnurlpUrl, started)
            } finally {
                giveUp(lnurlpUrl, started)
            }
        }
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
            delay(RETRY_AFTER.first())
            // A new receipt asks sooner and doesn't use up a retry.
            val arrived = withTimeoutOrNull(pause - RETRY_AFTER.first()) { queue.arrivals.receive() } != null
            if (!arrived) step++
        }
    }

    /** The receipts to settle now; null closes the queue, in the lock, so no arrival is missed. */
    private fun takeOrClose(
        url: String,
        queue: Queue<T>,
    ): List<T>? {
        if (queue.waiting.isEmpty()) {
            queue.running = false
            queues.remove(url)
            return null
        }
        return queue.waiting.values.toList().also { queue.waiting.clear() }
    }

    private fun giveUp(
        url: String,
        queue: Queue<T>,
    ) = lock.withLock {
        // Closed by [takeOrClose]: the map may already hold another queue for this URL.
        if (queues[url] !== queue) return@withLock
        Log.w(TAG) { "gave up on $url for now; ${queue.waiting.size} zap receipts not credited" }
        queue.running = false
        queue.givenUp = queue.waiting.mapValues { WeakReference(it.value) }
        queue.waiting.clear()
    }

    companion object {
        private const val TAG = "ZP"

        /** A bound for a spammed recipient whose provider is down; the oldest go first. */
        const val MAX_WAITING = 2_000

        /** About three quarters of an hour in all. The first is also the least time between two requests. */
        val RETRY_AFTER = listOf(5.seconds, 30.seconds, 2.minutes, 10.minutes, 30.minutes)
    }
}
