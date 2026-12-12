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
package com.vitorpamplona.amethyst.commons.ui.note

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import kotlinx.collections.immutable.ImmutableSet
import kotlinx.collections.immutable.persistentSetOf

@Composable
fun CheckHiddenFeedWatchBlockAndReport(
    note: Note,
    modifier: Modifier = Modifier,
    showHiddenWarning: Boolean,
    ignoreAllBlocksAndReports: Boolean = false,
    accountViewModel: AccountViewModel,
    nav: INav,
    normalNote: @Composable (canPreview: Boolean) -> Unit,
) {
    if (ignoreAllBlocksAndReports) {
        // Ignores reports as well
        normalNote(true)
    } else {
        WatchBlockAndReport(note, showHiddenWarning, modifier, accountViewModel, nav) { canPreview ->
            normalNote(canPreview)
        }
    }
}

@Composable
fun WatchBlockAndReport(
    note: Note,
    showHiddenWarning: Boolean,
    modifier: Modifier = Modifier,
    accountViewModel: AccountViewModel,
    nav: INav,
    normalNote: @Composable (canPreview: Boolean) -> Unit,
) {
    val isHidden by remember(note) { accountViewModel.createIsHiddenFlow(note) }
        .collectAsStateWithLifecycle()

    val showAnyway =
        remember {
            mutableStateOf(false)
        }

    when {
        showAnyway.value -> {
            ProvideReportedMark(note, isHidden.relevantReports) { normalNote(true) }
        }

        !isHidden.isPostHidden -> {
            if (isHidden.isAcceptable) {
                // Reported, but not enough to hide it: shown with a flag in its header, previews off.
                ProvideReportedMark(note, if (isHidden.canPreview) persistentSetOf() else isHidden.relevantReports) {
                    normalNote(isHidden.canPreview)
                }
            } else {
                HiddenNote(
                    note = note,
                    reports = isHidden.relevantReports,
                    isHiddenAuthor = isHidden.isHiddenAuthor,
                    hasExcessiveHashtags = isHidden.hasExcessiveHashtags,
                    hashtagLimit = isHidden.hashtagLimit,
                    accountViewModel = accountViewModel,
                    modifier = modifier,
                    nav = nav,
                    onClick = { showAnyway.value = true },
                )
            }
        }

        showHiddenWarning -> {
            // A quoted or boosted note shows the hidden warning. For a boost, [note] is the boosted note.
            HiddenNoteByMe(note, accountViewModel, nav) {
                showAnyway.value = true
            }
        }
    }
}

/** The reports behind the flag in a shown note's header: for [noteId] only, so a quote inside it draws none. */
@Immutable
class ReportedMarkState(
    val noteId: String,
    val reports: ImmutableSet<Note>,
)

/** Set by [WatchBlockAndReport] around a reported note it still shows; read by the note's header. */
val LocalReportedMark = compositionLocalOf<ReportedMarkState?> { null }

@Composable
private fun ProvideReportedMark(
    note: Note,
    reports: ImmutableSet<Note>,
    content: @Composable () -> Unit,
) {
    if (reports.isEmpty()) {
        content()
    } else {
        val state = remember(note, reports) { ReportedMarkState(note.idHex, reports) }
        CompositionLocalProvider(LocalReportedMark provides state, content = content)
    }
}
