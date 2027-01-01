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
package com.vitorpamplona.amethyst.commons.frontpage

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import com.vitorpamplona.quartz.utils.concurrent.ConcurrentMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * The morning edition where the app prints only while it runs (desktop, a browser tab): a timer
 * per account, since nothing there wakes a closed app, and only where the reader turned on "Print
 * from this device"
 * ([FrontPageScheduleWatcher] drives [reschedule] and [runNow]). Which device prints an
 * occurrence is its claim's call. An occurrence missed while the app was closed may run when the
 * account loads, until the next one comes.
 *
 * The timer that wakes and the run it starts are apart: a reschedule moves or stops the timer,
 * never a print that is running (that costs the reader money), and a reschedule to the same
 * schedule leaves its timer alone.
 */
class InAppFrontPageScheduler(
    private val printers: FrontPagePrinters,
    private val accounts: StateFlow<Map<HexKey, Account>>,
    private val scope: CoroutineScope,
) : FrontPageScheduler {
    private class Timer(
        val schedule: FrontPageSchedule,
        val job: Job,
    )

    private val timers = ConcurrentMap<HexKey, Timer>()
    private val runs = ConcurrentMap<HexKey, Job>()

    /** Watches accounts load, keeps each one's timer in step with the synced schedule. */
    fun start() {
        FrontPageScheduleWatcher(printers.morning, accounts, this, scope).start()
        scope.launch {
            accounts.collect { loaded ->
                // A signed-out account's timer, and its run, go with it.
                timers
                    .snapshot()
                    .keys
                    .filter { it !in loaded }
                    .forEach { forget(it) }
            }
        }
    }

    override fun reschedule(
        account: HexKey,
        schedule: FrontPageSchedule,
    ) {
        val current = timers[account]
        if (current != null && current.schedule == schedule && current.job.isActive) return
        timers.remove(account)?.job?.cancel()
        if (!schedule.enabled) return
        val job =
            scope.launch {
                var from = TimeUtils.now()
                while (true) {
                    val next = schedule.nextRun(from) ?: return@launch
                    untilWallClock(next)
                    startRun(account)
                    from = maxOf(next, TimeUtils.now())
                }
            }
        timers[account] = Timer(schedule, job)
    }

    override fun runNow(account: HexKey) = startRun(account)

    override fun forget(account: HexKey) {
        timers.remove(account)?.job?.cancel()
        runs.remove(account)?.cancel()
    }

    /** One run at a time per account, on its own job: no timer change reaches it. */
    private fun startRun(account: HexKey) {
        if (runs[account]?.isActive == true) return
        runs[account] = scope.launch { run(account) }
    }

    private suspend fun run(account: HexKey) {
        val loaded = accounts.value[account] ?: return
        try {
            Log.d(TAG) { "Morning edition for ${account.take(8)}: ${printers.of(loaded).printScheduled()}" }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Morning edition failed", e)
        }
    }

    companion object {
        private const val TAG = "InAppFrontPage"

        /** How often a waiting timer looks at the wall clock. */
        private const val SLICE_MS = 60_000L

        /**
         * Waits until the wall clock reaches [atSeconds]. In slices, not one long delay: the
         * coroutine clock is monotonic and stops while a laptop sleeps, so a single delay set at
         * night fires late by however long the lid was closed (or the tab was asleep).
         */
        suspend fun untilWallClock(
            atSeconds: Long,
            now: () -> Long = { TimeUtils.now() },
            pause: suspend (Long) -> Unit = { delay(it) },
        ) {
            while (true) {
                val left = atSeconds - now()
                if (left <= 0) return
                pause(minOf(left * 1000, SLICE_MS))
            }
        }
    }
}
