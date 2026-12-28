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
import com.vitorpamplona.amethyst.cli.CliFailure
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.nip34Git.local.GitRepositoryName
import com.vitorpamplona.amethyst.commons.nip34Git.local.GitSafety
import com.vitorpamplona.amethyst.commons.nip34Git.state.GitCurrentState
import com.vitorpamplona.amethyst.commons.nip34Git.state.GitRefNames
import com.vitorpamplona.amethyst.commons.nip34Git.state.GitRepositoryRefs
import com.vitorpamplona.amethyst.commons.nip34Git.state.GitSignedState
import com.vitorpamplona.amethyst.commons.nip34Git.state.PEELED_SUFFIX
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip34Git.git.OkHttpGitTransport
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent
import com.vitorpamplona.quartz.nip34Git.state.GitRepositoryStateEvent
import com.vitorpamplona.quartz.nip34Git.state.tags.RefTag

/**
 * `amy git state|refs|push-ref|tag|delete-branch` — a repository's branches, tags and HEAD as its
 * maintainers signed them (kind 30618).
 *
 * `state` signs a change on top of the newest state; `push-ref`, `tag` and `delete-branch` also move the
 * ref on the repository's GRASP servers, which must already hold the commit ([GitRepositoryRefs]). All
 * of them stop unless every relay of the repository says there is no newer state
 * ([GitSupport.requireCurrent]).
 */
object GitStateCommands {
    /** A repository as typed; a plain word is one of the caller's own identifiers. */
    internal class Named(
        private val ownIdentifier: String?,
        private val repoArg: GitRepoArg?,
    ) {
        suspend fun resolve(ctx: Context): RepoLocator = repoArg?.resolve(ctx) ?: RepoLocator(Address(GitRepositoryEvent.KIND, ctx.identity.pubKeyHex, ownIdentifier.orEmpty()))
    }

    internal fun named(args: Args): Named {
        val word = args.positionalOrNull(0)
        val own = word?.takeIf { GitRepositoryName.parse(it) == null && !GitRepositoryName.looksLikeOne(it) }
        return Named(own, if (own == null) GitRepoArg.of(args) else null)
    }

    suspend fun refs(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val named = named(args)
        RawEventSupport.rejectUnknown(args)
        return read(dataDir, named, args)
    }

