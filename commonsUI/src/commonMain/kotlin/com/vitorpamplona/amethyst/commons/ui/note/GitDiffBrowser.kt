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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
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
    private val files = parsed.files
    private val n = files.size

    // Per file, so a fold, a tick or a file's colours arriving redraws that file and not every row.
    private val opened = Array(n) { mutableStateOf<Boolean?>(null) }
    private val viewed =
        GitViewedFiles.get(itemId, commit).let { saved -> Array(n) { mutableStateOf(files[it].displayPath in saved) } }
    private val highlights = Array(n) { mutableStateOf<Highlights?>(null) }

    /** Side by side, on a large screen. */
    var split by mutableStateOf(false)

    // Pure functions of the immutable patch, worked out once, the first time a row or the layout asks.
    private val sizes = IntArray(n) { i -> files[i].hunks.sumOf { it.lines.size } }
    private val unifiedStarts = arrayOfNulls<IntArray>(n)
    private val splitStarts = arrayOfNulls<IntArray>(n)
    private val splitCache = HashMap<Long, IntArray>()
    private val emphasisCache = HashMap<Long, Map<Int, CharSpan>>()
    private val gutterCache = HashMap<Int, Dp>()

    // Where each file's header sits in the list ([n] + 1 entries, the last the list's size), for
    // unified and split: recomputed only when a file folds or opens.
    private val unifiedLayout = derivedStateOf { layout(false) }
    private val splitLayout = derivedStateOf { layout(true) }

    private fun layout(split: Boolean): IntArray {
        val out = IntArray(n + 1)
        for (i in 0 until n) out[i + 1] = out[i] + 1 + if (isOpen(i)) rowCount(i, split) else 0
        return out
    }

    private fun starts(split: Boolean) = (if (split) splitLayout else unifiedLayout).value

    val fileCount: Int get() = n

    private val viewedTotal = derivedStateOf { viewed.count { it.value } }

    val viewedCount: Int get() = viewedTotal.value

    /** Open unless the user folded it, it is long, or they marked it viewed. */
    fun isOpen(index: Int): Boolean = opened[index].value ?: (!viewed[index].value && sizes[index] <= FOLD_LINES)

    fun toggleOpen(index: Int) {
        opened[index].value = !isOpen(index)
    }

    fun open(index: Int) {
        opened[index].value = true
    }

    fun setAllOpen(open: Boolean) {
        opened.forEach { it.value = open }
    }

    private val anyOpenState = derivedStateOf { (0 until n).any { isOpen(it) } }

    val anyOpen: Boolean get() = anyOpenState.value

    fun isViewed(index: Int): Boolean = viewed[index].value

    /** Marks the file viewed, which folds it, or takes that back, which opens it again. */
    fun setViewed(
        index: Int,
        viewed: Boolean,
    ) {
        this.viewed[index].value = viewed
        opened[index].value = !viewed
        GitViewedFiles.put(itemId, commit, files.indices.filter { this.viewed[it].value }.mapTo(HashSet()) { files[it].displayPath })
    }

    /** The first file after [index] not yet viewed, wrapping around; null when all are. */
    fun nextUnviewed(index: Int): Int? {
        for (step in 1..n) {
            val i = (index + step) % n
            if (!isViewed(i)) return i
        }
        return null
    }

    /** Where each hunk's header sits among [file]'s rows; the last entry is how many rows it has. */
    private fun hunkStarts(
        file: Int,
        split: Boolean,
    ): IntArray {
        val cache = if (split) splitStarts else unifiedStarts
        cache[file]?.let { return it }
        val hunks = files[file].hunks
        val out = IntArray(hunks.size + 1)
        hunks.forEachIndexed { h, hunk -> out[h + 1] = out[h] + 1 + if (split) splitPairs(file, h).size / 2 else hunk.lines.size }
        cache[file] = out
        return out
    }

    internal fun rowCount(
        file: Int,
        split: Boolean,
    ): Int = if (files[file].isBinary) 1 else hunkStarts(file, split).last()

    /**
     * Row [row] of [file], packed: the hunk in the high half, in the low half the line (or
     * side-by-side row) within it, [HUNK_HEADER] for its header, or [BINARY] for a binary file.
     */
    internal fun rowAt(
        file: Int,
        split: Boolean,
        row: Int,
    ): Long {
        if (files[file].isBinary) return pack(0, BINARY)
        val starts = hunkStarts(file, split)
        // The last hunk starting at or before [row].
        var lo = 0
        var hi = starts.size - 2
        while (lo < hi) {
            val mid = (lo + hi + 1) ushr 1
            if (starts[mid] <= row) lo = mid else hi = mid - 1
        }
        val offset = row - starts[lo]
        return pack(lo, if (offset == 0) HUNK_HEADER else offset - 1)
    }

    /** The side-by-side rows of a hunk, two entries each: the old line's index and the new one's, -1 for a blank side. */
    internal fun splitPairs(
        file: Int,
        hunk: Int,
    ): IntArray = splitCache.getOrPut(file.toLong() shl 32 or hunk.toLong()) { splitRowIndices(files[file].hunks[hunk].lines) }

    internal fun emphasis(
        file: Int,
        hunk: Int,
    ): Map<Int, CharSpan> = emphasisCache.getOrPut(file.toLong() shl 32 or hunk.toLong()) { IntralineDiff.emphasis(files[file].hunks[hunk].lines) }

    internal fun gutter(file: Int) = gutterCache.getOrPut(file) { gutterWidthFor(files[file]) }

    internal fun highlightsOf(
        file: Int,
        darkMode: Boolean,
    ): Map<String, AnnotatedString> = highlights[file].value?.takeIf { it.darkMode == darkMode }?.lines ?: emptyMap()

    // The files holding colours, oldest first: a long read through thousands of files keeps only the recent ones.
    private val highlighted = ArrayDeque<Int>()
    private val highlighting = HashSet<Int>()

    /** Tokenises [file]'s lines off the main thread, once per theme, unless it is too long to be worth it. */
    internal suspend fun highlight(
        file: Int,
        darkMode: Boolean,
    ) {
        if (highlights[file].value?.darkMode == darkMode || file in highlighting || sizes[file] > FILE_HIGHLIGHT_LIMIT) return
        val diffFile = files[file]
        val language = CodeHighlighter.languageForFile(diffFile.displayPath) ?: return
        highlighting.add(file)
        try {
            val lines = withContext(Dispatchers.Default) { highlightLines(diffFile, language, darkMode) }
            highlights[file].value = Highlights(darkMode, lines)
            highlighted.remove(file)
            highlighted.addLast(file)
            while (highlighted.size > MAX_HIGHLIGHTED_FILES) highlights[highlighted.removeFirst()].value = null
        } finally {
            highlighting.remove(file)
        }
    }

    /**
     * Where [file]'s header sits in a list that lays out [gitDiffBrowserItems] ([split] as it
     * draws) after [before] items of its own, for [LazyListState.scrollToItem].
     */
    fun indexOf(
        file: Int,
        before: Int,
        split: Boolean,
    ): Int = before + starts(split)[file]

    /** The file whose header or rows sit at [itemIndex] of the list [indexOf] counts in. */
    fun fileAt(
        itemIndex: Int,
        split: Boolean,
    ): Int {
        if (n == 0) return -1
        val starts = starts(split)
        var lo = 0
        var hi = n - 1
        while (lo < hi) {
            val mid = (lo + hi + 1) ushr 1
            if (starts[mid] <= itemIndex) lo = mid else hi = mid - 1
        }
        return lo
    }
}

