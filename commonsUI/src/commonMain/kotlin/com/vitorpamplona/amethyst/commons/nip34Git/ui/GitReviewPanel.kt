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
package com.vitorpamplona.amethyst.commons.nip34Git.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitAgentReview
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitAgentReviewComment
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitAgentReviews
import com.vitorpamplona.amethyst.commons.nip34Git.agents.publishGitReview
import com.vitorpamplona.amethyst.commons.nip34Git.ui.agents.GitAgentFixes
import com.vitorpamplona.amethyst.commons.nip34Git.ui.agents.GitAgentSendFixesButton
import com.vitorpamplona.amethyst.commons.relayClient.event.observeNoteReplies
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.git_agent_review_again
import com.vitorpamplona.amethyst.commons.resources.git_agent_review_comments
import com.vitorpamplona.amethyst.commons.resources.git_agent_review_discard
import com.vitorpamplona.amethyst.commons.resources.git_agent_review_kind_agent
import com.vitorpamplona.amethyst.commons.resources.git_agent_review_kind_ai
import com.vitorpamplona.amethyst.commons.resources.git_agent_review_ready
import com.vitorpamplona.amethyst.commons.resources.git_agent_review_stale
import com.vitorpamplona.amethyst.commons.resources.git_agent_review_use
import com.vitorpamplona.amethyst.commons.resources.git_merge_cancel
import com.vitorpamplona.amethyst.commons.resources.git_review_action
import com.vitorpamplona.amethyst.commons.resources.git_review_dialog_title
import com.vitorpamplona.amethyst.commons.resources.git_review_hint
import com.vitorpamplona.amethyst.commons.resources.git_review_inline_comments
import com.vitorpamplona.amethyst.commons.resources.git_review_submit
import com.vitorpamplona.amethyst.commons.resources.git_review_summary
import com.vitorpamplona.amethyst.commons.resources.git_review_verdict_ack
import com.vitorpamplona.amethyst.commons.resources.git_review_verdict_changes
import com.vitorpamplona.amethyst.commons.resources.git_review_verdict_concept_ack
import com.vitorpamplona.amethyst.commons.resources.git_review_verdict_concept_nack
import com.vitorpamplona.amethyst.commons.resources.git_review_verdict_nack
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.StatusKind
import com.vitorpamplona.amethyst.commons.ui.note.UsernameDisplay
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip34Git.review.GitReviewEvent

@Composable
fun verdictLabel(verdict: GitReviewEvent.Verdict): String =
    when (verdict) {
        GitReviewEvent.Verdict.ACK -> stringRes(Res.string.git_review_verdict_ack)
        GitReviewEvent.Verdict.NACK -> stringRes(Res.string.git_review_verdict_nack)
        GitReviewEvent.Verdict.CONCEPT_ACK -> stringRes(Res.string.git_review_verdict_concept_ack)
        GitReviewEvent.Verdict.CONCEPT_NACK -> stringRes(Res.string.git_review_verdict_concept_nack)
        GitReviewEvent.Verdict.CHANGES_REQUIRED -> stringRes(Res.string.git_review_verdict_changes)
    }

@Composable
fun verdictColor(verdict: GitReviewEvent.Verdict): Color =
    when (verdict) {
        GitReviewEvent.Verdict.ACK, GitReviewEvent.Verdict.CONCEPT_ACK -> gitStateColor(StatusKind.OPEN)

        GitReviewEvent.Verdict.NACK, GitReviewEvent.Verdict.CONCEPT_NACK -> gitStateColor(StatusKind.CLOSED)

        // A call to act, not a refusal: the amber the palette uses for what waits on someone.
        GitReviewEvent.Verdict.CHANGES_REQUIRED -> gitPalette().pending
    }

/** Whether the review dialog is open, and whether it starts from an agent's draft. */
@Stable
class GitReviewComposer internal constructor(
    private val openState: MutableState<Boolean>,
    private val fromDraftState: MutableState<Boolean>,
) {
    val isOpen: Boolean get() = openState.value
    val fromDraft: Boolean get() = fromDraftState.value

    fun open(fromDraft: Boolean) {
        fromDraftState.value = fromDraft
        openState.value = true
    }

    fun close() {
        openState.value = false
    }
}

