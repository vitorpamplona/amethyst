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

import kotlinx.serialization.Serializable
import java.io.File

/**
 * What an agent session may push, fixed by the app when the session first starts and never read
 * from the repository at push time, where the session could change it.
 */
@Serializable
data class PushScope(
    /** The URLs of the remotes the repositories had when the session started, push URLs as git rewrites them. */
    val urls: Set<String>,
    /** The session's own branches: they may be rewritten. */
    val ownBranches: Set<String>,
    /** Branches no push may touch: each remote's default branch, `main` and `master`. */
    val protectedBranches: Set<String>,
    /** Branches the session started on that a remote already had: they only move forward. */
    val forwardBranches: Set<String> = emptySet(),
)

/** Where the scope each session first started with is kept, by session id, so its later starts reuse it. */
interface PushScopeStore {
    fun load(sessionId: String): PushScope?

    fun save(
        sessionId: String,
        scope: PushScope,
    )

    companion object {
        /** Keeps nothing: every start captures again. */
        val NONE =
            object : PushScopeStore {
                override fun load(sessionId: String): PushScope? = null

                override fun save(
                    sessionId: String,
                    scope: PushScope,
                ) {}
            }
    }
}

/**
 * The guard on an agent session's pushes: a pre-push hook that git runs from config passed in
 * the session's environment (config hooks, git 2.54+), beside the repository's own hooks.
 *
 * A push goes only to a URL in [PushScope.urls], never to a `nostr://` remote (git-remote-nostr
 * signs and publishes the repository's state, or a proposal, with the user's key). Of what it
 * pushes, only branches pass: the session's own ([PushScope.ownBranches]) in any way but
 * deletion, the branch it started on that a remote already had ([PushScope.forwardBranches])
 * and branches named [AGENT_BRANCH_PREFIXES] only forward. Tags, deletions, other
 * refs, other branches and the protected ones are refused.
 *
 * The script is the hook's command itself, with the scope written into it: there is no file
 * the session could rewrite to turn the guard off, and nothing it reads from the repository.
 *
 * It guards against a push by mistake, not against an agent set on it: one that clears the
 * environment (`env -u GIT_CONFIG_COUNT`), passes `--no-verify` or its own `-c` config, or
 * pushes through a script or a token skips it. The command rules ([SessionCommandGuard]) catch
 * the common spellings of those; nothing in an agent's own shell can stop all of them.
 */
object PushGuard {
    /** Branch names the app gives agents' branches (workstreams, worktrees): new ones may be pushed. */
    val AGENT_BRANCH_PREFIXES = listOf("agent/", "claude/")

    /** How a session's pushes are guarded: the environment to start it with, and what the agent is told. */
    class PushRules(
        val environment: Map<String, String>,
        /** False when git couldn't run the guard and every push is blocked ([ClaudeChat.noPushEnvironment]). */
        val guarded: Boolean,
        val scope: PushScope? = null,
        /** Folders to put first on the session's PATH: the git the guard was checked with. */
        val pathFirst: List<File> = emptyList(),
    ) {
        /** Appended to the session's instructions, so the agent knows what it may push before it tries. */
        val note: String
            get() =
                if (!guarded) {
                    "Pushing is blocked in this session: this git can't run Amethyst's push guard (it needs git 2.54 or newer). " +
                        "Leave the push to the user; don't work around it."
                } else {
                    val own = scope?.ownBranches.orEmpty()
                    val forward = scope?.forwardBranches.orEmpty()
                    buildString {
                        append("Pushes in this session go through Amethyst's push guard. ")
                        if (own.isNotEmpty()) append("You may push your branch (${own.joinToString(", ")}), force included, ")
                        if (forward.isNotEmpty()) append("push ${forward.joinToString(", ")} forward only, ")
                        append("or a new branch named ${AGENT_BRANCH_PREFIXES.joinToString(" or ") { "$it…" }} (forward only), ")
                        append("to the remotes this session started with. ")
                        append("Tags, deleting branches, the default branch, other branches and nostr:// remotes are the user's; don't work around the guard.")
                    }
                }
    }

