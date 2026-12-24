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
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitAgentRole
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitAgentSession
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitAiKeyReviews
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitAiReviewDiff
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitWorkItems
import com.vitorpamplona.amethyst.commons.nip34Git.agents.of
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.git_agent_automated
import com.vitorpamplona.amethyst.commons.resources.git_agent_continue
import com.vitorpamplona.amethyst.commons.resources.git_agent_open_chat
import com.vitorpamplona.amethyst.commons.resources.git_agent_review
import com.vitorpamplona.amethyst.commons.resources.git_agent_review_ai
import com.vitorpamplona.amethyst.commons.resources.git_agent_review_ai_failed
import com.vitorpamplona.amethyst.commons.resources.git_agent_review_kind_agent
import com.vitorpamplona.amethyst.commons.resources.git_agent_review_kind_ai
import com.vitorpamplona.amethyst.commons.resources.git_agent_reviewing_ai
import com.vitorpamplona.amethyst.commons.resources.git_agent_start_work
import com.vitorpamplona.amethyst.commons.resources.git_agent_triage
import com.vitorpamplona.amethyst.commons.ui.navigation.host.canOpen
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip34Git.issue.GitIssueEvent
import kotlinx.coroutines.flow.MutableStateFlow
import org.jetbrains.compose.resources.StringResource

/**
 * Where an issue or pull request meets the agents: the sessions working on it, with their state
 * and a way into each chat, and buttons to start one. An issue offers work and a triage; someone
 * else's pull request a review, the user's own more work. Where no coding agent runs (a phone),
 * a pull request offers a review on the user's AI key instead ([GitAiKeyReviewButton]).
 */
@Composable
fun GitAgentStrip(
    item: Note,
    repository: Address,
    accountViewModel: AccountViewModel,
    nav: INav,
    /** What a review on the AI key reads; null where it has nothing to read (an issue). */
    diff: GitAiReviewDiff? = null,
) {
    val event = item.event ?: return
    val activity = LocalGitAgentActivity.current
    val all by (activity?.sessions ?: noSessions).collectAsStateWithLifecycle()
    val sessions = remember(all, item.idHex) { all.of(item.idHex) }
    val isIssue = event.kind == GitIssueEvent.KIND
    val me = accountViewModel.account.signer.pubKey
    val defaultRole = remember(event, me) { GitWorkItems.defaultRole(item, me) }

    fun routeFor(role: GitAgentRole) =
        Route.ClaudeCodeStart(
            repository.kind,
            repository.pubKeyHex,
            repository.dTag,
            issueId = item.idHex.takeIf { isIssue },
            proposalId = item.idHex.takeIf { !isIssue },
            role = role.name,
        )
    val agents = activity != null && canOpen(routeFor(defaultRole))

    Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        sessions.forEach { session -> GitAgentSessionLine(session) { nav.nav(Route.ClaudeCodeChat(session.key)) } }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (agents) {
                if (isIssue) {
                    AgentButton(MaterialSymbols.SmartToy, stringRes(Res.string.git_agent_start_work)) { nav.nav(routeFor(GitAgentRole.WORK)) }
                    AgentButton(MaterialSymbols.Checklist, stringRes(Res.string.git_agent_triage)) { nav.nav(routeFor(GitAgentRole.TRIAGE)) }
                } else if (defaultRole == GitAgentRole.REVIEW) {
                    AgentButton(MaterialSymbols.Checklist, stringRes(Res.string.git_agent_review)) { nav.nav(routeFor(GitAgentRole.REVIEW)) }
                } else {
                    AgentButton(MaterialSymbols.SmartToy, stringRes(Res.string.git_agent_continue)) { nav.nav(routeFor(GitAgentRole.WORK)) }
                    AgentButton(MaterialSymbols.Checklist, stringRes(Res.string.git_agent_review)) { nav.nav(routeFor(GitAgentRole.REVIEW)) }
                }
            }
            // Without an agent program here, the AI key reviews from the diff alone.
            if (diff != null && (activity == null || !activity.canStart())) {
                GitAiKeyReviewButton(item, repository, diff, accountViewModel)
            }
        }
        // What an agent's review can do that the AI key's can't, said where the review is chosen.
        if (agents && !isIssue) GitReviewKindCaption(Res.string.git_agent_review_kind_agent)
    }
}

