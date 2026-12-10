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

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vitorpamplona.agents.PlanUsage
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/** One installed agent on the plan usage screen. */
@Immutable
data class AgentPlanUsage(
    val agentId: String,
    val agentName: String,
    /** Null when the agent reported none yet, or has no plan (an API key). */
    val usage: PlanUsage?,
    val refreshing: Boolean,
    /** The last read failed: [usage], if any, is from before it. */
    val failed: Boolean,
)

/** Every installed coding agent's plan usage, read anew when the screen opens. */
class ClaudeCodePlanUsageViewModel(
    private val service: ClaudeCodeService,
) : ViewModel() {
    val agents: StateFlow<List<AgentPlanUsage>> =
        combine(service.installed, service.planUsage.usage, service.planUsage.refreshing, service.planUsage.failed) { installed, usage, refreshing, failed ->
            installed.map { AgentPlanUsage(it.id, it.displayName, usage[it.id], it.id in refreshing, it.id in failed) }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** [force]: even when read within the last minute (the user asked). */
    fun refresh(force: Boolean = false) = service.refreshPlanUsage(force)
}
