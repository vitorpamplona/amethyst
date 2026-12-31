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

import com.vitorpamplona.amethyst.commons.search.calendar.SearchDate
import com.vitorpamplona.amethyst.commons.search.calendar.ZoneOffsets
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The same cases as the JVM's `FrontPageClockTest`, on a New York written out by hand for 2026. */
class OffsetFrontPageClockTest {
    private fun utc(
        y: Int,
        m: Int,
        d: Int,
        h: Int,
        min: Int = 0,
    ) = SearchDate(y, m, d).daysFromEpoch() * 86_400L + h * 3_600L + min * 60L

    // EDT from 2026-03-08 07:00 UTC (02:00 EST) to 2026-11-01 06:00 UTC (02:00 EDT).
    private val dstStart = utc(2026, 3, 8, 7)
    private val dstEnd = utc(2026, 11, 1, 6)
    private val newYork = ZoneOffsets { if (it in dstStart until dstEnd) -14_400L else -18_000L }
    private val clock = OffsetFrontPageClock(newYork)

    /** The New York wall clock at [sec], as `yyyy-MM-ddTHH:mm`. */
    private fun local(sec: Long): String {
        val wall = sec + newYork.at(sec)
        val day = SearchDate.civilFromDays(wall.floorDiv(86_400L)).ymd()
        val minutes = wall.mod(86_400L) / 60
        return "${day}T${(minutes / 60).toString().padStart(2, '0')}:${(minutes % 60).toString().padStart(2, '0')}"
    }

    /** The instant New York's clock reads [h]:[min] on that day, on a day with no clock change. */
    private fun ny(
        y: Int,
        m: Int,
        d: Int,
        h: Int,
        min: Int = 0,
    ): Long {
        val wall = utc(y, m, d, h, min)
        return wall - newYork.at(wall + 18_000L)
    }

    @Test
    fun laterTodayOrElseTomorrow() {
        assertEquals("2026-11-10T07:30", local(clock.nextRun(ny(2026, 11, 10, 6), 7, 30)))
        assertEquals("2026-11-11T07:30", local(clock.nextRun(ny(2026, 11, 10, 8), 7, 30)))
        val due = ny(2026, 11, 10, 7, 30)
        assertTrue(clock.nextRun(due, 7, 30) > due)
    }

    @Test
    fun aTimeTheClocksSkipMovesForwardInsteadOfVanishing() {
        assertEquals("2026-03-08T03:30", local(clock.nextRun(ny(2026, 3, 8, 0), 2, 30)))
    }

    @Test
    fun aTimeTheClocksRepeatPrintsOnceAtTheFirst() {
        val first = clock.nextRun(ny(2026, 11, 1, 0), 1, 30)
        assertEquals("2026-11-01T01:30", local(first))
        // The first 01:30 is still daylight time.
        assertEquals(-14_400L, newYork.at(first))
        val next = clock.nextRun(first, 1, 30)
        assertEquals("2026-11-02T01:30", local(next))
        assertEquals(25 * 3600L, next - first)
    }

    @Test
    fun theDayIsTheReadersDay() {
        // 01:35 UTC on the 31st is still the evening of the 30th in New York.
        assertEquals("2026-12-30", clock.dayKey(utc(2026, 12, 31, 1, 35)))
        assertEquals("2026-12-31", OffsetFrontPageClock { 0L }.dayKey(utc(2026, 12, 31, 1, 35)))
    }

    @Test
    fun offsetsAreNotZoneNames() {
        val any: (String) -> ZoneOffsets? = { newYork }
        assertNull(OffsetFrontPageClock.cronZone(null, any))
        assertNull(OffsetFrontPageClock.cronZone("+05:00", any))
        assertNull(OffsetFrontPageClock.cronZone("GMT+5", any))
        assertNull(OffsetFrontPageClock.cronZone("America/Nowhere") { null })
        val zone = assertNotNull(OffsetFrontPageClock.cronZone("America/New_York", any))
        assertEquals(-18_000, zone.offsetSecondsAt(utc(2026, 12, 30, 12)))
    }
}
