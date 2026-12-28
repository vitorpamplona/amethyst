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
package com.vitorpamplona.amethyst.commons.search.calendar

import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * The clock a date and time are read and picked on: the reader's own ([zoneId] null, [LocalClock]),
 * or the one on the wall of an IANA zone, as an event in another city keeps.
 */
class WallClock private constructor(
    val zoneId: String?,
) {
    private val offsets = ZoneOffsets { at -> zoneId?.let { LocalClock.utcOffsetSeconds(it, at) } ?: LocalClock.utcOffsetSeconds(at) }

    fun dateAt(unixSeconds: Long): SearchDate = SearchDate.civilFromDays((unixSeconds + offsets.at(unixSeconds)).floorDiv(TimeUtils.ONE_DAY.toLong()))

    fun secondOfDay(unixSeconds: Long): Int = (unixSeconds + offsets.at(unixSeconds)).mod(TimeUtils.ONE_DAY)

    /**
     * [unixSeconds] once its date and time are picked as [date] at [hour]:[minute]: untouched when
     * that is what this clock already shows, so confirming a picker never moves an event, not even
     * in the hour a clock change repeats.
     */
    fun moved(
        unixSeconds: Long,
        date: SearchDate,
        hour: Int,
        minute: Int,
    ): Long {
        val showsAlready = unixSeconds > 0L && dateAt(unixSeconds) == date && secondOfDay(unixSeconds) / TimeUtils.ONE_MINUTE == hour * 60 + minute
        return if (showsAlready) unixSeconds else atTime(date, hour, minute, offsets)
    }

    companion object {
        val DEVICE = WallClock(null)

        /** The clock of [zoneId], or [DEVICE] when it is missing, unknown here, or the reader's own. */
        fun of(zoneId: String?): WallClock {
            val id = zoneId?.trim()?.ifEmpty { null } ?: return DEVICE
            if (id == LocalClock.zoneId() || LocalClock.utcOffsetSeconds(id, 0L) == null) return DEVICE
            return WallClock(id)
        }

        fun isKnown(zoneId: String?): Boolean = !zoneId.isNullOrBlank() && LocalClock.utcOffsetSeconds(zoneId, 0L) != null
    }
}
