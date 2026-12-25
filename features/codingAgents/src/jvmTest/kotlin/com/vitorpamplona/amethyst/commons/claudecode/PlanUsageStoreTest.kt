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
package com.vitorpamplona.amethyst.commons.claudecode

import com.vitorpamplona.agents.AgentBackend
import com.vitorpamplona.agents.AgentCapabilities
import com.vitorpamplona.agents.AgentConnection
import com.vitorpamplona.agents.AgentSessionInfo
import com.vitorpamplona.agents.AgentStartOptions
import com.vitorpamplona.agents.PermissionMode
import com.vitorpamplona.agents.PlanUsage
import com.vitorpamplona.agents.PlanUsageWindow
import com.vitorpamplona.agents.TranscriptEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PlanUsageStoreTest {
    private val week = PlanUsageWindow("seven_day", PlanUsageWindow.WEEK_MINUTES, null, 20, resetsAt = 10_000)

    /** An agent whose reads answer from [answer], counted in [reads]. */
    private class FakeAgent(
        var answer: () -> PlanUsage?,
    ) : AgentBackend {
        val reads = AtomicInteger()
        override val id = "fake"
        override val displayName = "Fake"
        override val capabilities = AgentCapabilities(false, false, false, false, listOf(PermissionMode.DEFAULT), false)

        override fun executable() = null

        override suspend fun start(
            options: AgentStartOptions,
            scope: CoroutineScope,
        ): AgentConnection = throw IOException("not here")

        override fun listSessions(cwd: String?) = emptyList<AgentSessionInfo>()

        override fun session(sessionId: String) = null

        override fun transcript(sessionId: String) = emptyList<TranscriptEntry>()

        override fun rename(
            sessionId: String,
            title: String,
        ) {}

        override fun delete(sessionId: String) = false

        override suspend fun planUsage(): PlanUsage? {
            reads.incrementAndGet()
            return answer()
        }
    }

    private fun PlanUsageStore.awaitIdle() = runBlocking { withTimeout(5_000) { refreshing.first { it.isEmpty() } } }

    @Test
    fun aFailedReadIsNotNoPlan() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        var now = 1_000_000L
        val store = PlanUsageStore(scope, clock = { now })
        val agent = FakeAgent { throw IOException("timed out") }
        store.refresh(listOf(agent))
        store.awaitIdle()
        assertEquals(setOf("fake"), store.failed.value)
        assertTrue(store.usage.value.isEmpty())
        // The next read that works clears it.
        agent.answer = { PlanUsage(listOf(week), now) }
        now += PlanUsageStore.REFRESH_INTERVAL_MS
        store.refresh(listOf(agent))
        store.awaitIdle()
        assertEquals(emptySet(), store.failed.value)
        assertEquals(
            20,
            store.usage.value["fake"]!!
                .windows
                .single()
                .usedPercent,
        )
        scope.cancel()
    }

    @Test
    fun aFreshReadingIsNotReadAgainButAnOldOneIs() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        var now = 1_000_000L
        val store = PlanUsageStore(scope, clock = { now })
        val agent = FakeAgent { PlanUsage(listOf(week.copy(resetsAt = 100_000_000)), now) }
        store.refreshIfStale(agent)
        store.awaitIdle()
        assertEquals(1, agent.reads.get())
        // Fresh: left alone.
        now += 2 * 60_000
        store.refreshIfStale(agent)
        store.awaitIdle()
        assertEquals(1, agent.reads.get())
        // Old: read again.
        now += PlanUsageStore.STALE_MS
        store.refreshIfStale(agent)
        store.awaitIdle()
        assertEquals(2, agent.reads.get())
        scope.cancel()
    }

    @Test
    fun aResetSinceTheReadingIsReadAgain() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        var now = 1_000_000L
        val store = PlanUsageStore(scope, clock = { now })
        // A session window resetting two minutes from now.
        val agent = FakeAgent { PlanUsage(listOf(week.copy(resetsAt = now / 1000 + 120)), now) }
        store.refreshIfStale(agent)
        store.awaitIdle()
        now += 3 * 60_000
        store.refreshIfStale(agent)
        store.awaitIdle()
        assertEquals(2, agent.reads.get())
        scope.cancel()
    }

    @Test
    fun noPlanIsNotAskedEveryMinuteAndClearsAnOldReading() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        var now = 1_000_000L
        val store = PlanUsageStore(scope, clock = { now })
        store.report("fake", PlanUsage(listOf(week), now - PlanUsageStore.STALE_MS - 1))
        val agent = FakeAgent { null }
        store.refreshIfStale(agent)
        store.awaitIdle()
        assertEquals(1, agent.reads.get())
        // Signed in with an API key now: the old plan's reading goes.
        assertTrue(store.usage.value.isEmpty())
        repeat(10) {
            now += PlanUsageStore.REFRESH_INTERVAL_MS + 1
            store.refreshIfStale(agent)
            store.awaitIdle()
        }
        assertEquals(1, agent.reads.get())
        now += PlanUsageStore.NO_PLAN_MS
        store.refreshIfStale(agent)
        store.awaitIdle()
        assertEquals(2, agent.reads.get())
        scope.cancel()
    }

    @Test
    fun failingReadsWaitLongerEachTime() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        var now = 1_000_000L
        val store = PlanUsageStore(scope, clock = { now })
        val agent = FakeAgent { throw IOException("timed out") }
        store.refreshIfStale(agent)
        store.awaitIdle()
        now += PlanUsageStore.REFRESH_INTERVAL_MS + 1
        store.refreshIfStale(agent)
        store.awaitIdle()
        assertEquals(1, agent.reads.get())
        // After one failure, it waits STALE_MS; after two, twice that.
        now += PlanUsageStore.STALE_MS
        store.refreshIfStale(agent)
        store.awaitIdle()
        assertEquals(2, agent.reads.get())
        now += PlanUsageStore.STALE_MS + 1
        store.refreshIfStale(agent)
        store.awaitIdle()
        assertEquals(2, agent.reads.get())
        now += PlanUsageStore.STALE_MS
        store.refreshIfStale(agent)
        store.awaitIdle()
        assertEquals(3, agent.reads.get())
        scope.cancel()
    }

    @Test
    fun aResetTheAgentStillReportsAsPassedIsNotReadEveryMinute() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        var now = 1_000_000L
        val store = PlanUsageStore(scope, clock = { now })
        val agent = FakeAgent { PlanUsage(listOf(week.copy(resetsAt = 1)), now) }
        store.refreshIfStale(agent)
        store.awaitIdle()
        now += PlanUsageStore.REFRESH_INTERVAL_MS + 1
        store.refreshIfStale(agent)
        store.awaitIdle()
        assertEquals(1, agent.reads.get())
        scope.cancel()
    }

    @Test
    fun aReadDropsWindowsItNoLongerLists() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val now = 1_000_000L
        val store = PlanUsageStore(scope, clock = { now })
        val opus = PlanUsageWindow("seven_day_opus", PlanUsageWindow.WEEK_MINUTES, "Opus", 50, resetsAt = 10_000)
        store.report("fake", PlanUsage(listOf(week, opus), now - 1))
        store.refresh(listOf(FakeAgent { PlanUsage(listOf(week.copy(usedPercent = 30)), now) }))
        store.awaitIdle()
        assertEquals(
            listOf("seven_day" to 30),
            store.usage.value["fake"]!!
                .windows
                .map { it.key to it.usedPercent },
        )
        scope.cancel()
    }
}
