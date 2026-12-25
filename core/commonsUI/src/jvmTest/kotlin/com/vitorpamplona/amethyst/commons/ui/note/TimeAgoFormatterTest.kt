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
package com.vitorpamplona.amethyst.commons.ui.note

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale
import java.util.TimeZone

class TimeAgoFormatterTest {
    private lateinit var savedLocale: Locale
    private lateinit var savedZone: TimeZone

    private val labels = TimeAgoLabels(never = "never", now = "now", minutes = "m", hours = "h", days = "d")

    @Before
    fun pin() {
        savedLocale = Locale.getDefault()
        savedZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        Locale.setDefault(Locale.US)
    }

    @After
    fun restore() {
        Locale.setDefault(savedLocale)
        TimeZone.setDefault(savedZone)
    }

    private fun seconds(
        year: Int,
        month: Int,
        day: Int,
        hour: Int = 12,
        minute: Int = 0,
    ) = LocalDateTime
        .of(year, month, day, hour, minute)
        .atZone(ZoneId.of("UTC"))
        .toEpochSecond()

    @Test
    fun aNoteFromThisDayLastYearCarriesItsYear() {
        // The note that showed the bug: posted 17 Dec 2025 10:28 UTC, read 17 Dec 2026 07:04 UTC.
        // That is 3.4 hours short of 365 days, and "Dec 17" alone read as today.
        val posted = seconds(2025, 12, 17, hour = 10, minute = 28)
        val read = seconds(2026, 12, 17, hour = 7, minute = 4)
        assertEquals(" • Dec 17, 2025", timeAgoWith(posted, labels, now = read))
        // The whole anniversary day, from its first minute against the last of the year before.
        assertEquals(
            " • Dec 17, 2025",
            timeAgoWith(seconds(2025, 12, 17, hour = 23, minute = 59), labels, now = seconds(2026, 12, 17, hour = 0, minute = 1)),
        )
    }

    @Test
    fun aDateWithinAYearHasNoYear() {
        val now = seconds(2026, 12, 17)
        assertEquals(" • Oct 1", timeAgoWith(seconds(2026, 10, 1), labels, now = now))
        // Last year's, but 20 Dec has not come round again yet: it cannot be this year's.
        assertEquals(" • Dec 20", timeAgoWith(seconds(2025, 12, 20), labels, now = now))
        assertEquals(" • Dec 18", timeAgoWith(seconds(2025, 12, 18, hour = 0, minute = 10), labels, now = now))
        assertEquals(" • Dec 20", timeAgoWith(seconds(2025, 12, 20), labels, now = seconds(2026, 2, 15)))
    }

    @Test
    fun aDateAYearBackOrMoreCarriesItsYear() {
        val now = seconds(2026, 12, 17)
        assertEquals(" • Dec 16, 2025", timeAgoWith(seconds(2025, 12, 16), labels, now = now))
        assertEquals(" • Mar 3, 2024", timeAgoWith(seconds(2024, 3, 3), labels, now = now))
    }

    @Test
    fun aLeapYearDoesNotBringTheYearADayEarly() {
        // 29 Feb 2028 lies between the two, so 365 days back from the reading is 18 Dec 2027:
        // a note from that day is 365 days old, yet its date has not come round again.
        val read = seconds(2028, 12, 17, hour = 8)
        assertEquals(" • Dec 18", timeAgoWith(seconds(2027, 12, 18, hour = 20), labels, now = read))
        assertEquals(" • Dec 17, 2027", timeAgoWith(seconds(2027, 12, 17, hour = 20), labels, now = read))
    }

    @Test
    fun withinAMonthStaysRelativeAcrossTheNewYear() {
        assertEquals(" • 5d", timeAgoWith(seconds(2025, 12, 31), labels, now = seconds(2026, 1, 5)))
        assertEquals(" • 3h", timeAgoWith(seconds(2025, 12, 31, hour = 22), labels, now = seconds(2026, 1, 1, hour = 1)))
    }

    @Test
    fun aDateAheadCarriesItsYearFromAYearOff() {
        val now = seconds(2026, 12, 17)
        assertEquals("Feb 1", shortDate(seconds(2027, 2, 1), now))
        assertEquals("Dec 16", shortDate(seconds(2027, 12, 16), now))
        // This day next year, a few hours short of 365 days ahead.
        assertEquals("Dec 17, 2027", shortDate(seconds(2027, 12, 17, hour = 8), now))
        assertEquals("Jun 1, 2028", shortDate(seconds(2028, 6, 1), now))
    }

