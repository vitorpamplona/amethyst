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

import com.vitorpamplona.agents.PermissionMode
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitAgentReview
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitAgentRole
import com.vitorpamplona.amethyst.commons.nip34Git.agents.GitWorkItem
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ReviewToolServerTest {
    private val pullRequest = GitWorkItem("pr1", 1618, "30617:abc:repo", "Add a logger", GitAgentRole.REVIEW, commit = "c0ffee")

    private fun server(
        item: GitWorkItem? = pullRequest,
        tip: String? = null,
        saved: MutableList<GitAgentReview>,
    ) = ReviewToolServer({ item }, { tip }, "Claude Code", { "session-1" }, { saved += it }, now = { 42 })

    private fun args(json: String) = Json.parseToJsonElement(json).jsonObject

    @Test
    fun keepsTheReviewAsADraftOfTheItem() =
        runBlocking {
            val saved = mutableListOf<GitAgentReview>()
            val result =
                server(tip = "beef", saved = saved).call(
                    ReviewToolServer.SUBMIT,
                    args("""{"verdict":"changes required","summary":" Needs a test. ","comments":[{"path":"a/Log.kt","line":3,"body":"Use Log"},{"path":"x"}]}"""),
                )
            assertFalse(result.isError, result.text)
            val review = saved.single()
            assertEquals("pr1", review.itemId)
            assertEquals("beef", review.commit)
            assertEquals("Changes Required", review.verdict)
            assertEquals("Needs a test.", review.summary)
            assertEquals(listOf("Log.kt"), review.comments.map { it.path })
            assertEquals("Claude Code", review.by)
            assertEquals("session-1", review.sessionKey)
            assertEquals(42, review.createdAt)
        }

    @Test
    fun theCommitFallsBackToTheItemsTip() =
        runBlocking {
            val saved = mutableListOf<GitAgentReview>()
            server(saved = saved).call(ReviewToolServer.SUBMIT, args("""{"verdict":"ACK","summary":"Fine."}"""))
            assertEquals("c0ffee", saved.single().commit)
        }

    @Test
    fun aReviewCarriesItsFixesAndWhereTheyGo() =
        runBlocking {
            val saved = mutableListOf<GitAgentReview>()
            val result =
                server(item = pullRequest.copy(canUpdate = true), saved = saved).call(
                    ReviewToolServer.SUBMIT,
                    args("""{"verdict":"ACK","summary":"Fine after two fixes.","fixes":[" Fix the typo in Log.kt ","","Guard the null tag"]}"""),
                )
            assertFalse(result.isError, result.text)
            val review = saved.single()
            assertEquals(listOf("Fix the typo in Log.kt", "Guard the null tag"), review.fixes)
            assertTrue(review.fixesUpdateItem)
            assertTrue("new version of the pull request" in result.text, result.text)
        }

    @Test
    fun aTriageKeepsItsFindingsOnTheIssue() =
        runBlocking {
            val issue = GitWorkItem("is1", 1621, "30617:abc:repo", "README greets no one", GitAgentRole.TRIAGE)
            val saved = mutableListOf<GitAgentReview>()
            val result = server(item = issue, saved = saved).call(ReviewToolServer.SUBMIT_TRIAGE, args("""{"findings":" The greeting is hardcoded. ","fixes":["Greet the reader by name"]}"""))
            assertFalse(result.isError, result.text)
            val findings = saved.single()
            assertTrue(findings.isFindings)
            assertEquals("is1", findings.itemId)
            assertEquals("The greeting is hardcoded.", findings.summary)
            assertEquals(listOf("Greet the reader by name"), findings.fixes)
            assertFalse(findings.fixesUpdateItem)
            assertTrue("as a pull request" in result.text, result.text)

            // A review session has no issue to triage, and a triage has no pull request to review.
            assertTrue(server(saved = saved).call(ReviewToolServer.SUBMIT_TRIAGE, args("""{"findings":"x"}""")).isError)
            assertTrue(server(item = issue, saved = saved).call(ReviewToolServer.SUBMIT, args("""{"verdict":"ACK","summary":"x"}""")).isError)
            assertTrue(server(item = issue, saved = saved).call(ReviewToolServer.SUBMIT_TRIAGE, args("""{"findings":"  "}""")).isError)
            assertEquals(1, saved.size)
        }

    @Test
    fun refusesWhatAnAgentMayNotHandBack() =
        runBlocking {
            val saved = mutableListOf<GitAgentReview>()
            assertTrue(server(saved = saved).call(ReviewToolServer.SUBMIT, args("""{"verdict":"Concept ACK","summary":"x"}""")).isError)
            assertTrue(server(saved = saved).call(ReviewToolServer.SUBMIT, args("""{"verdict":"ACK","summary":"  "}""")).isError)
            assertTrue(server(item = pullRequest.copy(role = GitAgentRole.WORK), saved = saved).call(ReviewToolServer.SUBMIT, args("""{"verdict":"ACK","summary":"x"}""")).isError)
            assertTrue(server(item = null, saved = saved).call(ReviewToolServer.SUBMIT, args("""{"verdict":"ACK","summary":"x"}""")).isError)
            assertTrue(server(saved = saved).call("other", args("{}")).isError)
            assertTrue(saved.isEmpty())
        }

    @Test
    fun automatedSessionsNeverWaitOnAnAnswer() {
        assertEquals(PermissionMode.AUTO, GitAgents.automatedMode(PermissionMode.entries))
        assertEquals(PermissionMode.ACCEPT_EDITS, GitAgents.automatedMode(listOf(PermissionMode.DEFAULT, PermissionMode.ACCEPT_EDITS, PermissionMode.PLAN)))
    }

    @Test
    fun aWorkstreamIsNamedForWhatItDoes() {
        assertEquals("review Add a logger", GitAgents.workstreamName(pullRequest))
        assertEquals("update Add a logger", GitAgents.workstreamName(pullRequest.copy(role = GitAgentRole.WORK)))
        assertEquals("fix abcdef12", GitAgents.workstreamName(GitWorkItem("abcdef1234", 1621, "30617:abc:repo", null)))
    }
}
