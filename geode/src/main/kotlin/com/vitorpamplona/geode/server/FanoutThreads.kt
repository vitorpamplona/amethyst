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
package com.vitorpamplona.geode.server

import com.vitorpamplona.quartz.nip01Core.relay.server.FanoutExecutor
import com.vitorpamplona.quartz.utils.Log
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.LockSupport

/**
 * The threads that deliver live events, so the thread that writes events doesn't. Every connection
 * gets one of them for life ([next]), which keeps its live events in order.
 */
internal class FanoutThreads(
    size: Int = defaultSize(),
) : AutoCloseable {
    private val executors = List(size) { Executor("geode-fanout-$it") }
    private val turn = AtomicInteger()

    fun next(): FanoutExecutor = executors[Math.floorMod(turn.getAndIncrement(), executors.size)]

    /** Delivers nothing more. Call it once the server beneath stopped serving. */
    override fun close() = executors.forEach { it.close() }

    private class Executor(
        name: String,
    ) : FanoutExecutor,
        AutoCloseable {
        private val tasks = LinkedBlockingQueue<() -> Unit>()

        @Volatile private var closed = false

        private val thread = FanoutThread(name) { run() }.apply { start() }

        /**
         * Holds the caller while [MAX_QUEUED] tasks wait: events that arrive faster than their
         * delivery would otherwise fill the memory. No task waits for a client, so this is only ever
         * for the CPU. Never holds this executor's own thread, which would wait for itself.
         */
        override fun execute(task: () -> Unit) {
            while (tasks.size >= MAX_QUEUED && !closed && Thread.currentThread() !== thread) LockSupport.parkNanos(FULL_QUEUE_POLL_NANOS)
            if (closed) throw RejectedExecutionException("the relay is stopping")
            tasks.put(task)
        }

        private fun run() {
            while (!closed) {
                try {
                    tasks.take().invoke()
                } catch (_: InterruptedException) {
                    // [close], or a stray one: the loop condition tells.
                } catch (e: Throwable) {
                    // Even an Error: without this thread its queue fills, and then no event is written.
                    Log.w("FanoutThreads", "a live delivery threw", e)
                }
            }
        }

        override fun close() {
            closed = true
            thread.interrupt()
        }
    }

    private class FanoutThread(
        name: String,
        run: Runnable,
    ) : Thread(run, name) {
        init {
            isDaemon = true
        }
    }

    companion object {
        private const val MAX_QUEUED = 8_192
        private const val FULL_QUEUE_POLL_NANOS = 1_000_000L

        /** Half the cores: the rest write, verify and answer REQs. */
        private fun defaultSize() = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 8)

        /** Whether the current thread delivers live events, and so must not wait for one client. */
        fun isCurrent(): Boolean = Thread.currentThread() is FanoutThread
    }
}
