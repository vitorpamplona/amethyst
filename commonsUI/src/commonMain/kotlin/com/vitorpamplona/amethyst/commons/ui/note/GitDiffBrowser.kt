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

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.nip34Git.pr.GitViewedFiles
import com.vitorpamplona.amethyst.commons.nip34Git.ui.CodeHighlighter
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.git_diff_binary
import com.vitorpamplona.amethyst.commons.resources.git_diff_viewed
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.isLight
import com.vitorpamplona.quartz.nip34Git.patch.CharSpan
import com.vitorpamplona.quartz.nip34Git.patch.GitDiffFile
import com.vitorpamplona.quartz.nip34Git.patch.GitDiffLine
import com.vitorpamplona.quartz.nip34Git.patch.IntralineDiff
import com.vitorpamplona.quartz.nip34Git.patch.ParsedPatch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A change of any size, to go through file by file: what each file shows (open, folded, viewed),
 * and the work its rows need, done only for the rows that scroll in. [gitDiffBrowserItems] lays it
 * out with every line its own lazy item, so a change of thousands of files, or one file of
 * thousands of lines, composes only what is on screen.
 *
 * Viewed files are kept by [itemId] and [commit] in [GitViewedFiles], so leaving the screen keeps
 * the place, and a new version of the change starts over.
 */
@Stable
class GitDiffBrowserState(
    val parsed: ParsedPatch,
    private val itemId: String,
    private val commit: String?,
) {
    private val opened = mutableStateMapOf<Int, Boolean>()
    private val viewedPaths = mutableStateMapOf<String, Boolean>().apply { GitViewedFiles.get(itemId, commit).forEach { put(it, true) } }

    /** Side by side, on a large screen. */
    var split by mutableStateOf(false)

    // Each file's syntax colours, by line text, once its rows come on screen.
    private val highlights = mutableStateMapOf<Int, Map<String, AnnotatedString>>()

    // Pure functions of the immutable patch, worked out the first time a row asks.
    private val rowCache = HashMap<Long, List<DiffRow>>()
    private val emphasisCache = HashMap<Long, Map<Int, CharSpan>>()
    private val gutterCache = HashMap<Int, Dp>()

    val fileCount: Int get() = parsed.files.size

    val viewedCount: Int get() = parsed.files.count { viewedPaths[it.displayPath] == true }

    private fun sizeOf(index: Int) = parsed.files[index].hunks.sumOf { it.lines.size }

    /** Open unless the user folded it, it is long, or they marked it viewed. */
    fun isOpen(index: Int): Boolean = opened[index] ?: (!isViewed(index) && sizeOf(index) <= FOLD_LINES)

    fun toggleOpen(index: Int) {
        opened[index] = !isOpen(index)
    }

    fun open(index: Int) {
        opened[index] = true
    }

    fun setAllOpen(open: Boolean) {
        parsed.files.indices.forEach { opened[it] = open }
    }

    val anyOpen: Boolean get() = parsed.files.indices.any { isOpen(it) }

    fun isViewed(index: Int): Boolean = viewedPaths[parsed.files[index].displayPath] == true

    /** Marks the file viewed, which folds it, or takes that back, which opens it again. */
    fun setViewed(
        index: Int,
        viewed: Boolean,
    ) {
        val path = parsed.files[index].displayPath
        if (viewed) viewedPaths[path] = true else viewedPaths.remove(path)
        opened[index] = !viewed
        GitViewedFiles.put(itemId, commit, viewedPaths.keys.toSet())
    }

    /** The first file after [index] not yet viewed, wrapping around; null when all are. */
    fun nextUnviewed(index: Int): Int? {
        val n = parsed.files.size
        for (step in 1..n) {
            val i = (index + step) % n
            if (!isViewed(i)) return i
        }
        return null
    }

    internal fun rows(
        index: Int,
        split: Boolean,
    ): List<DiffRow> =
        rowCache.getOrPut(index.toLong() * 2 + if (split) 1 else 0) {
            val file = parsed.files[index]
            val out = ArrayList<DiffRow>()
            if (file.isBinary) {
                out.add(DiffRow(-1, BINARY))
            } else {
                file.hunks.forEachIndexed { h, hunk ->
                    out.add(DiffRow(h, HUNK_HEADER))
                    if (split) {
                        splitRows(hunk.lines).forEachIndexed { r, _ -> out.add(DiffRow(h, r)) }
                    } else {
                        hunk.lines.indices.forEach { out.add(DiffRow(h, it)) }
                    }
                }
            }
            out
        }

    internal fun splitPair(
        file: Int,
        hunk: Int,
        row: Int,
    ): Pair<Int?, Int?> = splitPairs(file, hunk)[row]

    private val splitCache = HashMap<Long, List<Pair<Int?, Int?>>>()

    private fun splitPairs(
        file: Int,
        hunk: Int,
    ) = splitCache.getOrPut(file.toLong() shl 32 or hunk.toLong()) { splitRows(parsed.files[file].hunks[hunk].lines) }

    internal fun emphasis(
        file: Int,
        hunk: Int,
    ): Map<Int, CharSpan> = emphasisCache.getOrPut(file.toLong() shl 32 or hunk.toLong()) { IntralineDiff.emphasis(parsed.files[file].hunks[hunk].lines) }

    internal fun gutter(file: Int) = gutterCache.getOrPut(file) { gutterWidthFor(parsed.files[file]) }

    internal fun highlightsOf(file: Int): Map<String, AnnotatedString> = highlights[file] ?: emptyMap()

    /** Tokenises [file]'s lines off the main thread, once, unless it is too long to be worth it. */
    internal suspend fun highlight(
        file: Int,
        darkMode: Boolean,
    ) {
        if (highlights.containsKey(file) || sizeOf(file) > FILE_HIGHLIGHT_LIMIT) return
        val diffFile = parsed.files[file]
        val language = CodeHighlighter.languageForFile(diffFile.displayPath) ?: return
        highlights[file] = withContext(Dispatchers.Default) { highlightLines(diffFile, language, darkMode) }
    }

    /**
     * Where [file]'s header sits in a list that lays out [gitDiffBrowserItems] ([split] as it
     * draws) after [before] items of its own, for [LazyListState.scrollToItem].
     */
    fun indexOf(
        file: Int,
        before: Int,
        split: Boolean,
    ): Int {
        var index = before
        for (i in 0 until file) index += 1 + if (isOpen(i)) rows(i, split).size else 0
        return index
    }

    /** The file whose header or rows sit at [itemIndex] of the list [indexOf] counts in. */
    fun fileAt(
        itemIndex: Int,
        split: Boolean,
    ): Int {
        var start = 0
        for (i in parsed.files.indices) {
            start += 1 + if (isOpen(i)) rows(i, split).size else 0
            if (itemIndex < start) return i
        }
        return parsed.files.lastIndex
    }
}

