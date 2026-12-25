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
package com.vitorpamplona.amethyst.commons.claudecode.containers

import com.vitorpamplona.amethyst.commons.claudecode.PushScope
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PushRulesTest {
    private val zero = "0".repeat(40)
    private val a = "a".repeat(40)
    private val b = "b".repeat(40)
    private val scope =
        PushScope(
            urls = setOf("https://github.com/o/app.git"),
            ownBranches = setOf("agent/demo"),
            protectedBranches = setOf("main", "master"),
            forwardBranches = setOf("feature"),
        )

    private fun refusal(
        update: RefUpdate,
        ancestor: Boolean = true,
    ) = PushRules.refusal(scope, update) { _, _ -> ancestor }

    @Test
    fun theSessionsOwnBranchMovesAnyWay() {
        assertNull(refusal(RefUpdate(a, b, "refs/heads/agent/demo"), ancestor = false))
        assertNull(refusal(RefUpdate(zero, b, "refs/heads/agent/demo")))
    }

    @Test
    fun deletionsTagsAndOtherRefsAreRefused() {
        assertEquals("agent/demo: deleting a branch is the user's to do; if they asked you to, call delete_branch", refusal(RefUpdate(a, zero, "refs/heads/agent/demo")))
        assertEquals("refs/tags/v1: publishing a tag is the user's to do; if they asked you to, call create_tag", refusal(RefUpdate(zero, a, "refs/tags/v1")))
        assertEquals("refs/notes/x: only branches are pushed", refusal(RefUpdate(zero, a, "refs/notes/x")))
    }

    @Test
    fun theDefaultBranchIsTheUsers() {
        assertEquals("main: the default branch only moves by the user's hand", refusal(RefUpdate(a, b, "refs/heads/main")))
    }

    @Test
    fun forwardBranchesAndNewAgentBranchesOnlyMoveForward() {
        assertNull(refusal(RefUpdate(a, b, "refs/heads/feature")))
        assertEquals("feature: the remote had it before this session started, so it only moves forward", refusal(RefUpdate(a, b, "refs/heads/feature"), ancestor = false))
        assertNull(refusal(RefUpdate(zero, b, "refs/heads/claude/other")))
        assertEquals("claude/other: not this session's branch, so it only moves forward", refusal(RefUpdate(a, b, "refs/heads/claude/other"), ancestor = false))
    }

    @Test
    fun otherBranchesAreRefused() {
        assertEquals("topic: not this session's branch; push yours or a new agent/… or claude/… branch", refusal(RefUpdate(zero, b, "refs/heads/topic")))
    }

    @Test
    fun historyIsReadOnlyWhenARuleNeedsIt() {
        assertFalse(PushRules.needsHistory(scope, listOf(RefUpdate(a, b, "refs/heads/agent/demo"))))
        assertFalse(PushRules.needsHistory(scope, listOf(RefUpdate(zero, b, "refs/heads/claude/new"))))
        assertTrue(PushRules.needsHistory(scope, listOf(RefUpdate(a, b, "refs/heads/feature"))))
    }
}
