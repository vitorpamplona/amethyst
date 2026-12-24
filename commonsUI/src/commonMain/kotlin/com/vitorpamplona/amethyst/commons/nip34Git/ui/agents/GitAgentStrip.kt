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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import com.vitorpamplona.amethyst.commons.nip34Git.ui.GitCardButtonHeight
import com.vitorpamplona.amethyst.commons.nip34Git.ui.GitCardButtonPadding
import com.vitorpamplona.amethyst.commons.nip34Git.ui.GitCardMenuButtonWidth
import com.vitorpamplona.amethyst.commons.nip34Git.ui.GitShape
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
import com.vitorpamplona.amethyst.commons.ui.components.RoundedDropdownMenu
import com.vitorpamplona.amethyst.commons.ui.components.RoundedMenuItemModifier
import com.vitorpamplona.amethyst.commons.ui.components.RoundedMenuSection
import com.vitorpamplona.amethyst.commons.ui.navigation.host.canOpen
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip34Git.issue.GitIssueEvent

/** What an item offers its agents here: sessions to start, and a review on the user's AI key. */
private class GitAgentOffer(
    val isIssue: Boolean,
    val defaultRole: GitAgentRole,
    /** Coding agents run here and can open a session on the item. */
    val agents: Boolean,
    /** No agent program here: the AI key reviews the diff instead. */
    val aiKey: Boolean,
    val route: (GitAgentRole) -> Route,
)

@Composable
private fun rememberGitAgentOffer(
    item: Note,
    repository: Address,
    accountViewModel: AccountViewModel,
    diff: GitAiReviewDiff?,
): GitAgentOffer? {
    val event = item.event ?: return null
    val activity = LocalGitAgentActivity.current
    val isIssue = event.kind == GitIssueEvent.KIND
    val me = accountViewModel.account.signer.pubKey
    val defaultRole = remember(event, me) { GitWorkItems.defaultRole(item, me) }
    val route = { role: GitAgentRole ->
        Route.ClaudeCodeStart(
            repository.kind,
            repository.pubKeyHex,
            repository.dTag,
            issueId = item.idHex.takeIf { isIssue },
            proposalId = item.idHex.takeIf { !isIssue },
            role = role.name,
        )
    }
    val keys by accountViewModel.account.agentKeys.flow
        .collectAsStateWithLifecycle()
    val agents = activity != null && canOpen(route(defaultRole))
    val aiKey = diff != null && (activity == null || !activity.canStart()) && keys.isNotEmpty() && accountViewModel.account.isWriteable()
    return GitAgentOffer(isIssue, defaultRole, agents, aiKey, route)
}

/** The agent sessions working on an issue or pull request, each with its state and a way into its chat. */
@Composable
fun GitAgentSessions(
    item: Note,
    nav: INav,
) {
    val activity = LocalGitAgentActivity.current ?: return
    val all by activity.sessions.collectAsStateWithLifecycle()
    val sessions = remember(all, item.idHex) { all.of(item.idHex) }
    if (sessions.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        sessions.forEach { session -> GitAgentSessionLine(session) { nav.nav(Route.ClaudeCodeChat(session.key)) } }
    }
}

/**
 * The buttons that start an agent on an item, for its action row: an issue offers work and a
 * triage; someone else's pull request a review, the user's own more work. Where no coding agent
 * runs (a phone), a pull request offers a review on the user's AI key instead.
 */
