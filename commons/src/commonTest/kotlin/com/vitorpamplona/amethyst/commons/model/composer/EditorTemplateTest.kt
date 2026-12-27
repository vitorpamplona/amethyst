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

import com.vitorpamplona.amethyst.commons.model.composer.EditorTemplate.Answer
import com.vitorpamplona.amethyst.commons.model.composer.EditorTemplate.Quoted
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class EditorTemplateTest {
    private val root = Quoted("a".repeat(64), "Alice", "The topic\n\nwith a body")
    private val comment = Quoted("b".repeat(64), "Bob", "a comment")
    private val notes = listOf(root, comment)
    private val file = EditorTemplate.conversation(notes, "help\nmore help")

    private fun writeUnder(
        line: String,
        text: String,
        file: String = this.file,
    ) = file.replaceFirst(line + "\n", line + "\n" + text + "\n")

    @Test
    fun aPageLeftAloneIsEmpty() {
        assertNull(EditorTemplate.read(EditorTemplate.page("write above")))
        assertEquals("# Heading\n\ntext", EditorTemplate.read("# Heading\n\ntext" + EditorTemplate.page("write above")))
        assertEquals("no scissors", EditorTemplate.read("no scissors\n"))
    }

    @Test
    fun theFirstLineIsTheTitle() {
        assertEquals("Title" to "body\nmore", EditorTemplate.titleAndBody("Title\n\nbody\nmore\n"))
        assertEquals("Title" to "", EditorTemplate.titleAndBody("Title"))
    }

    @Test
    fun anAnswerBelongsToTheNoteAboveIt() {
        val answer = assertIs<Answer.To>(EditorTemplate.readAnswer(writeUnder("> a comment", "I agree\n> his own quote"), notes))
        assertEquals(comment.id, answer.parentId)
        assertEquals("I agree\n> his own quote", answer.text)
        assertEquals(root.id, assertIs<Answer.To>(EditorTemplate.readAnswer(writeUnder("> with a body", "hello"), notes)).parentId)
        assertEquals(root.id, assertIs<Answer.To>(EditorTemplate.readAnswer("on top\n$file", notes)).parentId)
    }

    @Test
    fun aTrimmedQuoteStillNamesItsNote() {
        val cut = file.replace("> a comment\n", "short\n")
        assertEquals(comment.id, assertIs<Answer.To>(EditorTemplate.readAnswer(cut, notes)).parentId)
    }

    @Test
    fun nothingOrTwoAnswersAreNotOne() {
        assertIs<Answer.Nothing>(EditorTemplate.readAnswer(file, notes))
        assertIs<Answer.InSeveralPlaces>(EditorTemplate.readAnswer(writeUnder("> a comment", "one", writeUnder("> with a body", "two")), notes))
    }
}