@Composable
fun rememberGitReviewComposer(): GitReviewComposer {
    val open = rememberSaveable { mutableStateOf(false) }
    val fromDraft = rememberSaveable { mutableStateOf(false) }
    return remember(open, fromDraft) { GitReviewComposer(open, fromDraft) }
}

/** Opens the review dialog, for the item's action row; [GitReviewPanel] draws the dialog. */
@Composable
fun GitReviewButton(
    accountViewModel: AccountViewModel,
    composer: GitReviewComposer,
) {
    if (!accountViewModel.account.isWriteable()) return
    OutlinedButton(onClick = { composer.open(fromDraft = false) }, shape = GitShape, modifier = GitCardButtonHeight, contentPadding = GitCardButtonPadding) {
        Icon(MaterialSymbols.DoneAll, contentDescription = null, modifier = Modifier.size(16.dp))
        Text(stringRes(Res.string.git_review_action), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 6.dp))
    }
}

/**
 * The reviews of [item] (a pull request or patch): each reviewer's latest verdict, newest first,
 * and a Review button that records the user's own, gathering the inline comments they left.
 */
@Composable
fun GitReviewPanel(
    item: Note,
    accountViewModel: AccountViewModel,
    /** The item's current tip: an agent's draft read at another one is stale. */
    currentCommit: String? = null,
    /** Asks for a new agent review of the current version; null where none can run. */
    onReviewAgain: (() -> Unit)? = null,
    /** Opens the agent session that drafted a review, to send its fixes; null where none opens. */
    nav: INav? = null,
    /** The review dialog, shared with the item's action row ([GitReviewButton]). */
    composer: GitReviewComposer = rememberGitReviewComposer(),
) {
    val replies by observeNoteReplies(item)
    val reviews =
        remember(replies, item) {
            item.replies.filter { (it.event as? GitReviewEvent)?.let { review -> review.reviewedEventId() == item.idHex && review.verdict() != null } == true }
        }
    // A review taken back on another device is a deletion naming the review, not the item.
    WatchGitDeletions(reviews)
    val latest =
        remember(reviews) {
            reviews
                .mapNotNull { it.event as? GitReviewEvent }
                .groupBy { it.pubKey }
                .mapNotNull { (_, reviews) -> reviews.maxWithOrNull(compareBy<GitReviewEvent> { it.createdAt }.thenByDescending { it.id }) }
                .sortedByDescending { it.createdAt }
        }
    val drafts by GitAgentReviews.reviews.collectAsStateWithLifecycle()
    val draft = drafts[item.idHex]?.takeIf { !it.isFindings }
    val shownDraft = draft?.takeIf { accountViewModel.account.isWriteable() }
    if (latest.isNotEmpty() || shownDraft != null) {
        Column(Modifier.fillMaxWidth().padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (latest.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    latest.forEach { review ->
                        val verdict = review.verdict() ?: return@forEach
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            val user = remember(review.pubKey) { LocalCache.getOrCreateUser(review.pubKey) }
                            UsernameDisplay(user, fontWeight = FontWeight.Medium, accountViewModel = accountViewModel)
                            Text(verdictLabel(verdict), style = MaterialTheme.typography.labelMedium, color = verdictColor(verdict))
                        }
                    }
                }
            }
            if (shownDraft != null) {
                GitAgentReviewDraftCard(
                    draft = shownDraft,
                    stale = shownDraft.isStaleAt(currentCommit),
                    onUse = { composer.open(fromDraft = true) },
                    onDiscard = { GitAgentReviews.discard(item.idHex) },
                    onReviewAgain = onReviewAgain,
                    nav = nav,
                )
            }
        }
    }

    if (composer.isOpen) {
        val initial = draft?.takeIf { composer.fromDraft }
        ReviewDialog(
            initial = initial,
            onDismiss = { composer.close() },
            onSubmit = { verdict, summary, comments ->
                composer.close()
                accountViewModel.launchSigner {
                    accountViewModel.account.publishGitReview(item, verdict, summary, comments, initial?.commit ?: currentCommit)
                    if (initial != null) GitAgentReviews.discard(item.idHex)
                }
            },
        )
    }
}

