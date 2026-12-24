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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitAgentReview
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitAgentReviews
import com.vitorpamplona.amethyst.commons.nip34Git.agents.publishGitComment
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.git_agent_findings_comment
import com.vitorpamplona.amethyst.commons.resources.git_agent_findings_dialog_title
import com.vitorpamplona.amethyst.commons.resources.git_agent_findings_post
import com.vitorpamplona.amethyst.commons.resources.git_agent_findings_ready
import com.vitorpamplona.amethyst.commons.resources.git_agent_fix_open_pr
import com.vitorpamplona.amethyst.commons.resources.git_agent_fixes
import com.vitorpamplona.amethyst.commons.resources.git_agent_fixes_follow_up
import com.vitorpamplona.amethyst.commons.resources.git_agent_fixes_update
import com.vitorpamplona.amethyst.commons.resources.git_agent_review_discard
import com.vitorpamplona.amethyst.commons.resources.git_merge_cancel
import com.vitorpamplona.amethyst.commons.resources.post
import com.vitorpamplona.amethyst.commons.ui.navigation.host.canOpen
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel

/** The fixes an agent's draft says its session committed, one line each; nothing without fixes. */
@Composable
fun GitAgentFixes(draft: GitAgentReview) {
    if (draft.fixes.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            pluralStringRes(Res.plurals.git_agent_fixes, draft.fixes.size, draft.fixes.size),
            style = MaterialTheme.typography.labelMedium,
        )
        draft.fixes.forEach { fix ->
            Text("\u2022 $fix", style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * Opens the session's Propose screen for the draft's fixes, which sends the branch as a new version
 * of the item when the user may publish one ([GitAgentReview.fixesUpdateItem]) and as a pull
 * request of its own otherwise. Null where that screen can't open (only the desktop has it).
 */
@Composable
private fun sendFixes(
    draft: GitAgentReview,
    nav: INav?,
): (() -> Unit)? {
    val key = draft.sessionKey ?: return null
    if (nav == null || draft.fixes.isEmpty()) return null
    val route = Route.ClaudeCodePropose(key)
    return if (canOpen(route)) ({ nav.nav(route) }) else null
}

/** The button that sends a review's fixes: into the pull request, or as a follow-up one. */
@Composable
fun GitAgentSendFixesButton(
    draft: GitAgentReview,
    nav: INav?,
) {
    val send = sendFixes(draft, nav) ?: return
    OutlinedButton(onClick = send) {
        Text(stringRes(if (draft.fixesUpdateItem) Res.string.git_agent_fixes_update else Res.string.git_agent_fixes_follow_up))
    }
}

/**
 * An agent's triage of the issue [item], when one waits: its findings, the fixes it committed, and
 * what to do with them: post the findings as the user's comment (edited first, signed by them),
 * open a pull request with the fixes, or discard it. Nothing is published without the user's click.
 */
@Composable
fun GitAgentFindingsPanel(
    item: Note,
    accountViewModel: AccountViewModel,
    nav: INav?,
) {
    val drafts by GitAgentReviews.reviews.collectAsStateWithLifecycle()
    val findings = drafts[item.idHex]?.takeIf { it.isFindings } ?: return
    if (!accountViewModel.account.isWriteable()) return
    var posting by rememberSaveable { mutableStateOf(false) }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(MaterialSymbols.Checklist, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(stringRes(Res.string.git_agent_findings_ready, findings.by), style = MaterialTheme.typography.titleSmall)
            }
            Text(findings.summary, style = MaterialTheme.typography.bodySmall, maxLines = 8, overflow = TextOverflow.Ellipsis)
            GitAgentFixes(findings)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Button(onClick = { posting = true }) { Text(stringRes(Res.string.git_agent_findings_post)) }
                sendFixes(findings, nav)?.let { send ->
                    OutlinedButton(onClick = send) { Text(stringRes(Res.string.git_agent_fix_open_pr)) }
                }
                TextButton(onClick = { GitAgentReviews.discard(item.idHex) }) { Text(stringRes(Res.string.git_agent_review_discard)) }
            }
        }
    }

    if (posting) {
        GitAgentCommentDialog(
            initial = findings.summary,
            onDismiss = { posting = false },
            onPost = { body ->
                posting = false
                accountViewModel.launchSigner {
                    accountViewModel.account.publishGitComment(item, body)
                    GitAgentReviews.discard(item.idHex)
                }
            },
        )
    }
}

/** The findings as a comment the user edits before posting it as theirs. */
@Composable
private fun GitAgentCommentDialog(
    initial: String,
    onDismiss: () -> Unit,
    onPost: (String) -> Unit,
) {
    var text by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringRes(Res.string.git_agent_findings_dialog_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text(stringRes(Res.string.git_agent_findings_comment)) },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 4,
                )
            }
        },
        confirmButton = {
            Button(enabled = text.isNotBlank(), onClick = { onPost(text.trim()) }) { Text(stringRes(Res.string.post)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringRes(Res.string.git_merge_cancel)) } },
    )
}
