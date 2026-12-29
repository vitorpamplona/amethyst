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
@file:OptIn(ExperimentalWasmJsInterop::class)

package com.vitorpamplona.amethyst.commons.search.calendar

import com.vitorpamplona.amethyst.commons.util.BrowserTimeZone
import com.vitorpamplona.amethyst.commons.util.browserLocale
import com.vitorpamplona.amethyst.commons.util.browserTimeZoneId
import com.vitorpamplona.amethyst.commons.util.browserUtcOffsetSeconds
import com.vitorpamplona.amethyst.commons.util.intlDateFormat
import com.vitorpamplona.amethyst.commons.util.intlFormat
import com.vitorpamplona.quartz.utils.currentTimeSeconds
import kotlin.js.ExperimentalWasmJsInterop

private val localZone = ZoneOffsets { browserUtcOffsetSeconds(it) }

// The labels format a civil day at its UTC midnight, in UTC, so no zone can move it to another day.
private const val MONTH_LABEL = """{"month":"long","year":"numeric","calendar":"gregory","timeZone":"UTC"}"""
private const val DAY_LABEL = """{"day":"numeric","month":"short","year":"numeric","calendar":"gregory","timeZone":"UTC"}"""
private const val NARROW_WEEKDAY = """{"weekday":"narrow","timeZone":"UTC"}"""

private fun SearchDate.utcMidnightMillis(): Double = daysFromEpoch() * 86_400_000.0

actual object LocalClock {
    actual fun startOfDay(date: SearchDate): Long = ZoneMath.startOfDay(date, localZone)

    actual fun endOfDay(date: SearchDate): Long = ZoneMath.endOfDay(date, localZone)

    actual fun today(): SearchDate = ZoneMath.dayAt(currentTimeSeconds(), localZone)

    actual fun utcOffsetSeconds(unixSeconds: Long): Long = localZone.at(unixSeconds)

    actual fun utcOffsetSeconds(
        zoneId: String,
        unixSeconds: Long,
    ): Long? = BrowserTimeZone.of(zoneId.trim())?.utcOffsetSeconds(unixSeconds)

    actual fun epochDayCounter(): EpochDayCounter = EpochDayCounter { ZoneMath.epochDayAt(it, localZone) }

    actual fun firstDayOfWeek(): Int = firstWeekday(browserLocale())

    actual fun zoneId(): String = browserTimeZoneId()

    actual fun monthLabel(date: SearchDate): String = intlFormat(intlDateFormat(browserLocale(), MONTH_LABEL), date.firstOfMonth().utcMidnightMillis())

    actual fun dayLabel(date: SearchDate): String = intlFormat(intlDateFormat(browserLocale(), DAY_LABEL), date.utcMidnightMillis())

    actual fun narrowWeekdayNames(): List<String> {
        // 2026-01-04 is a Sunday, so seven days from it spell the week Sunday-first.
        val sunday = SearchDate(2026, 1, 4)
        val format = intlDateFormat(browserLocale(), NARROW_WEEKDAY)
        return (0..6).map { intlFormat(format, sunday.plusDays(it).utcMidnightMillis()) }
    }
}

/**
 * 0 = Sunday. `Intl` counts 1..7 from Monday. Firefox had no week data until recently: there, the
 * CLDR countries that start on a Sunday or a Saturday, and Monday for the rest.
 */
private fun firstWeekday(locale: String): Int =
    js(
        """(() => {
            const parsed = new Intl.Locale(locale)
            const week = parsed.getWeekInfo ? parsed.getWeekInfo() : parsed.weekInfo
            if (week && week.firstDay >= 1 && week.firstDay <= 7) return week.firstDay % 7
            const region = parsed.maximize().region
            const sunday = 'AG AS BD BR BS BT BW BZ CA CO DM DO ET GT GU HK HN ID IL IN JM JP KE KH KR LA MH MM MO MT MX MZ NI NP PA PE PH PK PR PT PY SA SG SV TH TT TW UM US VE VI WS YE ZA ZW'
            const saturday = 'AE AF BH DJ DZ EG IQ IR JO KW LY OM QA SD SY'
            if (sunday.split(' ').includes(region)) return 0
            return saturday.split(' ').includes(region) ? 6 : 1
        })()""",
    )
