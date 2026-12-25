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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.gitRepo

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.nip34Git.ui.GitReviewHooks
import com.vitorpamplona.amethyst.commons.nip34Git.ui.observeGitItemTitle
import com.vitorpamplona.amethyst.commons.nip34Git.ui.rememberGitReviewHooks
import com.vitorpamplona.amethyst.commons.relayClient.event.observeNoteEvent
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.git_changes_title
import com.vitorpamplona.amethyst.commons.resources.git_diff_collapse_all
import com.vitorpamplona.amethyst.commons.resources.git_diff_expand_all
import com.vitorpamplona.amethyst.commons.resources.git_diff_file_list
import com.vitorpamplona.amethyst.commons.resources.git_diff_filter_files
import com.vitorpamplona.amethyst.commons.resources.git_diff_no_files_match
import com.vitorpamplona.amethyst.commons.resources.git_diff_split
import com.vitorpamplona.amethyst.commons.resources.git_diff_unified
import com.vitorpamplona.amethyst.commons.resources.git_diff_viewed_count
import com.vitorpamplona.amethyst.commons.resources.git_pr_changes_retry
import com.vitorpamplona.amethyst.commons.resources.git_pr_loading_changes
import com.vitorpamplona.amethyst.commons.resources.git_pr_no_changes
import com.vitorpamplona.amethyst.commons.ui.components.AdaptiveModal
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.LoadNote
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.TopBarWithBackButton
import com.vitorpamplona.amethyst.commons.ui.note.GitDiffBrowserState
import com.vitorpamplona.amethyst.commons.ui.note.GitDiffFileRow
import com.vitorpamplona.amethyst.commons.ui.note.GitDiffStatSummary
import com.vitorpamplona.amethyst.commons.ui.note.gitDiffBrowserItems
import com.vitorpamplona.amethyst.commons.ui.note.rememberGitDiffBrowserState
import com.vitorpamplona.amethyst.commons.ui.note.types.ChangesState
import com.vitorpamplona.amethyst.commons.ui.note.types.rememberGitPullRequestChanges
import com.vitorpamplona.amethyst.commons.ui.note.types.rememberGitPullRequestTip
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip34Git.patch.GitPatchEvent
import com.vitorpamplona.quartz.nip34Git.patch.ParsedPatch
import com.vitorpamplona.quartz.nip34Git.patch.UnifiedDiffParser
import com.vitorpamplona.quartz.nip34Git.pr.GitPullRequestEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Every file a pull request or patch changes, on a screen of its own: a change of thousands of
 * files is something to go through, not to scroll past in its thread. A list of the files (beside
 * the diff on a large screen, a sheet on a phone) jumps to one; marking a file viewed folds it and
 * moves on to the next one not viewed yet. A tap on a line comments on it, as in the thread.
 */
@Composable
fun GitChangesScreen(
    itemId: String,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    LoadNote(itemId) { note ->
        if (note != null) GitChanges(note, accountViewModel, nav)
    }
}

/** What the screen shows while it gets the diff: [patch] once it has one. */
private sealed interface Loading {
    object InProgress : Loading

    object Failed : Loading

    class Ready(
        val patch: ParsedPatch,
        val commit: String?,
    ) : Loading
}

@Composable
private fun GitChanges(
    note: Note,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val event by observeNoteEvent<Event>(note, accountViewModel)
    var retry: (() -> Unit)? = null
    val loading: Loading =
        when (val e = event) {
            is GitPatchEvent -> {
                // Thousands of files of text: parsed off the main thread, the screen loading meanwhile.
                val parsed by produceState<ParsedPatch?>(null, e) { value = withContext(Dispatchers.Default) { UnifiedDiffParser.parse(e.content) } }
                parsed?.let { Loading.Ready(it, e.commit()) } ?: Loading.InProgress
            }

            is GitPullRequestEvent -> {
                val tip = rememberGitPullRequestTip(note, e)
                val changes = rememberGitPullRequestChanges(tip.cloneUrls, tip.currentCommit, tip.mergeBase, accountViewModel)
                LaunchedEffect(changes) { if (changes?.isIdle == true) changes.load() }
                retry = changes?.let { { it.load() } }
                when (val s = changes?.state) {
                    is ChangesState.Loaded -> Loading.Ready(s.patch, tip.currentCommit)
                    ChangesState.Failed, null -> Loading.Failed
                    else -> Loading.InProgress
                }
            }

            else -> {
                Loading.InProgress
            }
        }

    val ready = loading as? Loading.Ready
    val state = ready?.let { rememberGitDiffBrowserState(it.patch, note.idHex, it.commit) }
    var showFiles by remember { mutableStateOf(false) }

    // By the width the screen gets, not the window's: beside a deck's columns a large window
    // still leaves it a phone's width. The file list goes beside the diff only when both fit.
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val sidePanel = maxWidth >= SIDE_PANEL_MIN_WIDTH
        val split = maxWidth - (if (sidePanel) FILE_LIST_WIDTH else 0.dp) >= SPLIT_MIN_WIDTH
        GitChangesScaffold(note, loading, ready, state, retry, sidePanel, split, showFiles, { showFiles = it }, accountViewModel, nav)
    }
}

private val FILE_LIST_WIDTH = 300.dp
private val SIDE_PANEL_MIN_WIDTH = 860.dp
private val SPLIT_MIN_WIDTH = 760.dp