@Composable
fun GitAgentButtons(
    item: Note,
    repository: Address,
    accountViewModel: AccountViewModel,
    nav: INav,
    /** What a review on the AI key reads; null where it has nothing to read (an issue). */
    diff: GitAiReviewDiff? = null,
) {
    val offer = rememberGitAgentOffer(item, repository, accountViewModel, diff) ?: return
    if (offer.agents) {
        val actions =
            when {
                offer.isIssue -> {
                    listOf(
                        AgentAction(GitAgentRole.WORK, MaterialSymbols.SmartToy, stringRes(Res.string.git_agent_start_work)),
                        AgentAction(GitAgentRole.TRIAGE, MaterialSymbols.Checklist, stringRes(Res.string.git_agent_triage)),
                    )
                }

                offer.defaultRole == GitAgentRole.REVIEW -> {
                    listOf(AgentAction(GitAgentRole.REVIEW, MaterialSymbols.Checklist, stringRes(Res.string.git_agent_review)))
                }

                else -> {
                    listOf(
                        AgentAction(GitAgentRole.WORK, MaterialSymbols.SmartToy, stringRes(Res.string.git_agent_continue)),
                        AgentAction(GitAgentRole.REVIEW, MaterialSymbols.Checklist, stringRes(Res.string.git_agent_review)),
                    )
                }
            }
        AgentSplitButton(actions) { nav.nav(offer.route(it)) }
    }
    if (offer.aiKey && diff != null) {
        val runs by GitAiKeyReviews.runs.collectAsStateWithLifecycle()
        val running = runs[item.idHex] is GitAiKeyReviews.Run.Running
        OutlinedButton(
            enabled = !running,
            onClick = { GitAiKeyReviews.start(item, repository, diff, accountViewModel.account, accountViewModel.httpClientBuilder) },
            shape = GitShape,
            modifier = GitCardButtonHeight,
            contentPadding = GitCardButtonPadding,
        ) {
            if (running) {
                CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
            } else {
                Icon(MaterialSymbols.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
            }
            Text(
                stringRes(if (running) Res.string.git_agent_reviewing_ai else Res.string.git_agent_review_ai),
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(start = 6.dp),
            )
        }
    }
}

/**
 * Under a pull request's action row: what its review button does (an agent here builds and runs
 * the change; the AI key reads only the diff), and why a review on the AI key failed.
 */
@Composable
fun GitAgentReviewCaption(
    item: Note,
    repository: Address,
    accountViewModel: AccountViewModel,
    diff: GitAiReviewDiff? = null,
) {
    val offer = rememberGitAgentOffer(item, repository, accountViewModel, diff) ?: return
    if (offer.isIssue) return
    val caption =
        when {
            offer.agents -> Res.string.git_agent_review_kind_agent
            offer.aiKey -> Res.string.git_agent_review_kind_ai
            else -> return
        }
    val runs by GitAiKeyReviews.runs.collectAsStateWithLifecycle()
    val failed = runs[item.idHex] as? GitAiKeyReviews.Run.Failed
    Column(Modifier.fillMaxWidth().padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(stringRes(caption), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.grayText)
        if (offer.aiKey && failed != null) {
            Text(stringRes(Res.string.git_agent_review_ai_failed, failed.reason), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
    }
}

private class AgentAction(
    val role: GitAgentRole,
    val icon: MaterialSymbol,
    val label: String,
)

private val SplitStartShape = RoundedCornerShape(topStart = 6.dp, bottomStart = 6.dp, topEnd = 0.dp, bottomEnd = 0.dp)
private val SplitEndShape = RoundedCornerShape(topStart = 0.dp, bottomStart = 0.dp, topEnd = 6.dp, bottomEnd = 6.dp)

/**
 * The first of [actions] as the button, the others in its menu, each with what that role does:
 * drawn like the status button beside it, outlined, so the row reads as one toolbar.
 */
@Composable
private fun AgentSplitButton(
    actions: List<AgentAction>,
    onPick: (GitAgentRole) -> Unit,
) {
    val primary = actions.first()
    val rest = actions.drop(1)
    // Overlapping by the border's width, the two halves share one line between them.
    Row(horizontalArrangement = Arrangement.spacedBy((-1).dp)) {
        OutlinedButton(
            onClick = { onPick(primary.role) },
            shape = if (rest.isEmpty()) GitShape else SplitStartShape,
            modifier = GitCardButtonHeight,
            contentPadding = GitCardButtonPadding,
        ) {
            Icon(primary.icon, contentDescription = null, modifier = Modifier.size(16.dp))
            Text(primary.label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 6.dp))
        }
        if (rest.isNotEmpty()) {
            var expanded by remember { mutableStateOf(false) }
            Box {
                OutlinedButton(
                    onClick = { expanded = true },
                    shape = SplitEndShape,
                    modifier = GitCardButtonHeight.then(GitCardMenuButtonWidth),
                    contentPadding = PaddingValues(0.dp),
                ) {
                    Icon(MaterialSymbols.KeyboardArrowDown, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                RoundedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    RoundedMenuSection {
                        rest.forEach { action ->
                            DropdownMenuItem(
                                text = {
                                    Column(Modifier.widthIn(max = 280.dp)) {
                                        Text(action.label)
                                        Text(gitRoleDescription(action.role), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.grayText)
                                    }
                                },
                                leadingIcon = { Icon(action.icon, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                onClick = {
                                    expanded = false
                                    onPick(action.role)
                                },
                                modifier = RoundedMenuItemModifier,
                            )
                        }
                    }
                }
            }
        }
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
