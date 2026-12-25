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

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AssistChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitAgentActivity
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitAgentRole
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitAgentState
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitWorkItem
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.git_agent_chip_review
import com.vitorpamplona.amethyst.commons.resources.git_agent_chip_triage
import com.vitorpamplona.amethyst.commons.resources.git_agent_chip_work_issue
import com.vitorpamplona.amethyst.commons.resources.git_agent_chip_work_pr
import com.vitorpamplona.amethyst.commons.resources.git_agent_role_review
import com.vitorpamplona.amethyst.commons.resources.git_agent_role_review_desc
import com.vitorpamplona.amethyst.commons.resources.git_agent_role_triage
import com.vitorpamplona.amethyst.commons.resources.git_agent_role_triage_desc
import com.vitorpamplona.amethyst.commons.resources.git_agent_role_work_desc
import com.vitorpamplona.amethyst.commons.resources.git_agent_role_work_issue
import com.vitorpamplona.amethyst.commons.resources.git_agent_role_work_pr
import com.vitorpamplona.amethyst.commons.resources.git_agent_state_archived
import com.vitorpamplona.amethyst.commons.resources.git_agent_state_idle
import com.vitorpamplona.amethyst.commons.resources.git_agent_state_needs_you
import com.vitorpamplona.amethyst.commons.resources.git_agent_state_working
import com.vitorpamplona.amethyst.commons.ui.components.HoverTooltip
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.grayText

/**
 * The coding agents of this front end, for the git screens: the desktop provides its own; elsewhere
 * there is none, and the screens offer a review on the user's AI key instead.
 */
val LocalGitAgentActivity = staticCompositionLocalOf<GitAgentActivity?> { null }

/** The icon of an item an agent is on: a pull request's route, an issue's note. */
fun gitItemIcon(item: GitWorkItem): MaterialSymbol =
    when {
        item.role == GitAgentRole.REVIEW -> MaterialSymbols.Checklist
        item.isIssue -> MaterialSymbols.Info
        else -> MaterialSymbols.AltRoute
    }

/** What a chip says of an item and the agent's role on it: "Review: <title>". */
@Composable
fun gitItemLabel(item: GitWorkItem): String {
    val title = item.title?.ifBlank { null } ?: item.id.take(8)
    return when (item.role) {
        GitAgentRole.REVIEW -> stringRes(Res.string.git_agent_chip_review, title)
        GitAgentRole.TRIAGE -> stringRes(Res.string.git_agent_chip_triage, title)
        GitAgentRole.WORK -> if (item.isIssue) stringRes(Res.string.git_agent_chip_work_issue, title) else stringRes(Res.string.git_agent_chip_work_pr, title)
    }
}

/** The roles an agent can take on [item]: an issue is fixed or triaged, a pull request worked on or reviewed. */
fun gitItemRoles(item: GitWorkItem): List<GitAgentRole> = if (item.isIssue) listOf(GitAgentRole.WORK, GitAgentRole.TRIAGE) else listOf(GitAgentRole.REVIEW, GitAgentRole.WORK)

@Composable
fun gitRoleLabel(
    role: GitAgentRole,
    item: GitWorkItem,
): String =
    when (role) {
        GitAgentRole.REVIEW -> stringRes(Res.string.git_agent_role_review)
        GitAgentRole.TRIAGE -> stringRes(Res.string.git_agent_role_triage)
        GitAgentRole.WORK -> if (item.isIssue) stringRes(Res.string.git_agent_role_work_issue) else stringRes(Res.string.git_agent_role_work_pr)
    }

@Composable
fun gitRoleDescription(role: GitAgentRole): String =
    when (role) {
        GitAgentRole.REVIEW -> stringRes(Res.string.git_agent_role_review_desc)
        GitAgentRole.TRIAGE -> stringRes(Res.string.git_agent_role_triage_desc)
        GitAgentRole.WORK -> stringRes(Res.string.git_agent_role_work_desc)
    }

@Composable
fun gitAgentStateLabel(state: GitAgentState): String =
    when (state) {
        GitAgentState.WORKING -> stringRes(Res.string.git_agent_state_working)
        GitAgentState.NEEDS_YOU -> stringRes(Res.string.git_agent_state_needs_you)
        GitAgentState.IDLE -> stringRes(Res.string.git_agent_state_idle)
        GitAgentState.ARCHIVED -> stringRes(Res.string.git_agent_state_archived)
    }

@Composable
fun gitAgentStateColor(state: GitAgentState): Color =
    when (state) {
        GitAgentState.WORKING -> MaterialTheme.colorScheme.primary
        GitAgentState.NEEDS_YOU -> MaterialTheme.colorScheme.tertiary
        GitAgentState.IDLE, GitAgentState.ARCHIVED -> MaterialTheme.colorScheme.grayText
    }

/**
 * The git item a session is about, in its chat's header: what it is and its title, opening the
 * item's thread. A pull request a session reviews says so ("Review: …").
 */
@Composable
fun GitItemChip(
    item: GitWorkItem,
    onOpen: () -> Unit,
) {
    val label = gitItemLabel(item)
    HoverTooltip(label) {
        AssistChip(
            onClick = onOpen,
            label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 220.dp)) },
            leadingIcon = { Icon(gitItemIcon(item), contentDescription = null, modifier = Modifier.size(16.dp)) },
        )
    }
}

/** [item] on a session's row in the list: its icon, with what it is on hover. */
@Composable
fun GitItemMark(item: GitWorkItem) {
    val label = gitItemLabel(item)
    HoverTooltip(label) {
        Icon(gitItemIcon(item), contentDescription = label, modifier = Modifier.padding(start = 4.dp).size(14.dp), tint = MaterialTheme.colorScheme.primary)
    }
}
