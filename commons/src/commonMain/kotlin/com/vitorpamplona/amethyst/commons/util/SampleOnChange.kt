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
package com.vitorpamplona.amethyst.commons.util

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.produce
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

/**
 * `sample(periodMs)` without its ticker: the same values at the same times, and no timer while the
 * source is quiet.
 *
 * `sample` wakes a thread every [periodMs] for as long as it is collected, whether or not anything
 * changed. An account keeps dozens of these flows open (relay lists, follow lists, feed positions)
 * whose sources change a few times a day, so those wakeups were a good part of what the idle app did.
 *
 * As in `sample`: values go out only at multiples of [periodMs] from the start of the collection, the
 * latest one that arrived since the one before; a value still waiting when the source completes is
 * dropped; a slow collector never holds the source back, and after it the multiples count from when
 * it was done.
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun <T> Flow<T>.sampleOnChange(
    periodMs: Long,
    timeSource: TimeSource = TimeSource.Monotonic,
): Flow<T> {
    require(periodMs > 0) { "Sample period should be positive" }
    val period = periodMs.milliseconds
    return flow {
        coroutineScope {
            // Not buffer(CONFLATED).produceIn(this): a state flow drops that buffer as redundant, and
            // its old values would then queue up behind a slow collector.
            val values = produce(capacity = Channel.CONFLATED) { this@sampleOnChange.collect { send(it) } }
            val start = timeSource.markNow()
            // The last multiple of the period that passed.
            var tick = Duration.ZERO

            while (true) {
                val first = values.receiveCatching()
                if (first.isClosed) {
                    first.exceptionOrNull()?.let { throw it }
                    break
                }
                var latest = first.getOrThrow()

                val now = start.elapsedNow()
                tick += period * ((now - tick).inWholeMilliseconds / periodMs).toInt()
                val timer = launch { delay(tick + period - now) }
                var completed = false
                var waiting = true
                while (waiting) {
                    // Biased, as in sample: a value or the end of the source goes before the tick.
                    select<Unit> {
                        values.onReceiveCatching { next ->
                            if (next.isClosed) {
                                timer.cancel()
                                next.exceptionOrNull()?.let { throw it }
                                completed = true
                                waiting = false
                            } else {
                                latest = next.getOrThrow()
                            }
                        }
                        timer.onJoin { waiting = false }
                    }
                }
                if (completed) break
                tick += period
                emit(latest)

                // The collector took longer than a period: the tick it missed is due now.
                while (start.elapsedNow() - tick > period) {
                    tick = start.elapsedNow()
                    val missed = values.tryReceive()
                    if (missed.isFailure) break
                    // Something waits behind the last value only if the source has ended or just moved on.
                    val behind = values.tryReceive()
                    if (behind.isClosed) break
                    emit((if (behind.isSuccess) behind else missed).getOrThrow())
                }
            }
        }
    }
}
