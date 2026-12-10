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
package com.vitorpamplona.codex

import com.vitorpamplona.agents.PlanUsage
import com.vitorpamplona.agents.PlanUsageWindow
import com.vitorpamplona.codex.CodexItems.long
import com.vitorpamplona.codex.CodexItems.text
import kotlinx.serialization.json.JsonObject

/**
 * Codex's plan limits: the answer to `account/rateLimits/read` and the `account/rateLimits/updated`
 * notification. Each carries a `RateLimitSnapshot`: a `primary` and a `secondary` window (the
 * five-hour and the weekly one on ChatGPT plans), each `{"usedPercent":0-100,"windowDurationMins":…,
 * "resetsAt":epoch seconds}`, under a `limitId` (`codex`) when the account meters more than one
 * thing. The read also lists every one by id in `rateLimitsByLimitId`.
 */
object CodexPlanUsage {
    const val READ = "account/rateLimits/read"
    const val UPDATED = "account/rateLimits/updated"

    /** The answer to [READ]; null when it has no window (an API key has no plan). */
    fun fromRead(
        answer: JsonObject,
        nowMillis: Long = System.currentTimeMillis(),
    ): PlanUsage? {
        // Each snapshot under its id in the map, which names it when the snapshot itself doesn't.
        val snapshots =
            (answer["rateLimitsByLimitId"] as? JsonObject)
                ?.mapNotNull { (id, snapshot) -> (snapshot as? JsonObject)?.let { id to it } }
                ?.takeIf { it.isNotEmpty() }
                ?: listOfNotNull((answer["rateLimits"] as? JsonObject)?.let { null to it })
        return usage(snapshots.flatMap { (id, snapshot) -> windows(snapshot, id) }, nowMillis, snapshots.firstNotNullOfOrNull { it.second.text("planType") })
    }

    /** The params of [UPDATED]: one snapshot, often only the limit a request counted against. */
    fun fromUpdate(
        params: JsonObject,
        nowMillis: Long = System.currentTimeMillis(),
    ): PlanUsage? {
        val snapshot = params["rateLimits"] as? JsonObject
        return usage(snapshot?.let { windows(it) }.orEmpty(), nowMillis, snapshot?.text("planType"))
    }

    private fun usage(
        windows: List<PlanUsageWindow>,
        nowMillis: Long,
        plan: String?,
    ) = windows.takeIf { it.isNotEmpty() }?.let { PlanUsage(it.sortedWith(PlanUsageWindow.ORDER), nowMillis, plan) }

    private fun windows(
        snapshot: JsonObject,
        mapId: String? = null,
    ): List<PlanUsageWindow> {
        val id = snapshot.text("limitId") ?: mapId ?: DEFAULT_LIMIT
        // The default limit counts everything; another one is a product or model of its own.
        val scope = if (id == DEFAULT_LIMIT) null else snapshot.text("limitName") ?: id
        return listOf("primary", "secondary").mapNotNull { slot ->
            val window = snapshot[slot] as? JsonObject ?: return@mapNotNull null
            val percent = window.long("usedPercent")?.toInt()?.coerceIn(0, 100) ?: return@mapNotNull null
            PlanUsageWindow(
                key = "$id:$slot",
                minutes = window.long("windowDurationMins"),
                scope = scope,
                usedPercent = percent,
                resetsAt = window.long("resetsAt"),
                limited = percent >= 100,
            )
        }
    }

    private const val DEFAULT_LIMIT = "codex"
}