    private suspend fun read(
        dataDir: DataDir,
        named: Named,
        args: Args,
    ): Int =
        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val locator = named.resolve(ctx)
            val address = locator.address
            // Its owner's states are there to read even when no announcement says who else signs them.
            val owners = statesOf(address.pubKeyHex, address.dTag)
            val repo = GitSupport.load(ctx, locator, args, withStates = true, extraFilters = listOf(owners))
            val states = if (repo.lead == null) ctx.store.query<GitRepositoryStateEvent>(owners) else repo.states
            val state =
                GitSignedState.latest(states)?.event
                    ?: return@use Output.error("not_found", "no maintainer of ${address.toValue()} has signed its branches and tags")
            Output.emit(
                mapOf("repository" to GitSupport.repoCoordinate(address)) + GitRepositoryCommands.stateFields(state) +
                    mapOf(
                        // Each maintainer signs a state of their own; the newest is the repository's.
                        "states" to
                            states.sortedByDescending { it.createdAt }.map {
                                mapOf("event_id" to it.id, "signer" to it.pubKey, "created_at" to it.createdAt, "head" to it.head(), "discontinued" to it.isDiscontinued())
                            },
                    ) + repo.staleField,
            )
            0
        }

    private fun statesOf(
        author: String,
        dTag: String,
    ) = Filter(kinds = listOf(GitRepositoryStateEvent.KIND), authors = listOf(author), tags = mapOf("d" to listOf(dTag)))

    /**
     * `amy git state REPO|IDENTIFIER` — changes the refs it names in the maintainers' signed state and
     * keeps the rest. The base is the newest state known, and only when every relay of the repository
     * says there is none newer ([GitSupport.requireCurrent]). Without anything to change it reads.
     */
    suspend fun state(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val named = named(args)
        val newHead = args.flag("head")
        val branches = GitSupport.keyValueCsv(args, "branch")
        val tags = GitSupport.keyValueCsv(args, "tag")
        val removed = args.listFlag("remove")
        val deletedRefs = args.listFlag("delete-branch").map { RefTag.PREFIX_HEADS + refName(it) } + args.listFlag("delete-tag").map { RefTag.PREFIX_TAGS + refName(it) }
        val replace = args.bool("replace")
        val allowStale = args.bool("allow-stale")
        RawEventSupport.rejectUnknown(args)
        val sets =
            branches.associate { (name, commit) -> RefTag.PREFIX_HEADS + refName(name) to commit } +
                tags.associate { (name, commit) -> RefTag.PREFIX_TAGS + refName(name) to commit }
        val removes = removed.isNotEmpty() || deletedRefs.isNotEmpty()
        if (sets.isEmpty() && newHead == null && !removes) {
            if (replace) return Output.error("bad_args", "--replace needs the refs to sign: --branch, --tag, --head")
            return read(dataDir, named, args)
        }
        if (replace && removes) return Output.error("bad_args", "--replace already drops every ref you don't name: leave out --remove, --delete-branch and --delete-tag")

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val me = ctx.identity.pubKeyHex
            val locator = named.resolve(ctx)
            val dTag = locator.address.dTag
            val mine = statesOf(me, dTag)
            val repo = GitSupport.load(ctx, locator, args, withStates = true, extraFilters = listOf(mine), stateIdleMs = GitSupport.CURRENT_STATE_IDLE_MS)
            val myStates = ctx.store.query<GitRepositoryStateEvent>(mine)
            // Without an announcement nobody else is known to maintain it: the caller's own state is the one.
            val current = if (repo.lead == null) GitCurrentState.of(GitSupport.statesIn(repo.seen, mine), myStates, emptySet(), repo.statesAnswered) else repo.state
            GitSupport.requireCurrent(current, allowStale || replace)
            // Known before anything is signed. The announcement may be someone else's, when a maintainer signs for it.
            val targets = GitSupport.deliveryTargets(ctx, repo, args)
            val maintains = repo.membership?.isMaintainer(me) ?: (repo.address.pubKeyHex == me)
            if (!maintains) Output.warn("[git] you are not a confirmed maintainer of ${repo.address.toValue()}: its readers and servers ignore a state you sign")

            val previous = current.signed?.event
            val latest = (myStates + listOfNotNull(previous)).maxOfOrNull { it.createdAt } ?: 0
            val before = previous?.refs().orEmpty().associate { it.name to it.commit }

            val unknown = ArrayList<String>()
            val removals = (removed.mapNotNull { ref -> refNamed(ref, before.keys).also { if (it == null) unknown += ref } } + deletedRefs.onEach { if (it !in before) unknown += it }).distinct()
            if (unknown.isNotEmpty()) return Output.error("not_found", "the signed state has no ${unknown.joinToString(", ")}", mapOf("refs" to before.keys.sorted()))
            val changes = removals.associateWith { null } + sets
            val head = newHead ?: previous?.head()?.takeUnless { replace }
            if (head != null && RefTag.PREFIX_HEADS + head in changes && changes[RefTag.PREFIX_HEADS + head] == null) {
                return Output.error("bad_args", "$head is the default branch: name another with --head to remove it")
            }

            val signed = ctx.signer.sign(GitRepositoryRefs.edit(previous.takeUnless { replace }, dTag, changes, head, notBefore = latest))
            val ack = ctx.publish(signed, targets)
            RawEventSupport.publishGuard(ack, signed.id)?.let { return it }
            val after = signed.refs().associate { it.name to it.commit }
            Output.emit(
                mapOf(
                    "event_id" to signed.id,
                    "address" to Address.assemble(GitRepositoryStateEvent.KIND, signed.pubKey, dTag),
                    "signer" to signed.pubKey,
                    "created_at" to signed.createdAt,
                    "maintainer" to maintains,
                    "branches" to branches.size,
                    "tags" to tags.size,
                    "head" to signed.head(),
                    "previous_event_id" to previous?.id,
                    "changed" to after.keys.filter { before[it] != after[it] },
                    "removed" to before.keys.filter { it !in after },
                    "refs" to after.keys.count { !it.endsWith(PEELED_SUFFIX) },
                ) + (if (repo.stale || !current.isCurrent) mapOf("stale" to true) else emptyMap()) + RawEventSupport.ackFields(ack),
            )
            return 0
        }
    }

    /** The full name of [ref], given as it is or as a branch or tag, among [known]; null when it isn't there. */
    private fun refNamed(
        ref: String,
        known: Set<String>,
    ): String? = listOf(ref, RefTag.PREFIX_HEADS + ref, RefTag.PREFIX_TAGS + ref).firstOrNull { it in known }

    private fun refName(name: String): String = GitRefNames.shortOrNull(name) ?: throw BadArgs("not a branch or tag name: $name")

    /** `amy git push-ref REPO --branch NAME --commit C` — points a branch at a commit the servers already hold. */
    suspend fun pushRef(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val repoArg = GitRepoArg.of(args)
        val branch = refName(args.requireFlag("branch"))
        val commit = args.requireFlag("commit")
        val allowStale = args.bool("allow-stale")
        RawEventSupport.rejectUnknown(args)
        if (!GitSafety.isCommitId(commit)) return Output.error("bad_args", "--commit needs a full commit id, got '$commit'")
        return move(dataDir, repoArg, args, allowStale) { snapshot ->
            val name = RefTag.PREFIX_HEADS + branch
            if (snapshot.commitOf(name) == commit) throw CliFailure("unchanged", "$branch is at $commit already")
            name to commit
        }
    }

    /** `amy git tag REPO NAME TARGET` — a new tag on a branch's tip or a full commit id. */
    suspend fun tag(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val repoArg = GitRepoArg.of(args, rest = 2)
        val name = refName(repoArg.textOrNull(0) ?: throw BadArgs("missing positional arg: tag-name"))
        val target = repoArg.textOrNull(1) ?: throw BadArgs("missing positional arg: branch-or-commit")
        val allowStale = args.bool("allow-stale")
        RawEventSupport.rejectUnknown(args)
        return move(dataDir, repoArg, args, allowStale) { snapshot ->
            val full = RefTag.PREFIX_TAGS + name
            snapshot.commitOf(full)?.let { throw CliFailure("exists", "the tag $name exists already, at $it") }
            val commit =
                snapshot.commitOf(RefTag.PREFIX_HEADS + target)
                    ?: target.takeIf(GitSafety::isCommitId)
                    ?: throw CliFailure("not_found", "$target is neither a branch of it nor a full commit id")
            full to commit
        }
    }

    /** `amy git delete-branch REPO BRANCH --yes` — removes a branch from the signed state and the servers. */
    suspend fun deleteBranch(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val repoArg = GitRepoArg.of(args, rest = 1)
        val branch = refName(repoArg.textOrNull(0) ?: throw BadArgs("missing positional arg: branch"))
        val confirmed = args.bool("yes")
        val allowStale = args.bool("allow-stale")
        RawEventSupport.rejectUnknown(args)
        if (!confirmed) return Output.error("bad_args", "git delete-branch removes $branch from the signed state and the repository's servers; pass --yes to go ahead")
        return move(dataDir, repoArg, args, allowStale) { snapshot ->
            // Without a HEAD nothing says which one is the default: none is deleted on a guess.
            val head = snapshot.state?.head() ?: throw CliFailure("refused", "the signed state names no default branch, so $branch could be it")
            if (branch == head) throw CliFailure("refused", "$branch is the default branch")
            val full = RefTag.PREFIX_HEADS + branch
            snapshot.commitOf(full) ?: throw CliFailure("not_found", "the signed state has no branch $branch")
            full to null
        }
    }

    /** Loads the newest signed state, lets [change] pick the ref and its commit (null deletes it), and moves it everywhere. */
    private suspend fun move(
        dataDir: DataDir,
        repoArg: GitRepoArg,
        args: Args,
        allowStale: Boolean,
        change: (GitRepositoryRefs.Snapshot) -> Pair<String, String?>,
    ): Int =
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val repo = GitSupport.load(ctx, repoArg.resolve(ctx), args, withStates = true, stateIdleMs = GitSupport.CURRENT_STATE_IDLE_MS)
            repo.requireLead(repoArg.text)
            val address = repo.address
            if (repo.membership?.isMaintainer(ctx.identity.pubKeyHex) != true) return@use Output.error("not_maintainer", "only a confirmed maintainer can move a repository's branches and tags")
            GitSupport.requireCurrent(repo.state, allowStale)
            val account = ctx.account()
            // The newest state known, which with --allow-stale may be on no relay that answers.
            repo.state.signed?.let { account.cache.justConsume(it.event, null, true) }
            val refs = GitRepositoryRefs(account, OkHttpGitTransport { ctx.okhttp })
            val snapshot =
                when (val load = refs.load(address, repo.relays)) {
                    is GitRepositoryRefs.Load.Loaded -> load.snapshot
                    is GitRepositoryRefs.Load.NotFound -> return@use Output.error("not_found", "no repository announcement found for ${address.toValue()}")
                    is GitRepositoryRefs.Load.RelaysSilent -> return@use Output.error("no_relays", "no relay of the repository answered when asked for its signed state; nothing was changed")
                }
            if (!snapshot.isMaintainer) return@use Output.error("not_maintainer", "only a confirmed maintainer can move a repository's branches and tags")
            if (snapshot.targets.grasp.isEmpty()) return@use Output.error("no_grasp", "the repository has no GRASP server to push to: sign the change with `amy git state` and push with git")
            val (ref, commit) = change(snapshot)
            val previous = snapshot.commitOf(ref)
            val moved =
                try {
                    refs.move(snapshot, ref, commit)
                } catch (e: IllegalStateException) {
                    return@use Output.error("rejected", e.message ?: "no relay took the signed state")
                }
            val fields = mapOf("repository" to address.toValue(), "ref" to ref, "commit" to commit, "previous_commit" to previous, "servers" to moved.done, "failed" to moved.failed) + repo.staleField
            if (moved.done.isEmpty()) return@use Output.error("push_failed", "no server took $ref; the signed state was put back as it was", extra = fields)
            Output.emit(fields)
            0
        }
}