    /**
     * The scope of the session [sessionId]: the one this chat already started it with
     * ([remembered]), else the one [store] kept from its first start, else a new [capture], kept
     * for its later starts. A respawn (resume, crash, idle close, app restart) never captures
     * again, so a branch the session moved to after it started never becomes its own.
     */
    fun scopeFor(
        remembered: PushScope?,
        sessionId: String?,
        store: PushScopeStore,
        capture: () -> PushScope,
    ): PushScope {
        if (remembered != null) return remembered
        sessionId?.let { store.load(it) }?.let { return it }
        return capture().also { scope -> sessionId?.let { store.save(it, scope) } }
    }

    /** The `git` a process started with [path] runs: the first one on it, as the app's own git calls find it. */
    fun gitOnPath(path: String?): File? =
        path
            .orEmpty()
            .split(File.pathSeparator)
            .filter { it.isNotBlank() }
            .firstNotNullOfOrNull { dir -> listOf("git", "git.exe").map { File(dir, it) }.firstOrNull { it.isFile && it.canExecute() } }

    /**
     * What [repos] may push to now: their remotes' URLs, and their branches. In a workstream
     * ([workspace]) the branches are the ones the app made for it, new to the remotes. Elsewhere,
     * each repository's branch as the session starts on it, unless it is a default branch: the
     * session's own when no remote has it yet, else it only moves forward. The remotes are asked
     * themselves (`ls-remote --symref`), not their copy in the clone, which a past session could
     * have repointed; when none answers, the branch only moves forward. Blocks on git, and on the
     * network for that check: call it off the main thread, once per session ([scopeFor]).
     */
    fun capture(
        repos: List<File>,
        workspace: AgentWorkspace? = null,
    ): PushScope {
        val urls = LinkedHashSet<String>()
        val protected = linkedSetOf("main", "master")
        workspace?.repos?.forEach { protected += it.baseBranch }
        val remoteUrls = HashMap<File, List<String>>()
        for (repo in repos) {
            val remotes = lines(GitWorkspace.git(repo, "remote"))
            val repoUrls =
                remotes.flatMap { remote ->
                    lines(GitWorkspace.git(repo, "remote", "get-url", "--all", "--", remote)) +
                        lines(GitWorkspace.git(repo, "remote", "get-url", "--push", "--all", "--", remote))
                }
            remoteUrls[repo] = repoUrls.distinct()
            urls += repoUrls
            remotes.forEach { remote ->
                lines(GitWorkspace.git(repo, "symbolic-ref", "-q", "--short", "refs/remotes/$remote/HEAD")).forEach { protected += it.removePrefix("$remote/") }
            }
        }
        if (workspace != null) {
            return PushScope(
                urls,
                workspace.repos
                    .map { it.branch }
                    .filter { it !in protected }
                    .toSet(),
                protected,
            )
        }
        val own = LinkedHashSet<String>()
        val forward = LinkedHashSet<String>()
        for (repo in repos) {
            val branch = lines(GitWorkspace.git(repo, "branch", "--show-current")).firstOrNull() ?: continue
            if (branch in protected) continue
            val seen = askRemotes(repo, remoteUrls[repo].orEmpty(), branch)
            if (seen != null) protected += seen.defaults
            when {
                branch in protected -> {}

                seen != null && !seen.hasBranch -> {
                    own += branch
                }

                else -> {
                    forward += branch
                }
            }
        }
        return PushScope(urls, own, protected, forward - own)
    }

    /**
     * [scope] with [repo] (cloned at [clone]) added, as the user grants it: its remotes become
     * pushable, its branch the session's own, and its base and its remotes' default branches
     * protected. [capture] would make the same from scratch; a session's scope is never captured
     * again ([scopeFor]), so a repository added later is granted here.
     */
    fun extend(
        scope: PushScope,
        clone: File,
        repo: WorkspaceRepo,
    ): PushScope {
        val added = capture(listOf(clone), AgentWorkspace(id = "", title = "", dir = clone.parent.orEmpty(), repos = listOf(repo), createdAt = 0))
        val protected = scope.protectedBranches + added.protectedBranches
        return scope.copy(
            urls = scope.urls + added.urls,
            ownBranches = scope.ownBranches + added.ownBranches.filter { it !in protected },
            protectedBranches = protected,
        )
    }

