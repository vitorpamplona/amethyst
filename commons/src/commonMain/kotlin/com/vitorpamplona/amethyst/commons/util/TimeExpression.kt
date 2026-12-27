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

import com.vitorpamplona.amethyst.commons.search.calendar.LocalClock
import com.vitorpamplona.amethyst.commons.search.calendar.SearchDate
import com.vitorpamplona.amethyst.commons.search.calendar.atTime
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * A point in time as a person types it, in English, turned into unix seconds. In order:
 *
 * | Text | Meaning |
 * |---|---|
 * | `1700000000` | exactly that unix second (so `2024` is second 2024, not a year) |
 * | `now` | now |
 * | `today`, `yesterday`, `tomorrow`, `2024-03-01`, `2024-03`, `March 1 2024` | the whole local day (or month): its first second for [Bound.START], its last for [Bound.END] |
 * | the same with a time: `2024-03-01T15:30`, `2024-03-01 15:30:10Z`, `yesterday 9:00` | that instant, local unless a zone is given |
 * | `90s`, `30m`, `12h`, `7d`, `2w`, `1h30m`, `2 hours` | that long ago ([Bias.PAST]) or from now ([Bias.FUTURE]) |
 * | `2 days ago`, `an hour ago`, `in two weeks`, `3 months from now` | that instant, whatever the bias |
 *
 * `yesterday` is a day and not "24 hours ago", so `since yesterday until yesterday` covers one day.
 */
object TimeExpression {
    /** Which way a span without `ago` or `in` points. */
    enum class Bias { PAST, FUTURE }

    /** Which end of a day a date without a time means. */
    enum class Bound { START, END }

    fun parse(
        text: String,
        now: Long = TimeUtils.now(),
        bias: Bias = Bias.PAST,
        bound: Bound = Bound.START,
    ): Long? {
        val t = text.trim().lowercase().replace(SPACES, " ")
        if (t.isEmpty()) return null
        if (t.all { it in '0'..'9' }) return t.toLongOrNull()
        if (t == "now") return now
        return parseDate(t, now, bound) ?: parseSpan(t, now, bias)
    }

    private val SPACES = Regex("[ \\t]+")

    /** A time of day, with an optional zone, at the end of a date. */
    private val TIME = Regex("^(.+?)(?: at |t| )([0-9]{1,2}):([0-9]{2})(?::([0-9]{2})(?:\\.[0-9]+)?)? ?(z|utc|gmt|[+-][0-9]{2}:?[0-9]{2})?$")

    private fun parseDate(
        text: String,
        now: Long,
        bound: Bound,
    ): Long? {
        val time = TIME.matchEntire(text)
        if (time == null) {
            val days = dayRange(text, now) ?: return null
            return if (bound == Bound.START) LocalClock.startOfDay(days.first) else LocalClock.endOfDay(days.second)
        }
        val (dayText, hourText, minuteText, secondText, zone) = time.destructured
        val (day, lastDay) = dayRange(dayText, now) ?: return null
        val hour = hourText.toInt()
        val minute = minuteText.toInt()
        val second = secondText.ifEmpty { "0" }.toInt()
        if (day != lastDay || hour > 23 || minute > 59 || second > 59) return null
        if (zone.isEmpty()) return LocalClock.atTime(day, hour, minute) + second
        val offset = zoneOffset(zone) ?: return null
        return day.daysFromEpoch() * TimeUtils.ONE_DAY + hour * TimeUtils.ONE_HOUR + minute * TimeUtils.ONE_MINUTE + second - offset
    }

    private fun zoneOffset(zone: String): Long? {
        if (zone[0] != '+' && zone[0] != '-') return 0
        val digits = zone.drop(1).replace(":", "")
        val hours = digits.take(2).toInt()
        val minutes = digits.drop(2).toInt()
        if (hours > 18 || minutes > 59) return null
        val seconds = hours * 3600L + minutes * 60L
        return if (zone[0] == '-') -seconds else seconds
    }

    private val ISO_DAY = Regex("^([0-9]{4})-([0-9]{1,2}|[a-z]{3,9})-([0-9]{1,2})$")
    private val ISO_MONTH = Regex("^([0-9]{4})-([0-9]{1,2})$")
    private val MONTH_DAY_YEAR = Regex("^([a-z]{3,9})\\.? ([0-9]{1,2})(?:st|nd|rd|th)?,? ([0-9]{4})$")
    private val DAY_MONTH_YEAR = Regex("^([0-9]{1,2})(?:st|nd|rd|th)? ([a-z]{3,9})\\.?,? ([0-9]{4})$")

