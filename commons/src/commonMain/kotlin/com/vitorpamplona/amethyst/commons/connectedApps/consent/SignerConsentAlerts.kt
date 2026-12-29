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
package com.vitorpamplona.amethyst.commons.connectedApps.consent

import com.vitorpamplona.amethyst.commons.napplet.NappletPromptQueues
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.runCatchingCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/**
 * Tells a user who is elsewhere that a signer question waits in [queues]. It only points at the
 * question: nothing here can answer one.
 *
 * Each question that arrives while the user is [away] is announced ([show]); the announcement is
 * taken down ([clear]) once the user is back or no question is left.
 */
class SignerConsentAlerts(
    private val queues: NappletPromptQueues,
    private val away: Flow<Boolean>,
    /** Announces a waiting question: an app that wants to connect, or an operation to approve. */
    private val show: suspend (isConnect: Boolean) -> Unit,
    private val clear: suspend () -> Unit,
) {
    private data class Waiting(
        val newest: Long,
        val isConnect: Boolean,
        val away: Boolean,
    )

    /** Runs until cancelled. */
    suspend fun run() {
        var seen = 0L
        var showing = false
        combine(queues.connects.pending, queues.signerOps.pending, away) { connects, ops, away ->
            val connect = connects.maxOfOrNull { it.order } ?: 0L
            val op = ops.maxOfOrNull { it.order } ?: 0L
            Waiting(newest = maxOf(connect, op), isConnect = connect > op, away = away)
        }.collect { waiting ->
            if (waiting.newest > seen) {
                seen = waiting.newest
                if (waiting.away) {
                    showing = true
                    runCatchingCancellable { show(waiting.isConnect) }.onFailure { Log.w(TAG, "Could not announce a signer question", it) }
                }
            }
            if (showing && (!waiting.away || waiting.newest == 0L)) {
                showing = false
                runCatchingCancellable { clear() }.onFailure { Log.w(TAG, "Could not take down a signer question's notification", it) }
            }
        }
    }

    private companion object {
        const val TAG = "SignerConsentAlerts"
    }
}
