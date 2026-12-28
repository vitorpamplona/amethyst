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
package com.vitorpamplona.amethyst.cli

/**
 * Lays Markdown out for a terminal [width] characters wide: headings, lists, quotes, code and links,
 * with paragraphs wrapped. Just what a NIP uses; anything else, tables and HTML included, is shown as
 * it was written. Code and tables are never wrapped, so they can be copied.
 */
internal class TerminalMarkdown(
    private val ansi: Ansi,
    width: Int = DEFAULT_WIDTH,
) {
    private val width = width.coerceIn(MIN_WIDTH, MAX_WIDTH)
    private val out = StringBuilder()

    /** Text of one paragraph or list item, joined until something ends it. */
    private val pending = StringBuilder()
    private var firstIndent = ""
    private var nextIndent = ""

    fun render(markdown: String): String {
        val lines = markdown.replace("\r\n", "\n").lines()
        var fence: String? = null
        var i = 0
        while (i < lines.size) {
            val line = lines[i++]
            val opened = fence
            if (opened != null) {
                if (line.trim().startsWith(opened)) fence = null else raw(CODE_INDENT + ansi.dim(printable(line)))
                continue
            }
            val fenceHere = FENCE.find(line)
            val item = ITEM.matchEntire(line)
            when {
                fenceHere != null -> {
                    flush()
                    fence = fenceHere.groupValues[1]
                }

                line.isBlank() -> {
                    flush()
                    if (out.isNotEmpty() && !out.endsWith("\n\n")) out.append('\n')
                }

                // `Title` over `=====` or `-----`: how the NIPs write their number and name.
                pending.isEmpty() && i < lines.size && UNDERLINE.matches(lines[i]) && !line.startsWith("#") -> {
                    raw(ansi.bold(ansi.green(inline(line.trim()))))
                    i++
                }

                HEADING.matches(line) -> {
                    flush()
                    raw(
                        ansi.bold(
                            inline(
                                line
                                    .trimStart('#')
                                    .trim()
                                    .trimEnd('#')
                                    .trim(),
                            ),
                        ),
                    )
                }

                line.startsWith("|") -> {
                    flush()
                    raw(printable(line))
                }

                line.startsWith("    ") && pending.isEmpty() -> {
                    raw(CODE_INDENT + ansi.dim(printable(line.drop(4))))
                }

                item != null -> {
                    flush()
                    val (indent, marker, text) = item.destructured
                    val sign = if (marker.first().isDigit()) marker else "•"
                    firstIndent = "$indent$sign "
                    nextIndent = " ".repeat(firstIndent.length)
                    pending.append(text)
                }

                line.startsWith(">") -> {
                    if (firstIndent != QUOTE) flush()
                    firstIndent = QUOTE
                    nextIndent = QUOTE
                    join(line.removePrefix(">").trim())
                }

                else -> {
                    join(line.trim())
                    // Two spaces at the end of a line break it.
                    if (line.endsWith("  ")) flush()
                }
            }
        }
        flush()
        return out.toString().trimEnd()
    }

    private fun join(text: String) {
        if (pending.isNotEmpty()) pending.append(' ')
        pending.append(text)
    }

    private fun raw(line: String) {
        out.append(line).append('\n')
    }

    private fun flush() {
        if (pending.isNotEmpty()) wrap(inline(pending.toString()))
        pending.clear()
        firstIndent = ""
        nextIndent = ""
    }

    private fun wrap(text: String) {
        var line = StringBuilder(firstIndent)
        var room = width - firstIndent.length
        var first = true
        for (word in text.split(' ')) {
            if (word.isEmpty()) continue
            val length = ESCAPES.replace(word, "").length
            if (!first && length + 1 > room) {
                raw(line.toString())
                line = StringBuilder(nextIndent)
                room = width - nextIndent.length
                first = true
            }
            if (!first) {
                line.append(' ')
                room--
            }
            line.append(word)
            room -= length
            first = false
        }
        raw(line.toString())
    }

    /** Code spans, bold and links. Each word carries its own colour, so a wrap never leaves one open. */
    private fun inline(text: String): String {
        val result = StringBuilder()
        var from = 0
        for (match in SPAN.findAll(printable(text))) {
            result.append(printable(text), from, match.range.first)
            from = match.range.last + 1
            val (code, bold, label, url) = match.destructured
            when {
                code.isNotEmpty() -> result.append(perWord(code, ansi::yellow))
                bold.isNotEmpty() -> result.append(perWord(bold, ansi::bold))
                url.startsWith("http") && url != label -> result.append(label).append(' ').append(ansi.dim("<$url>"))
                else -> result.append(label.ifEmpty { url })
            }
        }
        return result.append(printable(text).substring(from)).toString()
    }

    private fun perWord(
        text: String,
        style: (String) -> String,
    ) = text.split(' ').joinToString(" ", transform = style)

    /** A page is somebody's text: control characters in it never reach the terminal. */
    private fun printable(text: String) = text.filter { it == '\t' || !it.isISOControl() }

    companion object {
        const val DEFAULT_WIDTH = 100
        private const val MIN_WIDTH = 20
        private const val MAX_WIDTH = 200
        private const val CODE_INDENT = "    "
        private const val QUOTE = "│ "
        private val FENCE = Regex("^\\s*(```|~~~)")
        private val HEADING = Regex("^#{1,6} .*")
        private val UNDERLINE = Regex("^(=+|-{3,})\\s*$")
        private val ITEM = Regex("^(\\s*)([-*+]|\\d+[.)])\\s+(.*)$")
        private val SPAN = Regex("`([^`]+)`|\\*\\*(.+?)\\*\\*|\\[([^\\]]*)]\\(([^)\\s]*)\\)")
        private val ESCAPES = Regex("\\u001b\\[[0-9;]*m")
    }
}
