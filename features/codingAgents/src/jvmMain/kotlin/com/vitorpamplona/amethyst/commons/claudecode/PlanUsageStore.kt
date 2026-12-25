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
import com.vitorpamplona.agents.PlanUsage
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * How much of each agent's plan is used, by the agent's id. Plan limits belong to the account,
 * not to a chat, so every chat of one agent feeds the same entry ([report]); [refresh] reads them
 * anew without spending any, for when no chat has run lately.
 */
class PlanUsageStore(
    private val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val _usage = MutableStateFlow<Map<String, PlanUsage>>(emptyMap())

    /** The last known usage per agent id; an agent missing has reported none. */
    val usage: StateFlow<Map<String, PlanUsage>> = _usage.asStateFlow()

    private val _refreshing = MutableStateFlow<Set<String>>(emptySet())

    /** The agents whose usage is being read now. */
    val refreshing: StateFlow<Set<String>> = _refreshing.asStateFlow()

    private val _failed = MutableStateFlow<Set<String>>(emptySet())

    /** The agents whose last read failed (the program erred or timed out), as opposed to having no plan. */
    val failed: StateFlow<Set<String>> = _failed.asStateFlow()

    /** When each agent was last asked, so screens opening together don't start a program each. */
    private val askedAt = ConcurrentHashMap<String, Long>()

    /** How each agent's last read ended, whatever it found, so [refreshIfStale] waits from there. */
    private val lastRead = ConcurrentHashMap<String, Read>()

    private class Read(
        val at: Long,
        /** Answered, but with no plan: an API key. */
        val noPlan: Boolean = false,
        /** How many reads in a row failed. */
        val failures: Int = 0,
    )

    /** A chat of [agentId] reported [usage]: merged over what was known, since it may hold only some windows. */
    fun report(
        agentId: String,
        usage: PlanUsage,
    ) {
        _usage.update { all -> all + (agentId to (all[agentId]?.mergedWith(usage) ?: usage)) }
    }

    /**
     * Reads [agents]' usage, each at most once per [REFRESH_INTERVAL_MS] unless [force]. Starts
     * each agent's program, in the background.
     */
    fun refresh(
        agents: List<AgentBackend>,
        force: Boolean = false,
    ) {
        val now = clock()
        agents.forEach { agent ->
            val last = askedAt[agent.id]
            if (!force && last != null && now - last < REFRESH_INTERVAL_MS) return@forEach
            if (agent.id in _refreshing.value) return@forEach
            askedAt[agent.id] = now
            _refreshing.update { it + agent.id }
            scope.launch(Dispatchers.IO) {
                try {
                    val read = agent.planUsage()
                    _usage.update { all ->
                        // A read lists every window the plan has; none at all is no plan (any more).
                        if (read == null) all - agent.id else all + (agent.id to (all[agent.id]?.mergedWith(read, complete = true) ?: read))
                    }
                    lastRead[agent.id] = Read(clock(), noPlan = read == null)
                    _failed.update { it - agent.id }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Could not read ${agent.id}'s plan usage", e)
                    lastRead[agent.id] = Read(clock(), failures = (lastRead[agent.id]?.failures ?: 0) + 1)
                    _failed.update { it + agent.id }
                } finally {
                    _refreshing.update { it - agent.id }
                }
            }
        }
    }

    /**
     * Reads [agent]'s usage again when what is known is older than [STALE_MS], or a window's reset
     * has passed since it was read: a chat on screen calls it now and then. A chat's own turns keep
     * it fresh, so a busy chat starts no program for it. An agent with no plan is asked again only
     * after [NO_PLAN_MS], and one whose reads fail waits longer after each failure.
     */
    fun refreshIfStale(agent: AgentBackend) {
        val known = _usage.value[agent.id]
        val read = lastRead[agent.id]
        val now = clock()
        val since = maxOf(known?.updatedAt ?: 0, read?.at ?: 0)
        val wait =
            when {
                read == null -> STALE_MS
                read.failures > 0 -> minOf(STALE_MS shl minOf(read.failures - 1, 4), MAX_BACKOFF_MS)
                read.noPlan && known == null -> NO_PLAN_MS
                else -> STALE_MS
            }
        val nothingYet = known == null && read == null
        // Only a reset after the last reading counts: one the agent still reports as passed won't move by asking again.
        val resetSince = known != null && known.windows.any { it.hasResetBy(now) && !it.hasResetBy(since) }
        if (nothingYet || now - since > wait || resetSince) refresh(listOf(agent))
    }

    companion object {
        private const val TAG = "PlanUsageStore"
        const val REFRESH_INTERVAL_MS = 60_000L

        /** How old a reading may get on screen before it is read again. */
        const val STALE_MS = 5 * 60_000L

        /** How long an agent that answered with no plan waits before it is asked again. */
        const val NO_PLAN_MS = 60 * 60_000L

        /** The longest wait after reads that keep failing. */
        const val MAX_BACKOFF_MS = 60 * 60_000L
    }
}