private const val HUNK_HEADER = -1
private const val BINARY = -2

/** A row of an open file: [hunk]'s header ([line] [HUNK_HEADER]), one of its lines (or side-by-side rows), or the binary notice. */
internal class DiffRow(
    val hunk: Int,
    val line: Int,
)

@Composable
fun rememberGitDiffBrowserState(
    parsed: ParsedPatch,
    itemId: String,
    commit: String?,
): GitDiffBrowserState = remember(parsed, itemId, commit) { GitDiffBrowserState(parsed, itemId, commit) }

/**
 * [state]'s files as lazy items: each file's header sticks to the top while its rows scroll by,
 * and an open file's every line is an item of its own. [wide]: there is room for the side-by-side view.
 * [onViewed] runs after the user marks a file viewed, to move on to the next one.
 */
fun LazyListScope.gitDiffBrowserItems(
    state: GitDiffBrowserState,
    wide: Boolean,
    onLineClick: ((GitDiffFile, GitDiffLine) -> Unit)? = null,
    lineAnnotations: (@Composable (GitDiffFile, GitDiffLine) -> Unit)? = null,
    hasAnnotations: (GitDiffFile, GitDiffLine) -> Boolean = { _, _ -> false },
    onViewed: (Int) -> Unit = {},
) {
    val split = state.split && wide
    state.parsed.files.forEachIndexed { index, file ->
        // Lazy keys must be Bundle-storable on Android: strings, not data classes.
        stickyHeader(key = "file-$index") {
            DiffBrowserFileHeader(state, index, file, onViewed)
        }
        if (state.isOpen(index)) {
            val rows = state.rows(index, split)
            items(rows.size, key = { "file-$index-${if (split) "s" else "u"}-$it" }, contentType = { if (rows[it].line < 0) 1 else 2 }) { r ->
                DiffBrowserRow(state, index, file, rows[r], split, onLineClick, lineAnnotations, hasAnnotations)
            }
        }
    }
}