    /** What the git servers said: their default branches, and whether any has the branch asked about. */
    private class RemoteAnswer(
        val defaults: Set<String>,
        val hasBranch: Boolean,
    )

    /** Asks each git server among [urls] for its default branch and for [branch]; null when none answered. */
    private fun askRemotes(
        repo: File,
        urls: List<String>,
        branch: String,
    ): RemoteAnswer? {
        // A nostr remote's helper would go to relays; its pushes are refused anyway.
        val servers = urls.filter { !it.startsWith("nostr:") }
        var answered = false
        var hasBranch = false
        val defaults = HashSet<String>()
        for (url in servers) {
            val result = GitWorkspace.run(repo, listOf("git", "ls-remote", "--symref", "--", url, "HEAD", "refs/heads/$branch"), timeoutSeconds = 20, noLoginWindow = true)
            if (result.code != 0) continue
            answered = true
            result.output.lines().forEach { line ->
                SYMREF_HEAD.matchEntire(line.trim())?.let { defaults += it.groupValues[1] }
                if (line.substringAfter('\t', "").trim() == "refs/heads/$branch") hasBranch = true
            }
        }
        return if (answered) RemoteAnswer(defaults, hasBranch) else null
    }

    private val SYMREF_HEAD = Regex("ref: refs/heads/(\\S+)\\s+HEAD")

