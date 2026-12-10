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

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import com.vitorpamplona.amethyst.commons.richtext.MarkdownChunks
import com.vitorpamplona.amethyst.commons.ui.markdown.CodeColors
import com.vitorpamplona.amethyst.commons.ui.markdown.highlightCode

/** The language a file's lines are highlighted as, from its name; null when no highlighter knows it. */
internal fun languageOfPath(path: String): String? {
    val name = path.substringAfterLast('/').substringAfterLast('\\').lowercase()
    val language =
        when {
            name == "dockerfile" || name.startsWith("dockerfile.") -> "dockerfile"
            name == "makefile" || name == "gnumakefile" -> "makefile"
            else -> name.substringAfterLast('.', "").ifEmpty { return null }
        }
    return language.takeIf { MarkdownChunks.isHighlightable(it, "") }
}

/** A Read result's line number: `12\t` today, `    12→` in older Claude Code builds. */
private val GUTTER = Regex("^ *\\d+(\t|→)")

/**
 * [text], a tool's output, colored as [language]. With [numbered], lines that start with a line
 * number (how Claude Code's Read returns a file) keep the number in [gutterColor] and only the
 * code after it is highlighted, as one piece so comments and strings that span lines still read
 * right. Lines without a number (a note the tool appended) stay plain.
 */
internal fun highlightToolOutput(
    text: String,
    language: String,
    colors: CodeColors,
    gutterColor: Color,
    numbered: Boolean,
): AnnotatedString {
    if (!numbered) return highlightCode(text, language, colors)

    // Each numbered line: where its code starts in [text], where it starts in the joined code, and its length.
    val origins = ArrayList<Int>()
    val joinedStarts = ArrayList<Int>()
    val lengths = ArrayList<Int>()
    val gutters = ArrayList<IntRange>()
    val code = StringBuilder()
    var lineStart = 0
    while (lineStart <= text.length) {
        val newline = text.indexOf('\n', lineStart)
        val lineEnd = if (newline < 0) text.length else newline
        GUTTER.find(text.subSequence(lineStart, lineEnd))?.let { match ->
            val codeStart = lineStart + match.range.last + 1
            gutters.add(lineStart until codeStart)
            if (code.isNotEmpty()) code.append('\n')
            origins.add(codeStart)
            joinedStarts.add(code.length)
            lengths.add(lineEnd - codeStart)
            code.append(text, codeStart, lineEnd)
        }
        if (newline < 0) break
        lineStart = newline + 1
    }
    if (gutters.isEmpty()) return highlightCode(text, language, colors)

    val highlighted = highlightCode(code.toString(), language, colors)
    return buildAnnotatedString {
        append(text)
        val gutterStyle = SpanStyle(color = gutterColor)
        gutters.forEach { addStyle(gutterStyle, it.first, it.last + 1) }
        // Spans come in source order; walk the lines alongside them, splitting a span that crosses lines.
        var line = 0
        highlighted.spanStyles.sortedBy { it.start }.forEach { span ->
            while (line < joinedStarts.size && joinedStarts[line] + lengths[line] <= span.start) line++
            var l = line
            while (l < joinedStarts.size && joinedStarts[l] < span.end) {
                val from = maxOf(span.start, joinedStarts[l]) - joinedStarts[l]
                val to = minOf(span.end, joinedStarts[l] + lengths[l]) - joinedStarts[l]
                if (to > from) addStyle(span.item, origins[l] + from, origins[l] + to)
                l++
            }
        }
    }
}

/** The longest text [highlightToolOutput] colors; a tool's result is cut to [RESULT_SHOWN] anyway. */
internal const val HIGHLIGHT_LIMIT = RESULT_SHOWN

/** Everything a highlighted copy depends on: a change to any of it makes a new one. */
internal data class HighlightRequest(
    val text: String,
    val language: String,
    val numbered: Boolean,
    val colors: CodeColors,
    val gutterColor: Color,
)

/**
 * The highlighted copies of the code blocks seen lately, so a tool row scrolled back into view
 * (its composable made again) shows its colors at once instead of plain text for a frame.
 */
internal object ToolHighlights {
    private const val MAX = 64

    private val cache =
        object : LinkedHashMap<HighlightRequest, AnnotatedString>(MAX, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<HighlightRequest, AnnotatedString>) = size > MAX
        }

    fun peek(request: HighlightRequest): AnnotatedString? = synchronized(cache) { cache[request] }

    /** The highlighted copy, made if no one has it. CPU work: call it off the main thread. */
    fun get(request: HighlightRequest): AnnotatedString =
        peek(request) ?: highlightToolOutput(request.text, request.language, request.colors, request.gutterColor, request.numbered).also {
            synchronized(cache) { cache[request] = it }
        }
}