@Composable
private fun DiffBrowserFileHeader(
    state: GitDiffBrowserState,
    index: Int,
    file: GitDiffFile,
    onViewed: (Int) -> Unit,
) {
    val open = state.isOpen(index)
    val viewed = state.isViewed(index)
    // A sticky header stays composed while its file's rows are on screen: the file is tokenised then.
    val darkMode = !MaterialTheme.colorScheme.isLight
    if (open) LaunchedEffect(index, darkMode) { state.highlight(index, darkMode) }
    // A click focuses the header, and the list keeps a focused item composed: folded or scrolled
    // past, it went on being the header that sticks, over another file's rows. Let go of it.
    val focus = LocalFocusManager.current

    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clickable {
                        focus.clearFocus()
                        state.toggleOpen(index)
                    }.background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f))
                    .padding(start = 10.dp, end = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                symbol = if (open) MaterialSymbols.KeyboardArrowDown else MaterialSymbols.ChevronRight,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val (symbol, tint) = changeBadge(file.change)
            Icon(symbol = symbol, contentDescription = null, modifier = Modifier.size(16.dp), tint = tint)
            // The file's name always shows; a long folder path gives way first.
            val dir = file.displayPath.substringBeforeLast('/', "")
            Row(Modifier.weight(1f)) {
                if (dir.isNotEmpty()) {
                    Text(
                        text = "$dir/",
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                Text(
                    text = file.displayPath.substringAfterLast('/'),
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    color = if (viewed) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                )
            }
            if (file.additions > 0) Text("+${file.additions}", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = AddColor)
            if (file.deletions > 0) Text("-${file.deletions}", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = DeleteColor)
            ViewedToggle(viewed) {
                focus.clearFocus()
                state.setViewed(index, !viewed)
                if (!viewed) onViewed(index)
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
    }
}

/** "Viewed", ticked once the user has gone through the file. */
@Composable
internal fun ViewedToggle(
    viewed: Boolean,
    onToggle: () -> Unit,
) {
    Row(
        modifier = Modifier.clickable(onClick = onToggle).padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            symbol = if (viewed) MaterialSymbols.CheckCircle else MaterialSymbols.RadioButtonUnchecked,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = if (viewed) AddColor else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(stringRes(Res.string.git_diff_viewed), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DiffBrowserRow(
    state: GitDiffBrowserState,
    index: Int,
    file: GitDiffFile,
    row: DiffRow,
    split: Boolean,
    onLineClick: ((GitDiffFile, GitDiffLine) -> Unit)?,
    lineAnnotations: (@Composable (GitDiffFile, GitDiffLine) -> Unit)?,
    hasAnnotations: (GitDiffFile, GitDiffLine) -> Boolean,
) {
    when (row.line) {
        BINARY -> {
            Text(
                text = stringRes(Res.string.git_diff_binary),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(12.dp),
            )
        }

        HUNK_HEADER -> {
            HunkHeaderRow(file.hunks[row.hunk].header)
        }

        else -> {
            val hunk = file.hunks[row.hunk]
            val emphasis = state.emphasis(index, row.hunk)
            val highlights = state.highlightsOf(index)
            val gutter = state.gutter(index)
            if (split) {
                val (leftIndex, rightIndex) = state.splitPair(index, row.hunk, row.line)
                val left = leftIndex?.let { hunk.lines[it] }
                val right = rightIndex?.let { hunk.lines[it] }
                Column(Modifier.fillMaxWidth()) {
                    // As tall as the side that wraps more, so both sides' colours fill the row.
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                        SplitCell(file, left, true, leftIndex?.let { emphasis[it] }, gutter, highlights, onLineClick, Modifier.weight(1f))
                        SplitCell(file, right, false, rightIndex?.let { emphasis[it] }, gutter, highlights, onLineClick, Modifier.weight(1f))
                    }
                    if (lineAnnotations != null) {
                        left?.takeIf { hasAnnotations(file, it) }?.let { lineAnnotations(file, it) }
                        right?.takeIf { it !== left && hasAnnotations(file, it) }?.let { lineAnnotations(file, it) }
                    }
                }
            } else {
                val line = hunk.lines[row.line]
                Column(Modifier.fillMaxWidth()) {
                    // A full screen has the width to wrap long lines rather than scroll each one sideways.
                    DiffLineRow(
                        line,
                        gutter,
                        highlights[line.content],
                        emphasis[row.line],
                        onClick = onLineClick?.let { { it(file, line) } },
                        wrap = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (lineAnnotations != null && hasAnnotations(file, line)) lineAnnotations(file, line)
                }
            }
        }
    }
}

/** The list of [state]'s files, to jump to one: each with its change, its size and whether it was viewed. */
@Composable
fun GitDiffFileRow(
    state: GitDiffBrowserState,
    index: Int,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val file = state.parsed.files[index]
    val viewed = state.isViewed(index)
    val name = file.displayPath.substringAfterLast('/')
    val dir = file.displayPath.substringBeforeLast('/', "")
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f) else MaterialTheme.colorScheme.surface)
                .clickable(onClick = onClick)
                .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val (symbol, tint) = changeBadge(file.change)
        Icon(symbol = symbol, contentDescription = null, modifier = Modifier.size(14.dp), tint = tint)
        Column(Modifier.weight(1f)) {
            Text(
                text = name,
                style = MaterialTheme.typography.labelMedium,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (viewed) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            )
            if (dir.isNotEmpty()) {
                Text(
                    text = dir,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (file.additions > 0) Text("+${file.additions}", style = MaterialTheme.typography.labelSmall, color = AddColor)
        if (file.deletions > 0) Text("-${file.deletions}", style = MaterialTheme.typography.labelSmall, color = DeleteColor)
        IconButton(onClick = { state.setViewed(index, !viewed) }, modifier = Modifier.size(24.dp)) {
            Icon(
                symbol = if (viewed) MaterialSymbols.CheckCircle else MaterialSymbols.RadioButtonUnchecked,
                contentDescription = stringRes(Res.string.git_diff_viewed),
                modifier = Modifier.size(16.dp),
                tint = if (viewed) AddColor else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
