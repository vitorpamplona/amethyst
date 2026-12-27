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

import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import kotlinx.coroutines.delay

/**
 * The loop of a Marmot verb that keeps running (`marmot message watch`, `marmot await …`).
 *
 * Each pass holds the account's group state alone ([Context.marmotLock]) and writes what it changed
 * before the next command gets in, so a running watch neither blocks nor overwrites the others.
 * When another command changed the groups between two passes, the next one runs in a new [Context],
 * which reads them again.
 */
object MarmotPasses {
    const val PAUSE_MS = 1_500L

    /**
     * Runs [pass] every [PAUSE_MS] until it returns something, which this returns; null once
     * [timeoutMs] is over. A pass that has started is finished.
     */
    suspend fun <T : Any> until(
        dataDir: DataDir,
        timeoutMs: Long?,
        pass: suspend (Context) -> T?,
    ): T? {
        val deadline = timeoutMs?.let { System.currentTimeMillis() + it }
        var ctx = Context.open(dataDir)
        try {
            ctx.prepare()
            while (deadline == null || System.currentTimeMillis() < deadline) {
                if (!ctx.marmotLock.resume()) {
                    ctx.close()
                    ctx = Context.open(dataDir)
                    ctx.prepare()
                }
                pass(ctx)?.let { return it }
                ctx.releaseMarmot()
                delay(PAUSE_MS)
            }
            return null
        } finally {
            ctx.close()
        }
    }
}
