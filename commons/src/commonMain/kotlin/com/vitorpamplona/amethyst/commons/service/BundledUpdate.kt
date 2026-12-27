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
package com.vitorpamplona.amethyst.commons.service

import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.concurrent.Volatile
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/** This class is designed to have a waiting time between two calls of invalidate */
class BundledUpdate(
    val delay: Long,
    val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    // Exists to avoid exceptions stopping the coroutine
    val exceptionHandler =
        CoroutineExceptionHandler { _, throwable ->
            Log.e("BundledUpdate", "Caught exception: ${throwable.message}", throwable)
        }

    val scope = CoroutineScope(dispatcher + SupervisorJob() + exceptionHandler)

    val bundledUpdate = BasicBundledUpdate(delay, dispatcher, scope)

    fun invalidate(
        ignoreIfDoing: Boolean = false,
        onUpdate: suspend () -> Unit,
    ) = bundledUpdate.invalidate(ignoreIfDoing, onUpdate)

    fun cancel() {
        scope.cancel()
    }
}

/**
 * Runs [invalidate]'s update once, then once more per [delay] for as long as invalidations keep
 * arriving, however many there are.
 *
 * Feeds and subscription managers call [invalidate] for every event that touches them, so a burst
 * is thousands of calls on top of a run already in progress. Each call is one atomic read and at
 * most one compare-and-set; a coroutine is launched only to start a run from idle. Launching one
 * per call just to find a run in progress cost ~250 ns of CPU and ~7 us for an IO-dispatched caller
 * (JMH); this costs ~1.3 ns.
 */
@OptIn(ExperimentalAtomicApi::class)
class BasicBundledUpdate(
    val delay: Long,
    val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    val scope: CoroutineScope,
) {
    private val state = AtomicInt(IDLE)

    fun invalidate(
        ignoreIfDoing: Boolean = false,
        onUpdate: suspend () -> Unit,
    ) {
        while (true) {
            when (state.load()) {
                IDLE -> {
                    if (state.compareAndSet(IDLE, RUNNING)) {
                        scope.launch(dispatcher) { run(onUpdate) }
                        return
                    }
                }

                RUNNING -> {
                    if (ignoreIfDoing || state.compareAndSet(RUNNING, DIRTY)) return
                }

                // DIRTY: a repeat run is already owed.
                else -> {
                    return
                }
            }
        }
    }

    private suspend fun run(onUpdate: suspend () -> Unit) {
        var released = false
        try {
            onUpdate()
            while (true) {
                delay(delay)
                // RUNNING -> IDLE ends the run. If that fails, an invalidation made it DIRTY in the
                // meantime (nothing else moves it while a run holds it): clear that and go again.
                if (state.compareAndSet(RUNNING, IDLE)) {
                    released = true
                    return
                }
                state.store(RUNNING)
                onUpdate()
            }
        } finally {
            // Cancelled or failed: hand the slot back so the next invalidation starts a new run.
            if (!released) state.store(IDLE)
        }
    }

    private companion object {
        const val IDLE = 0
        const val RUNNING = 1
        const val DIRTY = 2
    }
}

/** This class is designed to have a waiting time between two calls of invalidate */
class BundledInsert<T>(
    val delay: Long,
    val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    // Exists to avoid exceptions stopping the coroutine
    val exceptionHandler =
        CoroutineExceptionHandler { _, throwable ->
            Log.e("BundledInsert", "Caught exception: ${throwable.message}", throwable)
        }

    val scope = CoroutineScope(dispatcher + SupervisorJob() + exceptionHandler)

    val bundledInsert = BasicBundledInsert<T>(delay, dispatcher, scope)

    fun invalidateList(
        newObject: T,
        onUpdate: suspend (Set<T>) -> Unit,
    ) = bundledInsert.invalidateList(newObject, onUpdate)

    fun cancel() {
        scope.cancel()
    }
}

/**
 * Collects [invalidateList]'s objects and hands them to its update as one set: at once when idle,
 * then once more per [delay] for as long as new ones keep arriving.
 *
 * Every feed calls [invalidateList] once per new note, so a burst is thousands of calls. Each one
 * pushes onto a lock-free stack and reads one atomic; a coroutine is launched only to start a run
 * from idle, the same design as [BasicBundledUpdate]. Launching one per call and taking a mutex in
 * it cost ~240 ns and ~600 B per call (PopularNoteIngestBenchmark).
 */
@OptIn(ExperimentalAtomicApi::class)
class BasicBundledInsert<T>(
    val delay: Long,
    val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    val scope: CoroutineScope,
) {
    private class Node<T>(
        val item: T,
        val next: Node<T>?,
    )

    // Newest first; a run takes the whole stack at once.
    private val pending = AtomicReference<Node<T>?>(null)
    private val running = AtomicBoolean(false)

    // The last batch handed to onUpdate, held through the delay that follows it (see run).
    @Volatile
    private var retained: Set<T>? = null

    fun invalidateList(
        newObject: T,
        onUpdate: suspend (Set<T>) -> Unit,
    ) {
        // A cancelled scope never runs the update: queueing would only keep the object forever.
        if (!scope.isActive) return
        while (true) {
            val head = pending.load()
            if (pending.compareAndSet(head, Node(newObject, head))) break
        }
        // Pushed first, checked second: a run that is ending re-checks the stack after it lets go
        // of [running], so either it sees this object or this call finds the run idle.
        if (running.compareAndSet(expectedValue = false, newValue = true)) {
            scope.launch(dispatcher) { run(onUpdate) }
        }
    }

    /** Everything pushed so far, oldest first and deduplicated, or null when nothing is. */
    private fun drain(): Set<T>? {
        var node = pending.exchange(null) ?: return null
        val newestFirst = ArrayList<T>()
        while (true) {
            newestFirst.add(node.item)
            node = node.next ?: break
        }
        val batch = LinkedHashSet<T>(newestFirst.size * 2)
        for (i in newestFirst.indices.reversed()) batch.add(newestFirst[i])
        return batch
    }

    private suspend fun run(onUpdate: suspend (Set<T>) -> Unit) {
        var holding = true
        try {
            while (true) {
                val batch = drain()
                if (batch == null) {
                    running.store(false)
                    holding = false
                    // An object pushed after the drain but before the store saw the run going and
                    // left itself to it: take the run back for it, unless its caller already did.
                    if (pending.load() == null || !running.compareAndSet(expectedValue = false, newValue = true)) return
                    holding = true
                    continue
                }
                onUpdate(batch)
                // The cache holds notes weakly, so a note nothing else references yet (a relay list
                // fetched just before a send reads it) would be collectable the moment its batch was
                // handed on. Keep the batch reachable through the delay, as the per-call coroutine
                // this replaced did by accident: callers have come to rely on that grace period.
                retained = batch
                delay(delay)
                retained = null
            }
        } finally {
            retained = null
            // Cancelled or failed: hand the slot back so the next invalidateList starts a new run.
            // Objects still queued wait for it, as they did behind the old mutex.
            if (holding) running.store(false)
        }
    }
}