/** An agent's draft review of the item: its verdict, how many comments, by whom, and what to do with it. */
@Composable
private fun GitAgentReviewDraftCard(
    draft: GitAgentReview,
    stale: Boolean,
    onUse: () -> Unit,
    onDiscard: () -> Unit,
    onReviewAgain: (() -> Unit)?,
    nav: INav?,
) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(MaterialSymbols.SmartToy, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(stringRes(Res.string.git_agent_review_ready, draft.by), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f, fill = false))
                draft.verdictOrNull()?.let { Text(verdictLabel(it), style = MaterialTheme.typography.labelMedium, color = verdictColor(it)) }
            }
            // How far it could look: an agent here built and ran the change; the AI key read the diff alone.
            Text(
                stringRes(if (draft.fromSession) Res.string.git_agent_review_kind_agent else Res.string.git_agent_review_kind_ai),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.grayText,
            )
            if (draft.summary.isNotBlank()) {
                Text(draft.summary, style = MaterialTheme.typography.bodySmall, maxLines = 4, overflow = TextOverflow.Ellipsis)
            }
            GitAgentFixes(draft)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (draft.comments.isNotEmpty()) {
                    Text(pluralStringRes(Res.plurals.git_agent_review_comments, draft.comments.size, draft.comments.size), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.grayText)
                }
                if (stale) Text(stringRes(Res.string.git_agent_review_stale), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onUse) { Text(stringRes(Res.string.git_agent_review_use)) }
                if (stale && onReviewAgain != null) OutlinedButton(onClick = onReviewAgain) { Text(stringRes(Res.string.git_agent_review_again)) }
                GitAgentSendFixesButton(draft, nav)
                TextButton(onClick = onDiscard) { Text(stringRes(Res.string.git_agent_review_discard)) }
            }
        }
    }
}

@Composable
private fun ReviewDialog(
    initial: GitAgentReview?,
    onDismiss: () -> Unit,
    onSubmit: (GitReviewEvent.Verdict, String, List<GitAgentReviewComment>) -> Unit,
) {
    var verdict by rememberSaveable { mutableStateOf(initial?.verdictOrNull() ?: GitReviewEvent.Verdict.ACK) }
    var summary by rememberSaveable { mutableStateOf(initial?.summary ?: "") }
    // Every comment of the draft is picked to begin with; the user unticks what they don't stand behind.
    val picked = remember(initial) { mutableStateListOf<Boolean>().apply { repeat(initial?.comments?.size ?: 0) { add(true) } } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringRes(Res.string.git_review_dialog_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                GitReviewEvent.Verdict.entries.forEach { option ->
                    Row(
                        Modifier.fillMaxWidth().selectable(selected = verdict == option, onClick = { verdict = option }),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = verdict == option, onClick = { verdict = option })
                        Text(verdictLabel(option))
                    }
                }
                OutlinedTextField(
                    value = summary,
                    onValueChange = { summary = it },
                    label = { Text(stringRes(Res.string.git_review_summary)) },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    minLines = 2,
                )
                val comments = initial?.comments.orEmpty()
                if (comments.isNotEmpty()) {
                    Text(stringRes(Res.string.git_review_inline_comments), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                    comments.forEachIndexed { index, comment ->
                        Row(Modifier.fillMaxWidth().clickable { picked[index] = !picked[index] }, verticalAlignment = Alignment.Top) {
                            Checkbox(checked = picked.getOrElse(index) { false }, onCheckedChange = { picked[index] = it })
                            Column(Modifier.padding(top = 10.dp)) {
                                val lines = if (comment.endLine > comment.startLine) "${comment.startLine}\u2013${comment.endLine}" else "${comment.startLine}"
                                Text("${comment.path}:$lines", style = MaterialTheme.typography.labelMedium, fontFamily = FontFamily.Monospace)
                                Text(comment.body, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
                Text(stringRes(Res.string.git_review_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.grayText)
            }
        },
        confirmButton = {
            Button(onClick = {
                val chosen = initial?.comments.orEmpty().filterIndexed { index, _ -> picked.getOrElse(index) { false } }
                onSubmit(verdict, summary.trim(), chosen)
            }) { Text(stringRes(Res.string.git_review_submit)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringRes(Res.string.git_merge_cancel)) } },
    )
}
