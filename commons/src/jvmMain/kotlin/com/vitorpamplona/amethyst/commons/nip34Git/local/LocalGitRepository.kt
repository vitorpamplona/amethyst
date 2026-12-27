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
package com.vitorpamplona.amethyst.commons.nip34Git.local

import com.vitorpamplona.amethyst.commons.nip34Git.state.PEELED_SUFFIX
import com.vitorpamplona.quartz.nip34Git.state.GitRepositoryStateEvent
import com.vitorpamplona.quartz.nip34Git.state.tags.RefTag
import java.io.File

/**
 * One checkout on this computer. Everything named by an event (a branch, a tag, a commit) is checked
 * before git sees it, and only refs of this class's own are ever overwritten or removed: the
 * user's branches, tags, remotes, index and files change only where a method says so.
 */
class LocalGitRepository(
    private val git: GitRunner,
    val dir: File,
) {
    // --- reading

    /** Whether it holds no ref at all, as after `git init`. */
    fun isEmpty(): Boolean = git.line(dir, "for-each-ref", "--count=1") == null

    fun currentBranch(): String? = git.line(dir, "symbolic-ref", "--short", "-q", "HEAD")

    /** The commit [rev] resolves to, or null (an unborn branch, a name that isn't there). */
    fun commitOf(rev: String): String? = git.line(dir, "rev-parse", "--verify", "--quiet", "--end-of-options", "$rev^{commit}")

    fun hasCommit(oid: String): Boolean = GitSafety.isCommitId(oid) && git.run(dir, "cat-file", "-e", "$oid^{commit}").ok

    /** The type of each of [oids] that is here, asked in one go: a state can list thousands. */
    private fun typesOf(oids: Collection<String>): Map<String, String> {
        val valid = oids.filter(GitSafety::isCommitId).distinct()
        if (valid.isEmpty()) return emptyMap()
        return git
            .run(dir, listOf("cat-file", "--batch-check=%(objectname) %(objecttype)"), null, valid.joinToString("\n", postfix = "\n"))
            .stdout
            .lineSequence()
            .map { it.split(' ') }
            .filter { it.size == 2 && it[1] != "missing" }
            .associate { it[0] to it[1] }
    }

    /** Points each ref at its object: together, or one by one when a pair of them can't both exist. The ones written. */
    private fun writeRefs(refs: Map<String, String>): Set<String> {
        if (refs.isEmpty()) return emptySet()
        val script = refs.entries.joinToString("") { "update ${it.key} ${it.value}\n" }
        if (git.run(dir, listOf("update-ref", "--no-deref", "--stdin"), null, script).ok) return refs.keys
        return refs.filter { (ref, oid) -> git.run(dir, "update-ref", "--no-deref", ref, oid).ok }.keys
    }

    fun isAncestor(
        ancestor: String,
        descendant: String,
    ): Boolean = git.run(dir, "merge-base", "--is-ancestor", ancestor, descendant).ok

    /** How many commits [local] has that [other] doesn't, and the reverse. */
    fun aheadBehind(
        local: String,
        other: String,
    ): Pair<Int, Int>? {
        val counts = git.line(dir, "rev-list", "--left-right", "--count", "$local...$other", "--")?.split(WHITESPACE)?.map { it.toIntOrNull() }
        return if (counts?.size == 2) (counts[0] ?: return null) to (counts[1] ?: return null) else null
    }

    fun config(key: String): String? = git.line(dir, "config", "--get", key)

    /** Whether the history was cut when it was cloned, which hides its first commit. */
    fun isShallow(): Boolean = git.line(dir, "rev-parse", "--is-shallow-repository") == "true"

    /** The first commit of the mainline, or null when there is none yet. */
    fun rootCommit(): String? = git.line(dir, "rev-list", "--max-parents=0", "--first-parent", "HEAD", "--")?.lines()?.lastOrNull { it.isNotBlank() }

    /** Whether tracked files or the index differ from HEAD. */
    fun isDirty(): Boolean = git.line(dir, "status", "--porcelain", "--untracked-files=no") != null

    /**
     * The branches and tags a state event lists. nak keeps the refs it last fetched as branches under
     * `refs/heads/nip34/`: they are its bookkeeping, never published.
     */
    fun publishableRefs(): List<RefTag> =
        git
            .run(dir, "for-each-ref", "--format=%(objectname) %(refname)", "refs/heads", "refs/tags")
            .stdout
            .lineSequence()
            .mapNotNull { line ->
                val name = line.substringAfter(' ', "").trim()
                if (name.isEmpty() || name.startsWith(NAK_BOOKKEEPING)) null else RefTag(name, line.substringBefore(' '), emptyList())
            }.toList()

    fun isBranchName(name: String): Boolean = !name.startsWith("-") && git.run(dir, "check-ref-format", "--branch", name).ok

    /** The files a stopped merge, rebase or am left with conflicts. */
    fun conflictedFiles(): List<String> =
        git
            .run(dir, "diff", "--name-only", "--diff-filter=U", "-z")
            .stdout
            .split('\u0000')
            .filter { it.isNotEmpty() }

    /**
     * What the user has begun here and not finished (a merge, a rebase or `git am`, a cherry-pick, a
     * revert), or null. Moving the branch now would mix the two up.
     */
    fun unfinished(): String? {
        val paths =
            git
                .line(dir, "rev-parse", *IN_PROGRESS.keys.flatMap { listOf("--git-path", it) }.toTypedArray())
                ?.lines()
                .orEmpty()
        return IN_PROGRESS.values
            .zip(paths)
            .firstOrNull { (_, path) -> dir.resolve(path).exists() }
            ?.first
            ?: "conflicts".takeIf { conflictedFiles().isNotEmpty() }
    }

    // --- remotes

    fun remotes(): Map<String, String> =
        git
            .run(dir, "config", "--local", "--get-regexp", "^remote\\..*\\.url$")
            .stdout
            .lineSequence()
            .filter { ' ' in it }
            .associate {
                it
                    .substringBefore(' ')
                    .removePrefix("remote.")
                    .removeSuffix(".url") to it.substringAfter(' ').trim()
            }

    /** Makes this checkout's managed remotes [wanted]; see [GitManagedRemotes]. */
    fun reconcileRemotes(wanted: List<GitManagedRemote>): GitManagedRemotes.Plan {
        val plan = GitManagedRemotes.plan(wanted, remotes())
        plan.remove.forEach { git.run(dir, "remote", "remove", it).orThrow("remote remove $it") }
        plan.add.forEach { addRemote(it) }
        plan.setUrl.forEach { git.run(dir, "remote", "set-url", it.name, "--", it.url).orThrow("remote set-url ${it.name}") }
        return plan
    }

    /**
     * Adds [remote] with its tags left out: a plain `git fetch` would copy every tag one server
     * offers into `refs/tags`, where it looks as good as a signed one.
     */
    fun addRemote(remote: GitManagedRemote) {
        git.run(dir, "remote", "add", "--no-tags", remote.name, "--", remote.url).orThrow("remote add ${remote.name}")
    }

    // --- fetching

    /**
     * Copies [remote]'s branches to its remote-tracking refs and its tags to a private place.
     * [authorization] signs a header for a private repository: a new one for every attempt, since it
     * expires within a minute.
     */
    suspend fun fetch(
        remote: GitManagedRemote,
        timeoutSeconds: Long? = null,
        showProgress: Boolean = true,
        activity: GitActivity? = null,
        authorization: (suspend (String) -> String?)? = null,
    ): GitOutput {
        val args =
            buildList {
                // --progress: git keeps its meter to itself when stderr is a pipe, and it is what tells that the server answers.
                addAll(listOf("fetch", "--progress", "--no-tags", "--no-write-fetch-head", "--no-recurse-submodules", "--no-auto-maintenance"))
                // A remote of the user's own keeps the branches its server dropped.
                if (GitManagedRemotes.isManaged(remote.name)) add("--prune")
                add("--")
                add(remote.url)
                add("+refs/heads/*:refs/remotes/${remote.name}/*")
                add("+refs/tags/*:${GitManagedRemotes.SERVER_TAGS}${remote.name}/*")
            }

        suspend fun once(): GitOutput {
            val network = GitNetwork(remote.url, authorization?.invoke(remote.url), timeoutSeconds, showProgress, activity)
            return blockingGit { git.run(dir, args, network, null) }
        }
        val first = once()
        val last = if (!first.ok && authorization != null && first.stderr.isUnauthorized()) once() else first
        return if (last.ok) last else git.explainRewrite(dir, remote.url, last)
    }

    /** The branch the server's own HEAD names, for a repository whose maintainers signed none. */
    suspend fun serverHead(
        remote: GitManagedRemote,
        authorization: (suspend (String) -> String?)? = null,
    ): String? {
        val network = GitNetwork(remote.url, authorization?.invoke(remote.url), HEAD_TIMEOUT_SECONDS)
        return blockingGit { git.run(dir, listOf("ls-remote", "--symref", "--", remote.url, "HEAD"), network, null) }
            .takeIf { it.ok }
            ?.stdout
            ?.lineSequence()
            ?.firstOrNull { it.startsWith("ref: refs/heads/") }
            ?.removePrefix("ref: refs/heads/")
            ?.substringBefore('\t')
            ?.trim()
    }

    // --- what the maintainers signed

    class SignedBranch(
        val name: String,
        val commit: String,
        /** Whether the commit is here; when not, no server that answered had it. */
        val present: Boolean,
    )

    class SignedTag(
        val name: String,
        val oid: String,
        val outcome: Outcome,
    ) {
        enum class Outcome { CREATED, CURRENT, REPLACED, KEPT_LOCAL, MISSING, INVALID }
    }

    class Signed(
        val branches: List<SignedBranch>,
        val tags: List<SignedTag>,
        /** Tags a server has that the maintainers signed differently or not at all; none reached `refs/tags`. */
        val unsignedTags: List<String>,
    )

    /**
     * Writes [state]'s branch tips to `refs/remotes/nostr-state/` and its tags to `refs/tags`, each
     * only when its object is here. A tag of the user's that differs is kept unless [force]. Without a
     * state nothing is known to be signed or dropped, so what was recorded before stays.
     */
    fun recordSigned(
        state: GitRepositoryStateEvent?,
        force: Boolean = false,
    ): Signed {
        val listed =
            state
                ?.refs()
                .orEmpty()
                .filterNot { it.name.endsWith(PEELED_SUFFIX) }
                .distinctBy { it.name }
        val types = typesOf(listed.map { it.commit })

        val signedBranches = listed.filter { it.kind == RefTag.Kind.BRANCH }
        val tips =
            signedBranches
                .filter { types[it.commit] == "commit" }
                .associate { GitManagedRemotes.SIGNED_TIPS + it.shortName to it.commit }
                .filterKeys(::isRefName)
        val recorded = refsUnder(GitManagedRemotes.SIGNED_TIPS)
        // Stale ones first: `a` and `a/b` can't both exist.
        if (state != null) (recorded.keys - tips.keys).forEach { git.run(dir, "update-ref", "--no-deref", "-d", it) }
        writeRefs(tips.filter { recorded[it.key] != it.value })
        val branches = signedBranches.map { SignedBranch(it.shortName, it.commit, types[it.commit] == "commit") }

        val signedTags = listed.filter { it.kind == RefTag.Kind.TAG }
        val local = refsUnder(RefTag.PREFIX_TAGS)
        val outcomes = signedTags.associateWith { outcomeOf(it, local[it.name], it.commit in types, force) }
        val written = writeRefs(outcomes.filterValues { it == SignedTag.Outcome.CREATED || it == SignedTag.Outcome.REPLACED }.keys.associate { it.name to it.commit })
        val tags =
            outcomes.map { (tag, outcome) ->
                val failed = (outcome == SignedTag.Outcome.CREATED || outcome == SignedTag.Outcome.REPLACED) && tag.name !in written
                SignedTag(tag.shortName, tag.commit, if (failed) SignedTag.Outcome.INVALID else outcome)
            }

        val signedOids = signedTags.associate { it.shortName to it.commit }
        val remoteNames = remotes().keys.sortedByDescending { it.length }
        val unsigned =
            refsUnder(GitManagedRemotes.SERVER_TAGS)
                .mapNotNull { (ref, oid) -> tagNameOf(ref, remoteNames)?.takeIf { signedOids[it] != oid } }
                .distinct()
                .sorted()
        return Signed(branches, tags, unsigned)
    }

    private fun outcomeOf(
        tag: RefTag,
        local: String?,
        present: Boolean,
        force: Boolean,
    ): SignedTag.Outcome =
        when {
            // First: most tags of most fetches, and a tag that is here has a valid name.
            local == tag.commit -> SignedTag.Outcome.CURRENT

            !GitSafety.isCommitId(tag.commit) || !isRefName(tag.name) -> SignedTag.Outcome.INVALID

            local != null && !force -> SignedTag.Outcome.KEPT_LOCAL

            !present -> SignedTag.Outcome.MISSING

            local == null -> SignedTag.Outcome.CREATED

            else -> SignedTag.Outcome.REPLACED
        }

    /** `refs/nostr-server-tags/<remote>/<tag>`, where both may hold slashes: the remote is one that is configured. */
    private fun tagNameOf(
        ref: String,
        remoteNames: List<String>,
    ): String? {
        val rest = ref.removePrefix(GitManagedRemotes.SERVER_TAGS)
        return remoteNames.firstOrNull { rest.startsWith("$it/") }?.let { rest.removePrefix("$it/") }
    }

    /** The plain names pass here; git itself judges the rest. */
    private fun isRefName(ref: String): Boolean =
        ref.length <= MAX_REF_LENGTH &&
            (isPlainRef(ref) || (ref.none { it.isWhitespace() || it.isISOControl() } && git.run(dir, "check-ref-format", ref).ok))

    /** No regex: a repeated group may overflow the stack on a long name. */
    private fun isPlainRef(ref: String): Boolean =
        ref.startsWith("refs/") &&
            ref.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it in "_-./" } &&
            ".." !in ref &&
            ref.split('/').all { it.isNotEmpty() && it.first() != '.' && it.last() != '.' && !it.endsWith(".lock") }

    private fun refsUnder(prefix: String): Map<String, String> =
        git
            .run(dir, "for-each-ref", "--format=%(objectname) %(refname)", prefix.trimEnd('/'))
            .stdout
            .lineSequence()
            .filter { ' ' in it }
            .associate { it.substringAfter(' ').trim() to it.substringBefore(' ') }

    // --- moving the user's branches

    enum class Strategy { FF_ONLY, MERGE, NO_FF, REBASE, REBASE_MERGES }

    /** What the user's own `pull.*` settings ask for when no flag does, for [branch]. */
    fun configuredStrategy(branch: String): Strategy? {
        val rebase = config("branch.$branch.rebase") ?: config("pull.rebase")
        when (rebase?.lowercase()) {
            null, "false", "no", "off", "0" -> Unit
            "merges", "m" -> return Strategy.REBASE_MERGES
            else -> return Strategy.REBASE
        }
        return when (config("pull.ff")?.lowercase()) {
            "only" -> Strategy.FF_ONLY
            "false", "no", "off", "0" -> Strategy.NO_FF
            null -> if (rebase != null) Strategy.MERGE else null
            else -> Strategy.MERGE
        }
    }

    /** Merges or rebases the current branch onto [commit]. A stopped one is left for the user to finish, as git does. */
    fun integrate(
        commit: String,
        strategy: Strategy,
    ): GitOutput =
        when (strategy) {
            Strategy.FF_ONLY -> git.run(dir, "merge", "--ff-only", commit)
            Strategy.MERGE -> git.run(dir, "merge", "--ff", "--no-edit", commit)
            Strategy.NO_FF -> git.run(dir, "merge", "--no-ff", "--no-edit", commit)
            Strategy.REBASE -> git.run(dir, "rebase", commit)
            Strategy.REBASE_MERGES -> git.run(dir, "rebase", "--rebase-merges", commit)
        }

    /** Moves [branch], which must not be checked out in any worktree, forward to [commit]. */
    fun fastForward(
        branch: String,
        commit: String,
    ): GitOutput = git.run(dir, "branch", "--force", "--no-track", branch, commit)

    /** Checks [commit] out on [branch] in a new clone, following the same branch of [upstream]. */
    fun checkOut(
        branch: String,
        commit: String,
        upstream: GitManagedRemote?,
    ) {
        git.run(dir, "checkout", "-q", "--no-recurse-submodules", "-B", branch, commit, "--").orThrow("checkout $branch")
        if (upstream != null) {
            git.run(dir, "config", "branch.$branch.remote", upstream.name).orThrow("config branch.$branch.remote")
            git.run(dir, "config", "branch.$branch.merge", "refs/heads/$branch").orThrow("config branch.$branch.merge")
        }
    }

    private fun String.isUnauthorized() = contains(" 401") || contains("Authentication failed") || contains("could not read Username")

    companion object {
        private const val NAK_BOOKKEEPING = "refs/heads/nip34/"
        private const val HEAD_TIMEOUT_SECONDS = 60L

        /** A ref is a file, and no system here takes a longer path. */
        private const val MAX_REF_LENGTH = 4_000

        /** What git leaves in its folder while each is going on. */
        private val IN_PROGRESS =
            linkedMapOf(
                "rebase-merge" to "rebase",
                "rebase-apply" to "rebase or git am",
                "CHERRY_PICK_HEAD" to "cherry-pick",
                "REVERT_HEAD" to "revert",
                "MERGE_HEAD" to "merge",
            )
        private val WHITESPACE = Regex("\\s+")

        /** A new repository in [dir] whose first branch is [branch]. */
        fun init(
            git: GitRunner,
            dir: File,
            branch: String?,
            sha256: Boolean = false,
        ): LocalGitRepository {
            val args =
                buildList {
                    add("init")
                    add("-q")
                    if (branch != null) addAll(listOf("-b", branch))
                    if (sha256) add("--object-format=sha256")
                }
            git.run(dir, *args.toTypedArray()).orThrow("init")
            return LocalGitRepository(git, dir)
        }
    }
}
