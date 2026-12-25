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
package com.vitorpamplona.amethyst.service.lang

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Runs one [block][run] per key at a time, in [scope], and hands its result to every caller that
 * asks for the same key while it runs: the same note shown as a post, a quote and in a reply is
 * translated once. The work is cancelled only when every caller waiting for it has been
 * cancelled, so a note that scrolls away stops its translation unless it is still on screen
 * somewhere else.
 */
class SharedRequests<K : Any, V>(
    private val scope: CoroutineScope,
) {
    private class Entry<V>(
        val work: Deferred<V>,
    ) {
        var waiters = 0
    }

    private val entries = HashMap<K, Entry<V>>()

    suspend fun run(
        key: K,
        block: suspend () -> V,
    ): V {
        while (true) {
            val entry = join(key, block)
            try {
                return entry.work.await()
            } catch (e: CancellationException) {
                // This caller was cancelled: its own cancellation goes on.
                currentCoroutineContext().ensureActive()
                // The block itself threw a CancellationException: that is its result.
                if (!entry.work.isCancelled) throw e
                // The last other caller left just as this one joined: run the work again.
            } finally {
                leave(entry)
            }
        }
    }

    /** Number of requests running, for tests. */
    fun running(): Int = synchronized(entries) { entries.size }

    private fun join(
        key: K,
        block: suspend () -> V,
    ): Entry<V> =
        synchronized(entries) {
            val existing = entries[key]?.takeIf { it.work.isActive }
            val entry = existing ?: start(key, block)
            entry.waiters++
            entry
        }

    private fun start(
        key: K,
        block: suspend () -> V,
    ): Entry<V> {
        val entry = Entry(scope.async(start = CoroutineStart.LAZY) { block() })
        entries[key] = entry
        entry.work.invokeOnCompletion {
            synchronized(entries) {
                if (entries[key] === entry) entries.remove(key)
            }
        }
        entry.work.start()
        return entry
    }

    private fun leave(entry: Entry<V>) {
        synchronized(entries) {
            entry.waiters--
            if (entry.waiters == 0 && entry.work.isActive) entry.work.cancel()
        }
    }
}
