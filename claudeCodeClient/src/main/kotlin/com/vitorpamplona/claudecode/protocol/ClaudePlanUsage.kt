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

import com.vitorpamplona.agents.PlanUsage
import com.vitorpamplona.agents.PlanUsageWindow
import kotlinx.serialization.json.JsonObject
import java.time.DateTimeException
import java.time.LocalDate
import java.time.LocalTime
import java.time.Month
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.floor

/**
 * Claude Code's plan limits, from the two places it gives them: the `rate_limit_event` it writes
 * after each request, and the text of its `/usage` command, which spends nothing.
 *
 * The event, as of 2.1.339:
 * `{"type":"rate_limit_event","rate_limit_info":{"status":"allowed","resetsAt":1797152400,
 * "rateLimitType":"seven_day","unifiedWindows":{"seven_day":{"utilization":0.22,"resetsAt":1797152400,"status":"allowed"}}}}`
 * with `utilization` from 0 to 1 and `resetsAt` in epoch seconds. Older releases sent only `status`.
 */
object ClaudePlanUsage {
    /** The windows in a `rate_limit_event`'s `rate_limit_info`; null when it carries none (only a status). */
    fun fromEvent(
        info: JsonObject,
        nowMillis: Long = System.currentTimeMillis(),
    ): PlanUsage? {
        val windows =
            info.obj("unifiedWindows")?.mapNotNull { (key, value) ->
                val window = value as? JsonObject ?: return@mapNotNull null
                window(key, window.double("utilization"), window.long("resetsAt"), window.string("status"))
            } ?: info.string("rateLimitType")?.let { key ->
                // The single-window form: the window the request counted against.
                listOfNotNull(window(key, info.double("utilization"), info.long("resetsAt"), info.string("status")))
            }
        return windows?.takeIf { it.isNotEmpty() }?.let { PlanUsage(it.sortedWith(PlanUsageWindow.ORDER), nowMillis) }
    }

    private fun window(
        key: String,
        utilization: Double?,
        resetsAt: Long?,
        status: String?,
    ): PlanUsageWindow? {
        val limited = status == "rejected"
        // A window with no figure is only worth showing when it is full.
        // Rounded down, as `/usage` does, so the two differ only by the event's coarser figure. The
        // epsilon keeps 0.29 * 100 = 28.999… at 29.
        val percent = utilization?.let { floor(it * 100 + 1e-6).toInt().coerceIn(0, 100) } ?: if (limited) 100 else return null
        val (minutes, scope) = shapeOf(key)
        // Two decimals, rounded down: `/usage` may read a point higher for the same usage.
        return PlanUsageWindow(key, minutes, scope, percent, resetsAt, limited = limited, approximate = utilization != null)
    }

    /** `five_hour`, `seven_day`, `seven_day_opus`: how long the window is, and the model it counts alone. */
    internal fun shapeOf(key: String): Pair<Long?, String?> =
        when {
            key == "five_hour" -> PlanUsageWindow.SESSION_MINUTES to null
            key == "seven_day" -> PlanUsageWindow.WEEK_MINUTES to null
            key.startsWith("seven_day_") -> PlanUsageWindow.WEEK_MINUTES to titled(key.removePrefix("seven_day_"))
            key.startsWith("five_hour_") -> PlanUsageWindow.SESSION_MINUTES to titled(key.removePrefix("five_hour_"))
            else -> null to titled(key)
        }

    private fun titled(word: String) = word.replace('_', ' ').replaceFirstChar { it.titlecase(Locale.ROOT) }

    /**
     * `Current week (all models): 22% used`, the part of a `/usage` line that must be there. What
     * follows is notes (`· day 6 of 7`) and the reset, in any order, and is read apart, so a new
     * note can cost the reset but never the figure: a `/usage` reading lists every window, and a
     * line dropped here would wipe that window from the meter.
     */
    private val USAGE_LINE = Regex("""^\s*Current (session|week)(?: \(([^)]+)\))?\s*:\s*(\d{1,3})% used\b(.*)$""", RegexOption.IGNORE_CASE)

    /** `resets Dec 13 at 4am (America/New_York)`, up to the next note. */
    private val RESETS = Regex("""\bresets (.+)$""", RegexOption.IGNORE_CASE)

