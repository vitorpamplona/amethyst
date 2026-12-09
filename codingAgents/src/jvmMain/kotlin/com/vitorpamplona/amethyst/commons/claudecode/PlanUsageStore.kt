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

    /** When each agent was last asked, so screens opening together don't start a program each. */
    private val askedAt = ConcurrentHashMap<String, Long>()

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
                    agent.planUsage()?.let { report(agent.id, it) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Could not read ${agent.id}'s plan usage", e)
                } finally {
                    _refreshing.update { it - agent.id }
                }
            }
        }
    }

    companion object {
        private const val TAG = "PlanUsageStore"
        const val REFRESH_INTERVAL_MS = 60_000L
    }
}
