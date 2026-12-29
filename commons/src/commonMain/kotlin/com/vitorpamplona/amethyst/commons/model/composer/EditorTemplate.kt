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
package com.vitorpamplona.amethyst.commons.model.composer

import com.vitorpamplona.crypto.random.RandomInstance

/**
 * The file a text editor opens to write a note, and how it is read back. What the reader needs to
 * know goes under a scissors line, which cuts it off whole: dropping every line that starts with `#`,
 * as git's older format does, would eat Markdown headings.
 */
object EditorTemplate {
    const val SCISSORS = "# ------------------------ >8 ------------------------"

    /** Something already said, shown in the file so that the answer can be written under it. */
    class Quoted(
        val id: String,
        val author: String,
        val text: String,
    )

    /** An empty page with [help] under the scissors line. */
    fun page(help: String): String = "\n\n" + footer(help)

    /** What was written above the scissors line, or null when that is nothing. */
    fun read(edited: String): String? = above(edited).trim().ifEmpty { null }

    /** The first line as a title and the rest as the body, as in a commit message. */
    fun titleAndBody(text: String): Pair<String, String> = text.trim().let { it.substringBefore('\n').trim() to it.substringAfter('\n', "").trim() }

    sealed interface Answer {
        class To(
            val parentId: String,
            val text: String,
        ) : Answer

        /** Nothing was written. */
        data object Nothing : Answer

        /** Text under more than one of them: which one it answers can't be told. */
        data object InSeveralPlaces : Answer
    }

    /**
     * [notes] quoted one after another with room under each; the text goes under the one it answers.
     *
     * The line that opens each note ends in [mark], a word made up for this file: a note's own text can
     * then never pass for the start of another one and steal the answer written under it.
     */
    class Conversation(
        private val notes: List<Quoted>,
        help: String,
        private val mark: String = RandomInstance.randomChars(MARK_CHARS),
    ) {
        /** The file to edit. */
        val page: String = notes.joinToString("\n") { note -> quote(note).joinToString("\n") + "\n\n" } + footer(help)

        /**
         * The answer written into [page]: its parent is the note quoted right above it, or the first
         * one when it is above them all. The quoted lines may be cut, all but the first of each.
         */
        fun readAnswer(edited: String): Answer {
            val byHeader = notes.associateBy(::header)
            val written = LinkedHashMap<String, StringBuilder>()
            var parent = notes.firstOrNull() ?: return Answer.Nothing
            var quoted: Set<String> = emptySet()
            above(edited).lines().forEach { line ->
                val opened = byHeader[line.trimEnd()]
                when {
                    opened != null -> {
                        parent = opened
                        quoted = quote(opened).mapTo(HashSet()) { it.trimEnd() }
                    }

                    // A quote the user typed is not one of ours, and stays.
                    line.startsWith(QUOTE) && line.trimEnd() in quoted -> {}

                    else -> {
                        written.getOrPut(parent.id) { StringBuilder() }.append(line).append('\n')
                    }
                }
            }
            val answers = written.mapValues { it.value.toString().trim() }.filterValues { it.isNotEmpty() }
            return when (answers.size) {
                0 -> Answer.Nothing
                1 -> answers.entries.first().let { Answer.To(it.key, it.value) }
                else -> Answer.InSeveralPlaces
            }
        }

        private fun quote(note: Quoted): List<String> = listOf(header(note)) + plain(note.text).lines().map { "$QUOTE $it" }

        private fun header(note: Quoted) = "$QUOTE [${note.id.take(ID_CHARS)}] ${plain(note.author).lines().first().trim()}: ($mark)"
    }

    /**
     * [text] of a stranger as an editor may show it: without control characters (a terminal obeys
     * some) and without the marks that make a line read in another order than it is written.
     */
    private fun plain(text: String): String =
        buildString(text.length) {
            text.replace("\r\n", "\n").forEach { char ->
                when {
                    char == '\n' || char == '\t' -> {
                        append(char)
                    }

                    char == '\r' || char == '\u2028' || char == '\u2029' -> {
                        append('\n')
                    }

                    char.isISOControl() || char in '\u202A'..'\u202E' || char in '\u2066'..'\u2069' -> {}

                    else -> {
                        append(char)
                    }
                }
            }
        }

    private fun footer(help: String) = SCISSORS + "\n" + plain(help).lines().joinToString("\n") { "# $it".trimEnd() } + "\n"

    private fun above(edited: String): String = edited.replace("\r\n", "\n").let { text -> if (text.startsWith(SCISSORS)) "" else text.substringBefore("\n$SCISSORS") }

    private const val QUOTE = ">"
    private const val ID_CHARS = 12
    private const val MARK_CHARS = 6
}