    /** What starts a note: a lone symbol between spaces (`·`, `•`, `-`, `|`). */
    private val NOTE_SEPARATOR = Regex("""\s+[^\w\s()]\s+""")

    /**
     * The windows in `/usage`'s text; null when it lists none (an API key, no plan). The text is
     * for people, so only its `Current …: N% used · resets …` lines are read.
     */
    fun fromUsageText(
        text: String,
        now: ZonedDateTime = ZonedDateTime.now(),
    ): PlanUsage? {
        val windows =
            text
                .lineSequence()
                .mapNotNull { line ->
                    val match = USAGE_LINE.matchEntire(line) ?: return@mapNotNull null
                    val (period, rawScope, percent, tail) = match.destructured
                    val resets =
                        RESETS
                            .find(tail)
                            ?.groupValues
                            ?.get(1)
                            ?.split(NOTE_SEPARATOR, limit = 2)
                            ?.first()
                            ?.trim()
                            .orEmpty()
                    // "Sonnet only" is the event's `seven_day_sonnet`: the same key, so the two readings meet.
                    val scope = rawScope.replace(ONLY, "").takeUnless { it.isBlank() || it.equals("all models", ignoreCase = true) }
                    val session = period.equals("session", ignoreCase = true)
                    val base = if (session) "five_hour" else "seven_day"
                    val key = scope?.let { base + "_" + it.lowercase(Locale.ROOT).replace(' ', '_') } ?: base
                    val resetsAt = resets.takeIf { it.isNotBlank() }?.let { resetInstant(it, now) }
                    PlanUsageWindow(
                        key = key,
                        minutes = if (session) PlanUsageWindow.SESSION_MINUTES else PlanUsageWindow.WEEK_MINUTES,
                        scope = scope,
                        usedPercent = percent.toInt().coerceIn(0, 100),
                        resetsAt = resetsAt,
                        resetsText = resets.takeIf { it.isNotBlank() && resetsAt == null },
                        limited = percent.toInt() >= 100,
                    )
                }.toList()
        return windows.takeIf { it.isNotEmpty() }?.let { PlanUsage(it.sortedWith(PlanUsageWindow.ORDER), now.toInstant().toEpochMilli()) }
    }

    private val ONLY = Regex("""\s+only$""", RegexOption.IGNORE_CASE)

    /** `Dec 13 at 4am (America/New_York)`, `3:30pm (Europe/Paris)` */
    private val RESET = Regex("""^(?:([A-Za-z]{3})[a-z]*\.? (\d{1,2}),?(?: at)? )?(\d{1,2})(?::(\d{2}))?\s*([ap]m)(?: \(([^)]+)\))?$""", RegexOption.IGNORE_CASE)

    /** The next moment [text] names, in epoch seconds; null when it can't be read. */
    internal fun resetInstant(
        text: String,
        now: ZonedDateTime,
    ): Long? {
        val match = RESET.matchEntire(text.trim()) ?: return null
        val (monthName, day, hour, minute, half, zoneName) = match.destructured
        return try {
            val zone = zoneName.takeIf { it.isNotBlank() }?.let { ZoneId.of(it) } ?: now.zone
            val local = now.withZoneSameInstant(zone)
            val hour24 = hour.toInt() % 12 + if (half.equals("pm", ignoreCase = true)) 12 else 0
            val time = LocalTime.of(hour24, minute.ifEmpty { "0" }.toInt())
            val reset =
                if (monthName.isNotEmpty()) {
                    val month = Month.entries.firstOrNull { it.getDisplayName(TextStyle.SHORT, Locale.ENGLISH).equals(monthName, ignoreCase = true) } ?: return null
                    val date = LocalDate.of(local.year, month, day.toInt())
                    val sameYear = ZonedDateTime.of(date, time, zone)
                    // "Jan 2" read in late December is next year's.
                    if (sameYear.isBefore(local.minusDays(1))) sameYear.plusYears(1) else sameYear
                } else {
                    val today = ZonedDateTime.of(local.toLocalDate(), time, zone)
                    if (today.isBefore(local)) today.plusDays(1) else today
                }
            reset.toEpochSecond()
        } catch (e: DateTimeException) {
            null
        }
    }
}