    private fun lines(output: String?): List<String> =
        output
            .orEmpty()
            .lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }

    /**
     * Git config, through the environment, that runs [script] for [scope] before each of the
     * session's pushes. Without config hooks (an older git, or no repository in [repos] to ask)
     * every push is blocked instead ([ClaudeChat.noPushEnvironment]). Turning the event off in the
     * repository's config doesn't help the session: this config is read after it.
     */
    fun environment(
        parent: Map<String, String> = System.getenv(),
        repos: List<File>,
        scope: PushScope,
        /** A second pre-push hook, after the guard: the repositories' own agent push hooks ([RepoAgentHooks.gitHookScript]). */
        repoHooks: String? = null,
    ): PushRules {
        if (!configHooksWork(repos)) {
            return PushRules(ClaudeChat.noPushEnvironment(parent, repos.flatMap { GitWorkspace.remoteUrls(it) }.distinct()), guarded = false)
        }
        val n = parent["GIT_CONFIG_COUNT"]?.toIntOrNull()?.coerceAtLeast(0) ?: 0
        val entries =
            listOf(
                "hook.$GUARD_NAME.command" to script(scope),
                "hook.$GUARD_NAME.event" to "pre-push",
                "hook.$GUARD_NAME.enabled" to "true",
                "hook.pre-push.enabled" to "true",
            ) +
                if (repoHooks != null) {
                    listOf(
                        "hook.$REPO_HOOKS_NAME.command" to repoHooks,
                        "hook.$REPO_HOOKS_NAME.event" to "pre-push",
                        "hook.$REPO_HOOKS_NAME.enabled" to "true",
                    )
                } else {
                    emptyList()
                }
        val environment =
            buildMap {
                put("GIT_CONFIG_COUNT", (n + entries.size).toString())
                entries.forEachIndexed { i, (key, value) ->
                    put("GIT_CONFIG_KEY_${n + i}", key)
                    put("GIT_CONFIG_VALUE_${n + i}", value)
                }
            }
        return PushRules(environment, guarded = true, scope = scope, pathFirst = listOfNotNull(gitOnPath(System.getenv("PATH"))?.parentFile))
    }

    const val GUARD_NAME = "amethyst-push-guard"
    const val REPO_HOOKS_NAME = "amethyst-repo-agent-hooks"

    /** Whether the app's git runs hooks named in config: the binary doesn't change while the app runs. */
    @Volatile
    private var configHooks: Boolean? = null

    /** Asked once, inside the first of [repos] (`git hook list` reads config only in a repository). */
    private fun configHooksWork(repos: List<File>): Boolean {
        val repo = repos.firstOrNull() ?: return false
        configHooks?.let { return it }
        val result = GitWorkspace.run(repo, listOf("git", "-c", "hook.amethyst-probe.command=true", "-c", "hook.amethyst-probe.event=pre-push", "hook", "list", "pre-push"))
        // A git without config hooks says `hook list` is no command, or lists nothing; a timeout says nothing.
        if (result.code < 0) return false
        val works = result.code == 0 && result.output.lines().any { it.trim() == "amethyst-probe" }
        configHooks = works
        return works
    }

    /** [values], one per line, as a single-quoted shell word; a value with a line break can't be matched by line and is left out. */
    private fun shellList(values: Collection<String>): String = "'" + values.filter { '\n' !in it && '\r' !in it }.joinToString("\n") { it.replace("'", "'\\''") } + "'"

    /**
     * The pre-push hook for [scope], run by git as `sh -c '<script> "$@"' <script> <remote> <url>`
     * with one line per ref on stdin: local ref, local id, remote ref, remote id, a zero id for a
     * ref that doesn't exist on that side. It ends in a comment, so the `"$@"` git appends is one.
     */
    internal fun script(scope: PushScope): String =
        """
        |# Amethyst's guard on an agent session's pushes (PushGuard): what it may push was fixed when it started.
        |urls=${shellList(scope.urls)}
        |own=${shellList(scope.ownBranches)}
        |forward=${shellList(scope.forwardBranches)}
        |protected=${shellList(scope.protectedBranches)}
        |url="${'$'}2"
        |listed() { printf '%s\n' "${'$'}2" | grep -Fxq -- "${'$'}1"; }
        |case "${'$'}url" in
        |nostr:*)
        |    echo "amethyst: not pushed: a push to a nostr remote signs and publishes with the user's key; that is the user's to do from the app" >&2
        |    exit 1
        |    ;;
        |esac
        |if ! listed "${'$'}url" "${'$'}urls"; then
        |    echo "amethyst: not pushed: ${'$'}url is not a remote this session started with" >&2
        |    exit 1
        |fi
        |zero=${'$'}(git hash-object --stdin </dev/null | tr '0-9a-f' '0')
        |status=0
        |refuse() {
        |    echo "amethyst: not pushed: ${'$'}1" >&2
        |    status=1
        |}
        |while read -r local_ref local_oid remote_ref remote_oid; do
        |    case "${'$'}remote_ref" in
        |    refs/heads/*) branch=${'$'}{remote_ref#refs/heads/} ;;
        |    refs/tags/*) refuse "${'$'}remote_ref: publishing a tag is the user's to do; if they asked you to, call create_tag"; continue ;;
        |    *) refuse "${'$'}remote_ref: only branches are pushed"; continue ;;
        |    esac
        |    if [ "${'$'}local_oid" = "${'$'}zero" ]; then
        |        refuse "${'$'}branch: deleting a branch is the user's to do; if they asked you to, call delete_branch"
        |    elif listed "${'$'}branch" "${'$'}protected"; then
        |        refuse "${'$'}branch: the default branch only moves by the user's hand"
        |    elif listed "${'$'}branch" "${'$'}own"; then
        |        :
        |    elif listed "${'$'}branch" "${'$'}forward"; then
        |        if [ "${'$'}remote_oid" != "${'$'}zero" ] && ! git merge-base --is-ancestor "${'$'}remote_oid" "${'$'}local_oid" 2>/dev/null; then
        |            refuse "${'$'}branch: the remote had it before this session started, so it only moves forward"
        |        fi
        |    else
        |        case "${'$'}branch" in
        |        ${AGENT_BRANCH_PREFIXES.joinToString(" | ") { "$it*" }})
        |            if [ "${'$'}remote_oid" != "${'$'}zero" ] && ! git merge-base --is-ancestor "${'$'}remote_oid" "${'$'}local_oid" 2>/dev/null; then
        |                refuse "${'$'}branch: not this session's branch, so it only moves forward"
        |            fi
        |            ;;
        |        *) refuse "${'$'}branch: not this session's branch; push yours or a new ${AGENT_BRANCH_PREFIXES.joinToString(" or ") { "$it…" }} branch" ;;
        |        esac
        |    fi
        |done
        |exit "${'$'}status"
        |#
        """.trimMargin()
}
