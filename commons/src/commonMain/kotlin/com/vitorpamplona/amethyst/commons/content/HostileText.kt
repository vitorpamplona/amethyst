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
package com.vitorpamplona.amethyst.commons.content

/**
 * What the lightweight-markup parsers get instead of a stranger's text when that text is shaped to
 * cost them more than its length: the guards every format shares, applied before parsing.
 */
object HostileText {
    /** The longest text parsed. No article is this long, and a text that is costs every reader who scrolls past it. */
    const val MAX_LENGTH = 300_000

    /** What ends a cut text: an ellipsis, on its own line. */
    private const val CUT_MARK = "\n\n…"

    /** [text] cut to [max] characters, at a line break when there is one in its second half, and marked as cut. */
    fun bounded(
        text: String,
        max: Int = MAX_LENGTH,
    ): String {
        if (text.length <= max) return text
        val room = max - CUT_MARK.length
        val lineEnd = text.lastIndexOf('\n', room - 1)
        var end = if (lineEnd >= room / 2) lineEnd else room
        // Never between the two halves of a surrogate pair.
        if (end > 0 && text[end - 1].isHighSurrogate()) end--
        return text.substring(0, end) + CUT_MARK
    }

    /**
     * The parsers keep state per container on every line, and opening one costs more the deeper it
     * is: 20,000 nested `>` ran the Markdown parser out of memory, and so did 8,000 `> - ` (quotes
     * and list items alternating) in 32 KB; 8,000 `- ` took Djot's a second. No reader follows
     * containers [Document.MAX_DEPTH] deep: a line's container markers past that, of any kind,
     * separated by spaces or tabs, are dropped before parsing, and its text is kept.
     *
     * The markers are a quote's `>` and a list item's `-`, `*`, `+`, `1.` or `1)`; with [djot],
     * also Djot's definition `:`, lettered and roman `a.`, `B)`, `iv.`, and parenthesized `(1)`.
     */
    fun capContainerDepth(
        src: String,
        djot: Boolean = false,
    ): String {
        var out: StringBuilder? = null
        var copied = 0
        var lineStart = 0
        while (lineStart <= src.length) {
            // A lone `\r` ends a line too, for the parsers that read it so.
            var lineEnd = lineStart
            while (lineEnd < src.length && src[lineEnd] != '\n' && src[lineEnd] != '\r') lineEnd++
            var i = lineStart
            var markers = 0
            var cut = -1
            while (true) {
                while (i < lineEnd && (src[i] == ' ' || src[i] == '\t')) i++
                val next = if (i < lineEnd) containerMarkerEnd(src, i, lineEnd, djot) else -1
                if (next < 0) break
                markers++
                if (markers == Document.MAX_DEPTH) cut = next
                i = next
            }
            if (markers > Document.MAX_DEPTH) {
                val sb = out ?: StringBuilder(src.length).also { out = it }
                // The markers up to the cap, then the rest of the line after its last marker.
                sb.append(src, copied, cut).append(' ').append(src, i, lineEnd)
                copied = lineEnd
            }
            lineStart = lineEnd + 1
        }
        val sb = out ?: return src
        sb.append(src, copied, src.length)
        return sb.toString()
    }

    /**
     * The index just past the container marker at [at], or -1 when there is none. A quote's `>`
     * needs nothing after it; a list marker must be followed by a space, a tab or the line's end.
     */
    private fun containerMarkerEnd(
        src: String,
        at: Int,
        lineEnd: Int,
        djot: Boolean,
    ): Int {
        val c = src[at]
        if (c == '>') return at + 1
        val end =
            when {
                c == '-' || c == '*' || c == '+' -> at + 1
                djot && c == ':' -> at + 1
                djot && c == '(' -> {
                    val close = enumeratorEnd(src, at + 1, lineEnd, djot)
                    if (close < 0 || close >= lineEnd || src[close] != ')') return -1
                    close + 1
                }
                else -> {
                    val close = enumeratorEnd(src, at, lineEnd, djot)
                    if (close < 0 || close >= lineEnd || (src[close] != '.' && src[close] != ')')) return -1
                    close + 1
                }
            }
        return if (end == lineEnd || src[end] == ' ' || src[end] == '\t') end else -1
    }

    /** The end of an item number at [at]: up to nine digits, or with [djot] up to nine ASCII letters. */
    private fun enumeratorEnd(
        src: String,
        at: Int,
        lineEnd: Int,
        djot: Boolean,
    ): Int {
        var j = at
        while (j < lineEnd && j - at < 10 && (src[j] in '0'..'9' || (djot && (src[j] in 'a'..'z' || src[j] in 'A'..'Z')))) j++
        return if (j == at || j - at > 9) -1 else j
    }
}
