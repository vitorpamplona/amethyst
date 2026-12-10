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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.claudecode

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.vitorpamplona.agents.PlanUsage
import com.vitorpamplona.agents.PlanUsageWindow
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import org.junit.Rule
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals

class PlanUsageUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val zone = ZoneId.of("America/New_York")
    private val now = ZonedDateTime.of(2026, 12, 9, 17, 0, 0, 0, zone)

    private fun at(time: ZonedDateTime) = absoluteTime(time.toEpochSecond(), now.toInstant().toEpochMilli(), zone, Locale.US)

    @Test
    fun resetTimesAreAsShortAsStillClear() {
        // Within a day: the time.
        assertEquals("9:00\u202FPM", at(now.withHour(21)))
        // Within a week: the weekday too.
        assertEquals("Sun 4:00\u202FAM", at(ZonedDateTime.of(2026, 12, 13, 4, 0, 0, 0, zone)))
        // Further: the date, without this year's number.
        assertEquals("Dec 31", at(ZonedDateTime.of(2026, 12, 31, 4, 0, 0, 0, zone)))
        // Next year's keeps it.
        assertEquals("Jan 8, 2027", at(ZonedDateTime.of(2027, 1, 8, 13, 30, 0, 0, zone)))
    }

    @Test
    fun eachLocaleWritesTheDateItsOwnWay() {
        val d = ZonedDateTime.of(2026, 12, 31, 4, 0, 0, 0, zone).toEpochSecond()
        val nowMs = now.toInstant().toEpochMilli()
        // Dropping the year must not leave its words behind ("31 de dez. de", "31 дек. г.").
        assertEquals("31. Dez.", absoluteTime(d, nowMs, zone, Locale.GERMANY))
        assertEquals("31 de dez.", absoluteTime(d, nowMs, zone, Locale.forLanguageTag("pt-BR")))
        assertEquals("31 \u0434\u0435\u043A.", absoluteTime(d, nowMs, zone, Locale.forLanguageTag("ru")))
        assertEquals("12\u670831\u65E5", absoluteTime(d, nowMs, zone, Locale.JAPAN))
    }

    @Test
    fun aReachedLimitSaysWhenItComesBack() {
        val inTwoHours = System.currentTimeMillis() / 1000 + 2 * 3600 + 30
        val usage = PlanUsage(listOf(PlanUsageWindow("five_hour", PlanUsageWindow.SESSION_MINUTES, null, 100, inTwoHours, limited = true)), System.currentTimeMillis())
        compose.setContent { AmethystPreviewTheme(dark = false) { PlanMeter(usage) {} } }
        compose.onNodeWithText("Limit reached · resets in 2 hours").assertExists()
    }

    @Test
    fun aLimitWhoseResetPassedReadsEmpty() {
        val anHourAgo = System.currentTimeMillis() / 1000 - 3600
        val usage = PlanUsage(listOf(PlanUsageWindow("five_hour", PlanUsageWindow.SESSION_MINUTES, null, 100, anHourAgo, limited = true)), System.currentTimeMillis() - 7_200_000)
        compose.setContent { AmethystPreviewTheme(dark = false) { PlanMeter(usage) {} } }
        compose.onNodeWithText("0% of plan").assertExists()
    }
}
