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
package com.vitorpamplona.agents

/**
 * How much of the user's plan an agent's account has used: one entry per limit the agent reports
 * (a five-hour session, the week, the week on one model). Agents bill by plan windows, not by
 * the token: when one is full, the agent stops until it resets.
 */
data class PlanUsage(
    val windows: List<PlanUsageWindow>,
    /** When this was read, in epoch milliseconds. */
    val updatedAt: Long,
) {
    /** The window closest to its limit, which is the one that stops the agent first. */
    val tightest: PlanUsageWindow? get() = windows.maxByOrNull { if (it.limited) Int.MAX_VALUE else it.usedPercent }

    /**
     * This usage with [newer]'s windows over it: an agent often reports only the window a request
     * counted against, and the others stay as last read.
     */
    fun mergedWith(newer: PlanUsage): PlanUsage {
        val byKey = LinkedHashMap<String, PlanUsageWindow>()
        windows.forEach { byKey[it.key] = it }
        newer.windows.forEach { fresh ->
            val old = byKey[fresh.key]
            // A reading with no reset instant keeps the one an earlier reading had, while it is still ahead.
            byKey[fresh.key] =
                if (fresh.resetsAt == null && old?.resetsAt != null && old.resetsAt * 1000 > newer.updatedAt) {
                    fresh.copy(resetsAt = old.resetsAt, resetsText = null)
                } else {
                    fresh
                }
        }
        return PlanUsage(byKey.values.sortedWith(PlanUsageWindow.ORDER), maxOf(updatedAt, newer.updatedAt))
    }
}

/** One limit of the plan, and how much of it is used. */
data class PlanUsageWindow(
    /** Stable per agent, so a later reading replaces this one: `five_hour`, `seven_day_opus`, `codex:primary`. */
    val key: String,
    /** How long the window lasts, in minutes (300 for five hours, 10080 for a week, 43200 for a month); null when the agent doesn't say. */
    val minutes: Long?,
    /** The model or product the window counts alone ("Opus"); null when it counts everything. */
    val scope: String?,
    /** 0 to 100. */
    val usedPercent: Int,
    /** When the window starts over, in epoch seconds; null when unknown. */
    val resetsAt: Long?,
    /** When it starts over as the agent wrote it, for when that couldn't be read as an instant. */
    val resetsText: String? = null,
    /** The limit is reached: the agent refuses work until [resetsAt]. */
    val limited: Boolean = false,
) {
    companion object {
        const val SESSION_MINUTES = 300L
        const val WEEK_MINUTES = 7L * 24 * 60
        const val MONTH_MINUTES = 30L * 24 * 60

        /** Shorter windows first, everything before one model's share. */
        val ORDER: Comparator<PlanUsageWindow> =
            compareBy<PlanUsageWindow> { it.minutes ?: Long.MAX_VALUE }.thenBy { it.scope != null }.thenBy { it.scope.orEmpty() }
    }
}
