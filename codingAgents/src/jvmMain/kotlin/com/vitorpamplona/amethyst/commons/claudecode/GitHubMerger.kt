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

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import java.io.File

/**
 * Merges GitHub pull requests with the user's own `gh`, at the commit the user approved
 * (`--match-head-commit`): one pushed to since is refused by GitHub. Never `--admin`, so the
 * branch's protection rules hold.
 */
class GitHubMerger(
    private val gh: () -> File? = { GitHubPullRequests.find() },
    /** It was merged: for the workstream that keeps the pull request's state. */
    private val onMerged: (PullRequestInfo) -> Unit = {},
) : PullRequestMerger {
    override fun handles(reference: String) = PULL_URL.matches(reference)

    override suspend fun plan(
        reference: String,
        method: String?,
    ): MergePlan {
        val match = PULL_URL.matchEntire(reference) ?: return MergePlan.Refused("$reference is not a GitHub pull request's URL.")
        val repo = match.groupValues[1]
        // Rebuilt from its parts: nothing else of what the agent wrote reaches gh.
        val url = "https://github.com/$repo/pull/${match.groupValues[2]}"
        val program = gh() ?: return MergePlan.Refused("the GitHub CLI (gh) is not installed on this computer.")
        val viewed = run(program, "pr", "view", url, "--json", FIELDS)
        val pr = objectIn(viewed) ?: return MergePlan.Refused("gh could not read $url: ${viewed.output.trim().takeLast(REASON_CHARS)}")

        val state = pr.text("state")
        if (state != "OPEN") return MergePlan.Refused("$url is ${state?.lowercase() ?: "not open"}.")
        if ((pr["isDraft"] as? JsonPrimitive)?.booleanOrNull == true) return MergePlan.Refused("$url is a draft. The user marks it ready first.")
        val base = pr.text("baseRefName").orEmpty()
        if (pr.text("mergeable") == "CONFLICTING") return MergePlan.Refused("$url has conflicts with $base. Resolve them on its branch, push, and ask again.")
        val head = pr.text("headRefOid")?.takeIf { it.isNotBlank() } ?: return MergePlan.Refused("gh did not say which commit $url is at.")

        val chosen = method ?: defaultMethod(program, repo)
        val checks = Checks.of(pr["statusCheckRollup"] as? JsonArray)
        val author = (pr["author"] as? JsonObject)?.text("login").orEmpty()
        val card =
            cardOf(
                phrase(CardKey.MERGE_INTO, verbatim(pr.text("title").orEmpty()), verbatim(base), verbatim("$repo #${match.groupValues[2]}")),
                phrase(CardKey.MERGE_BY, verbatim(author), verbatim(head.take(SHORT_SHA))),
                phrase(CardKey.MERGE_METHOD, verbatim(chosen)),
                if (checks.total > 0) phrase(CardKey.MERGE_CHECKS, verbatim("${checks.passed}"), verbatim("${checks.failed}"), verbatim("${checks.running}")) else null,
                if (pr.text("reviewDecision") == "CHANGES_REQUESTED") phrase(CardKey.MERGE_CHANGES_REQUESTED) else null,
            )
        return MergePlan.Ready(card) { merge(program, url, chosen, head) }
    }

    private suspend fun merge(
        program: File,
        url: String,
        method: String,
        head: String,
    ): MergeOutcome {
        val merged = run(program, "pr", "merge", url, "--$method", "--match-head-commit", head)
        // Asked again rather than read off gh's words: a repository with a merge queue only queues it.
        val now = objectIn(run(program, "pr", "view", url, "--json", "url,state,title,number,isDraft,mergeCommit"))
        if (now?.text("state") == "MERGED") {
            onMerged(PullRequestInfo(url, "MERGED", isDraft = false, title = now.text("title"), number = (now["number"] as? JsonPrimitive)?.intOrNull))
            val commit = (now["mergeCommit"] as? JsonObject)?.text("oid")?.take(SHORT_SHA)
            return MergeOutcome.Merged("Merged $url ($method${commit?.let { ", as $it" }.orEmpty()}). Its branch was left in place.")
        }
        if (merged.code != 0) return MergeOutcome.Failed("GitHub refused it: ${merged.output.trim().takeLast(REASON_CHARS)}")
        return MergeOutcome.Merged("GitHub took the request but $url is not merged yet (a merge queue or a required check holds it): ${merged.output.trim().takeLast(REASON_CHARS)}")
    }

    /** The method GitHub's own button starts on for this user, when the repository still allows it. */
    private suspend fun defaultMethod(
        program: File,
        repo: String,
    ): String {
        val settings = objectIn(run(program, "repo", "view", repo, "--json", "viewerDefaultMergeMethod,mergeCommitAllowed,squashMergeAllowed,rebaseMergeAllowed")) ?: return "merge"

        fun allowed(field: String) = (settings[field] as? JsonPrimitive)?.booleanOrNull != false
        val methods =
            listOfNotNull(
                "merge".takeIf { allowed("mergeCommitAllowed") },
                "squash".takeIf { allowed("squashMergeAllowed") },
                "rebase".takeIf { allowed("rebaseMergeAllowed") },
            )
        return settings.text("viewerDefaultMergeMethod")?.lowercase()?.takeIf { it in methods } ?: methods.firstOrNull() ?: "merge"
    }

    /** From the home folder, not the session's: that one may live in a container, which has no sign-in. */
    private suspend fun run(
        program: File,
        vararg args: String,
    ): GitWorkspace.Result =
        withContext(Dispatchers.IO) {
            GitHubPullRequests.runGh(File(System.getProperty("user.home")), listOf(program.path) + args, TIMEOUT_SECONDS)
        }

    private fun objectIn(result: GitWorkspace.Result): JsonObject? {
        val start = result.output.indexOf('{')
        if (result.code != 0 || start < 0) return null
        return try {
            Json.parseToJsonElement(result.output.substring(start)) as? JsonObject
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    /** How a pull request's checks stand: check runs (a status and a conclusion) and the older commit statuses (a state). */
    internal class Checks(
        val passed: Int,
        val failed: Int,
        val running: Int,
    ) {
        val total get() = passed + failed + running

        companion object {
            private val PASSED = setOf("SUCCESS", "NEUTRAL", "SKIPPED")
            private val RUNNING = setOf("PENDING", "EXPECTED")

            fun of(rollup: JsonArray?): Checks {
                var passed = 0
                var failed = 0
                var running = 0
                rollup.orEmpty().filterIsInstance<JsonObject>().forEach { check ->
                    fun text(key: String) = (check[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
                    val status = text("status")
                    val result = text("conclusion")?.ifEmpty { null } ?: text("state")
                    when {
                        status != null && status != "COMPLETED" -> running++
                        result in PASSED -> passed++
                        result == null || result in RUNNING -> running++
                        else -> failed++
                    }
                }
                return Checks(passed, failed, running)
            }
        }
    }

    companion object {
        private val PULL_URL = Regex("""https://(?:www\.)?github\.com/([A-Za-z0-9][A-Za-z0-9-]*/[A-Za-z0-9_.-]+)/pull/(\d+)(?:[/?#].*)?""")
        private const val FIELDS = "state,isDraft,title,baseRefName,headRefOid,mergeable,reviewDecision,statusCheckRollup,author"
        private const val TIMEOUT_SECONDS = 120L
        private const val REASON_CHARS = 1_000
        private const val SHORT_SHA = 8
    }
}
