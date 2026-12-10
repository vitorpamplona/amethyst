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
    /** The plan's name as the agent gives it (`free`, `pro`); null when it doesn't say. */
    val plan: String? = null,
) {
    /** The window closest to its limit, which is the one that stops the agent first. */
    val tightest: PlanUsageWindow? get() = windows.maxByOrNull { if (it.limited) Int.MAX_VALUE else it.usedPercent }

    /**
     * This usage as it stands at [nowMillis]: a window whose reset has passed started over, so it
     * counts nothing until the agent says otherwise, and its next reset is unknown.
     */
    fun asOf(nowMillis: Long): PlanUsage {
        if (windows.none { it.hasResetBy(nowMillis) }) return this
        return copy(windows = windows.map { if (it.hasResetBy(nowMillis)) it.startedOver() else it })
    }

    /**
     * This usage with [newer]'s windows over it: an agent often reports only the window a request
     * counted against, and the others stay as last read, unless their reset has passed by then.
     * A [complete] reading lists every window the plan has, so the ones it leaves out are gone.
     * A window matches an old one by key, or else by length and model: the two sources of one
     * agent may name a window differently.
     */
    fun mergedWith(
        newer: PlanUsage,
        complete: Boolean = false,
    ): PlanUsage {
        val byKey = LinkedHashMap<String, PlanUsageWindow>()
        if (!complete) windows.forEach { if (!it.hasResetBy(newer.updatedAt)) byKey[it.key] = it }
        newer.windows.forEach { fresh ->
            val match = windows.firstOrNull { it.key == fresh.key } ?: windows.firstOrNull { it.sameLimitAs(fresh) }
            match?.let { byKey.remove(it.key) }
            val old = match?.takeUnless { it.hasResetBy(newer.updatedAt) }
            byKey[fresh.key] =
                when {
                    old == null -> {
                        fresh
                    }

                    // A rounded-down figure a point under a precise one is the same reading: keeping the
                    // precise one stops the number flicking between the two sources.
                    fresh.approximate && !old.approximate && old.usedPercent - fresh.usedPercent in 0..1 && !fresh.limited -> {
                        fresh.copy(usedPercent = old.usedPercent, approximate = false, resetsAt = fresh.resetsAt ?: old.resetsAt)
                    }

                    // A reading with no reset instant keeps the one an earlier reading had, while it is still ahead.
                    fresh.resetsAt == null && old.resetsAt != null -> {
                        fresh.copy(resetsAt = old.resetsAt, resetsText = null)
                    }

                    else -> {
                        fresh
                    }
                }
        }
        return PlanUsage(byKey.values.sortedWith(PlanUsageWindow.ORDER), maxOf(updatedAt, newer.updatedAt), newer.plan ?: plan)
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
    /**
     * [usedPercent] is rounded down from a coarser figure (Claude Code's per-request event), so a
     * precise reading a point above it is the same usage.
     */
    val approximate: Boolean = false,
) {
    /** Whether the window started over by [nowMillis]. */
    fun hasResetBy(nowMillis: Long): Boolean = resetsAt != null && resetsAt * 1000 <= nowMillis

    /** Whether [other] counts the same limit: as long, over the same model. */
    fun sameLimitAs(other: PlanUsageWindow): Boolean = minutes != null && minutes == other.minutes && scope.equals(other.scope, ignoreCase = true)

    /** The window just after its reset: empty, and when it resets next is unknown. */
    fun startedOver(): PlanUsageWindow = copy(usedPercent = 0, resetsAt = null, resetsText = null, limited = false, approximate = false)

    companion object {
        const val SESSION_MINUTES = 300L
        const val WEEK_MINUTES = 7L * 24 * 60
        const val MONTH_MINUTES = 30L * 24 * 60

        /** Shorter windows first, everything before one model's share. */
        val ORDER: Comparator<PlanUsageWindow> =
            compareBy<PlanUsageWindow> { it.minutes ?: Long.MAX_VALUE }.thenBy { it.scope != null }.thenBy { it.scope.orEmpty() }
    }
}
