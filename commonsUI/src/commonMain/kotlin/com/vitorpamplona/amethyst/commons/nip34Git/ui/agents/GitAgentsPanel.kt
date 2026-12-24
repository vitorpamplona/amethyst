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

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitAgentReviews
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitAgentState
import com.vitorpamplona.amethyst.commons.nip34Git.title.GitItemTitles
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.git_agent_dequeue
import com.vitorpamplona.amethyst.commons.resources.git_agent_findings_ready
import com.vitorpamplona.amethyst.commons.resources.git_agent_review_ready
import com.vitorpamplona.amethyst.commons.resources.git_dashboard_agents
import com.vitorpamplona.amethyst.commons.resources.git_dashboard_agents_empty
import com.vitorpamplona.amethyst.commons.resources.git_dashboard_agents_queue
import com.vitorpamplona.amethyst.commons.resources.git_dashboard_agents_reviews
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.grayText

/**
 * The dashboard's view of the agents: the sessions working on git items, the reviews waiting for
 * the user to sign, and what repository policies queued. On a phone, only the drafted reviews
 * (from the AI key); with nothing in any, nothing at all.
 */
@Composable
fun GitAgentsPanel(
    nav: INav,
    rows: Int,
) {
    val activity = LocalGitAgentActivity.current
    val sessions by (activity?.sessions ?: noAgentSessions).collectAsStateWithLifecycle()
    val queue by (activity?.queue ?: noQueue).collectAsStateWithLifecycle()
    val policies by (activity?.policies ?: noPolicies).collectAsStateWithLifecycle()
    val drafts by GitAgentReviews.reviews.collectAsStateWithLifecycle()
    val live = remember(sessions) { sessions.filter { it.state != GitAgentState.ARCHIVED }.sortedByDescending { it.updatedAt } }
    if (live.isEmpty() && queue.isEmpty() && drafts.isEmpty() && policies.isEmpty()) return

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(MaterialSymbols.SmartToy, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringRes(Res.string.git_dashboard_agents), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        }
        if (live.isEmpty() && queue.isEmpty() && drafts.isEmpty()) {
            Text(stringRes(Res.string.git_dashboard_agents_empty), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.grayText)
        }
        live.take(rows).forEach { session -> GitAgentSessionLine(session) { nav.nav(Route.ClaudeCodeChat(session.key)) } }
        if (drafts.isNotEmpty()) {
            SectionLabel(stringRes(Res.string.git_dashboard_agents_reviews))
            drafts.values.sortedByDescending { it.createdAt }.take(rows).forEach { draft ->
                val title = remember(draft.itemId) { LocalCache.getNoteIfExists(draft.itemId)?.let { GitItemTitles.titleOf(it) } ?: draft.itemId.take(8) }
                Row(
                    Modifier.fillMaxWidth().clickable { nav.nav(Route.Note(draft.itemId)) }.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(MaterialSymbols.Checklist, contentDescription = null, modifier = Modifier.size(16.dp), tint = gitAgentStateColor(GitAgentState.NEEDS_YOU))
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(stringRes(if (draft.isFindings) Res.string.git_agent_findings_ready else Res.string.git_agent_review_ready, draft.by), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.grayText, maxLines = 1)
                    }
                }
            }
        }
        if (queue.isNotEmpty() && activity != null) {
            SectionLabel(stringRes(Res.string.git_dashboard_agents_queue))
            queue.take(rows).forEach { queued ->
                Row(Modifier.fillMaxWidth().clickable { nav.nav(Route.Note(queued.item.id)) }, verticalAlignment = Alignment.CenterVertically) {
                    Icon(MaterialSymbols.HourglassTop, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.grayText)
                    Spacer(Modifier.width(8.dp))
                    Text(gitItemLabel(queued.item), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    TextButton(onClick = { activity.dequeue(queued.item.id) }) { Text(stringRes(Res.string.git_agent_dequeue)) }
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.grayText,
        modifier = Modifier.padding(top = 6.dp, start = 4.dp),
    )
}