    @Test
    fun theYearGoesByTheReadersOwnCalendarDay() {
        // One note, one reading instant, two readers. Posted 17 Dec 2025 23:30 UTC, which in
        // Auckland (UTC+13) is already 12:30 on the 18th.
        val posted = seconds(2025, 12, 17, hour = 23, minute = 30)
        val read = seconds(2026, 12, 17, hour = 7)
        assertEquals(" • Dec 17, 2025", timeAgoWith(posted, labels, now = read))

        TimeZone.setDefault(TimeZone.getTimeZone("Pacific/Auckland"))
        // 20:00 on the Auckland reader's 17th: their 18 Dec has not come round again yet.
        assertEquals(" • Dec 18", timeAgoWith(posted, labels, now = read))
        // 08:00 on their 18th, still short of 365 days.
        assertEquals(" • Dec 18, 2025", timeAgoWith(posted, labels, now = seconds(2026, 12, 17, hour = 19)))
    }

    @Test
    fun aDaylightSavingShiftDoesNotHideTheYearOnTheAnniversary() {
        // Berlin went to summer time on 29 Mar 2026 but on 28 Mar 2027. Read at 00:30 on
        // 29 Mar 2027 (22:30 UTC the evening before), 365 days back is 23:30 on 28 Mar 2026.
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"))
        val posted = seconds(2026, 3, 29, hour = 10)
        val read = seconds(2027, 3, 28, hour = 22, minute = 30)
        assertEquals(" • Mar 29, 2026", timeAgoWith(posted, labels, now = read))
    }

    @Test
    fun theYearArrivesAtMidnightOfTheAnniversary() {
        val posted = seconds(2025, 12, 18)
        assertEquals(" • Dec 18", timeAgoWith(posted, labels, now = seconds(2026, 12, 17, hour = 23, minute = 59)))
        assertEquals(" • Dec 18, 2025", timeAgoWith(posted, labels, now = seconds(2026, 12, 18, hour = 0, minute = 1)))
    }

    @Test
    fun aLeapDayCarriesItsYearFromTheFirstOfMarch() {
        // 29 Feb 2024 has no anniversary in 2025: on the 28th it cannot be this year's, on 1 Mar it is a year off.
        val posted = seconds(2024, 2, 29)
        assertEquals(" • Feb 29", timeAgoWith(posted, labels, now = seconds(2025, 2, 28, hour = 23)))
        assertEquals(" • Feb 29, 2024", timeAgoWith(posted, labels, now = seconds(2025, 3, 1, hour = 1)))
    }

    @Test
    fun aDateAheadOfALeapDayCarriesItsYearFromTheFirstOfMarch() {
        val now = seconds(2028, 2, 29)
        assertFalse(needsYear(seconds(2029, 2, 28), now))
        assertTrue(needsYear(seconds(2029, 3, 1), now))
    }

    private fun localDate(
        epochSeconds: Long,
        zone: ZoneId,
    ) = Instant.ofEpochSecond(epochSeconds).atZone(zone).toLocalDate()

    /**
     * Around a year either way, by every half hour: the shortcut outside two days of a year and
     * the calendar inside them agree with java.time's own "a year ago" and "a year ahead", in
     * zones east and west of UTC and across daylight-saving changes and a leap day.
     */
    @Test
    fun needsYearMatchesTheCalendarAroundAYearOff() {
        val zones = listOf("UTC", "Europe/Berlin", "America/Los_Angeles", "Pacific/Auckland")
        val nows =
            listOf(
                LocalDateTime.of(2026, 12, 17, 0, 30),
                LocalDateTime.of(2026, 10, 25, 2, 30), // Berlin falls back
                LocalDateTime.of(2027, 3, 28, 23, 45), // Berlin springs forward that night
                LocalDateTime.of(2028, 2, 28, 12, 0),
                LocalDateTime.of(2028, 3, 1, 0, 15),
                LocalDateTime.of(2029, 3, 1, 23, 59),
            )
        val halfHour = 30 * 60L
        val day = 24 * 60 * 60L
        for (zoneId in zones) {
            val zone = ZoneId.of(zoneId)
            TimeZone.setDefault(TimeZone.getTimeZone(zone))
            for (nowLocal in nows) {
                val now = nowLocal.atZone(zone).toEpochSecond()
                val today = localDate(now, zone)
                var offset = 361 * day
                while (offset <= 369 * day) {
                    val past = now - offset
                    val pastNeedsYear = !localDate(past, zone).isAfter(today.minusYears(1))
                    assertEquals("$zoneId $nowLocal back ${offset / halfHour} half hours", pastNeedsYear, needsYear(past, now))

                    // plusYears(1) from 29 Feb lands on 28 Feb; this rule waits for 1 Mar (see above).
                    if (today != LocalDate.of(2028, 2, 29)) {
                        val ahead = now + offset
                        val aheadNeedsYear = !localDate(ahead, zone).isBefore(today.plusYears(1))
                        assertEquals("$zoneId $nowLocal ahead ${offset / halfHour} half hours", aheadNeedsYear, needsYear(ahead, now))
                    }
                    offset += halfHour
                }
            }
        }
    }
}