@Composable
private fun GitReviewKindCaption(text: StringResource) {
    Text(stringRes(text), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.grayText)
}

private val noSessions = MutableStateFlow<List<GitAgentSession>>(emptyList())

@Composable
private fun AgentButton(
    icon: MaterialSymbol,
    label: String,
    onClick: () -> Unit,
) {
    OutlinedButton(onClick = onClick) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(label)
    }
}

/** One session on the item: its state, its role and title, its agent, and a way into its chat. */
@Composable
fun GitAgentSessionLine(
    session: GitAgentSession,
    modifier: Modifier = Modifier,
    onOpen: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(10.dp),
        modifier = modifier.fillMaxWidth().clickable(onClick = onOpen),
    ) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(MaterialSymbols.SmartToy, contentDescription = null, modifier = Modifier.size(18.dp), tint = gitAgentStateColor(session.state))
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(gitItemLabel(session.item), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(gitAgentStateLabel(session.state), style = MaterialTheme.typography.labelSmall, color = gitAgentStateColor(session.state))
                    Text(session.agentName, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.grayText)
                    if (session.item.automated) Text(stringRes(Res.string.git_agent_automated), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.grayText)
                }
            }
            TextButton(onClick = onOpen) { Text(stringRes(Res.string.git_agent_open_chat)) }
        }
    }
}

/** Reviews [item] on the user's AI key; shows the run while it goes, and why it failed. */
@Composable
private fun GitAiKeyReviewButton(
    item: Note,
    repository: Address,
    diff: GitAiReviewDiff,
    accountViewModel: AccountViewModel,
) {
    val keys by accountViewModel.account.agentKeys.flow
        .collectAsStateWithLifecycle()
    if (keys.isEmpty() || !accountViewModel.account.isWriteable()) return
    val runs by GitAiKeyReviews.runs.collectAsStateWithLifecycle()
    val run = runs[item.idHex]
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedButton(enabled = run !is GitAiKeyReviews.Run.Running, onClick = { GitAiKeyReviews.start(item, repository, diff, accountViewModel.account, accountViewModel.httpClientBuilder) }) {
            if (run is GitAiKeyReviews.Run.Running) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text(stringRes(Res.string.git_agent_reviewing_ai))
            } else {
                Icon(MaterialSymbols.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringRes(Res.string.git_agent_review_ai))
            }
        }
        GitReviewKindCaption(Res.string.git_agent_review_kind_ai)
        if (run is GitAiKeyReviews.Run.Failed) {
            Text(stringRes(Res.string.git_agent_review_ai_failed, run.reason), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
    }
}

/**
 * How a stale agent review is redone: a new review session where coding agents run, else the AI
 * key again. Null where neither can.
 */
@Composable
fun rememberGitReviewAgain(
    item: Note,
    repository: Address?,
    diff: GitAiReviewDiff,
    accountViewModel: AccountViewModel,
    nav: INav,
): (() -> Unit)? {
    repository ?: return null
    val activity = LocalGitAgentActivity.current
    val route = Route.ClaudeCodeStart(repository.kind, repository.pubKeyHex, repository.dTag, proposalId = item.idHex, role = GitAgentRole.REVIEW.name)
    if (activity != null && activity.canStart() && canOpen(route)) return { nav.nav(route) }
    val keys by accountViewModel.account.agentKeys.flow
        .collectAsStateWithLifecycle()
    if (keys.isEmpty()) return null
    return { GitAiKeyReviews.start(item, repository, diff, accountViewModel.account, accountViewModel.httpClientBuilder) }
}
