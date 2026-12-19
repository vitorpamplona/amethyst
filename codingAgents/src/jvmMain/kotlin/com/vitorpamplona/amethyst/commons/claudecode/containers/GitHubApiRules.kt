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

import com.vitorpamplona.amethyst.commons.claudecode.MergeToolServer
import com.vitorpamplona.amethyst.commons.claudecode.RepositoryToolServer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * What `gh` (or any GitHub API client) in a container may do with the user's token, which the
 * egress proxy adds: read anything the user can; write pull requests and issues of the
 * workstream's repositories (and the user's forks of them); never submit a review, merge, delete, or change a
 * repository's settings, branches or releases, which stay the user's, as the push guard keeps tags
 * and the default branch theirs.
 */
object GitHubApiRules {
    /** GraphQL mutations that only touch pull requests, issues and their conversation. */
    val ALLOWED_MUTATIONS =
        setOf(
            "createPullRequest",
            "updatePullRequest",
            "markPullRequestReadyForReview",
            "convertPullRequestToDraft",
            "requestReviews",
            "addPullRequestReview",
            "addPullRequestReviewComment",
            "addPullRequestReviewThread",
            "addPullRequestReviewThreadReply",
            "resolveReviewThread",
            "unresolveReviewThread",
            "addComment",
            "updateIssueComment",
            "createIssue",
            "updateIssue",
            "addLabelsToLabelable",
            "removeLabelsFromLabelable",
            "addAssigneesToAssignable",
            "addReaction",
            "removeReaction",
        )

    private val json = Json { ignoreUnknownKeys = true }
    private val MUTATION = Regex("""^\s*mutation\b[^{]*\{\s*(?:\w+\s*:\s*)?(\w+)""")
    private val REPO_PATH = Regex("""^/repos/([^/]+)/([^/]+)(/.*)?$""")
    private val REVIEWS = Regex("""^/pulls/\d+/reviews$""")
    private val REVIEW_SUBMITTED = Regex("""^/pulls/\d+/reviews/\d+/events$""")
    private val REVIEW_EVENT = Regex(""""event"\s*:\s*"|\bevent\s*:\s*[A-Z${'$'}]""")
    private const val SUBMITTING_A_REVIEW = "submitting a review is the user's to do from Amethyst; if they asked you to, call ${RepositoryToolServer.REVIEW}"
    private val WRITABLE = Regex("""^/(pulls|issues)(/.*)?$""")

    /**
     * Why [method] [path] (with [body]) is refused for a workstream that reaches [repos]
     * (`owner/name`, lower case) and whose user is [login]; null when it may go.
     */
    fun refusal(
        method: String,
        path: String,
        body: ByteArray?,
        repos: Set<String>,
        login: String?,
    ): String? {
        val p = path.substringBefore('?')
        val read = method == "GET" || method == "HEAD"
        if (p == "/graphql") {
            if (method != "POST") return null
            val query = graphQlQuery(body) ?: return "a GraphQL request Amethyst can't read"
            val mutation = MUTATION.find(stripComments(query))?.groupValues?.get(1) ?: return null
            // Without an event it is a draft only the user sees; with one, it is their verdict.
            if (mutation == "submitPullRequestReview" || (mutation == "addPullRequestReview" && REVIEW_EVENT.containsMatchIn(String(body ?: ByteArray(0))))) return SUBMITTING_A_REVIEW
            return if (mutation in ALLOWED_MUTATIONS) null else "$mutation is the user's to do from Amethyst"
        }
        val repo = REPO_PATH.matchEntire(p)
        if (repo == null) return if (read) null else "only pull requests and issues of this workstream's repositories are written from a container"
        val owner = repo.groupValues[1].lowercase()
        val name = repo.groupValues[2].lowercase()
        val rest = repo.groupValues[3]
        if (read) return null
        // Never anywhere, so said first: the reason the agent should read.
        if (method == "DELETE") return "deleting is the user's to do from Amethyst; for a branch, if they asked you to, call ${RepositoryToolServer.DELETE_BRANCH}"
        if (rest.endsWith("/merge")) return "merging is the user's to do from Amethyst; if they asked you to, call ${MergeToolServer.MERGE}"
        if (REVIEW_SUBMITTED.matches(rest) || (REVIEWS.matches(rest) && REVIEW_EVENT.containsMatchIn(String(body ?: ByteArray(0))))) return SUBMITTING_A_REVIEW
        val inScope = "$owner/$name" in repos || (owner == login?.lowercase() && repos.any { it.substringAfter('/') == name })
        if (!inScope) return "GitHub access to $owner/$name is not enabled for this workstream"
        if (!WRITABLE.matches(rest)) return "only pull requests and issues are written from a container"
        return null
    }

    private fun graphQlQuery(body: ByteArray?): String? =
        try {
            ((json.parseToJsonElement(String(body ?: return null)) as? JsonObject)?.get("query") as? JsonPrimitive)?.content
        } catch (_: IllegalArgumentException) {
            null
        }

    private fun stripComments(query: String) = query.lines().joinToString("\n") { it.substringBefore('#') }
}
