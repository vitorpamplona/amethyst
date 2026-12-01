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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import com.halilibo.richtext.ui.RichTextStyle

/**
 * A reply still being written, as markdown. Re-parsing the whole reply on every delta would
 * re-lay out every paragraph each time, so it renders in two parts: the [settled][splitSettled]
 * blocks, which only re-parse when a new block starts, and the open block being written.
 */
@Composable
internal fun StreamingMarkdown(
    text: String,
    onLink: (String) -> Unit,
    modifier: Modifier = Modifier,
    style: RichTextStyle,
    textStyle: TextStyle,
) {
    val split = splitSettled(text)
    if (split == 0) {
        ChatMarkdown(text, onLink, modifier, style = style, textStyle = textStyle, codeBlocks = true)
        return
    }
    // The gap the renderer leaves between two blocks of one document.
    val gap = with(LocalDensity.current) { style.paragraphSpacing?.toDp() }
    Column(modifier, verticalArrangement = gap?.let { Arrangement.spacedBy(it) } ?: Arrangement.Top) {
        ChatMarkdown(text.substring(0, split).trimEnd(), onLink, Modifier.fillMaxWidth(), style = style, textStyle = textStyle, codeBlocks = true)
        ChatMarkdown(text.substring(split), onLink, Modifier.fillMaxWidth(), style = style, textStyle = textStyle, codeBlocks = true)
    }
}

/**
 * Where the last top-level block of [text] starts, or 0 when there is only one: everything
 * before it is settled, since markdown that follows it can no longer change how it reads.
 *
 * A block starts at an unindented line after a blank one, outside a fenced code block. An
 * indented line may continue a list item (or be code), so it never starts one.
 */
internal fun splitSettled(text: String): Int {
    var split = 0
    var fence: String? = null
    var previousBlank = false
    var start = 0
    while (start < text.length) {
        val end = text.indexOf('\n', start).let { if (it < 0) text.length else it }
        val line = text.substring(start, end)
        val trimmed = line.trimStart(' ')
        val indent = line.length - trimmed.length
        val marker = if (indent <= 3) fenceMarker(trimmed) else null
        if (fence != null) {
            if (marker != null && marker[0] == fence[0] && marker.length >= fence.length && trimmed.substring(marker.length).isBlank()) fence = null
            previousBlank = false
        } else {
            val blank = line.isBlank()
            if (!blank && previousBlank && indent == 0 && line[0] != '\t') split = start
            if (marker != null) fence = marker
            previousBlank = blank
        }
        start = end + 1
    }
    return split
}

/** The ``` or ~~~ run that opens or closes a fenced code block, if [line] starts with one. */
private fun fenceMarker(line: String): String? {
    if (line.isEmpty()) return null
    val c = line[0]
    if (c != '`' && c != '~') return null
    var n = 0
    while (n < line.length && line[n] == c) n++
    return if (n >= 3) line.substring(0, n) else null
}
