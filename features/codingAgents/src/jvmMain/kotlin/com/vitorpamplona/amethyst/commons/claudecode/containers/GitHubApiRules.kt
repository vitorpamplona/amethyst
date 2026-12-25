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
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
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

    /** GraphQL strings and comments, whose text could look like anything. */
    private val STRINGS_AND_COMMENTS = Regex("""\"{3}(?:\\"{3}|[\s\S])*?"{3}|"(?:\\.|[^"\\\n])*"|#[^\n\r]*""")
    private val TOKEN = Regex("""\.\.\.|[@$]?\w+(?:\s*:)?|[{}()]""")
    private val REPO_PATH = Regex("""^/repos/([^/]+)/([^/]+)(/.*)?$""")
    private val REVIEWS = Regex("""^/pulls/\d+/reviews$""")
    private val REVIEW_SUBMITTED = Regex("""^/pulls/\d+/reviews/\d+/events$""")
    private val REVIEW_EVENT = Regex("""\bevent\s*:\s*[A-Z${'$'}]""")
    private const val SUBMITTING_A_REVIEW = "submitting a review is the user's to do from Amethyst; if they asked you to, call ${RepositoryToolServer.REVIEW}"
    private const val UNREADABLE = "a GraphQL request Amethyst can't read"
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
        val p = path.substringBefore('?').trimEnd('/')
        val read = method == "GET" || method == "HEAD"
        if (p == "/graphql") {
            if (method != "POST") return null
            val request = jsonObject(body)
            val query = ((request?.get("query") as? JsonPrimitive)?.content ?: return UNREADABLE).replace(STRINGS_AND_COMMENTS, " ")
            val mutations = mutationsIn(query) ?: return UNREADABLE
            // Without an event it is a draft only the user sees; with one, it is their verdict.
            if ("submitPullRequestReview" in mutations) return SUBMITTING_A_REVIEW
            if ("addPullRequestReview" in mutations && (REVIEW_EVENT.containsMatchIn(query) || hasEvent(request["variables"]))) return SUBMITTING_A_REVIEW
            return mutations.firstOrNull { it !in ALLOWED_MUTATIONS }?.let { "$it is the user's to do from Amethyst" }
        }
        val repo = REPO_PATH.matchEntire(p)
        if (repo == null) return if (read) null else "only pull requests and issues of this workstream's repositories are written from a container"
        val owner = repo.groupValues[1].lowercase()
        val name = repo.groupValues[2].lowercase()
        val rest = repo.groupValues[3]
        if (read) return null
        // What follows reads the path: one spelled another way would get past it.
        if ('%' in p || "//" in p || "/." in rest) return "a path Amethyst can't read"
        // Never anywhere, so said first: the reason the agent should read.
        if (method == "DELETE") return "deleting is the user's to do from Amethyst; for a branch, if they asked you to, call ${RepositoryToolServer.DELETE_BRANCH}"
        if (rest.endsWith("/merge")) return "merging is the user's to do from Amethyst; if they asked you to, call ${MergeToolServer.MERGE}"
        if (REVIEW_SUBMITTED.matches(rest) || (REVIEWS.matches(rest) && jsonObject(body).let { it == null || hasEvent(it) })) return SUBMITTING_A_REVIEW
        val inScope = "$owner/$name" in repos || (owner == login?.lowercase() && repos.any { it.substringAfter('/') == name })
        if (!inScope) return "GitHub access to $owner/$name is not enabled for this workstream"
        if (!WRITABLE.matches(rest)) return "only pull requests and issues are written from a container"
        return null
    }

    /**
     * Every mutation [query] (without its strings and comments) asks for: a request may hold
     * several, under any alias and after other definitions. Null when a fragment holds some, or
     * the braces don't add up.
     */
    private fun mutationsIn(query: String): List<String>? {
        val found = ArrayList<String>()
        var braces = 0
        var parentheses = 0
        // The first word of the definition being read: what follows it is only its name.
        var definition: String? = null
        TOKEN.findAll(query).forEach { match ->
            val token = match.value
            when {
                token == "(" -> {
                    parentheses++
                }

                token == ")" -> {
                    parentheses--
                }

                parentheses > 0 -> {}

                token == "{" -> {
                    braces++
                }

                token == "}" -> {
                    if (--braces == 0) definition = null
                }

                braces == 0 -> {
                    if (definition == null) definition = token
                }

                braces > 1 || definition != "mutation" -> {}

                token == "..." -> {
                    return null
                }

                !token.startsWith("@") && !token.endsWith(":") -> {
                    found.add(token)
                }
            }
            if (braces < 0 || parentheses < 0) return null
        }
        return found.takeIf { braces == 0 && parentheses == 0 }
    }

    /** Whether [json] sets an `event`, at any depth. */
    private fun hasEvent(json: JsonElement?): Boolean =
        when (json) {
            is JsonObject -> json.any { (key, value) -> (key == "event" && value != JsonNull) || hasEvent(value) }
            is JsonArray -> json.any(::hasEvent)
            else -> false
        }

    private fun jsonObject(body: ByteArray?): JsonObject? =
        try {
            json.parseToJsonElement(String(body ?: return null)) as? JsonObject
        } catch (_: IllegalArgumentException) {
            null
        }
}