@Composable
private fun GitChangesScaffold(
    note: Note,
    loading: Loading,
    ready: Loading.Ready?,
    state: GitDiffBrowserState?,
    retry: (() -> Unit)?,
    sidePanel: Boolean,
    split: Boolean,
    showFiles: Boolean,
    onShowFiles: (Boolean) -> Unit,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    Scaffold(
        topBar = {
            TopBarWithBackButton(stringRes(Res.string.git_changes_title), nav) {
                if (state != null && state.parsed.hasDiff) {
                    if (!sidePanel) {
                        IconButton(onClick = { onShowFiles(true) }) { Icon(MaterialSymbols.Checklist, contentDescription = stringRes(Res.string.git_diff_file_list)) }
                    }
                    val anyOpen = state.anyOpen
                    IconButton(onClick = { state.setAllOpen(!anyOpen) }) {
                        Icon(
                            if (anyOpen) MaterialSymbols.UnfoldLess else MaterialSymbols.UnfoldMore,
                            contentDescription = stringRes(if (anyOpen) Res.string.git_diff_collapse_all else Res.string.git_diff_expand_all),
                        )
                    }
                }
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when {
                loading is Loading.Failed -> {
                    Centered {
                        FilledTonalButton(onClick = { retry?.invoke() }, enabled = retry != null) {
                            Icon(MaterialSymbols.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text(stringRes(Res.string.git_pr_changes_retry), modifier = Modifier.padding(start = 6.dp))
                        }
                    }
                }

                state == null || ready == null -> {
                    Centered {
                        CircularProgressIndicator()
                        Text(stringRes(Res.string.git_pr_loading_changes), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 12.dp))
                    }
                }

                !state.parsed.hasDiff -> {
                    Centered { Text(stringRes(Res.string.git_pr_no_changes), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }

                else -> {
                    val review = rememberGitReviewHooks(note, ready.commit, accountViewModel, nav)
                    GitChangesBrowser(state, observeGitItemTitle(note), review, sidePanel, split, showFiles) { onShowFiles(false) }
                }
            }
        }
    }
}

@Composable
private fun Centered(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally, content = content)
}

@Composable
private fun GitChangesBrowser(
    state: GitDiffBrowserState,
    title: String?,
    review: GitReviewHooks,
    sidePanel: Boolean,
    wide: Boolean,
    showFiles: Boolean,
    onFilesClosed: () -> Unit,
) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val split = state.split && wide
    // The file at the top of the diff, for the list to mark where the reader is.
    val current by remember(state, split) { derivedStateOf { state.fileAt(listState.firstVisibleItemIndex, split) } }

    fun jumpTo(file: Int) {
        state.open(file)
        scope.launch { listState.scrollToItem(state.indexOf(file, 0, split)) }
    }

    Row(Modifier.fillMaxSize()) {
        if (sidePanel) {
            Column(Modifier.width(FILE_LIST_WIDTH).fillMaxHeight()) {
                GitChangesFileList(state, current, ::jumpTo)
            }
            VerticalDivider()
        }
        Column(Modifier.weight(1f).fillMaxHeight()) {
            GitChangesSummary(state, title, wide)
            HorizontalDivider()
            LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                gitDiffBrowserItems(
                    state,
                    wide,
                    onLineClick = review.onLineClick,
                    lineAnnotations = review.lineAnnotations,
                    hasAnnotations = review.hasAnnotations,
                    onViewed = { viewed -> state.nextUnviewed(viewed)?.let { jumpTo(it) } },
                )
            }
        }
    }

    if (showFiles && !sidePanel) {
        AdaptiveModal(onDismissRequest = onFilesClosed) { close ->
            Column(Modifier.heightIn(max = 640.dp)) {
                GitChangesFileList(state, current) { file ->
                    jumpTo(file)
                    close()
                }
            }
        }
    }
}

/** The item's title, the size of the change, how much of it was viewed, and unified or split. */
@Composable
private fun GitChangesSummary(
    state: GitDiffBrowserState,
    title: String?,
    wide: Boolean,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (title != null) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            GitDiffStatSummary(state.parsed)
            Box(Modifier.weight(1f))
            if (wide) {
                FilterChip(selected = !state.split, onClick = { state.split = false }, label = { Text(stringRes(Res.string.git_diff_unified)) })
                FilterChip(selected = state.split, onClick = { state.split = true }, label = { Text(stringRes(Res.string.git_diff_split)) })
            }
        }
        val viewed = state.viewedCount
        val total = state.fileCount
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LinearProgressIndicator(progress = { viewed.toFloat() / total }, modifier = Modifier.weight(1f))
            Text(
                pluralStringRes(Res.plurals.git_diff_viewed_count, total, viewed, total),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** The files, filtered by path, the one at the top of the diff marked; [onPick] jumps to one. */
@Composable
private fun ColumnScope.GitChangesFileList(
    state: GitDiffBrowserState,
    current: Int,
    onPick: (Int) -> Unit,
) {
    var filter by rememberSaveable { mutableStateOf("") }
    val shown =
        remember(state, filter) {
            val needle = filter.trim()
            state.parsed.files.indices
                .filter {
                    needle.isEmpty() ||
                        state.parsed.files[it]
                            .displayPath
                            .contains(needle, ignoreCase = true)
                }
        }
    OutlinedTextField(
        value = filter,
        onValueChange = { filter = it },
        placeholder = { Text(stringRes(Res.string.git_diff_filter_files)) },
        leadingIcon = { Icon(MaterialSymbols.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodySmall,
        modifier = Modifier.fillMaxWidth().padding(8.dp),
    )
    if (shown.isEmpty()) {
        Text(
            stringRes(Res.string.git_diff_no_files_match),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(12.dp),
        )
    } else {
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) {
            items(shown, key = { "pick-$it" }) { index ->
                GitDiffFileRow(state, index, selected = index == current) { onPick(index) }
            }
        }
    }
}
