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

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class GitHubApiRulesTest {
    private val repos = setOf("o/app")

    private fun refusal(
        method: String,
        path: String,
        body: String? = null,
    ) = GitHubApiRules.refusal(method, path, body?.toByteArray(), repos, "me")

    @Test
    fun readsGoAnywhere() {
        assertNull(refusal("GET", "/repos/other/thing/pulls"))
        assertNull(refusal("GET", "/user"))
        assertNull(refusal("POST", "/graphql", """{"query":"query { viewer { login } }"}"""))
    }

    @Test
    fun pullRequestsAndIssuesOfTheWorkstreamAreWritten() {
        assertNull(refusal("POST", "/repos/o/app/pulls"))
        assertNull(refusal("POST", "/repos/O/App/issues/3/comments"))
        assertNull(refusal("POST", "/repos/me/app/pulls"))
        assertNull(refusal("POST", "/graphql", """{"query":"mutation PullRequestCreate(${'$'}input: CreatePullRequestInput!) { createPullRequest(input: ${'$'}input) { pullRequest { url } } }"}"""))
    }

    @Test
    fun mergingDeletingAndOtherWritesAreTheUsers() {
        assertEquals("merging is the user's to do from Amethyst; if they asked you to, call merge_pull_request", refusal("PUT", "/repos/o/app/pulls/3/merge"))
        assertEquals("deleting is the user's to do from Amethyst; for a branch, if they asked you to, call delete_branch", refusal("DELETE", "/repos/o/app/git/refs/heads/main"))
        assertEquals("only pull requests and issues are written from a container", refusal("POST", "/repos/o/app/releases"))
        assertEquals("GitHub access to x/y is not enabled for this workstream", refusal("POST", "/repos/x/y/pulls"))
        assertEquals("only pull requests and issues of this workstream's repositories are written from a container", refusal("POST", "/user/repos"))
        assertEquals(
            "mergePullRequest is the user's to do from Amethyst",
            refusal("POST", "/graphql", """{"query":"# merge it\nmutation { mergePullRequest(input: {pullRequestId: \"x\"}) { clientMutationId } }"}"""),
        )
    }

    @Test
    fun everyMutationOfARequestIsRead() {
        fun graphQl(query: String) = refusal("POST", "/graphql", buildJsonObject { put("query", query) }.toString())
        val merge = "mergePullRequest(input: {pullRequestId: \"x\"}) { clientMutationId }"
        listOf(
            "mutation { a: addComment(input: {body: \"hi\"}) { clientMutationId } b: $merge }",
            "query Q { viewer { login } } mutation M { $merge }",
            "fragment F on User { login } mutation M { $merge }",
            "mutation query { $merge }",
            "mutation M(\$i: In = {a: 1}) @d(x: \"{\") { $merge }",
            "mutation M { ...F } fragment F on Mutation { $merge }",
            "mutation { addComment(input: {body: \"#\"}) { id } $merge }",
            "mutation { addComment(input: {body: \"\"\"}) { \"\"\"}) { id } $merge }",
        ).forEach { assertNotNull(graphQl(it), it) }
        // Words in a text, and the fields of the answer, are not mutations.
        assertNull(graphQl("mutation { addComment(input: {body: \"} mutation { mergePullRequest\"}) { commentEdge { node { url } } } } # mergePullRequest"))
        assertNull(graphQl("query mutation { viewer { login } }"))
    }

    @Test
    fun aPathSpelledAnotherWayIsStillTheUsers() {
        listOf("/repos/o/app/pulls/3/merge/", "/repos/o/app/pulls/3/%6derge", "/repos/o/app/pulls//3/merge", "/repos/o/app/pulls/3/x/../merge/.").forEach {
            assertNotNull(refusal("PUT", it), it)
        }
    }

    /** A review carries the user's name: it goes out with their yes, through review_pull_request. */
    @Test
    fun submittingAReviewIsTheUsers() {
        assertNotNull(refusal("POST", "/repos/o/app/pulls/3/reviews", """{"event":"APPROVE"}"""))
        assertNotNull(refusal("POST", "/repos/o/app/pulls/3/reviews/9/events", """{"event":"APPROVE"}"""))
        listOf("addPullRequestReview(input: {pullRequestId: \\\"x\\\", event: APPROVE})", "submitPullRequestReview(input: {pullRequestId: \\\"x\\\", event: APPROVE})").forEach {
            assertNotNull(refusal("POST", "/graphql", """{"query":"mutation { $it { clientMutationId } }"}"""), it)
        }
        // However the JSON spells it.
        assertNotNull(refusal("POST", "/repos/o/app/pulls/3/reviews", """{"\u0065vent":"APPROVE"}"""))
        assertNotNull(refusal("POST", "/graphql", """{"query":"mutation M(${'$'}in: In!) { addPullRequestReview(input: ${'$'}in) { clientMutationId } }","variables":{"in":{"\u0065vent":"APPROVE"}}}"""))
        // A draft, which only the user sees.
        assertNull(refusal("POST", "/repos/o/app/pulls/3/reviews", """{"body":"the event: Friday"}"""))
        // A reply in a thread is a comment like any other.
        assertNull(refusal("POST", "/repos/o/app/pulls/3/comments/5/replies", """{"body":"done"}"""))
    }
}
