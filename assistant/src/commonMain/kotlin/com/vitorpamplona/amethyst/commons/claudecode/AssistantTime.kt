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
package com.vitorpamplona.amethyst.commons.claudecode

import com.vitorpamplona.amethyst.commons.search.calendar.LocalClock
import kotlin.math.floor

/**
 * Dates as a model writes and reads them, in common code: ISO-8601 parsed by hand, and a zone's
 * offset from [LocalClock] (java.time on the JVM and Android, Foundation on iOS).
 */
internal object AssistantTime {
    private const val DAY = 86_400L
    private val WEEKDAYS = listOf("Thu", "Fri", "Sat", "Sun", "Mon", "Tue", "Wed")

    // A date, then optionally a time (seconds and a fraction optional), then optionally Z or an offset.
    private val ISO = Regex("""(\d{4})-(\d{2})-(\d{2})(?:T(\d{2}):(\d{2})(?::(\d{2})(?:\.\d{1,9})?)?(Z|[+-]\d{2}:?\d{2})?)?""")

    /** Days since 1970-01-01 of a proleptic Gregorian date (Howard Hinnant's days_from_civil). */
    fun daysFromCivil(
        year: Long,
        month: Int,
        day: Int,
    ): Long {
        val y = if (month <= 2) year - 1 else year
        val era = y.floorDiv(400)
        val yoe = y - era * 400
        val mp = (month + 9) % 12
        val doy = (153 * mp + 2) / 5 + day - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146_097 + doe - 719_468
    }

    /** The year, month and day of [days] since 1970-01-01 (civil_from_days). */
    fun civilFromDays(days: Long): Triple<Long, Int, Int> {
        val z = days + 719_468
        val era = z.floorDiv(146_097)
        val doe = z - era * 146_097
        val yoe = (doe - doe / 1_460 + doe / 36_524 - doe / 146_096) / 365
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val d = (doy - (153 * mp + 2) / 5 + 1).toInt()
        val m = (if (mp < 10) mp + 3 else mp - 9).toInt()
        return Triple(yoe + era * 400 + if (m <= 2) 1 else 0, m, d)
    }

    private fun daysIn(
        year: Long,
        month: Int,
    ): Int =
        when (month) {
            2 -> if ((year % 4 == 0L && year % 100 != 0L) || year % 400 == 0L) 29 else 28
            4, 6, 9, 11 -> 30
            else -> 31
        }

    /**
     * Epoch seconds of an ISO-8601 date or date-time in [text]: with Z or an offset it is that
     * moment; without one it is the local time (midnight for a date) in [zone], an IANA zone id.
     * Null when it isn't one, or [zone] is unknown.
     */
    fun parseIso(
        text: String,
        zone: String,
    ): Long? {
        val match = ISO.matchEntire(text) ?: return null
        val g = match.groupValues
        val year = g[1].toLong()
        val month = g[2].toInt()
        val day = g[3].toInt()
        if (month !in 1..12 || day !in 1..daysIn(year, month)) return null
        val hour = g[4].toIntOrNull() ?: 0
        val minute = g[5].toIntOrNull() ?: 0
        val second = g[6].toIntOrNull() ?: 0
        if (hour !in 0..23 || minute !in 0..59 || second !in 0..59) return null
        val local = daysFromCivil(year, month, day) * DAY + hour * 3_600L + minute * 60L + second
        val offset = g[7]
        return when {
            offset == "Z" -> {
                local
            }

            offset.isNotEmpty() -> {
                val digits = offset.substring(1).replace(":", "")
                val hours = digits.take(2).toInt()
                val minutes = digits.drop(2).toInt()
                if (hours > 18 || minutes > 59) return null
                val seconds = hours * 3_600L + minutes * 60L
                if (offset[0] == '+') local - seconds else local + seconds
            }

            else -> {
                // The zone's offset at that moment; once more from the first guess, for a clock change in between.
                val first = LocalClock.utcOffsetSeconds(zone, local) ?: return null
                val second = LocalClock.utcOffsetSeconds(zone, local - first) ?: return null
                local - second
            }
        }
    }

    /** "Thu 2026-12-24 09:00 UTC-3": [epochSeconds] in [zone], or in UTC when the zone is unknown. */
    fun format(
        epochSeconds: Long,
        zone: String,
    ): String {
        val offset = LocalClock.utcOffsetSeconds(zone, epochSeconds) ?: 0L
        val local = epochSeconds + offset
        val days = local.floorDiv(DAY)
        val secondOfDay = local - days * DAY
        val (year, month, day) = civilFromDays(days)
        val weekday = WEEKDAYS[days.mod(7)]
        return "$weekday $year-${pad(month)}-${pad(day)} ${pad((secondOfDay / 3_600).toInt())}:${pad((secondOfDay % 3_600 / 60).toInt())} ${offsetText(offset)}"
    }

    /**
     * "2026-12-24", and the time after it when the day isn't covered whole: [epochSeconds] in [zone],
     * the start of a range or, with [isEnd], its end.
     */
    fun formatDay(
        epochSeconds: Long,
        zone: String = LocalClock.zoneId(),
        isEnd: Boolean = false,
    ): String {
        val local = epochSeconds + (LocalClock.utcOffsetSeconds(zone, epochSeconds) ?: 0L)
        val days = local.floorDiv(DAY)
        val (year, month, day) = civilFromDays(days)
        val minute = ((local - days * DAY) / 60).toInt()
        val time = if (minute == (if (isEnd) 24 * 60 - 1 else 0)) "" else " " + clock(minute / 60, minute % 60)
        return "$year-${pad(month)}-${pad(day)}$time"
    }

    private val MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

    /** "Thu Dec 24, 09:00": [epochSeconds] on this device's clock. */
    fun formatShort(
        epochSeconds: Long,
        zone: String = LocalClock.zoneId(),
    ): String {
        val local = epochSeconds + (LocalClock.utcOffsetSeconds(zone, epochSeconds) ?: 0L)
        val days = local.floorDiv(DAY)
        val secondOfDay = local - days * DAY
        val (_, month, day) = civilFromDays(days)
        return "${WEEKDAYS[days.mod(7)]} ${MONTHS[month - 1]} $day, ${pad((secondOfDay / 3_600).toInt())}:${pad((secondOfDay % 3_600 / 60).toInt())}"
    }

    /** HH:mm. */
    fun clock(
        hour: Int,
        minute: Int,
    ) = pad(hour) + ":" + pad(minute)

    /** [value] with two decimals, rounded half up: 0.42, 12.50. For amounts, which aren't negative. */
    fun twoDecimals(value: Double): String {
        val cents = floor(value * 100 + 0.5).toLong()
        return "${cents / 100}.${pad((cents % 100).toInt())}"
    }

    /** [value] with one decimal, rounded half up: 1.5, 12.0. */
    fun oneDecimal(value: Double): String {
        val tenths = floor(value * 10 + 0.5).toLong()
        return "${tenths / 10}.${tenths % 10}"
    }

    private fun pad(value: Int) = value.toString().padStart(2, '0')

    /** UTC, UTC+1, UTC-3, UTC+5:30. */
    private fun offsetText(offset: Long): String {
        if (offset == 0L) return "UTC"
        val sign = if (offset > 0) "+" else "-"
        val abs = if (offset > 0) offset else -offset
        val minutes = abs % 3_600 / 60
        return "UTC" + sign + (abs / 3_600) + if (minutes != 0L) ":" + pad(minutes.toInt()) else ""
    }
}
