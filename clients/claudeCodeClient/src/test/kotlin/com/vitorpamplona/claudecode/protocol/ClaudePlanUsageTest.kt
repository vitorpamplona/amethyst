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
package com.vitorpamplona.claudecode.protocol

import com.vitorpamplona.agents.AgentEvent
import com.vitorpamplona.agents.PlanUsageWindow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ClaudePlanUsageTest {
    // Claude Code 2.1.339, on a plan with only a weekly limit (ids replaced).
    private val event =
        """{"type":"rate_limit_event","rate_limit_info":{"status":"allowed","resetsAt":1797152400,"rateLimitType":"seven_day",""" +
            """"overageStatus":"rejected","overageDisabledReason":"org_level_disabled","isUsingOverage":false,""" +
            """"unifiedWindows":{"seven_day":{"utilization":0.22,"resetsAt":1797152400,"status":"allowed"}}},""" +
            """"uuid":"00000000-0000-0000-0000-000000000001","session_id":"00000000-0000-0000-0000-000000000002"}"""

    @Test
    fun theEventBecomesTheWeeksWindow() {
        val message = assertIs<ClaudeMessage.RateLimit>(ClaudeMessage.parse(event))
        val usage = assertIs<AgentEvent.PlanUsageUpdated>(ClaudeEvents.of(message)).usage
        assertEquals(
            listOf(PlanUsageWindow("seven_day", PlanUsageWindow.WEEK_MINUTES, null, 22, 1797152400, limited = false, approximate = true)),
            usage.windows,
        )
    }

    @Test
    fun everyWindowCountsAndARejectedOneIsFull() {
        val line =
            """{"type":"rate_limit_event","rate_limit_info":{"status":"rejected","unifiedWindows":{""" +
                """"five_hour":{"utilization":1.0,"resetsAt":1797000000,"status":"rejected"},""" +
                """"seven_day_opus":{"utilization":0.415,"resetsAt":1797152400,"status":"allowed_warning"}}}}"""
        val usage = (ClaudeMessage.parse(line) as ClaudeMessage.RateLimit).usage!!
        val (session, opus) = usage.windows
        assertEquals(PlanUsageWindow.SESSION_MINUTES, session.minutes)
        assertEquals(100, session.usedPercent)
        assertTrue(session.limited)
        assertEquals("Opus", opus.scope)
        assertEquals(41, opus.usedPercent)
        assertEquals(session, usage.tightest)
    }

    @Test
    fun anEventWithOnlyAStatusSaysNothing() {
        // What earlier releases sent (the recorded fixtures).
        val message = ClaudeMessage.parse("""{"type":"rate_limit_event","rate_limit_info":{"status":"allowed"},"uuid":"u","session_id":"s"}""")
        assertNull(ClaudeEvents.of(message!!))
    }

    private val now = ZonedDateTime.of(2026, 12, 9, 17, 0, 0, 0, ZoneId.of("America/New_York"))

    @Test
    fun usageTextBecomesWindows() {
        // `/usage` in Claude Code 2.1.339, with a session line in the same shape.
        val text =
            """
            You are currently using your subscription to power your Claude Code usage

            Current session: 5% used · resets 9pm (America/New_York)
            Current week (all models): 22% used · resets Dec 13 at 4am (America/New_York)
            Current week (Fable): 0% used · resets Dec 13 at 4am (America/New_York)

            What's contributing to your usage?
              81%  Start fresh when you switch tasks · run /clear
            """.trimIndent()
        val usage = ClaudePlanUsage.fromUsageText(text, now)!!
        assertEquals(listOf("five_hour", "seven_day", "seven_day_fable"), usage.windows.map { it.key })
        assertEquals(listOf(5, 22, 0), usage.windows.map { it.usedPercent })
        assertEquals("Fable", usage.windows[2].scope)
        assertEquals(ZonedDateTime.of(2026, 12, 9, 21, 0, 0, 0, now.zone).toEpochSecond(), usage.windows[0].resetsAt)
        assertEquals(ZonedDateTime.of(2026, 12, 13, 4, 0, 0, 0, now.zone).toEpochSecond(), usage.windows[1].resetsAt)
    }

    @Test
    fun extraNotesBetweenUsedAndResetsAreSkipped() {
        // `/usage` in Claude Code 2.1.339 late in the week: a `day N of 7` note before the reset.
        val text =
            """
            Current week (all models): 42% used · day 6 of 7 · resets Dec 13 at 4am (America/New_York)
            Current week (Fable): 0% used · resets Dec 13 at 4am (America/New_York)
            """.trimIndent()
        val usage = ClaudePlanUsage.fromUsageText(text, now)!!
        assertEquals(listOf("seven_day", "seven_day_fable"), usage.windows.map { it.key })
        assertEquals(listOf(42, 0), usage.windows.map { it.usedPercent })
        assertEquals(ZonedDateTime.of(2026, 12, 13, 4, 0, 0, 0, now.zone).toEpochSecond(), usage.windows[0].resetsAt)
        assertEquals(42, usage.tightest?.usedPercent)
    }

    @Test
    fun aNoteWithoutAResetStillCounts() {
        val usage = ClaudePlanUsage.fromUsageText("Current week (all models): 42% used · day 6 of 7", now)!!
        assertEquals(42, usage.windows.single().usedPercent)
        assertNull(usage.windows.single().resetsAt)
        assertNull(usage.windows.single().resetsText)
    }

    @Test
    fun anUnfamiliarTailCostsTheResetNotTheFigure() {
        // Any lone symbol starts a note, and a note after the reset stays out of it.
        val bullet = ClaudePlanUsage.fromUsageText("Current week (all models): 42% used • resets Dec 13 at 4am (America/New_York) • day 6 of 7", now)!!
        assertEquals(ZonedDateTime.of(2026, 12, 13, 4, 0, 0, 0, now.zone).toEpochSecond(), bullet.windows.single().resetsAt)
        val dash = ClaudePlanUsage.fromUsageText("Current week (all models): 42% used - pace: ahead", now)!!
        assertEquals(42, dash.windows.single().usedPercent)
        assertNull(dash.windows.single().resetsAt)
    }

    @Test
    fun noPlanNoWindows() {
        assertNull(ClaudePlanUsage.fromUsageText("You are using an API key. Usage is billed per token.", now))
    }

    @Test
    fun resetTimesRollForward() {
        // A time already past today is tomorrow's; a date already past this year is next year's.
        assertEquals(ZonedDateTime.of(2026, 12, 10, 9, 30, 0, 0, now.zone).toEpochSecond(), ClaudePlanUsage.resetInstant("9:30am (America/New_York)", now))
        assertEquals(ZonedDateTime.of(2027, 1, 2, 16, 0, 0, 0, now.zone).toEpochSecond(), ClaudePlanUsage.resetInstant("Jan 2 at 4pm (America/New_York)", now))
        assertNull(ClaudePlanUsage.resetInstant("soon", now))
    }

    @Test
    fun anUnreadableResetIsKeptAsWritten() {
        val usage = ClaudePlanUsage.fromUsageText("Current week (all models): 40% used · resets in 3 days", now)!!
        assertNull(usage.windows.single().resetsAt)
        assertEquals("in 3 days", usage.windows.single().resetsText)
    }

    @Test
    fun aModelsWeekInTextHasTheEventsKey() {
        val usage = ClaudePlanUsage.fromUsageText("Current week (Sonnet only): 30% used", now)!!
        assertEquals("seven_day_sonnet", usage.windows.single().key)
        assertEquals("Sonnet", usage.windows.single().scope)
    }

    @Test
    fun theEventsFigureIsRoundedDown() {
        val info = """{"unifiedWindows":{"seven_day":{"utilization":0.29},"five_hour":{"utilization":0.999}}}"""
        val usage = ClaudePlanUsage.fromEvent(Json.parseToJsonElement(info).jsonObject, 0)!!
        assertEquals(listOf(99, 29), usage.windows.map { it.usedPercent })
    }
}
