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

import com.vitorpamplona.quartz.utils.runCatchingCancellable
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.sync.Semaphore

/**
 * [forEachInput] for a verb that mostly waits for relays: [work] runs for up to [atOnce] inputs at the
 * same time and returns how to report its result. The reports still run one after the other, in the order
 * of the inputs and by the same batch rule, so only the reports may print a result or an error.
 *
 * Each [work] starts after the one before it did. An input that is [alone] starts once every earlier
 * one is done, and the next ones wait for it.
 */
suspend fun forEachAhead(
    inputs: Inputs,
    atOnce: Int,
    alone: (String) -> Boolean,
    work: suspend (String) -> (suspend () -> Int),
): Int =
    coroutineScope {
        val slots = Semaphore(atOnce)
        val started = Channel<Deferred<Result<suspend () -> Int>>>(Channel.UNLIMITED)
        val each =
            inputs.each
                .onEach { input ->
                    if (input !is Input.Value) return@onEach
                    val taken = if (alone(input.text)) atOnce else 1
                    repeat(taken) { slots.acquire() }
                    // Undispatched: up to its first wait it runs right here, so the inputs queue up in order.
                    val running =
                        async(start = CoroutineStart.UNDISPATCHED) {
                            try {
                                runCatchingCancellable { work(input.text) }
                            } finally {
                                repeat(taken) { slots.release() }
                            }
                        }
                    started.send(running)
                }.buffer(UNREPORTED)
        try {
            forEachInput(Inputs(inputs.what, inputs.single, each)) { started.receive().await().getOrThrow()() }
        } finally {
            // Nobody reads the results any more when stdout closed.
            coroutineContext.cancelChildren()
        }
    }

/** How many finished inputs may wait for the report of a slow one before them. */
private const val UNREPORTED = 64