/** A file's syntax colours by line text, and the theme they were made for. */
private class Highlights(
    val darkMode: Boolean,
    val lines: Map<String, AnnotatedString>,
)

// Files whose colours stay in memory at once; one scrolled back to is tokenised again.
private const val MAX_HIGHLIGHTED_FILES = 200

private const val HUNK_HEADER = -1
private const val BINARY = -2

private fun pack(
    hunk: Int,
    line: Int,
): Long = (hunk.toLong() shl 32) or (line.toLong() and 0xFFFFFFFFL)

private fun hunkOf(row: Long): Int = (row shr 32).toInt()

private fun lineOf(row: Long): Int = row.toInt()

/** [splitRows] flattened into pairs of indices, -1 for a blank side, without a boxed index per line. */
private fun splitRowIndices(lines: List<GitDiffLine>): IntArray {
    val rows = splitRows(lines)
    val out = IntArray(rows.size * 2)
    rows.forEachIndexed { r, (old, new) ->
        out[2 * r] = old ?: -1
        out[2 * r + 1] = new ?: -1
    }
    return out
}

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
            items(
                state.rowCount(index, split),
                key = { "file-$index-${if (split) "s" else "u"}-$it" },
                contentType = { if (lineOf(state.rowAt(index, split, it)) < 0) 1 else 2 },
            ) { r ->
                val row = state.rowAt(index, split, r)
                DiffBrowserRow(state, index, file, hunkOf(row), lineOf(row), split, onLineClick, lineAnnotations, hasAnnotations)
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
    hunkIndex: Int,
    lineIndex: Int,
    split: Boolean,
    onLineClick: ((GitDiffFile, GitDiffLine) -> Unit)?,
    lineAnnotations: (@Composable (GitDiffFile, GitDiffLine) -> Unit)?,
    hasAnnotations: (GitDiffFile, GitDiffLine) -> Boolean,
) {
    when (lineIndex) {
        BINARY -> {
            Text(
                text = stringRes(Res.string.git_diff_binary),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(12.dp),
            )
        }

        HUNK_HEADER -> {
            HunkHeaderRow(file.hunks[hunkIndex].header)
        }

        else -> {
            val hunk = file.hunks[hunkIndex]
            val emphasis = state.emphasis(index, hunkIndex)
            val highlights = state.highlightsOf(index, !MaterialTheme.colorScheme.isLight)
            val gutter = state.gutter(index)
            if (split) {
                val pairs = state.splitPairs(index, hunkIndex)
                val leftIndex = pairs[2 * lineIndex].takeIf { it >= 0 }
                val rightIndex = pairs[2 * lineIndex + 1].takeIf { it >= 0 }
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
                val line = hunk.lines[lineIndex]
                Column(Modifier.fillMaxWidth()) {
                    // A full screen has the width to wrap long lines rather than scroll each one sideways.
                    DiffLineRow(
                        line,
                        gutter,
                        highlights[line.content],
                        emphasis[lineIndex],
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
