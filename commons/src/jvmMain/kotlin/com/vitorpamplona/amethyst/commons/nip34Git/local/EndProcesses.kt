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
package com.vitorpamplona.amethyst.commons.nip34Git.local

import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

private const val END_MILLIS = 2_000L

/**
 * Kills [processes] and everything they started, and waits until they are gone, [END_MILLIS] at most
 * for all of them: Windows deletes no folder one of them still runs in. The parent goes first: a
 * shell or a git that sees its running child die moves on to its next step, so stopping the children
 * first let a cancelled `sleep 3; touch …` touch anyway. Its children are listed before it is
 * stopped, while they are still its own. An interrupt doesn't cut the wait short: the caller finds it
 * still set after this returns.
 */
internal fun endWithChildren(processes: Iterable<Process>) {
    val killed =
        processes.flatMap { process ->
            val children = process.descendants().toList()
            process.destroyForcibly()
            children.forEach { it.destroyForcibly() }
            children + process.toHandle()
        }
    // Not a loop on isAlive: nobody has checked that Windows has let go of a process's files once that turns false.
    // And join(), not get(): an interrupt must not end the wait early. join() sets it again for the caller.
    CompletableFuture
        .allOf(*killed.map { it.onExit() }.toTypedArray())
        .completeOnTimeout(null, END_MILLIS, TimeUnit.MILLISECONDS)
        .join()
}
