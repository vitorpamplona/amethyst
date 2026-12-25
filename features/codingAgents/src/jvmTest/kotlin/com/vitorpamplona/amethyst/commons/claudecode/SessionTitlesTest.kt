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
package com.vitorpamplona.amethyst.commons.claudecode

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SessionTitlesTest {
    @Test
    fun theAgentsReplyIsTheTitle() {
        assertEquals("Release changelog preparation", SessionTitles.fromReply("Release changelog preparation"))
        assertEquals("Fix login crash on Android", SessionTitles.fromReply("\n  \"Fix login crash on Android.\"\n"))
        assertEquals("Session naming from Amethyst", SessionTitles.fromReply("**session naming from Amethyst**"))
    }

    @Test
    fun aPrefixTheAgentAddedAnywayIsDropped() {
        assertEquals("Fix login crash", SessionTitles.fromReply("Title: Fix login crash"))
        assertEquals("Fix login crash", SessionTitles.fromReply("# Session title: `Fix login crash`"))
    }

    @Test
    fun aLongSentenceOrNothingIsNoTitle() {
        assertNull(SessionTitles.fromReply(null))
        assertNull(SessionTitles.fromReply("   \n "))
        assertNull(SessionTitles.fromReply("---"))
        assertNull(SessionTitles.fromReply("Sure, here is a short title that says what this conversation is about"))
    }

    @Test
    fun thePromptCarriesTheMessage() {
        val prompt = SessionTitles.namingPrompt("  Can we name sessions better from Amethyst?  ")
        assertTrue(prompt.endsWith("Can we name sessions better from Amethyst?"))
    }
}
