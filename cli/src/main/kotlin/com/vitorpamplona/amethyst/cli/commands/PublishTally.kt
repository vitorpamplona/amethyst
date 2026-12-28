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

import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PublishResult
import java.util.concurrent.atomic.AtomicLong

/** What the relays answered, counted: shared by the OK callbacks and the progress line. */
internal class PublishTally {
    val accepted = AtomicLong()
    val duplicates = AtomicLong()
    val refused = AtomicLong()
    val unanswered = AtomicLong()
    val lastAnswerNs = AtomicLong()
    private val reasons = HashMap<String, Int>()
    private val okMs = LongList()

    fun answered(): Long = accepted.get() + duplicates.get() + refused.get() + unanswered.get()

    /** NIP-01 answers a stored event with `OK true` and a `duplicate:` reason; counted on its own. */
    fun record(ok: PublishResult) {
        if (!ok.isTransportFailure) lastAnswerNs.set(System.nanoTime())
        when {
            ok.isTransportFailure -> unanswered.incrementAndGet()
            ok.message.startsWith("duplicate:") -> duplicates.incrementAndGet()
            ok.accepted -> accepted.incrementAndGet()
            else -> refused.incrementAndGet()
        }
        synchronized(this) {
            if (ok.elapsedMs >= 0) okMs.add(ok.elapsedMs)
            if (!ok.accepted && !ok.isTransportFailure) {
                // The machine-readable prefix plus a little of the sentence: per-event detail would mint a key per event.
                val key = ok.message.take(48)
                if (reasons.size < REASON_LIMIT || key in reasons) reasons[key] = (reasons[key] ?: 0) + 1 else reasons[OTHER] = (reasons[OTHER] ?: 0) + 1
            }
        }
    }

    /** How long the answers took to come: rates run to the last of them, so an idle window waited out at the end does not dilute them. Null without any. */
    fun answeringMs(started: Long): Long? =
        lastAnswerNs
            .get()
            .takeIf { it > 0 }
            ?.let { (it - started) / 1_000_000 }

    fun reasons(): Map<String, Int> = synchronized(this) { reasons.entries.sortedByDescending { it.value }.associate { it.key to it.value } }

    fun latencies(): LongArray = synchronized(this) { okMs.toSortedArray() }

    private companion object {
        const val OTHER = "(other reasons)"

        /** Distinct OK-false reasons kept in the summary; the rest fold into one bucket. */
        const val REASON_LIMIT = 32
    }
}

/** A growable primitive list, so millions of round trips do not box. */
private class LongList {
    private var values = LongArray(1 shl 10)
    private var size = 0

    fun add(v: Long) {
        if (size == values.size) values = values.copyOf(size * 2)
        values[size++] = v
    }

    fun toSortedArray(): LongArray = values.copyOf(size).also { it.sort() }
}
