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

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** An agent's merge of a GitHub pull request, with a stand-in for `gh`. */
class GitHubMergerTest {
    private val realGh = GitHubPullRequests.runGh
    private val calls = mutableListOf<List<String>>()
    private val cards = mutableListOf<ApprovalCard>()
    private val recorded = mutableListOf<PullRequestInfo>()
    private var answer = true
    private var merged = false

    private val head = "a".repeat(40)
    private var view = """{"state":"OPEN","isDraft":false,"title":"Fix it","baseRefName":"main","headRefOid":"$head","mergeable":"MERGEABLE","reviewDecision":"","author":{"login":"alice"},
        "statusCheckRollup":[{"status":"COMPLETED","conclusion":"SUCCESS"},{"status":"COMPLETED","conclusion":"FAILURE"},{"status":"IN_PROGRESS","conclusion":""},{"state":"PENDING"},{"state":"SUCCESS"}]}"""
    private var mergeResult = GitWorkspace.Result(0, "")

    private val tool =
        MergeToolServer(
            mergers = { listOf(GitHubMerger(gh = { File("gh") }, onMerged = { recorded.add(it) }), NostrMerger { null }) },
            confirm = { _, _, card ->
                cards.add(card)
                answer
            },
        )

    init {
        GitHubPullRequests.runGh = { _, command, _ ->
            val args = command.drop(1)
            calls.add(args)
            when {
                args[0] == "repo" -> {
                    GitWorkspace.Result(0, """{"viewerDefaultMergeMethod":"MERGE","mergeCommitAllowed":false,"squashMergeAllowed":true,"rebaseMergeAllowed":true}""")
                }

                args[1] == "merge" -> {
                    if (mergeResult.code == 0) merged = true
                    mergeResult
                }

                merged -> {
                    GitWorkspace.Result(0, """{"url":"x","state":"MERGED","title":"Fix it","number":7,"mergeCommit":{"oid":"${"b".repeat(40)}"}}""")
                }

                else -> {
                    GitWorkspace.Result(0, view)
                }
            }
        }
    }

    @AfterTest
    fun tearDown() {
        GitHubPullRequests.runGh = realGh
    }

    private fun merge(
        reference: String,
        method: String? = null,
    ) = runBlocking { tool.call(MergeToolServer.MERGE, JsonObject(listOfNotNull("pull_request" to JsonPrimitive(reference), method?.let { "method" to JsonPrimitive(it) }).toMap())) }

    private fun mergeCalls() = calls.filter { it.take(2) == listOf("pr", "merge") }

    @Test
    fun theUsersYesMergesTheCommitTheySaw() {
        val done = merge("https://github.com/o/app/pull/7/files")
        assertFalse(done.isError, done.text)
        // At the commit on the card, by a method the repository allows, and nothing that skips its rules.
        assertEquals(listOf("pr", "merge", "https://github.com/o/app/pull/7", "--squash", "--match-head-commit", head), mergeCalls().single())
        assertEquals("MERGED", recorded.single().state)
        val lines = cards.single().lines
        assertTrue(phrase(CardKey.MERGE_INTO, verbatim("Fix it"), verbatim("main"), verbatim("o/app #7")) in lines)
        assertTrue(phrase(CardKey.MERGE_BY, verbatim("alice"), verbatim("aaaaaaaa")) in lines)
        assertTrue(phrase(CardKey.MERGE_CHECKS, verbatim("2"), verbatim("1"), verbatim("2")) in lines, "$lines")
    }

    @Test
    fun withoutTheUsersYesNothingMerges() {
        answer = false
        val declined = merge("https://github.com/o/app/pull/7")
        assertTrue(declined.isError)
        assertContains(declined.text, "did not approve")
        assertTrue(mergeCalls().isEmpty())
    }

    @Test
    fun whatCannotMergeIsNotAsked() {
        val open = view
        listOf(
            open.replace("\"OPEN\"", "\"CLOSED\"") to "closed",
            open.replace("\"isDraft\":false", "\"isDraft\":true") to "draft",
            open.replace("\"MERGEABLE\"", "\"CONFLICTING\"") to "conflicts",
        ).forEach { (state, why) ->
            view = state
            val refused = merge("https://github.com/o/app/pull/7")
            assertTrue(refused.isError)
            assertContains(refused.text, why)
        }
        assertTrue(cards.isEmpty())
        assertTrue(mergeCalls().isEmpty())
    }

    @Test
    fun gitHubsRefusalAndAMergeQueueAreToldApart() {
        mergeResult = GitWorkspace.Result(1, "Head branch was modified. Review and try the merge again.")
        val refused = merge("https://github.com/o/app/pull/7")
        assertTrue(refused.isError)
        assertContains(refused.text, "Head branch was modified")
        assertTrue(recorded.isEmpty())
    }

    @Test
    fun onlyPullRequestsAreTaken() {
        listOf("", "--admin", "7", "https://github.com/o/app", "https://evil.example/o/app/pull/7", "https://github.com/--admin/app/pull/7").forEach {
            assertTrue(merge(it).isError, it)
        }
        assertTrue(merge("https://github.com/o/app/pull/7", "--admin").isError)
        assertTrue(calls.isEmpty(), "$calls")
    }
}
