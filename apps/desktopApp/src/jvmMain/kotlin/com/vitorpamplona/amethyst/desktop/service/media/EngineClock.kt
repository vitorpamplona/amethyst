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
package com.vitorpamplona.amethyst.desktop.service.media

import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.Executors

/** Where a video engine is in its video and how long that video is, in seconds, as the engine reports them. */
data class EngineTime(
    val currentTime: Double,
    val duration: Double,
) {
    /** How far in, 0 to 1, or [fallback] while the length is unknown. */
    fun positionOr(fallback: Float): Float = if (duration > 0.0) (currentTime / duration).toFloat().coerceIn(0f, 1f) else fallback
}

/**
 * Reads video engines' clocks off the caller's thread, with a deadline.
 *
 * kdroidFilter's Linux engine answers `currentTime` and `duration` by asking GStreamer
 * (`gst_element_query_position`) inside `runBlocking`, with no timeout. Once a pipeline has failed
 * ("Internal data stream error") that query can wait forever: read from the UI thread, it froze the
 * whole window for good (issue 4931). So every read runs on [dispatcher], and the caller waits at
 * most [timeoutMs] for it. Callers that ask an engine while a read of it is still out share that
 * read. A read that misses the deadline marks its engine stuck: it is never asked again, so a stuck
 * pipeline holds one thread for good, not one more per caller or per poll.
 */
class EngineClock<E : Any>(
    private val timeoutMs: Long,
    dispatcher: CoroutineDispatcher = clockThreads,
    private val readEngine: (E) -> EngineTime,
) {
    // Not a child of the reader's coroutine: a timed-out read must not keep its caller waiting.
    private val readers = CoroutineScope(SupervisorJob() + dispatcher)

    // The read out for each engine, so concurrent callers share it. Weak, as below; guarded by itself.
    private val inFlight = WeakHashMap<E, Deferred<EngineTime?>>()

    // Weak: a disposed engine needs no verdict.
    private val stuck: MutableSet<E> = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap()))

    /** Whether a read of [engine] once missed its deadline. */
    fun isStuck(engine: E): Boolean = engine in stuck

    /** [engine]'s clock, or null when it failed, missed the deadline, or the engine is [isStuck]. */
    suspend fun read(engine: E): EngineTime? {
        if (engine in stuck) return null
        val pending =
            synchronized(inFlight) {
                inFlight[engine]?.takeIf { it.isActive }
                    ?: readers.async { runCatching { readEngine(engine) }.getOrNull() }.also { inFlight[engine] = it }
            }
        withTimeoutOrNull(timeoutMs) { pending.await() }?.let { return it }
        // Failed (null), or answered just as the deadline passed.
        if (pending.isCompleted) return pending.await()
        stuck += engine
        Log.w(TAG) { "Video engine clock did not answer in $timeoutMs ms; no longer asking it" }
        return null
    }

    private companion object {
        const val TAG = "EngineClock"

        // Its own threads, not Dispatchers.IO: a read queued behind 64 busy downloads would miss its
        // deadline and condemn a healthy engine, and a stuck read would hold one of IO's threads for
        // good. Unbounded, since each stuck engine keeps one; idle ones end after a minute. Daemon,
        // so a read that never returns does not keep the app from exiting.
        val clockThreads: CoroutineDispatcher =
            Executors
                .newCachedThreadPool { task -> Thread(task, "video-engine-clock").apply { isDaemon = true } }
                .asCoroutineDispatcher()
    }
}
