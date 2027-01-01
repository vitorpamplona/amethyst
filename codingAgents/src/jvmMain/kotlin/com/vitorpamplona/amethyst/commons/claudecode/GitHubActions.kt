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

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import java.io.File

/**
 * [RepositoryToolServer]'s actions on GitHub, with the user's own `gh`. Each one reads what it
 * would change for the card, and checks it again after the yes when it may have moved meanwhile.
 * What the agent gave is matched against what each field may hold before `gh` sees it.
 */
class GitHubActions(
    private val gh: () -> File? = { GitHubPullRequests.find() },
    /** It was closed here: for the workstream that keeps the pull request's state. */
    private val onClosed: (PullRequestInfo) -> Unit = {},
) {
    fun isPullRequest(reference: String) = GitHubMerger.PULL_URL.matches(reference)

    fun isRepository(reference: String) = REPO.matches(reference)

    /** A pull request's or an issue's URL: what [comment] takes. */
    fun isItem(reference: String) = ITEM_URL.matches(reference.trim())

    /** Comments on a pull request or issue as the user, with their `gh`. */
    suspend fun comment(
        reference: String,
        body: String,
    ): RepositoryAction {
        val match = ITEM_URL.matchEntire(reference.trim()) ?: throw ActionRefused("$reference is not a GitHub pull request's or issue's URL.")
        val repo = match.groupValues[1]
        val kind = if (match.groupValues[2] == "pull") "pr" else "issue"
        val number = match.groupValues[3]
        val url = "https://github.com/$repo/${match.groupValues[2]}/$number"
        val title = read(kind, "view", url, "--json", "title").text("title").orEmpty()
        return RepositoryAction(cardOf(phrase(CardKey.REPOSITORY_COMMENT, verbatim(title), verbatim("$repo #$number")), quoted(body))) {
            act(kind, "comment", url, "--body=$body")
            "Commented on $url."
        }
    }

    private class Pull(
        val repo: String,
        val number: String,
        val url: String,
        val title: String,
        val base: String,
        val head: String,
        val state: String,
    ) {
        val name get() = "$repo #$number"
    }

    private suspend fun open(reference: String): Pull {
        val match = GitHubMerger.PULL_URL.matchEntire(reference) ?: throw ActionRefused("$reference is not a GitHub pull request's URL.")
        val repo = match.groupValues[1]
        val number = match.groupValues[2]
        val url = "https://github.com/$repo/pull/$number"
        val pr = read("pr", "view", url, "--json", "state,title,baseRefName,headRefOid")
        val state = pr.text("state").orEmpty()
        if (state != "OPEN") throw ActionRefused("$url is ${state.lowercase().ifEmpty { "not open" }}.")
        val head = pr.text("headRefOid")?.ifBlank { null } ?: throw ActionRefused("gh did not say which commit $url is at.")
        return Pull(repo, number, url, pr.text("title").orEmpty(), pr.text("baseRefName").orEmpty(), head, state)
    }

    suspend fun close(
        reference: String,
        comment: String?,
    ): RepositoryAction {
        val pr = open(reference)
        return RepositoryAction(cardOf(phrase(CardKey.REPOSITORY_CLOSE, verbatim(pr.title), verbatim(pr.name)), comment?.let { quoted(it) })) {
            act(*listOfNotNull("pr", "close", pr.url, comment?.let { "--comment=$it" }).toTypedArray())
            onClosed(PullRequestInfo(pr.url, "CLOSED", isDraft = false, title = pr.title, number = pr.number.toIntOrNull()))
            "Closed ${pr.url}. Its branch was left in place."
        }
    }

    suspend fun review(
        reference: String,
        verdict: String,
        body: String?,
    ): RepositoryAction {
        if (body == null && verdict != "approve") throw ActionRefused("GitHub wants a body with it.")
        val pr = open(reference)
        val (key, event) =
            when (verdict) {
                "approve" -> CardKey.REPOSITORY_APPROVE to "APPROVE"
                "request_changes" -> CardKey.REPOSITORY_REQUEST_CHANGES to "REQUEST_CHANGES"
                else -> CardKey.REPOSITORY_REVIEW_COMMENT to "COMMENT"
            }
        return RepositoryAction(cardOf(phrase(key, verbatim(pr.title), verbatim(pr.name), verbatim(short(pr.head))), body?.let { quoted(it) })) {
            // GitHub files a review under the commit it names even when the branch has moved on.
            if (open(pr.url).head != pr.head) throw ActionRefused("${pr.url} got new commits while the user was deciding. Review them and ask again.")
            // `-f`, not `-F`: that one would read a file for a value that starts with @.
            act(*listOfNotNull("api", "-X", "POST", "repos/${pr.repo}/pulls/${pr.number}/reviews", "-f", "commit_id=${pr.head}", "-f", "event=$event", body?.let { "-f" }, body?.let { "body=$it" }).toTypedArray())
            "Submitted the review ($verdict) on ${pr.url} at ${short(pr.head)}."
        }
    }

    suspend fun changeBase(
        reference: String,
        base: String,
    ): RepositoryAction {
        val to = RepositoryToolServer.refName(base)
        val pr = open(reference)
        if (pr.base == to) throw ActionRefused("${pr.url} already merges into $to.")
        return RepositoryAction(cardOf(phrase(CardKey.REPOSITORY_CHANGE_BASE, verbatim(pr.title), verbatim(pr.name), verbatim(pr.base), verbatim(to)))) {
            act("pr", "edit", pr.url, "--base", to)
            "${pr.url} now merges into $to."
        }
    }

    suspend fun controlRun(
        reference: String,
        action: String,
    ): RepositoryAction {
        val match = RUN_URL.matchEntire(reference) ?: throw ActionRefused("give the run's URL: https://github.com/owner/name/actions/runs/1")
        val repo = match.groupValues[1]
        val id = match.groupValues[2]
        val run = read("run", "view", id, "-R", repo, "--json", "status,workflowName,headBranch")
        val done = run.text("status") == "completed"
        if (action == "cancel" && done) throw ActionRefused("the run is over already.")
        if (action != "cancel" && !done) throw ActionRefused("the run is still going.")
        val (key, command) =
            when (action) {
                "cancel" -> CardKey.REPOSITORY_CI_CANCEL to listOf("run", "cancel", id, "-R", repo)
                "rerun_failed" -> CardKey.REPOSITORY_CI_RERUN_FAILED to listOf("run", "rerun", id, "--failed", "-R", repo)
                else -> CardKey.REPOSITORY_CI_RERUN to listOf("run", "rerun", id, "-R", repo)
            }
        return RepositoryAction(cardOf(phrase(key, verbatim(run.text("workflowName").orEmpty()), verbatim(repo), verbatim(run.text("headBranch").orEmpty())))) {
            act(*command.toTypedArray())
            "Done: $action of https://github.com/$repo/actions/runs/$id."
        }
    }

    suspend fun startWorkflow(
        repository: String,
        workflow: String,
        ref: String?,
        inputs: Map<String, String>,
    ): RepositoryAction {
        val repo = repoOf(repository)
        if (!WORKFLOW.matches(workflow)) throw ActionRefused("give the workflow's file name, like ci.yml.")
        inputs.keys.firstOrNull { !INPUT.matches(it) }?.let { throw ActionRefused("$it is not a workflow input's name.") }
        val on = ref?.let(RepositoryToolServer::refName) ?: defaultBranch(repo)
        val card =
            cardOf(
                phrase(CardKey.REPOSITORY_CI_START, verbatim(workflow), verbatim(repo), verbatim(on)),
                if (inputs.isEmpty()) null else phrase(CardKey.REPOSITORY_DETAILS, itemsOf(inputs.map { (key, value) -> "$key=$value" })),
            )
        return RepositoryAction(card) {
            act(*(listOf("workflow", "run", workflow, "-R", repo, "--ref", on) + inputs.flatMap { (key, value) -> listOf("-f", "$key=$value") }).toTypedArray())
            "Started $workflow on $on in $repo. gh run list -R $repo shows it in a moment."
        }
    }

    suspend fun release(
        repository: String,
        tag: String,
        target: String?,
        title: String?,
        notes: String?,
        draft: Boolean,
        prerelease: Boolean,
    ): RepositoryAction {
        val repo = repoOf(repository)
        val name = RepositoryToolServer.refName(tag)
        val tagged = tagCommit(repo, name)
        if (tagged != null && target != null && commitOf(repo, target) != tagged) throw ActionRefused("the tag $name exists already, at ${short(tagged)}. Leave target out to release it.")
        val commit = tagged ?: commitOf(repo, target ?: defaultBranch(repo))
        val card =
            cardOf(
                phrase(CardKey.REPOSITORY_RELEASE, verbatim(name), verbatim(repo), verbatim(short(commit))),
                if (draft) phrase(CardKey.REPOSITORY_RELEASE_DRAFT) else null,
                if (prerelease) phrase(CardKey.REPOSITORY_RELEASE_PRERELEASE) else null,
                title?.let { quoted(it) },
                notes?.let { quoted(it) },
            )
        return RepositoryAction(card) {
            // GitHub ignores the target when the tag exists: one made or moved meanwhile would be released instead.
            if (tagCommit(repo, name) != tagged) throw ActionRefused("the tag $name changed while the user was deciding. Ask again.")
            val made =
                act(
                    *listOfNotNull(
                        "release",
                        "create",
                        name,
                        "-R",
                        repo,
                        "--target=$commit".takeIf { tagged == null },
                        "--verify-tag".takeIf { tagged != null },
                        "--title=${title ?: name}",
                        "--notes=${notes.orEmpty()}",
                        "--draft".takeIf { draft },
                        "--prerelease".takeIf { prerelease },
                    ).toTypedArray(),
                )
            "Created the release $name of $repo at ${short(commit)}${if (draft) ", as a draft" else ""}: ${made.output.trim()}"
        }
    }

    suspend fun tag(
        repository: String,
        tag: String,
        target: String,
    ): RepositoryAction {
        val repo = repoOf(repository)
        val name = RepositoryToolServer.refName(tag)
        val (existing, commit) =
            coroutineScope {
                val existing = async { tagCommit(repo, name) }
                val commit = async { commitOf(repo, target) }
                existing.await() to commit.await()
            }
        if (existing != null) throw ActionRefused("the tag $name exists already, at ${short(existing)}.")
        return RepositoryAction(cardOf(phrase(CardKey.REPOSITORY_TAG, verbatim(name), verbatim(repo), verbatim(short(commit))))) {
            act("api", "-X", "POST", "repos/$repo/git/refs", "-f", "ref=refs/tags/$name", "-f", "sha=$commit")
            "Created the tag $name of $repo at $commit."
        }
    }

    suspend fun deleteBranch(
        repository: String,
        branch: String,
    ): RepositoryAction {
        val repo = repoOf(repository)
        val name = RepositoryToolServer.refName(branch)
        val (default, tip, closed) =
            coroutineScope {
                val default = async { defaultBranch(repo) }
                val tip = async { branchCommit(repo, name) }
                val closed = async { closedWith(repo, name) }
                Triple(default.await(), tip.await(), closed.await())
            }
        if (name == default) throw ActionRefused("$name is the default branch of $repo.")
        if (tip == null) throw ActionRefused("$repo has no branch $name.")
        if (closed.isNotEmpty()) throw ActionRefused("deleting $name would close ${closed.joinToString()}. Merge or close that first.")
        val ahead = (Gh.objectIn(Gh.run(program(), "api", "repos/$repo/compare/$default...$tip", "--jq", "{ahead_by}"))?.get("ahead_by") as? JsonPrimitive)?.intOrNull
        val card =
            cardOf(
                phrase(CardKey.REPOSITORY_DELETE_BRANCH, verbatim(name), verbatim(repo), verbatim(short(tip))),
                if (ahead == 0) null else phrase(CardKey.REPOSITORY_UNMERGED, verbatim(default), verbatim(ahead?.toString() ?: "?")),
            )
        return RepositoryAction(card) {
            if (branchCommit(repo, name) != tip) throw ActionRefused("$name moved while the user was deciding. Ask again.")
            closedWith(repo, name).firstOrNull()?.let { throw ActionRefused("deleting $name would close $it, opened while the user was deciding.") }
            act("api", "-X", "DELETE", "repos/$repo/git/refs/heads/$name")
            "Deleted the branch $name of $repo. It was at $tip: a branch made there brings it back."
        }
    }

    fun create(
        repository: String,
        public: Boolean,
        description: String?,
    ): RepositoryAction {
        val repo = repoOf(repository)
        val key = if (public) CardKey.REPOSITORY_CREATE_PUBLIC else CardKey.REPOSITORY_CREATE_PRIVATE
        return RepositoryAction(cardOf(phrase(key, verbatim(repo)), description?.let { quoted(it) })) {
            act(*listOfNotNull("repo", "create", repo, if (public) "--public" else "--private", description?.let { "--description=$it" }).toTypedArray())
            "Created https://github.com/$repo, ${if (public) "public" else "private"} and empty."
        }
    }

    suspend fun fork(
        repository: String,
        organization: String?,
    ): RepositoryAction {
        val repo = repoOf(repository)
        if (organization != null && !OWNER.matches(organization)) throw ActionRefused("$organization is not an organization's name.")
        val into = organization ?: value("api", "user", "--jq", ".login")
        return RepositoryAction(cardOf(phrase(CardKey.REPOSITORY_FORK, verbatim(repo), verbatim(into)))) {
            val forked = act(*listOfNotNull("repo", "fork", repo, "--clone=false", organization?.let { "--org=$it" }).toTypedArray())
            "Forked $repo into $into. ${forked.output.trim()}".trim()
        }
    }

    suspend fun syncFork(
        repository: String,
        branch: String?,
    ): RepositoryAction {
        val repo = repoOf(repository)
        val info = read("api", "repos/$repo", "--jq", "{parent: .parent.full_name, branch: .default_branch}")
        val parent = info.text("parent") ?: throw ActionRefused("$repo is not a fork.")
        val name = RepositoryToolServer.refName(branch ?: info.text("branch").orEmpty())
        return RepositoryAction(cardOf(phrase(CardKey.REPOSITORY_SYNC, verbatim(name), verbatim(repo), verbatim(parent)))) {
            // Without --force, gh refuses a branch with commits of its own rather than drop them.
            act("repo", "sync", repo, "--branch", name)
            "$name of $repo is up to date with $parent."
        }
    }

    private fun program() = gh() ?: throw ActionRefused("the GitHub CLI (gh) is not installed on this computer.")

    private fun repoOf(reference: String): String {
        val repo = REPO.matchEntire(reference)?.groupValues?.get(1)
        if (repo == null || repo.substringAfter('/').all { it == '.' }) throw ActionRefused("$reference is not a GitHub repository: give owner/name.")
        return repo
    }

    /** The open pull requests GitHub closes with [branch]: from it and into it, but not a fork's of the same name. */
    private suspend fun closedWith(
        repo: String,
        branch: String,
    ): List<String> =
        coroutineScope {
            val from = async { openPulls(repo, "--head", branch, "select(.isCrossRepository | not) | ") }
            openPulls(repo, "--base", branch) + from.await()
        }

    private suspend fun openPulls(
        repo: String,
        side: String,
        branch: String,
        only: String = "",
    ): List<String> {
        val result = Gh.run(program(), "pr", "list", "-R", repo, "--state", "open", side, branch, "--json", "url,isCrossRepository", "--jq", ".[] | $only.url")
        if (result.code != 0) throw ActionRefused("gh could not list the pull requests of $branch: ${Gh.reason(result)}")
        return result.output.lines().filter { it.isNotBlank() }
    }

    private suspend fun read(vararg args: String): JsonObject {
        val result = Gh.run(program(), *args)
        return Gh.objectIn(result) ?: throw ActionRefused("gh could not read it: ${Gh.reason(result)}")
    }

    private suspend fun value(vararg args: String): String {
        val result = Gh.run(program(), *args)
        val text = result.output.trim()
        if (result.code != 0 || text.isEmpty()) throw ActionRefused("gh could not read it: ${Gh.reason(result)}")
        return text
    }

    private suspend fun act(vararg args: String): GitWorkspace.Result {
        val result = Gh.run(program(), *args)
        if (result.code != 0) throw ActionRefused("GitHub refused it: ${Gh.reason(result)}")
        return result
    }

    private suspend fun defaultBranch(repo: String) = value("api", "repos/$repo", "--jq", ".default_branch")

    /** The full id of the commit a branch, tag or id names. */
    private suspend fun commitOf(
        repo: String,
        ref: String,
    ): String = value("api", "repos/$repo/commits/${RepositoryToolServer.refName(ref)}", "--jq", ".sha").also { if (!SHA.matches(it)) throw ActionRefused("gh did not say which commit $ref is.") }

    private suspend fun branchCommit(
        repo: String,
        branch: String,
    ): String? = refCommit(repo, "heads/$branch")

    /** The commit a tag leads to, an annotated one's too; null when there is no such tag. */
    private suspend fun tagCommit(
        repo: String,
        tag: String,
    ): String? = if (refCommit(repo, "tags/$tag") == null) null else commitOf(repo, "tags/$tag")

    /** What [ref] points at; null only when GitHub says it doesn't exist, so a network failure is never read as that. */
    private suspend fun refCommit(
        repo: String,
        ref: String,
    ): String? {
        val result = Gh.run(program(), "api", "repos/$repo/git/ref/$ref", "--jq", "{sha: .object.sha}")
        return Gh.objectIn(result)?.text("sha") ?: if ("HTTP 404" in result.output) null else throw ActionRefused("gh could not read $ref: ${Gh.reason(result)}")
    }

    companion object {
        private const val REPO_NAME = "[A-Za-z0-9][A-Za-z0-9-]*/[A-Za-z0-9_.-]+"
        private val REPO = Regex("(?:https://(?:www\\.)?github\\.com/)?($REPO_NAME?)(?:\\.git)?/?")
        private val ITEM_URL = Regex("https://(?:www\\.)?github\\.com/($REPO_NAME)/(pull|issues)/(\\d+)/?")
        private val RUN_URL = Regex("https://(?:www\\.)?github\\.com/($REPO_NAME)/actions/runs/(\\d+)(?:[/?#].*)?")
        private val WORKFLOW = Regex("[A-Za-z0-9_][A-Za-z0-9_.-]*\\.ya?ml")
        private val INPUT = Regex("[A-Za-z0-9_][A-Za-z0-9_-]*")
        private val OWNER = Regex("[A-Za-z0-9][A-Za-z0-9-]*")
        private val SHA = Regex("[0-9a-f]{40}")

        private fun short(commit: String) = commit.take(8)
    }
}
