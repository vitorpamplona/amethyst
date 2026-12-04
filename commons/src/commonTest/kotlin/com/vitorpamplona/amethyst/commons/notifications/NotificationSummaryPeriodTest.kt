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
package com.vitorpamplona.amethyst.commons.notifications

import com.vitorpamplona.amethyst.commons.search.calendar.SearchDate
import com.vitorpamplona.quartz.utils.BigDecimal
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlin.test.Test
import kotlin.test.assertEquals

class NotificationSummaryPeriodTest {
    @Test
    fun last24HoursSumsOnlyLast24HourlyBuckets() {
        val nowHour = 500_000L
        val nowSeconds = nowHour * TimeUtils.ONE_HOUR + 1200L
        val hourlyCounts =
            mapOf(
                nowHour - 25L to 100, // outside 24h window
                nowHour - 24L to 50, // outside 24h window
                nowHour - 23L to 7, // oldest included hour
                nowHour - 5L to 12,
                nowHour to 3,
            )

        assertEquals(
            22,
            NotificationSummaryState.sumCountForPeriod(
                period = NotificationSummaryPeriod.LAST_24H,
                hourly = hourlyCounts,
                daily = emptyMap(),
                nowSeconds = nowSeconds,
                today = SearchDate(2026, 12, 3),
            ),
        )
    }

    @Test
    fun last7DaysSumsExactSevenDayChartWindow() {
        val today = SearchDate(2026, 12, 3)
        val dailyCounts =
            mapOf(
                today.plusDays(-7).ymd() to 999, // 8 days ago -> excluded
                today.plusDays(-6).ymd() to 10,
                today.plusDays(-3).ymd() to 25,
                today.plusDays(-1).ymd() to 15,
                today.ymd() to 40,
            )

        assertEquals(
            90,
            NotificationSummaryState.sumCountForPeriod(
                period = NotificationSummaryPeriod.LAST_7D,
                hourly = emptyMap(),
                daily = dailyCounts,
                today = today,
            ),
        )
    }

    @Test
    fun zapAmountsSumCorrectlyFor24hAnd7d() {
        val nowHour = 500_000L
        val nowSeconds = nowHour * TimeUtils.ONE_HOUR + 60L
        val today = SearchDate(2026, 12, 3)

        val hourlyZaps =
            mapOf(
                nowHour - 24L to BigDecimal(500), // excluded
                nowHour - 23L to BigDecimal(21),
                nowHour to BigDecimal(1000),
            )
        val dailyZaps =
            mapOf(
                today.plusDays(-8).ymd() to BigDecimal(9999), // excluded
                today.plusDays(-6).ymd() to BigDecimal(200),
                today.plusDays(-2).ymd() to BigDecimal(350),
                today.ymd() to BigDecimal(1021),
            )

        assertEquals(
            BigDecimal(1021),
            NotificationSummaryState.sumAmountForPeriod(
                period = NotificationSummaryPeriod.LAST_24H,
                hourly = hourlyZaps,
                daily = dailyZaps,
                nowSeconds = nowSeconds,
                today = today,
            ),
        )
        assertEquals(
            BigDecimal(1571),
            NotificationSummaryState.sumAmountForPeriod(
                period = NotificationSummaryPeriod.LAST_7D,
                hourly = hourlyZaps,
                daily = dailyZaps,
                nowSeconds = nowSeconds,
                today = today,
            ),
        )
    }
}
