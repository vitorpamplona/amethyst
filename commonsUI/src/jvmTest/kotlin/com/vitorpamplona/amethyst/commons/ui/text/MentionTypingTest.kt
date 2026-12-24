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
package com.vitorpamplona.amethyst.commons.ui.text

import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.ui.text.TextRange
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Typing a mention: the query may hold a space ("@Lab BZ", a display name with spaces), and the
 * space a picked mention already ends with is not doubled by the one the author types next.
 */
class MentionTypingTest {
    private val mention = "@npub1fek9zhdjretyf5lhj068px49ncjk96x5vvf73euzumy79rjxfausxc58k8"

    private fun queryAt(
        text: String,
        cursor: Int = text.length,
    ) = TextFieldState(text, TextRange(cursor)).currentMentionQuery()

    @Test
    fun aOneWordQuery() {
        assertEquals("@Lab", queryAt("hi @Lab"))
    }

    @Test
    fun aQueryWithASpaceKeepsMatching() {
        assertEquals("@Lab BZ", queryAt("hi @Lab BZ"))
        assertEquals("@Lab ", queryAt("hi @Lab "))
    }

    @Test
    fun noQueryWithoutAnAtThatStartsAWord() {
        assertNull(queryAt("hi there"))
        assertNull(queryAt("mail me at a@b.com"))
        assertNull(queryAt("@Lab\nnext line"))
    }

    @Test
    fun theQueryStopsAfterAFewWords() {
        assertNull(queryAt("@Lab is a very nice place"))
    }

    @Test
    fun aMentionAlreadyPickedIsNoQuery() {
        assertNull(queryAt("hi $mention from"))
        assertNull(queryAt("hi $mention "))
    }

    @Test
    fun pickingAUserReplacesTheWholeQuery() {
        val state = TextFieldState("hi @Lab BZ", TextRange(10))
        state.replaceMentionQuery(state.currentMentionQuery()!!, "$mention ")
        assertEquals("hi $mention ", state.text.toString())
        assertEquals(TextRange(state.text.length), state.selection)
    }

    @Test
    fun pickingBeforeASpaceReusesIt() {
        val state = TextFieldState("hi @Lab there", TextRange(7))
        state.replaceMentionQuery("@Lab", "$mention ")
        assertEquals("hi $mention there", state.text.toString())
        assertEquals(TextRange("hi $mention ".length), state.selection)
    }

    private fun type(
        text: String,
        stage: TextFieldBuffer.() -> Unit,
    ): String {
        val state = TextFieldState(text, TextRange(text.length))
        state.edit {
            stage()
            with(MentionPreservingInputTransformation) { transformInput() }
        }
        return state.text.toString()
    }

    @Test
    fun aSpaceTypedRightAfterAPickedMentionIsNotDoubled() {
        val text = "hi $mention "
        assertEquals(text, type(text) { append(" ") })
    }

    @Test
    fun otherSpacesStillGoIn() {
        assertEquals("hi  ", type("hi ") { append(" ") })
        assertEquals("hi $mention x ", type("hi $mention x") { append(" ") })
        assertEquals("hi $mention ", type("hi $mention") { append(" ") })
    }
}
