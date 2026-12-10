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

import com.vitorpamplona.agents.PlanUsageWindow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

// The shapes of codex-rs app-server-protocol v2 `GetAccountRateLimitsResponse` and `AccountRateLimitsUpdatedNotification`.
class CodexPlanUsageTest {
    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    private val snapshot =
        """{"limitId":"codex","limitName":null,"primary":{"usedPercent":12,"windowDurationMins":300,"resetsAt":1797000000},""" +
            """"secondary":{"usedPercent":57,"windowDurationMins":10080,"resetsAt":1797152400},"credits":null,"planType":"pro"}"""

    @Test
    fun theReadListsEveryLimit() {
        val answer =
            json(
                """{"ordinaryUsageAllowed":true,"rateLimits":$snapshot,"rateLimitsByLimitId":{"codex":$snapshot,""" +
                    """"codex_other":{"limitId":"codex_other","limitName":"GPT-6.1-Sol","primary":{"usedPercent":100,"windowDurationMins":300,"resetsAt":1797000000},"secondary":null}}}""",
            )
        val usage = CodexPlanUsage.fromRead(answer, nowMillis = 1L)!!
        assertEquals("pro", usage.plan)
        assertEquals(
            listOf(
                PlanUsageWindow("codex:primary", 300, null, 12, 1797000000),
                PlanUsageWindow("codex_other:primary", 300, "GPT-6.1-Sol", 100, 1797000000, limited = true),
                PlanUsageWindow("codex:secondary", 10080, null, 57, 1797152400),
            ),
            usage.windows,
        )
    }

    @Test
    fun aSnapshotWithoutItsIdTakesTheMapsKey() {
        val answer =
            json(
                """{"rateLimitsByLimitId":{"codex":$snapshot,""" +
                    """"codex_other":{"limitId":null,"limitName":null,"primary":{"usedPercent":100,"windowDurationMins":300,"resetsAt":1797000000}}}}""",
            )
        val usage = CodexPlanUsage.fromRead(answer, nowMillis = 1L)!!
        val other = usage.windows.single { it.key == "codex_other:primary" }
        assertEquals("codex_other", other.scope)
        assertEquals(12, usage.windows.single { it.key == "codex:primary" }.usedPercent)
    }

    @Test
    fun aFreePlanHasOneMonthlyWindow() {
        // codex-cli 2026-12 (the ChatGPT app's), signed in to a free ChatGPT account; the account id removed.
        val free =
            """{"limitId":"codex","limitName":null,"normalModelSlug":null,"primary":{"usedPercent":0,"windowDurationMins":43200,"resetsAt":1799260220},""" +
                """"secondary":null,"credits":{"hasCredits":false,"unlimited":false,"balance":null},"individualLimit":null,"spendControlReached":false,""" +
                """"planType":"free","rateLimitReachedType":null}"""
        val answer =
            json(
                """{"ordinaryUsageAllowed":true,"rateLimits":$free,"rateLimitsByLimitId":{"codex":$free},""" +
                    """"rateLimitResetCredits":{"availableCount":0,"credits":[]},"rateLimitUpsell":null}""",
            )
        val usage = CodexPlanUsage.fromRead(answer, nowMillis = 1L)!!
        assertEquals(listOf(PlanUsageWindow("codex:primary", PlanUsageWindow.MONTH_MINUTES, null, 0, 1799260220)), usage.windows)
        assertEquals("free", usage.plan)
    }

    @Test
    fun anOlderReadHasOnlyOneSnapshot() {
        val usage = CodexPlanUsage.fromRead(json("""{"rateLimits":$snapshot}"""), nowMillis = 1L)!!
        assertEquals(listOf("codex:primary", "codex:secondary"), usage.windows.map { it.key })
    }

    @Test
    fun anApiKeyHasNoWindows() {
        assertNull(CodexPlanUsage.fromRead(json("""{"rateLimits":{"limitId":null,"primary":null,"secondary":null}}"""), nowMillis = 1L))
    }

    @Test
    fun anUpdateCarriesItsSnapshot() {
        val usage = CodexPlanUsage.fromUpdate(json("""{"rateLimits":$snapshot}"""), nowMillis = 1L)!!
        assertEquals(57, usage.tightest!!.usedPercent)
    }
}
