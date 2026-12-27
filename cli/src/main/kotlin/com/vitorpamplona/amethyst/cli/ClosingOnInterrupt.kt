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
package com.vitorpamplona.amethyst.cli

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** How long an interrupted run may take to save and close before the process goes anyway. */
private const val CLOSE_TIMEOUT_SECS = 10L

/** Open while a [closingOnInterrupt] verb runs. A process runs one command. */
@Volatile
private var closing: CountDownLatch? = null

/** For a shutdown hook that clears up after a run: waits until an interrupted [closingOnInterrupt] verb has closed what it uses. */
fun awaitInterruptedVerb() {
    val _ = closing?.await(CLOSE_TIMEOUT_SECS, TimeUnit.SECONDS)
}

/**
 * Runs [verb], and makes a Ctrl-C or SIGTERM end it as a cancellation: the JVM skips every `finally`
 * on a signal, so without this a verb that serves until it is interrupted never closes its [Context],
 * and what the run changed in its last second is lost. The process waits up to [CLOSE_TIMEOUT_SECS]
 * for that, and keeps the signal's own exit code (130, 143).
 */
suspend fun closingOnInterrupt(verb: suspend () -> Int): Int =
    coroutineScope {
        val closed = CountDownLatch(1)
        closing = closed
        val running = async { verb() }
        val onInterrupt =
            Thread {
                running.cancel()
                val _ = closed.await(CLOSE_TIMEOUT_SECS, TimeUnit.SECONDS)
            }
        Runtime.getRuntime().addShutdownHook(onInterrupt)
        try {
            running.await()
        } catch (e: CancellationException) {
            // The verb ended because of the interrupt: the process is on its way out, and this code is never seen.
            if (running.isCancelled) 0 else throw e
        } finally {
            closed.countDown()
            // Refused once the interrupt came: the JVM is running the hook already.
            val _ = runCatching { Runtime.getRuntime().removeShutdownHook(onInterrupt) }
        }
    }
