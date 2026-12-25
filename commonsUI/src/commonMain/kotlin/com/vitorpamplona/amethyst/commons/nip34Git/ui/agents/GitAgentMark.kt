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
package com.vitorpamplona.amethyst.commons.nip34Git.ui.agents

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitAgentPolicy
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitAgentQueued
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitAgentReviews
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitAgentSession
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitAgentState
import com.vitorpamplona.amethyst.commons.nip34Git.agents.of
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.git_agent_mark
import com.vitorpamplona.amethyst.commons.resources.git_agent_review_ready_mark
import com.vitorpamplona.amethyst.commons.ui.components.HoverTooltip
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * A small mark on a list row of an item agents are on: the robot in its session's state color, or
 * a checklist when an agent's review waits for the user. Nothing when neither.
 */
@Composable
fun GitAgentMark(itemId: HexKey) {
    val activity = LocalGitAgentActivity.current
    val all by (activity?.sessions ?: none).collectAsStateWithLifecycle()
    val drafts by GitAgentReviews.reviews.collectAsStateWithLifecycle()
    val sessions = remember(all, itemId) { all.of(itemId).filter { it.state != GitAgentState.ARCHIVED } }
    if (itemId in drafts) {
        val label = stringRes(Res.string.git_agent_review_ready_mark)
        HoverTooltip(label) { Icon(MaterialSymbols.Checklist, contentDescription = label, modifier = Modifier.size(14.dp), tint = gitAgentStateColor(GitAgentState.NEEDS_YOU)) }
    } else if (sessions.isNotEmpty()) {
        val state = sessions.minOf { it.state }
        val label = stringRes(Res.string.git_agent_mark)
        HoverTooltip(label) { Icon(MaterialSymbols.SmartToy, contentDescription = label, modifier = Modifier.size(14.dp), tint = gitAgentStateColor(state)) }
    }
}

private val none = MutableStateFlow<List<GitAgentSession>>(emptyList())

internal val noAgentSessions = none
internal val noQueue = MutableStateFlow<List<GitAgentQueued>>(emptyList())
internal val noPolicies = MutableStateFlow<Map<String, GitAgentPolicy>>(emptyMap())
