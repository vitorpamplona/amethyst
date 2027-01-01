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

import java.io.File

/**
 * A Nostr repository's checkout outside the workstreams (a folder the user cloned with ngit, or
 * from the Propose screen) seen as a workstream of one repository, so the agent working there
 * publishes the same way ([PublishToolServer]): signed with the user's Amethyst account, never
 * with ngit's or amy's own key, which the session's guard refuses ([SessionCommandGuard]).
 */
object NostrCheckouts {
    /** The id every such stand-in has: no record in [AgentWorkspaces] holds it. */
    const val ID_PREFIX = "checkout:"

    /**
     * Whether [dir] is in a git checkout that names a Nostr repository, from its git config file
     * alone: cheap enough to ask when a chat opens. [workspace] reads it properly.
     */
    fun mayBe(dir: File): Boolean {
        val config = configOf(dir) ?: return false
        val text = runCatching { config.readText() }.getOrNull() ?: return false
        return "nostr://" in text || "${GitWorkspace.KEY_REPO} =" in text || "${GitWorkspace.KEY_REPO}=" in text
    }

    /** The git config file of the checkout [dir] is in, a worktree's being its main checkout's. */
    private fun configOf(dir: File): File? {
        var at: File? = dir.absoluteFile
        while (at != null) {
            val git = File(at, ".git")
            if (git.isDirectory) return File(git, "config")
            if (git.isFile) {
                val gitDir =
                    runCatching { git.readText() }
                        .getOrNull()
                        ?.lineSequence()
                        ?.firstOrNull { it.startsWith("gitdir:") }
                        ?.removePrefix("gitdir:")
                        ?.trim()
                        ?.let { File(it).let { f -> if (f.isAbsolute) f else File(at, it) } } ?: return null
                val common = File(gitDir, "commondir").takeIf { it.isFile }?.let { runCatching { it.readText().trim() }.getOrNull() }
                val shared = common?.let { File(it).let { f -> if (f.isAbsolute) f else File(gitDir, it) } } ?: gitDir
                return File(shared, "config")
            }
            at = at.parentFile
        }
        return null
    }

    /**
     * The checkout [dir] is in, as a workstream of its one repository on the branch checked out
     * now: its `origin`, the Nostr repository its branch or a `nostr://` remote names, and the
     * proposal the branch is linked to, if any, as open. Null outside a checkout, on a detached
     * HEAD, or for one that is no Nostr repository.
     */
    fun workspace(dir: File): AgentWorkspace? {
        val top =
            GitWorkspace
                .git(dir, "rev-parse", "--show-toplevel")
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.let(::File) ?: return null
        val branch = GitWorkspace.git(top, "symbolic-ref", "--quiet", "--short", "HEAD")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val nostr =
            NostrRepoRef.fromConfig(GitWorkspace.git(top, "config", "--get", "branch.$branch.${GitWorkspace.KEY_REPO}")?.trim())
                ?: GitWorkspace.nostrRemoteRepo(top)
                ?: return null
        val url = GitWorkspace.git(top, "remote", "get-url", "origin")?.trim().orEmpty()
        val base =
            GitWorkspace
                .git(top, "symbolic-ref", "--quiet", "--short", "refs/remotes/origin/HEAD")
                ?.trim()
                ?.removePrefix("origin/")
                ?.takeIf { it.isNotEmpty() }
                ?: listOf("main", "master").firstOrNull { GitWorkspace.git(top, "rev-parse", "--verify", "--quiet", "refs/remotes/origin/$it") != null }
                ?: "main"

        fun linked(key: String) = GitWorkspace.git(top, "config", "--get", "branch.$branch.$key")?.trim()?.takeIf { it.isNotEmpty() }
        // Taken as open: no record holds their state here. Publishing to one that ended finds out,
        // drops the link and says so ([NostrProposalPublisher.Result.Ended], the GitHub update's check).
        val open = linked(GitWorkspace.KEY_PROPOSAL)?.let(NostrProposalPublisher::urlOf) ?: linked(GitWorkspace.KEY_GITHUB_PR)
        val repo = WorkspaceRepo(url, top.name, base, branch, nostr.toConfig())
        return AgentWorkspace(
            id = ID_PREFIX + top.path,
            title = top.name,
            dir = top.parentFile?.path ?: return null,
            repos = listOf(repo),
            createdAt = 0,
            pullRequests = open?.let { mapOf(repo.name to SavedPullRequest(it, "OPEN")) }.orEmpty(),
        )
    }

    /** What the agent in such a checkout is told: where its proposals go. */
    fun brief(workspace: AgentWorkspace): String {
        val repo = workspace.repos.single()
        return buildString {
            append("This checkout (${repo.name}/, on branch ${repo.branch}, from ${repo.baseBranch}) is ")
            append(AgentWorkspace.placeOf(repo) ?: "on GitHub")
            workspace.pullRequests[repo.name]?.let { append(if (NostrProposalPublisher.isNostr(it.url)) "; its branch's Nostr proposal: ${it.url}" else "; its branch's pull request: ${it.url}") }
            append(
                ". Proposals here are NIP-34 events signed with the user's account in Amethyst: never send one with ngit, amy or gh, which don't hold the user's key. " +
                    "Commit on a branch of your own, not ${repo.baseBranch}, before you publish.",
            )
        }
    }
}
