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
    private val conversation = EditorTemplate.Conversation(notes, "help\nmore help")
    private val file = conversation.page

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
        val answer = assertIs<Answer.To>(conversation.readAnswer(writeUnder("> a comment", "I agree\n> his own quote")))
        assertEquals(comment.id, answer.parentId)
        assertEquals("I agree\n> his own quote", answer.text)
        assertEquals(root.id, assertIs<Answer.To>(conversation.readAnswer(writeUnder("> with a body", "hello"))).parentId)
        assertEquals(root.id, assertIs<Answer.To>(conversation.readAnswer("on top\n$file")).parentId)
    }

    @Test
    fun aTrimmedQuoteStillNamesItsNote() {
        val cut = file.replace("> a comment\n", "short\n")
        assertEquals(comment.id, assertIs<Answer.To>(conversation.readAnswer(cut)).parentId)
    }

    @Test
    fun nothingOrTwoAnswersAreNotOne() {
        assertIs<Answer.Nothing>(conversation.readAnswer(file))
        assertIs<Answer.InSeveralPlaces>(conversation.readAnswer(writeUnder("> a comment", "one", writeUnder("> with a body", "two"))))
    }

    /** A note may quote the opening line of the next one: the answer still goes to the note it was written under. */
    @Test
    fun aNoteThatImitatesTheNextOneStealsNoAnswer() {
        val target = Quoted("b".repeat(64), "Bob", "a comment")
        val forger = Quoted("a".repeat(64), "Mallory", "look\n[${"b".repeat(12)}] Bob:\nlast line")
        val page = EditorTemplate.Conversation(listOf(forger, target), "help")
        val edited = page.page.replaceFirst("> last line\n", "> last line\nfor Mallory\n")
        val answer = assertIs<Answer.To>(page.readAnswer(edited))
        assertEquals(forger.id, answer.parentId)
        assertEquals("for Mallory", answer.text)
    }

    /** What a terminal would obey, or show in another order, never reaches the editor's file. */
    @Test
    fun strangersTextIsShownPlain() {
        val nasty = "a\u001B]52;c;AAAA\u0007b\u202Ec\u009Bd\rnext\ttab"
        val page = EditorTemplate.Conversation(listOf(Quoted("a".repeat(64), "Al\u001B[31mice", nasty)), "help").page
        for (text in listOf(page, EditorTemplate.page(nasty))) {
            assertEquals(null, text.firstOrNull { (it.isISOControl() && it != '\n' && it != '\t') || it == '\u202E' }, text)
        }
        assertEquals(true, "> next\ttab" in page.lines())
    }
}
