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
package com.vitorpamplona.amethyst.commons.relays.checkup

/**
 * How long the Checkup waits on a relay at each step. The defaults are what the app uses; a relay
 * that never answers costs the run these waits, so tests of a dead or hanging relay pass shorter
 * ones ([FAST]) instead of sitting through them.
 */
data class RelayCheckupTimeouts(
    /** A read waits this long for the relay's next message ([RelayProbes.IDLE_MS]). */
    val readIdleMs: Long = RelayProbes.IDLE_MS,
    /** And at most this long in all ([RelayProbes.READ_DEADLINE_MS]). */
    val readDeadlineMs: Long = RelayProbes.READ_DEADLINE_MS,
    /** How long a write waits for the relay's OK ([RelayProbes.WRITE_TIMEOUT_S]). */
    val writeTimeoutS: Long = RelayProbes.WRITE_TIMEOUT_S,
    /** How long the client gets to answer an AUTH challenge before a probe asks again ([RelayProbes.AUTH_SETTLE_MS]). */
    val authSettleMs: Long = RelayProbes.AUTH_SETTLE_MS,
    /** The id-set crawl of the Holds check: silence allowed between pages, and its whole budget. */
    val idsIdleMs: Long = 10_000L,
    val idsDeadlineMs: Long = 45_000L,
    /** The NIP-45 COUNT of the Holds check: silence allowed, and its whole budget. */
    val countIdleMs: Long = 8_000L,
    val countDeadlineMs: Long = 12_000L,
    /** How long the inbox check waits for the live subscription to open ([RoleExpectations.LIVE_READY_MS]). */
    val liveReadyMs: Long = RoleExpectations.LIVE_READY_MS,
    /** How long, after the stranger's OK, the inbox check waits for the mention ([RoleExpectations.DELIVERY_WAIT_MS]). */
    val deliveryWaitMs: Long = RoleExpectations.DELIVERY_WAIT_MS,
    /** How long the user's signer gets to sign one probe (a NIP-46 bunker or a signer app may prompt). */
    val userSignTimeoutMs: Long = 60_000L,
) {
    companion object {
        val DEFAULT = RelayCheckupTimeouts()

        /**
         * For in-process relays, which answer in milliseconds: a dead or hanging one is given up
         * after a fraction of a second instead of the app's real-network waits.
         */
        val FAST =
            RelayCheckupTimeouts(
                readIdleMs = 500L,
                readDeadlineMs = 1_500L,
                writeTimeoutS = 2L,
                authSettleMs = 200L,
                idsIdleMs = 500L,
                idsDeadlineMs = 3_000L,
                countIdleMs = 500L,
                countDeadlineMs = 1_500L,
                liveReadyMs = 1_000L,
                deliveryWaitMs = 1_000L,
                userSignTimeoutMs = 5_000L,
            )
    }
}
