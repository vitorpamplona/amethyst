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
import com.vitorpamplona.quartz.nipFBScheduledTasks.CronZone

/**
 * [FrontPageClock]'s day arithmetic for a platform that can only say how far ahead of UTC its
 * zone is at an instant (the browser's `Date`, Foundation's `NSTimeZone`). It lives here, not in
 * each actual, so commonTest runs it through the clock changes: Apple source sets compile off a
 * Mac but their tests never run there.
 */
internal class OffsetFrontPageClock(
    private val offsets: ZoneOffsets,
) {
    private fun localDay(epochSec: Long): Long = (epochSec + offsets.at(epochSec)).floorDiv(DAY)

    fun dayKey(epochSec: Long): String = SearchDate.civilFromDays(localDay(epochSec)).ymd()

    fun nextRun(
        nowEpochSec: Long,
        hour: Int,
        minute: Int,
    ): Long {
        val today = todayAt(nowEpochSec, hour, minute)
        return if (today > nowEpochSec) today else at(localDay(nowEpochSec) + 1, hour, minute)
    }

    fun todayAt(
        nowEpochSec: Long,
        hour: Int,
        minute: Int,
    ): Long = at(localDay(nowEpochSec), hour, minute)

    /**
     * The instant the local clock reads [hour]:[minute] on [day] (days since 1970-01-01). As
     * `java.time` does on the JVM, a time the clocks skip moves forward by the gap, and a time
     * they repeat is the first of the two.
     */
    private fun at(
        day: Long,
        hour: Int,
        minute: Int,
    ): Long {
        val wall = day * DAY + hour.coerceIn(0, 23) * 3_600L + minute.coerceIn(0, 59) * 60L
        val offsetBefore = offsets.at(wall - DAY)
        val offsetAfter = offsets.at(wall + DAY)
        val early = wall - offsetBefore
        if (offsets.at(early) == offsetBefore) return early
        val late = wall - offsetAfter
        return if (offsets.at(late) == offsetAfter) late else early
    }

    companion object {
        private const val DAY = 86_400L

        private val offsetLike = Regex("^([+-]|(UTC|GMT|UT)[+-])", RegexOption.IGNORE_CASE)

        /**
         * Offsets (`+05:00`, `UTC+5`) are not zone names in NIP-FB, though `Intl` and
         * `NSTimeZone` take some of them; [lookup] answers for the names that are left.
         */
        fun cronZone(
            zone: String?,
            lookup: (String) -> ZoneOffsets?,
        ): CronZone? {
            if (zone == null || offsetLike.containsMatchIn(zone)) return null
            return lookup(zone)?.let { known -> CronZone { known.at(it).toInt() } }
        }
    }
}
