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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.claudecode

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import com.halilibo.richtext.ui.RichTextStyle

/**
 * A reply still being written, as markdown. Re-parsing the whole reply on every delta would
 * re-lay out every paragraph each time, so it renders in parts (see [streamingParts]): settled
 * chunks that never change once cut, and the open block being written, the only part each delta
 * re-parses. That one is not cached: its text is never shown again.
 */
@Composable
internal fun StreamingMarkdown(
    text: String,
    onLink: (String) -> Unit,
    modifier: Modifier = Modifier,
    style: RichTextStyle,
    textStyle: TextStyle,
) {
    val parts = remember(text) { streamingParts(text) }
    // The gap the renderer leaves between two blocks of one document.
    val gap = with(LocalDensity.current) { style.paragraphSpacing?.toDp() }
    Column(modifier, verticalArrangement = gap?.let { Arrangement.spacedBy(it) } ?: Arrangement.Top) {
        parts.forEachIndexed { i, start ->
            val open = i == parts.lastIndex
            val end = if (open) text.length else parts[i + 1]
            // Keyed by where it starts: a part keeps its place, and its parse, as new ones follow.
            key(start) {
                val part = remember(text, start, end) { if (open) text.substring(start) else text.substring(start, end).trimEnd() }
                ChatMarkdown(part, onLink, Modifier.fillMaxWidth(), style = style, textStyle = textStyle, codeBlocks = true, cached = !open)
            }
        }
    }
}

/** Settled text gathers into chunks about this long: each new block re-parses one chunk, not the reply. */
private const val CHUNK_CHARS = 1500

/**
 * Where each part of a streaming [text] starts; the first is 0. The last part is the open block
 * still being written. The ones before it are settled: markdown that follows can no longer change
 * how they read. A settled part is closed once it reaches [CHUNK_CHARS], and from then on its
 * text never changes, since the cut depends only on the text before it.
 */
internal fun streamingParts(text: String): List<Int> {
    val parts = ArrayList<Int>()
    parts.add(0)
    var last = 0
    forEachBlockStart(text) { start ->
        if (start - parts.last() >= CHUNK_CHARS) parts.add(start)
        last = start
    }
    if (last > parts.last()) parts.add(last)
    return parts
}

/** Where the last top-level block of [text] starts, or 0 when there is only one. */
internal fun splitSettled(text: String): Int {
    var last = 0
    forEachBlockStart(text) { last = it }
    return last
}

/**
 * Calls [onStart] with the offset of every top-level block after the first: an unindented line
 * after a blank one, outside a fenced code block. An indented line may continue a list item (or
 * be code), so it never starts one. Scans by index: it runs on every delta.
 */
private inline fun forEachBlockStart(
    text: String,
    onStart: (Int) -> Unit,
) {
    var fenceChar = ' '
    var fenceLength = 0
    var previousBlank = false
    var start = 0
    while (start < text.length) {
        val end = text.indexOf('\n', start).let { if (it < 0) text.length else it }
        var first = start
        while (first < end && text[first] == ' ') first++
        val indent = first - start
        val blank = isBlank(text, first, end)
        val marker = if (indent <= 3) fenceLength(text, first, end) else 0
        if (fenceLength > 0) {
            // Closes on the same character, at least as long, and nothing after it.
            if (marker >= fenceLength && text[first] == fenceChar && isBlank(text, first + marker, end)) fenceLength = 0
            previousBlank = false
        } else {
            if (!blank && previousBlank && indent == 0 && text[start] != '\t') onStart(start)
            if (marker > 0) {
                fenceChar = text[first]
                fenceLength = marker
            }
            previousBlank = blank
        }
        start = end + 1
    }
}

/** The length of the ``` or ~~~ run that opens or closes a fenced code block at [from], or 0. */
private fun fenceLength(
    text: String,
    from: Int,
    end: Int,
): Int {
    if (from >= end) return 0
    val c = text[from]
    if (c != '`' && c != '~') return 0
    var i = from
    while (i < end && text[i] == c) i++
    val n = i - from
    if (n < 3) return 0
    // A backtick fence's info string cannot hold a backtick: "```a```" is inline code, not a fence.
    if (c == '`' && text.indexOf('`', i).let { it in i until end }) return 0
    return n
}

private fun isBlank(
    text: String,
    from: Int,
    end: Int,
): Boolean {
    for (i in from until end) if (!text[i].isWhitespace()) return false
    return true
}