    /** The first and last day [text] names; the same day twice unless it names a whole month. */
    private fun dayRange(
        text: String,
        now: Long,
    ): Pair<SearchDate, SearchDate>? {
        val today by lazy { localDay(now) }
        val day =
            when (text) {
                "today" -> today
                "yesterday" -> today.plusDays(-1)
                "tomorrow" -> today.plusDays(1)
                else -> null
            }
                ?: ISO_DAY.matchEntire(text)?.destructured?.let { (y, m, d) -> day(y, m, d) }
                ?: MONTH_DAY_YEAR.matchEntire(text)?.destructured?.let { (m, d, y) -> day(y, m, d) }
                ?: DAY_MONTH_YEAR.matchEntire(text)?.destructured?.let { (d, m, y) -> day(y, m, d) }
        if (day != null) return day to day
        val (year, month) = ISO_MONTH.matchEntire(text)?.destructured ?: return null
        val first = day(year, month, "1") ?: return null
        return first to first.copy(day = SearchDate.lastDayOfMonth(first.year, first.month))
    }

    private fun localDay(unixSeconds: Long): SearchDate = SearchDate.civilFromDays(LocalClock.epochDayCounter().epochDay(unixSeconds))

    private fun day(
        year: String,
        month: String,
        day: String,
    ): SearchDate? {
        val m = month.toIntOrNull() ?: monthNumber(month) ?: return null
        val y = year.toInt()
        // Before 1970 there is no Nostr time to name.
        return if (y < 1970) null else SearchDate.of(y, m, day.toInt())
    }

    private val MONTHS = listOf("january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november", "december")

    /** `mar`, `sept`, `march`: a month's name or its first letters, three at least. */
    private fun monthNumber(name: String): Int? = MONTHS.indexOfFirst { name.length >= 3 && it.startsWith(name) }.takeIf { it >= 0 }?.plus(1)

    private val WORDED = Regex("^([a-z]+) ([a-z]+)$")
    private val SPAN = Regex("^(?:[0-9]+ ?[a-z]+(?: |, | and )?)+$|^[a-z]+ [a-z]+$")
    private val COUNTED = Regex("([0-9]+) ?([a-z]+)")

    private fun parseSpan(
        text: String,
        now: Long,
        bias: Bias,
    ): Long? {
        val (span, direction) =
            when {
                text.endsWith(" ago") -> text.removeSuffix(" ago") to -1
                text.endsWith(" from now") -> text.removeSuffix(" from now") to 1
                text.startsWith("in ") -> text.removePrefix("in ") to 1
                else -> text to if (bias == Bias.PAST) -1 else 1
            }
        val parts = spanParts(span) ?: return null
        var at = now
        for ((count, unit) in parts) at = shift(at, count * direction, unit) ?: return null
        return at.takeIf { it >= 0 }
    }

    private fun spanParts(span: String): List<Pair<Long, SpanUnit>>? {
        if (!SPAN.matches(span)) return null
        if (span[0] !in '0'..'9') {
            val (word, unit) = WORDED.matchEntire(span)?.destructured ?: return null
            return listOf((WORDS[word] ?: return null) to (SpanUnit.of(unit) ?: return null))
        }
        return COUNTED.findAll(span).toList().map { part ->
            val (count, unit) = part.destructured
            val n = count.toLongOrNull()?.takeIf { it <= MAX_COUNT } ?: return null
            n to (SpanUnit.of(unit) ?: return null)
        }
    }

    private fun shift(
        at: Long,
        count: Long,
        unit: SpanUnit,
    ): Long? {
        if (unit.months == 0) return at + count * unit.seconds
        val months = (count * unit.months).takeIf { it in -MAX_MONTHS..MAX_MONTHS } ?: return null
        // The same wall clock time on the same day of another month.
        val day = localDay(at)
        val target = day.plusMonths(months.toInt())
        return LocalClock.startOfDay(target) + (at - LocalClock.startOfDay(day))
    }

    private const val MAX_COUNT = 10_000_000_000L
    private const val MAX_MONTHS = 12_000L

    private val WORDS =
        listOf("one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve")
            .withIndex()
            .associate { (i, word) -> word to i + 1L } + mapOf("a" to 1L, "an" to 1L)

    private enum class SpanUnit(
        val seconds: Long,
        val months: Int,
        vararg val names: String,
    ) {
        SECOND(1, 0, "s", "sec", "secs", "second", "seconds"),
        MINUTE(60, 0, "m", "min", "mins", "minute", "minutes"),
        HOUR(3_600, 0, "h", "hr", "hrs", "hour", "hours"),
        DAY(86_400, 0, "d", "day", "days"),
        WEEK(604_800, 0, "w", "wk", "wks", "week", "weeks"),
        MONTH(0, 1, "mo", "month", "months"),
        YEAR(0, 12, "y", "yr", "yrs", "year", "years"),
        ;

        companion object {
            fun of(name: String): SpanUnit? = entries.firstOrNull { name in it.names }
        }
    }
}
