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
package com.vitorpamplona.amethyst.commons.wot.network

import kotlinx.coroutines.delay

/**
 * When the trust network is looked at again: [INTERVAL_MS] between periodic looks
 * ([checkPeriodically]), and, after a run that failed or stopped short, a retry that comes sooner,
 * doubling from [FIRST_RETRY_MS] with each failure in a row up to [INTERVAL_MS]
 * ([TrustNetworkState] schedules it). A cold start whose first dial failed (Tor still coming up, a
 * relay briefly down) used to leave the network an hour stale.
 */
object TrustNetworkRecheck {
    const val INTERVAL_MS = 60 * 60 * 1000L
    const val FIRST_RETRY_MS = 60 * 1000L

    /** Whether [run] should count toward the retry backoff. */
    fun failed(run: TrustNetworkRun?): Boolean = run?.outcome is TrustNetworkOutcome.Failed || run?.outcome is TrustNetworkOutcome.Incomplete

    /** The wait before the next look, after [consecutiveFailures] failed runs in a row. */
    fun delayMs(
        consecutiveFailures: Int,
        intervalMs: Long = INTERVAL_MS,
        firstRetryMs: Long = FIRST_RETRY_MS,
    ): Long {
        if (consecutiveFailures <= 0) return intervalMs
        var wait = firstRetryMs
        repeat(consecutiveFailures - 1) {
            if (wait >= intervalMs) return intervalMs
            wait *= 2
        }
        return minOf(wait, intervalMs)
    }
}

/**
 * The periodic look, for a front end with no OS job scheduler of its own (the desktop, iOS while
 * on screen): [TrustNetworkState.syncIfStale] now and then every [intervalMs], a no-op unless a
 * sync is due. Never returns: cancel it (with the account, or when the app leaves the screen).
 */
suspend fun TrustNetworkState.checkPeriodically(intervalMs: Long = TrustNetworkRecheck.INTERVAL_MS): Nothing {
    while (true) {
        syncIfStale()
        delay(intervalMs)
    }
}
