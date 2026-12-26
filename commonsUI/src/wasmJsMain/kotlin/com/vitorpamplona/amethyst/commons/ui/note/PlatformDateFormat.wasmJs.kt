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

package com.vitorpamplona.amethyst.commons.ui.note

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.vitorpamplona.amethyst.commons.ui.platform.browserLocaleTag
import kotlin.js.ExperimentalWasmJsInterop

actual class DateSkeletonFormatter actual constructor(
    skeleton: String,
) {
    private val formatter = BrowserDateFormat(intlOptionsOf(skeleton))

    actual fun format(epochMillis: Long): String = formatter.format(epochMillis)
}

actual fun calendarYearAndDay(epochMillis: Long): Int = yearAndDay(epochMillis.toJsEpochMillis())

actual fun calendarDate(epochMillis: Long): Int = yearMonthDay(epochMillis.toJsEpochMillis())

// One formatter for every feed item. The language decides between 12 and 24 hours: a browser
// doesn't tell the system's own setting.
private val timeOfDayFormatter = BrowserDateFormat("{\"timeStyle\":\"short\"}")

private val timeOfDay: (Long) -> String = { epochMillis -> timeOfDayFormatter.format(epochMillis) }

@Composable
actual fun rememberTimeOfDayFormatter(): (epochMillis: Long) -> String = timeOfDay

@Composable
actual fun rememberIs24HourClock(): Boolean = remember { uses24Hours(browserLocaleTag()) }

/** Null, as on iOS: the shared translations write the span. */
actual fun relativeTimeSpanShortOrNull(
    epochMillis: Long,
    nowMillis: Long,
    nowLabel: String,
): String? = null

// The day of the year is counted between two UTC midnights, so a daylight-saving change can't cut one short.
private fun yearAndDay(epochMillis: Double): Int =
    js(
        """(() => {
            const at = new Date(epochMillis)
            const midnight = new Date(0)
            midnight.setUTCFullYear(at.getFullYear(), at.getMonth(), at.getDate())
            const firstDay = new Date(0)
            firstDay.setUTCFullYear(at.getFullYear(), 0, 1)
            return at.getFullYear() * 1000 + Math.round((midnight.getTime() - firstDay.getTime()) / 86400000) + 1
        })()""",
    )

private fun yearMonthDay(epochMillis: Double): Int =
    js(
        """(() => {
            const at = new Date(epochMillis)
            return at.getFullYear() * 10000 + (at.getMonth() + 1) * 100 + at.getDate()
        })()""",
    )

private fun uses24Hours(locale: String): Boolean = js("new Intl.DateTimeFormat(locale, { hour: 'numeric' }).resolvedOptions().hourCycle.startsWith('h2')")
