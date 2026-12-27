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
package com.vitorpamplona.amethyst.cli.commands

import com.vitorpamplona.amethyst.cli.Args
import com.vitorpamplona.amethyst.cli.BadArgs
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.nip34Git.local.GitManagedRemote
import com.vitorpamplona.amethyst.commons.nip34Git.local.GitManagedRemotes
import com.vitorpamplona.amethyst.commons.nip34Git.local.GitRepositoryName
import com.vitorpamplona.amethyst.commons.nip34Git.local.GitSafety
import com.vitorpamplona.amethyst.commons.nip34Git.local.GitServerFetch
import com.vitorpamplona.amethyst.commons.nip34Git.local.LocalGitCheckout
import com.vitorpamplona.amethyst.commons.nip34Git.local.LocalGitRepository
import com.vitorpamplona.amethyst.commons.nip34Git.local.fetchAll
import com.vitorpamplona.amethyst.commons.nip34Git.local.orThrow
import com.vitorpamplona.amethyst.commons.nip34Git.state.GitSignedState
import com.vitorpamplona.quartz.nip34Git.git.GitHttpAuth
import com.vitorpamplona.quartz.nip34Git.state.GitRepositoryStateEvent
import java.io.File

/**
 * `amy git clone|fetch|pull` — a local checkout of a Nostr repository, moved by the user's own `git`:
 * the servers are only where the objects come from, and the commit to be on is the one the maintainers
 * signed. A signed tip is kept as `nostr-state/<branch>`, and a tag reaches `refs/tags` only when its
 * object is the signed one. Nothing here signs or publishes.
 */
object GitCheckoutCommands {
    /** A repository's checkout at [root], fetched. */
    class Fetched(
        val servers: List<GitServerFetch>,
        val signed: LocalGitRepository.Signed,
        val added: List<String>,
        val removed: List<String>,
    ) {
        val anyServed get() = servers.any { it.error == null }

        fun fields(
            repo: GitSupport.LoadedRepository,
            state: GitRepositoryStateEvent?,
        ): Map<String, Any?> =
            mapOf(
                "repository" to repo.address.toValue(),
                "servers" to servers.map { mapOf("remote" to it.remote.name, "url" to it.remote.url, "fetched" to (it.error == null), "error" to it.error) },
                "remotes_added" to added,
                "remotes_removed" to removed,
                "state_event_id" to state?.id,
                "head" to state?.head(),
                "branches" to signed.branches.map { mapOf("name" to it.name, "commit" to it.commit, "present" to it.present) },
                "tags" to signed.tags.map { mapOf("name" to it.name, "oid" to it.oid, "outcome" to it.outcome.name.lowercase()) },
                "unsigned_tags" to signed.unsignedTags,
            ) + (if (repo.stale || !repo.statesServed) mapOf("stale" to true) else emptyMap())
    }

    /** Signs a new header for each git process: it is good for a minute only, and git can't renew it. */
    private fun authorization(
        ctx: Context,
        repo: GitSupport.LoadedRepository,
    ): (suspend (String) -> String?)? {
        if (!repo.isPrivate || ctx.anonymous) return null
        val fresh = GitHttpAuth(ctx.signer, reuseSeconds = 0)
        return { url -> fresh.header(url) }
    }

    /** Fetches [local] from every server of [repo] and records what its maintainers signed. */
    suspend fun fetchInto(
        ctx: Context,
        repo: GitSupport.LoadedRepository,
        local: LocalGitRepository,
        timeoutSeconds: Long?,
        force: Boolean,
    ): Fetched {
        val lead = repo.requireLead(repo.address.toValue())
        val existing = local.remotes()
        // A plain host the user already has as a remote (a clone's `origin`) needs no second one.
        val servers =
            GitManagedRemotes.wanted(lead, repo.confirmed).map { wanted ->
                val name = existing.entries.firstOrNull { wanted.name.startsWith(GitManagedRemotes.PLAIN) && it.value == wanted.url && !GitManagedRemotes.isManaged(it.key) }?.key
                if (name == null) wanted else GitManagedRemote(name, wanted.url)
            }
        if (servers.isEmpty()) throw GitFailure("no_servers", "${repo.address.toValue()} names no http(s) git server to fetch from")
        val plan = local.reconcileRemotes(servers.filter { GitManagedRemotes.isManaged(it.name) })
        val results = local.fetchAll(servers, timeoutSeconds, GitLocal.watched, authorization(ctx, repo))
        val signed = local.recordSigned(GitSignedState.latest(repo.states)?.event, force)
        return Fetched(results, signed, plan.add.map { it.name }, plan.remove)
    }

