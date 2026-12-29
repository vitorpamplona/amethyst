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
package com.vitorpamplona.amethyst.commons.util

import com.vitorpamplona.amethyst.commons.util.TimeExpression.Bias
import com.vitorpamplona.amethyst.commons.util.TimeExpression.Bound
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TimeExpressionTest {
    private fun <T> inZone(
        id: String,
        body: (ZoneId) -> T,
    ): T {
        val saved = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone(id))
        try {
            return body(ZoneId.of(id))
        } finally {
            TimeZone.setDefault(saved)
        }
    }

    private fun at(
        zone: ZoneId,
        text: String,
    ) = LocalDateTime.parse(text).atZone(zone).toEpochSecond()

    /** Text to the local instants it means as a `since` and as an `until`. */
    private val table =
        mapOf(
            "today" to ("2024-03-10T00:00:00" to "2024-03-10T23:59:59"),
            "Yesterday" to ("2024-03-09T00:00:00" to "2024-03-09T23:59:59"),
            "tomorrow" to ("2024-03-11T00:00:00" to "2024-03-11T23:59:59"),
            "2024-03-01" to ("2024-03-01T00:00:00" to "2024-03-01T23:59:59"),
            "2024-02" to ("2024-02-01T00:00:00" to "2024-02-29T23:59:59"),
            "December 31 2023" to ("2023-12-31T00:00:00" to "2023-12-31T23:59:59"),
            "Dec 31, 2023" to ("2023-12-31T00:00:00" to "2023-12-31T23:59:59"),
            "31 dec 2023" to ("2023-12-31T00:00:00" to "2023-12-31T23:59:59"),
            "1st June 2023" to ("2023-06-01T00:00:00" to "2023-06-01T23:59:59"),
            // A time makes it an instant: the bound no longer matters.
            "2018-May-19T03:37:19" to ("2018-05-19T03:37:19" to "2018-05-19T03:37:19"),
            "2024-03-01 15:30" to ("2024-03-01T15:30:00" to "2024-03-01T15:30:00"),
            "yesterday at 9:05" to ("2024-03-09T09:05:00" to "2024-03-09T09:05:00"),
            "December 31 2023 23:15:01" to ("2023-12-31T23:15:01" to "2023-12-31T23:15:01"),
            "2 days ago" to ("2024-03-08T18:00:00" to "2024-03-08T18:00:00"),
            "a month ago" to ("2024-02-10T18:00:00" to "2024-02-10T18:00:00"),
        )

    @Test
    fun datesAreDayBoundsAndEverythingElseAnInstant() =
        inZone("America/Sao_Paulo") { zone ->
            val now = at(zone, "2024-03-10T18:00:00")
            table.forEach { (text, expected) ->
                assertEquals(at(zone, expected.first), TimeExpression.parse(text, now, bound = Bound.START), "since $text")
                assertEquals(at(zone, expected.second), TimeExpression.parse(text, now, bound = Bound.END), "until $text")
            }
        }

    @Test
    fun aDayThatChangesClockIsAsLongAsItIs() =
        inZone("America/New_York") {
            val start = TimeExpression.parse("2024-03-10", bound = Bound.START)!!
            assertEquals(23 * 3600L - 1, TimeExpression.parse("2024-03-10", bound = Bound.END)!! - start)
            assertEquals(start + 11 * 3600, TimeExpression.parse("2024-03-10 12:00"))
        }

    @Test
    fun aZoneIsHonoured() {
        val utc = ZonedDateTime.parse("2024-03-01T15:30:10Z").toEpochSecond()
        listOf("2024-03-01T15:30:10Z", "2024-03-01 15:30:10 UTC", "2024-03-01T17:30:10+02:00", "2024-03-01T12:00:10-0330", "2024-03-01T15:30:10.123Z").forEach {
            assertEquals(utc, TimeExpression.parse(it), it)
        }
    }

    @Test
    fun aBareIntegerIsAUnixSecondNeverAYear() {
        assertEquals(1_700_000_000L, TimeExpression.parse("1700000000"))
        assertEquals(2024L, TimeExpression.parse("2024"))
        assertEquals(0L, TimeExpression.parse("0"))
    }

    @Test
    fun aSpanPointsWhereTheFlagSays() {
        val now = 1_700_000_000L
        mapOf("90s" to 90L, "30m" to 1800L, "12h" to 43_200L, "7d" to 604_800L, "2w" to 1_209_600L, "1h30m" to 5400L, "2 hours" to 7200L, "1 hour and 5 minutes" to 3900L).forEach { (text, seconds) ->
            assertEquals(now - seconds, TimeExpression.parse(text, now, Bias.PAST), text)
            assertEquals(now + seconds, TimeExpression.parse(text, now, Bias.FUTURE), text)
        }
        assertEquals(now - 1_209_600, TimeExpression.parse("two weeks ago", now, Bias.FUTURE))
        assertEquals(now + 3600, TimeExpression.parse("in an hour", now, Bias.PAST))
        assertEquals(now + 172_800, TimeExpression.parse("2 days from now", now, Bias.PAST))
        assertEquals(now, TimeExpression.parse("now", now))
    }

    @Test
    fun whatNamesNoTimeIsRefused() {
        listOf("", "garbage", "-5", "2024-02-31", "2024-13-01", "31 foo 2023", "2024-03-01T25:00", "5 parsecs ago", "ago", "h", "1700000000.5", "2024-02T10:00", "99999999999999999999", "in", "two", "10m ago ago", "1500-01-01", "100 years ago ").forEach {
            assertNull(TimeExpression.parse(it), it)
        }
    }
}
