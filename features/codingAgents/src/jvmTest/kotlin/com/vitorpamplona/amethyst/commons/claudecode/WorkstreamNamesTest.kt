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

class WorkstreamNamesTest {
    @Test
    fun theAgentsReplyIsTheName() {
        assertEquals("fix-login-crash", WorkstreamNames.fromReply("fix-login-crash"))
        assertEquals("fix-login-crash", WorkstreamNames.fromReply("\n  `fix-login-crash`\n"))
        assertEquals("relay-list-settings", WorkstreamNames.fromReply("\"Relay-List-Settings\"."))
    }

    @Test
    fun aPrefixTheAgentAddedAnywayIsDropped() {
        assertEquals("fix-login-crash", WorkstreamNames.fromReply("agent/fix-login-crash"))
        assertEquals("fix-login-crash", WorkstreamNames.fromReply("Branch: fix-login-crash"))
    }

    @Test
    fun aSentenceOrNothingIsNoName() {
        assertNull(WorkstreamNames.fromReply(null))
        assertNull(WorkstreamNames.fromReply("   \n "))
        assertNull(WorkstreamNames.fromReply("I would call this branch something about the login crash fix"))
        assertNull(WorkstreamNames.fromReply("---"))
    }

    @Test
    fun thePromptsFirstWordsThatSaySomethingNameIt() {
        assertEquals("fix-login-crash-android", WorkstreamNames.fromPrompt("Can you please fix the login crash on Android?"))
        assertEquals("possible-auto-name-session-first", WorkstreamNames.fromPrompt("Is it possible to auto-name the session from the first prompt instead?"))
        // Only the first line that isn't a command counts.
        assertEquals("add-dark-mode", WorkstreamNames.fromPrompt("/clear\n\nAdd dark mode\nThe settings screen needs it."))
    }

    @Test
    fun aPromptWithNothingToNameIsNull() {
        assertNull(WorkstreamNames.fromPrompt("/context"))
        assertNull(WorkstreamNames.fromPrompt("can you help me?"))
        assertNull(WorkstreamNames.fromPrompt("   "))
    }

    @Test
    fun everyNameIsASafeBranch() {
        listOf(
            WorkstreamNames.fromPrompt("Rename ..lock files.lock"),
            WorkstreamNames.fromPrompt("a".repeat(200)),
            WorkstreamNames.fromReply("weird..name.lock"),
        ).forEach { name ->
            assertTrue(name != null && GitWorkspace.isSafeBranchName("agent/$name"), "$name")
            assertTrue(name.length <= 40, name)
        }
    }

    @Test
    fun theAgentIsToldNotToDoTheTask() {
        val prompt = WorkstreamNames.namingPrompt("  Fix the crash  ")
        assertTrue(prompt.endsWith("Task:\nFix the crash"))
        assertTrue("Don't do the task" in prompt)
    }
}