    private fun warn(fetched: Fetched) {
        fetched.servers.filter { it.error != null }.forEach { System.err.println("[git] warning: ${it.remote.url}: ${it.error}") }
        fetched.signed.branches
            .filterNot { it.present }
            .forEach { System.err.println("[git] warning: no server has ${it.commit.take(SHORT_ID)}…, the commit signed for ${it.name}") }
        fetched.signed.tags.filter { it.outcome == LocalGitRepository.SignedTag.Outcome.KEPT_LOCAL }.forEach {
            System.err.println("[git] warning: your tag ${it.name} differs from the signed one: kept (amy git fetch --force replaces it)")
        }
    }

    /** The checkout a verb runs in, and the repository it belongs to. */
    private class Place(
        val root: File,
        val local: LocalGitRepository,
        val repository: GitRepoArg,
    )

    private fun place(
        args: Args,
        repository: GitRepoArg?,
    ): Place {
        val dir = GitLocal.dir(args.flag("repo"))
        val checkout = LocalGitCheckout(GitLocal.git)
        val root = checkout.root(dir) ?: throw BadArgs("$dir is not in a git checkout: make one with `amy git clone`, or name it with --repo PATH")
        val repo = repository ?: GitRepoArg.optional(args) ?: throw BadArgs("this checkout names no Nostr repository: pass --repo-addr REPO")
        return Place(root, LocalGitRepository(GitLocal.git, root), repo)
    }

    /** Refuses to fetch one repository into the checkout of another: its remotes would be replaced. */
    private fun mustBelong(
        place: Place,
        locator: RepoLocator,
    ) {
        val named = LocalGitCheckout(GitLocal.git).find(place.root)?.name?.address ?: return
        if (named != locator.address) throw BadArgs("${place.root} is a checkout of ${named.toValue()}, not of ${locator.address.toValue()}")
    }

