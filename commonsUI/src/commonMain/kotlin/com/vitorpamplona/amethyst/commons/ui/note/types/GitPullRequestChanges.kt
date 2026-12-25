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
package com.vitorpamplona.amethyst.commons.ui.note.types

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.nip34Git.pr.GitPullRequestDiffs
import com.vitorpamplona.amethyst.commons.nip34Git.ui.GitCardButtonHeight
import com.vitorpamplona.amethyst.commons.nip34Git.ui.GitCardButtonPadding
import com.vitorpamplona.amethyst.commons.nip34Git.ui.GitReviewHooks
import com.vitorpamplona.amethyst.commons.nip34Git.ui.GitShape
import com.vitorpamplona.amethyst.commons.nip34Git.ui.observeGitPullRequestUpdates
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.git_pr_changes_retry
import com.vitorpamplona.amethyst.commons.resources.git_pr_loading_changes
import com.vitorpamplona.amethyst.commons.resources.git_pr_no_changes
import com.vitorpamplona.amethyst.commons.resources.git_pr_view_changes
import com.vitorpamplona.amethyst.commons.ui.note.GitDiffView
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip34Git.patch.ParsedPatch
import com.vitorpamplona.quartz.nip34Git.pr.GitPullRequestEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

internal sealed interface ChangesState {
    object Idle : ChangesState

    object Loading : ChangesState

    class Loaded(
        val patch: ParsedPatch,
    ) : ChangesState

    object Failed : ChangesState
}

/**
 * The changes of a pull request. A NIP-34 PR references a clone URL + commit instead of embedding a
 * patch, so the diff is computed on demand over the git smart-HTTP client (base = merge base, head =
 * current commit): [GitViewChangesButton] on the item's action row asks for it, and
 * [GitPullRequestChanges] draws it once it loads, with the shared [GitDiffView].
 */
@Stable
class GitPullRequestChangesState internal constructor(
    private val requested: MutableState<Boolean>,
    initial: ChangesState,
    private val fetch: suspend () -> ParsedPatch,
    private val scope: CoroutineScope,
) {
    internal var state by mutableStateOf(initial)
        private set

    /** Not asked for yet: the row offers "View changes". */
    val isIdle: Boolean get() = state == ChangesState.Idle

    fun load() {
        requested.value = true
        state = ChangesState.Loading
        scope.launch {
            state =
                try {
                    ChangesState.Loaded(fetch())
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    ChangesState.Failed
                }
        }
    }

    internal val wasRequested: Boolean get() = requested.value
}

/** Where a pull request's changes are now: its tip and merge base, and the servers that hold them. */
@Immutable
class GitPullRequestTip(
    val cloneUrls: List<String>,
    val currentCommit: String?,
    val mergeBase: String?,
)

/**
 * [pullRequest]'s current [GitPullRequestTip]: a later update (kind 1619) revises a PR with a newer
 * commit and merge base, so the most recent one is folded in.
 */
@Composable
fun rememberGitPullRequestTip(
    note: Note,
    pullRequest: GitPullRequestEvent,
): GitPullRequestTip {
    val update = observeGitPullRequestUpdates(note).lastOrNull()
    return remember(pullRequest, update) {
        GitPullRequestTip(
            // The update's servers carry its new tip; the PR's own may still serve it too.
            cloneUrls = (update?.cloneUrls().orEmpty() + pullRequest.cloneUrls()).filter { it.isNotBlank() }.distinct(),
            currentCommit = (update?.currentCommit() ?: pullRequest.currentCommit())?.takeIf { it.isNotBlank() },
            mergeBase = (update?.mergeBase() ?: pullRequest.mergeBase())?.takeIf { it.isNotBlank() },
        )
    }
}

/** The changes of a pull request at [headCommit]; null where none can be fetched. */
@Composable
fun rememberGitPullRequestChanges(
    cloneUrls: List<String>,
    headCommit: String?,
    mergeBase: String?,
    accountViewModel: AccountViewModel,
): GitPullRequestChangesState? {
    val candidates = remember(cloneUrls) { GitPullRequestDiffs.candidateUrls(cloneUrls) }
    if (candidates.isEmpty() || headCommit.isNullOrBlank()) return null

    // Whether the user asked for the diff survives leaving the screen; the diff itself is kept by
    // commit, so coming back shows it again without a fetch.
    val requested = rememberSaveable(headCommit, mergeBase) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val changes =
        remember(headCommit, mergeBase, cloneUrls) {
            GitPullRequestChangesState(
                requested = requested,
                initial = GitPullRequestDiffs.get(headCommit, mergeBase)?.let { ChangesState.Loaded(it) } ?: ChangesState.Idle,
                fetch = { GitPullRequestDiffs.load(accountViewModel.httpClientBuilder, accountViewModel.account, cloneUrls, headCommit, mergeBase) },
                scope = scope,
            )
        }
    // Asked for before, but no longer in memory: fetch it again rather than offer the button.
    LaunchedEffect(changes) { if (changes.wasRequested && changes.isIdle) changes.load() }
    return changes
}

/** "View changes", for the item's action row, until the changes are asked for. */
@Composable
fun GitViewChangesButton(changes: GitPullRequestChangesState?) {
    if (changes == null || !changes.isIdle) return
    OutlinedButton(onClick = { changes.load() }, shape = GitShape, modifier = GitCardButtonHeight, contentPadding = GitCardButtonPadding) {
        Icon(MaterialSymbols.Code, contentDescription = null, modifier = Modifier.size(16.dp))
        Text(stringRes(Res.string.git_pr_view_changes), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 6.dp))
    }
}

/** The changes once asked for: loading, the diff, or a retry. */
@Composable
fun GitPullRequestChanges(
    changes: GitPullRequestChangesState?,
    review: GitReviewHooks? = null,
    /** Opens the changes on a screen of their own. */
    onOpenAll: (() -> Unit)? = null,
) {
    when (val s = changes?.state ?: return) {
        ChangesState.Idle -> {}

        ChangesState.Loading -> {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(top = 12.dp),
            ) {
                CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                Text(stringRes(Res.string.git_pr_loading_changes), style = MaterialTheme.typography.bodySmall)
            }
        }

        is ChangesState.Loaded -> {
            if (s.patch.hasDiff) {
                Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                    GitDiffView(s.patch, Modifier.fillMaxWidth(), review?.onLineClick, review?.lineAnnotations, review?.hasAnnotations ?: { _, _ -> false }, onOpenAll = onOpenAll)
                }
            } else {
                Text(
                    text = stringRes(Res.string.git_pr_no_changes),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
        }

        ChangesState.Failed -> {
            FilledTonalButton(
                onClick = { changes.load() },
                modifier = Modifier.padding(top = 8.dp).then(GitCardButtonHeight),
                contentPadding = GitCardButtonPadding,
            ) {
                Icon(MaterialSymbols.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Text(stringRes(Res.string.git_pr_changes_retry), style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(start = 6.dp))
            }
        }
    }
}
