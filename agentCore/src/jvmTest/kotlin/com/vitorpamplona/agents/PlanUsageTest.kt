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
package com.vitorpamplona.agents

import kotlin.test.Test
import kotlin.test.assertEquals

class PlanUsageTest {
    private val week = PlanUsageWindow("seven_day", PlanUsageWindow.WEEK_MINUTES, null, 20, 2_000)
    private val session = PlanUsageWindow("five_hour", PlanUsageWindow.SESSION_MINUTES, null, 50, 1_500)

    @Test
    fun aPartialReadingKeepsTheOtherWindows() {
        val known = PlanUsage(listOf(week, session), updatedAt = 1_000_000)
        val merged = known.mergedWith(PlanUsage(listOf(week.copy(usedPercent = 25)), updatedAt = 1_100_000))
        assertEquals(listOf(session, week.copy(usedPercent = 25)), merged.windows)
        assertEquals(1_100_000, merged.updatedAt)
    }

    @Test
    fun aReadingWithoutAResetKeepsTheKnownOneWhileAhead() {
        val known = PlanUsage(listOf(week), updatedAt = 1_000_000)
        val fresh = PlanUsage(listOf(week.copy(usedPercent = 30, resetsAt = null, resetsText = "Sunday")), updatedAt = 1_100_000)
        assertEquals(week.copy(usedPercent = 30), known.mergedWith(fresh).windows.single())
        // Once the known reset has passed, it no longer holds.
        val later = PlanUsage(fresh.windows, updatedAt = 3_000_000)
        assertEquals(fresh.windows.single(), known.mergedWith(later).windows.single())
    }

    @Test
    fun aRoundedDownReadingDoesNotPullAPreciseOneDown() {
        // `/usage` read 23%; the next turn's event says 0.22.
        val known = PlanUsage(listOf(week.copy(usedPercent = 23)), updatedAt = 1_000_000)
        val event = PlanUsage(listOf(week.copy(usedPercent = 22, approximate = true)), updatedAt = 1_100_000)
        assertEquals(
            23,
            known
                .mergedWith(event)
                .windows
                .single()
                .usedPercent,
        )
        // Two points under is real news.
        val lower = PlanUsage(listOf(week.copy(usedPercent = 21, approximate = true)), updatedAt = 1_100_000)
        assertEquals(
            21,
            known
                .mergedWith(lower)
                .windows
                .single()
                .usedPercent,
        )
        // So is a rise.
        val higher = PlanUsage(listOf(week.copy(usedPercent = 24, approximate = true)), updatedAt = 1_100_000)
        assertEquals(
            24,
            known
                .mergedWith(higher)
                .windows
                .single()
                .usedPercent,
        )
    }

    @Test
    fun aWindowPastItsResetStartsOver() {
        val full = session.copy(usedPercent = 100, limited = true, resetsAt = 1_500)
        val usage = PlanUsage(listOf(full, week), updatedAt = 1_000_000)
        // Before the reset: as read.
        assertEquals(usage, usage.asOf(1_400_000))
        // After: empty, with its next reset unknown; the week, still ahead, as read.
        val after = usage.asOf(1_600_000)
        assertEquals(PlanUsageWindow("five_hour", PlanUsageWindow.SESSION_MINUTES, null, 0, null), after.windows[0])
        assertEquals(week, after.windows[1])
    }

    @Test
    fun theNewerPlanNameWinsAndAMissingOneKeepsTheOld() {
        val known = PlanUsage(listOf(week), updatedAt = 1, plan = "free")
        assertEquals("free", known.mergedWith(PlanUsage(listOf(week), updatedAt = 2)).plan)
        assertEquals("plus", known.mergedWith(PlanUsage(listOf(week), updatedAt = 2, plan = "plus")).plan)
    }

    @Test
    fun aFullWindowIsTheTightest() {
        val full = session.copy(usedPercent = 10, limited = true)
        assertEquals(full, PlanUsage(listOf(week.copy(usedPercent = 90), full), 0).tightest)
    }

    @Test
    fun aWindowWhoseResetPassedIsDroppedWhenAReadingLeavesItOut() {
        // The session reset at 1_500 s; a reading at 1_600 s mentions only the week.
        val known = PlanUsage(listOf(week, session), updatedAt = 1_000_000)
        val merged = known.mergedWith(PlanUsage(listOf(week.copy(usedPercent = 25)), updatedAt = 1_600_000))
        assertEquals(listOf("seven_day"), merged.windows.map { it.key })
    }

    @Test
    fun aCompleteReadingReplacesEveryWindow() {
        val known = PlanUsage(listOf(week, session), updatedAt = 1_000_000)
        val merged = known.mergedWith(PlanUsage(listOf(week.copy(usedPercent = 25)), updatedAt = 1_100_000), complete = true)
        assertEquals(listOf(week.copy(usedPercent = 25)), merged.windows)
    }

    @Test
    fun aWindowNamedDifferentlyReplacesTheSameLimit() {
        val opus = PlanUsageWindow("seven_day_opus", PlanUsageWindow.WEEK_MINUTES, "Opus", 40, 2_000)
        val known = PlanUsage(listOf(week, opus), updatedAt = 1_000_000)
        val fresh = opus.copy(key = "seven_day_opus_4", scope = "opus", usedPercent = 45)
        val merged = known.mergedWith(PlanUsage(listOf(fresh), updatedAt = 1_100_000))
        assertEquals(listOf("seven_day", "seven_day_opus_4"), merged.windows.map { it.key })
    }
}