    /** `amy git fetch [REPO] [--force] [--timeout S]`. */
    suspend fun fetch(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val place = place(args, GitRepoArg.of(args))
        val force = args.bool("force")
        val timeout = args.longFlagOrNull("timeout", min = 1)
        RawEventSupport.rejectUnknown(args)

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val locator = place.repository.resolve(ctx)
            mustBelong(place, locator)
            val repo = GitSupport.load(ctx, locator, args, withStates = true)
            repo.requireLead(place.repository.text)
            val fetched = fetchInto(ctx, repo, place.local, timeout, force)
            val result = fetched.fields(repo, GitSignedState.latest(repo.states)?.event)
            if (!fetched.anyServed) return Output.error("unreachable", "no git server of the repository answered", result)
            warn(fetched)
            Output.emit(result)
            return 0
        }
    }

    /** `amy git pull [REMOTE[:LOCAL]]`: [fetch], then the branch onto the commit the maintainers signed. */
    suspend fun pull(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val refspec = args.positionalOrNull(0)
        val strategies =
            listOfNotNull(
                ("--rebase" to LocalGitRepository.Strategy.REBASE).takeIf { args.bool("rebase") },
                ("--ff-only" to LocalGitRepository.Strategy.FF_ONLY).takeIf { args.bool("ff-only") },
                ("--ff" to LocalGitRepository.Strategy.MERGE).takeIf { args.bool("ff") },
                ("--no-ff" to LocalGitRepository.Strategy.NO_FF).takeIf { args.bool("no-ff") },
            )
        val timeout = args.longFlagOrNull("timeout", min = 1)
        val place = place(args, null)
        RawEventSupport.rejectUnknown(args)
        if (strategies.size > 1) return Output.error("bad_args", strategies.joinToString(" and ") { it.first } + " exclude each other")
        val flag = strategies.firstOrNull()?.second

        val local = place.local
        val current = local.currentBranch()
        val into =
            refspec?.substringAfter(':', "")?.ifEmpty { null } ?: current
                ?: return Output.error("bad_args", "no branch is checked out: name one with REMOTE:LOCAL")
        val from = refspec?.substringBefore(':')?.ifEmpty { null } ?: local.config("branch.$into.merge")?.removePrefix("refs/heads/") ?: into
        listOf(into, from).firstOrNull { !local.isBranchName(it) }?.let { return Output.error("bad_args", "'$it' is not a branch name") }
        if (into != current && flag != null && flag != LocalGitRepository.Strategy.FF_ONLY && flag != LocalGitRepository.Strategy.MERGE) {
            return Output.error("bad_args", "$into is not checked out, so it can only be moved forward: leave out ${strategies.first().first}, or check it out first")
        }

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val locator = place.repository.resolve(ctx)
            mustBelong(place, locator)
            val repo = GitSupport.load(ctx, locator, args, withStates = true)
            repo.requireLead(place.repository.text)
            val state = GitSignedState.latest(repo.states) ?: return Output.error("not_found", "the maintainers signed no state, so there is no commit to pull")
            val commit = state.commitFor(from) ?: return Output.error("not_found", "the maintainers signed no branch $from", mapOf("branches" to state.event.branches().map { it.shortName }))
            val fetched = fetchInto(ctx, repo, local, timeout, force = false)
            warn(fetched)
            val servers = fetched.servers.map { mapOf("remote" to it.remote.name, "fetched" to (it.error == null), "error" to it.error) }
            if (!local.hasCommit(commit)) {
                return if (fetched.anyServed) {
                    Output.error("signed_commit_missing", "no server has $commit, the commit signed for $from", mapOf("branch" to from, "signed_commit" to commit, "servers" to servers))
                } else {
                    Output.error("unreachable", "no git server of the repository answered", mapOf("servers" to servers))
                }
            }
            val before = if (into == current) local.commitOf("HEAD") else local.commitOf("refs/heads/$into")
            val outcome = if (into == current) moveCurrent(local, before, commit, flag, from) else moveOther(local, into, before, commit, from)
            val after = if (into == current) local.commitOf("HEAD") else local.commitOf("refs/heads/$into")
            Output.emit(
                mapOf(
                    "branch" to into,
                    "remote_branch" to from,
                    "from" to before,
                    "to" to after,
                    "signed_commit" to commit,
                    "strategy" to outcome,
                    "updated" to (before != after),
                    "servers" to servers,
                ) + (if (repo.stale || !repo.statesServed) mapOf("stale" to true) else emptyMap()),
            )
            return 0
        }
    }

    /** Merges or rebases the checked out branch, and returns what it did. A conflict stays in the files for the user. */
    private fun moveCurrent(
        local: LocalGitRepository,
        before: String?,
        commit: String,
        flag: LocalGitRepository.Strategy?,
        from: String,
    ): String {
        if (before != null && local.isAncestor(commit, before)) return "up-to-date"
        val forward = before == null || local.isAncestor(before, commit)
        val chosen = flag ?: local.currentBranch()?.let { local.configuredStrategy(it) }
        val strategy = chosen ?: LocalGitRepository.Strategy.FF_ONLY
        if (!forward && strategy == LocalGitRepository.Strategy.FF_ONLY) throw diverged(local, "HEAD", commit, from)
        val output = local.integrate(commit, strategy)
        if (!output.ok) {
            val conflicts = local.conflictedFiles()
            val said = (output.stdout + output.stderr).trim()
            if (conflicts.isEmpty()) throw GitFailure("pull_failed", "git could not move the branch: ${output.reason()}", mapOf("git_output" to said))
            val how = if (strategy == LocalGitRepository.Strategy.REBASE || strategy == LocalGitRepository.Strategy.REBASE_MERGES) "git rebase" else "git merge"
            throw GitFailure(
                "merge_conflict",
                "conflicts in ${conflicts.joinToString(", ")}: resolve them and run `$how --continue`, or `$how --abort`",
                mapOf("conflicts" to conflicts, "strategy" to nameOf(strategy), "signed_commit" to commit, "git_output" to said),
            )
        }
        return if (forward && strategy != LocalGitRepository.Strategy.NO_FF) "fast-forward" else nameOf(strategy)
    }

    /** A branch that isn't checked out has no files to merge in, so it only moves forward. */
    private fun moveOther(
        local: LocalGitRepository,
        branch: String,
        before: String?,
        commit: String,
        from: String,
    ): String {
        if (before != null && local.isAncestor(commit, before)) return "up-to-date"
        if (before != null && !local.isAncestor(before, commit)) throw diverged(local, "refs/heads/$branch", commit, from)
        local.fastForward(branch, commit).orThrow("branch $branch")
        return "fast-forward"
    }

    private fun diverged(
        local: LocalGitRepository,
        mine: String,
        commit: String,
        from: String,
    ): GitFailure {
        val counts = local.aheadBehind(mine, commit)
        return GitFailure(
            "not_fast_forward",
            "your branch and the signed $from have diverged: check it out and choose with --rebase, --ff (merge) or --no-ff",
            mapOf("signed_commit" to commit, "ahead" to counts?.first, "behind" to counts?.second),
        )
    }

    private fun nameOf(strategy: LocalGitRepository.Strategy) = strategy.name.lowercase().replace('_', '-')

    /** `amy git clone REPO|URL [DIR]`. */
    suspend fun clone(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val source = args.positional(0, "repository")
        val folder = args.positionalOrNull(1)
        val unverified = args.bool("unverified")
        val timeout = args.longFlagOrNull("timeout", min = 1)
        RawEventSupport.rejectUnknown(args)

        val url = source.takeIf { it.startsWith("http://") || it.startsWith("https://") }
        val name = if (url == null) GitRepositoryName.parse(source) ?: throw BadArgs("${GitRepoArg.EXPECTED}, or an http(s) URL, got '$source'") else null
        if (url != null && !GitSafety.isHttpUrl(url)) throw BadArgs("not a plain http(s) URL (one with a login in it is refused): use `git clone`")
        val dir = GitLocal.dir(null).resolve(folder ?: folderFor(name?.identifier ?: url.orEmpty().trimEnd('/').substringAfterLast('/'))).normalize()
        if (dir.exists() && (!dir.isDirectory || dir.list().orEmpty().isNotEmpty())) return Output.error("bad_args", "$dir already exists and is not empty")
        // Before anything is made: a missing git leaves nothing behind.
        GitLocal.git.version

        val isNew = !dir.exists()
        if (isNew && !dir.mkdirs()) return Output.error("bad_args", "could not create $dir")
        var done = false
        try {
            val result = if (url != null) cloneUrl(dir, url, timeout) else cloneRepository(dataDir, args, dir, source, checkNotNull(name), timeout, unverified)
            done = true
            Output.emit(result)
            return 0
        } finally {
            // Only what this run made: the folder was new, or empty.
            if (!done) {
                dir.listFiles().orEmpty().forEach { it.deleteRecursively() }
                if (isNew && !dir.delete() && dir.exists()) System.err.println("[git] warning: could not remove $dir")
            }
        }
    }

    private suspend fun cloneRepository(
        dataDir: DataDir,
        args: Args,
        dir: File,
        source: String,
        name: GitRepositoryName,
        timeout: Long?,
        unverified: Boolean,
    ): Map<String, Any?> =
        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val git = GitLocal.git
            val repo = GitSupport.load(ctx, GitRepoArg.locator(ctx, name), args, withStates = true)
            val lead = repo.requireLead(source)
            val state = GitSignedState.latest(repo.states)
            val wanted = GitManagedRemotes.wanted(lead, repo.confirmed)
            if (wanted.isEmpty()) throw GitFailure("no_servers", "${repo.address.toValue()} names no http(s) git server to clone from")
            val sha256 =
                state
                    ?.event
                    ?.refs()
                    .orEmpty()
                    .any { it.commit.length == SHA256_HEX }
            val local = LocalGitRepository.init(git, dir, null, sha256)
            val headers = authorization(ctx, repo)

            // On GRASP servers every one is fetched; plain hosts hold copies, so the first that answers is `origin`.
            val servers = ArrayList<GitServerFetch>()
            if (wanted.first().name.startsWith(GitManagedRemotes.PLAIN)) {
                for (mirror in wanted) {
                    val origin = GitManagedRemote(ORIGIN, mirror.url)
                    val fetched = local.fetchAll(listOf(origin), timeout, GitLocal.watched).single()
                    servers += fetched
                    if (fetched.error == null) {
                        local.addRemote(origin)
                        break
                    }
                }
            } else {
                local.reconcileRemotes(wanted)
                servers += local.fetchAll(wanted, timeout, GitLocal.watched, headers)
            }
            val serverFields = servers.map { mapOf("remote" to it.remote.name, "url" to it.remote.url, "fetched" to (it.error == null), "error" to it.error) }
            val answered = servers.filter { it.error == null }.map { it.remote }
            if (answered.isEmpty()) throw GitFailure("unreachable", "no git server of the repository answered", mapOf("servers" to serverFields))
            val signed = local.recordSigned(state?.event)
            warn(Fetched(servers, signed, emptyList(), emptyList()))

            val branch = (state?.headBranch ?: answered.firstNotNullOfOrNull { local.serverHead(it, headers) })?.takeIf(local::isBranchName)
            val expected = branch?.let { state?.commitFor(it) }
            val here = expected?.takeIf(local::hasCommit)
            if (expected != null && here == null && !unverified) {
                throw GitFailure(
                    "signed_commit_missing",
                    "no server has $expected, the commit the maintainers signed for $branch (--unverified checks out what the servers have)",
                    mapOf("branch" to branch, "signed_commit" to expected, "servers" to serverFields),
                )
            }
            val tip = here ?: branch?.let { name -> answered.firstNotNullOfOrNull { local.commitOf("refs/remotes/${it.name}/$name") } }
            if (here == null && tip != null) System.err.println("[git] warning: the maintainers signed no commit for $branch that a server has: this is what a server says, unverified")
            if (branch != null && tip != null) local.checkOut(branch, tip, answered.first())
            LocalGitCheckout(git).write(dir, lead)
            mapOf(
                "dir" to dir.path,
                "address" to repo.address.toValue(),
                "branch" to branch,
                "commit" to tip,
                "verified" to (here != null),
                "state_event_id" to state?.event?.id,
                "remotes" to local.remotes().keys.sorted(),
                "servers" to serverFields,
                "tags" to signed.tags.map { mapOf("name" to it.name, "oid" to it.oid, "outcome" to it.outcome.name.lowercase()) },
            ) + (if (repo.stale || !repo.statesServed) mapOf("stale" to true) else emptyMap())
        }

    /** A git server's own URL: nobody signed anything about it. */
    private suspend fun cloneUrl(
        dir: File,
        url: String,
        timeout: Long?,
    ): Map<String, Any?> {
        val local = LocalGitRepository.init(GitLocal.git, dir, null)
        val origin = GitManagedRemote(ORIGIN, url)
        val fetched = local.fetchAll(listOf(origin), timeout, GitLocal.watched).single()
        if (fetched.error != null) throw GitFailure("unreachable", "$url: ${fetched.error}")
        local.addRemote(origin)
        val branch = local.serverHead(origin)?.takeIf(local::isBranchName)
        val tip = branch?.let { local.commitOf("refs/remotes/$ORIGIN/$it") }
        if (branch != null && tip != null) local.checkOut(branch, tip, origin)
        return mapOf("dir" to dir.path, "address" to null, "branch" to branch, "commit" to tip, "verified" to false, "remotes" to listOf(ORIGIN))
    }

    /** A folder name from [identifier], which whoever announced the repository chose. */
    internal fun folderFor(identifier: String): String {
        val name =
            identifier
                .removeSuffix(".git")
                .map { if (it.isISOControl() || it in "/\\:*?\"<>|") '-' else it }
                .joinToString("")
                .trim()
                .trimStart('-', '.')
                .trimEnd('.')
                .take(MAX_FOLDER)
        if (name.isEmpty()) throw BadArgs("the repository's name '$identifier' makes no folder name: pass DIR")
        return name
    }

    private const val ORIGIN = "origin"
    private const val SHORT_ID = 10
    private const val SHA256_HEX = 64
    private const val MAX_FOLDER = 100
}
