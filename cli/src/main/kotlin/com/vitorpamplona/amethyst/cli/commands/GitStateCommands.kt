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
import com.vitorpamplona.amethyst.cli.CliFailure
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.nip34Git.checkout.GitCheckoutCommands
import com.vitorpamplona.amethyst.commons.nip34Git.state.GitRefNames
import com.vitorpamplona.amethyst.commons.nip34Git.state.GitRepositoryRefs
import com.vitorpamplona.amethyst.commons.nip34Git.state.GitSignedState
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip34Git.git.OkHttpGitTransport
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent
import com.vitorpamplona.quartz.nip34Git.state.GitRepositoryStateEvent
import com.vitorpamplona.quartz.nip34Git.state.tags.RefTag

/**
 * `amy git state|refs|push-ref|tag|delete-branch` — a repository's branches, tags and HEAD as its
 * maintainers signed them (kind 30618).
 *
 * `state` signs a change on top of the newest state; `push-ref`, `tag` and `delete-branch` also move the
 * ref on the repository's GRASP servers, which must already hold the commit ([GitRepositoryRefs]).
 */
object GitStateCommands {
    private const val READ_IDLE_MS = 5_000L

    /** [repo], once one of its relays answered for its states: an unseen newer one would be undone by an edit of an older one. */
    internal fun requireStates(repo: GitSupport.LoadedRepository?): GitSupport.LoadedRepository {
        if (repo == null) throw CliFailure("not_found", "no repository announcement found")
        if (!repo.statesAnswered) throw CliFailure("no_relays", "no relay of the repository answered when asked for its signed state; nothing was changed")
        return repo
    }

    /** The repository a bare identifier names is this account's own. */
    private fun addressOf(
        ctx: Context,
        input: String,
    ) = GitSupport.repositoryRef(input)?.let { it.address to it.relays } ?: (Address(GitRepositoryEvent.KIND, ctx.identity.pubKeyHex, input) to emptyList())

    suspend fun refs(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val input = args.positional(0, "repository")
        args.rejectUnknown("relay")
        args.rejectExtraPositionals(1)
        return read(dataDir, input, args)
    }

    private suspend fun read(
        dataDir: DataDir,
        input: String,
        args: Args,
    ): Int =
        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val (address, hints) = addressOf(ctx, input)
            val repo = GitSupport.loadRepository(ctx, address, args, READ_IDLE_MS, hints = hints)
            val states = repo?.states ?: ownStates(ctx, address)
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
                    ),
            )
            0
        }

    private suspend fun ownStates(
        ctx: Context,
        address: Address,
    ): List<GitRepositoryStateEvent> = ctx.store.query(Filter(kinds = listOf(GitRepositoryStateEvent.KIND), authors = listOf(address.pubKeyHex), tags = mapOf("d" to listOf(address.dTag))))

    suspend fun state(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val input = args.positional(0, "repo-identifier-or-naddr")
        val head = args.flag("head")
        val branches = GitSupport.keyValueCsv(args, "branch")
        val tagRefs = GitSupport.keyValueCsv(args, "tag")
        val deletedBranches = GitSupport.csv(args, "delete-branch")
        val deletedTags = GitSupport.csv(args, "delete-tag")
        val replace = args.bool("replace")
        args.rejectUnknown("relay")
        args.rejectExtraPositionals(1)
        val changes =
            buildMap {
                branches.forEach { (name, commit) -> put(RefTag.PREFIX_HEADS + refName(name), commit) }
                tagRefs.forEach { (name, commit) -> put(RefTag.PREFIX_TAGS + refName(name), commit) }
                deletedBranches.forEach { put(RefTag.PREFIX_HEADS + refName(it), null) }
                deletedTags.forEach { put(RefTag.PREFIX_TAGS + refName(it), null) }
            }
        if (changes.isEmpty() && head == null) {
            if (replace) return Output.error("bad_args", "--replace needs the refs to sign: --branch, --tag, --head")
            return read(dataDir, input, args)
        }

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val (address, hints) = addressOf(ctx, input)
            val me = ctx.identity.pubKeyHex
            val repo = GitSupport.loadRepository(ctx, address, args, READ_IDLE_MS, hints = hints)
            // Checked before anything is signed: of a repository nobody could find, neither the refs it
            // has nor whether it is private is known.
            val home = GitSupport.Home(address, repo?.lead, hints.toSet())
            val targets = GitSupport.deliveryTargets(ctx, home, args)
            val previous =
                if (repo != null) {
                    // Even --replace needs it: the new state must be dated after the one it replaces.
                    GitSignedState.latest(requireStates(repo).states)?.event
                } else {
                    ActionSupport.newestOwn(ctx, args, Filter(kinds = listOf(GitRepositoryStateEvent.KIND), tags = mapOf("d" to listOf(address.dTag))), hints.toSet()) as? GitRepositoryStateEvent
                }
            val missing = changes.filter { (ref, commit) -> commit == null && previous?.refs().orEmpty().none { it.name == ref } }.keys
            if (missing.isNotEmpty()) return Output.error("not_found", "the signed state has no ${missing.joinToString(", ")}")
            val maintains = repo?.membership?.isMaintainer(me) ?: (address.pubKeyHex == me)
            if (!maintains) System.err.println("[git] warning: you are not a confirmed maintainer of ${address.toValue()}: clients and GRASP servers ignore the state you sign for it.")

            val kept =
                if (replace) {
                    previous
                        ?.refs()
                        .orEmpty()
                        .filter { it.name !in changes }
                        .associate { it.name to null }
                } else {
                    emptyMap()
                }
            val branchAfter = head ?: previous?.head().takeIf { !replace }
            if (branchAfter != null && changes[RefTag.PREFIX_HEADS + branchAfter] == null && RefTag.PREFIX_HEADS + branchAfter in changes) {
                return Output.error("bad_args", "$branchAfter is the default branch: pass --head with another before deleting it")
            }
            val template = GitRepositoryRefs.edit(if (replace) previous?.withoutHead() else previous, address.dTag, kept + changes, head)
            val signed = ctx.signer.sign(template)
            val ack = ctx.publish(signed, targets)
            RawEventSupport.publishGuard(ack, signed.id)?.let { return it }
            Output.emit(
                GitRepositoryCommands.stateFields(signed) +
                    mapOf(
                        "address" to Address.assemble(GitRepositoryStateEvent.KIND, signed.pubKey, address.dTag),
                        "maintainer" to maintains,
                        "previous_event_id" to previous?.id,
                    ) + RawEventSupport.ackFields(ack),
            )
            return 0
        }
    }

    /** This state with its HEAD left out, for `--replace`: only a `--head` given with it is signed again. */
    private fun GitRepositoryStateEvent.withoutHead() = GitRepositoryStateEvent(id, pubKey, createdAt, tags.filter { it.firstOrNull() != "HEAD" }.toTypedArray(), content, sig)

    private fun refName(name: String): String = requireNotNull(GitRefNames.shortOrNull(name)) { "not a branch or tag name: $name" }

    /** `amy git push-ref REPO --branch NAME --commit C` — points a branch at a commit the servers already hold. */
    suspend fun pushRef(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = GitSupport.requireRepository(args)
        val branch = refName(args.requireFlag("branch"))
        val commit = args.requireFlag("commit")
        args.rejectUnknown("relay")
        args.rejectExtraPositionals(1)
        require(GitCheckoutCommands.isCommitId(commit)) { "--commit needs a full commit id, got '$commit'" }
        return move(dataDir, ref.address, args, ref.relays) { snapshot ->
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
        val ref = GitSupport.requireRepository(args)
        val name = refName(args.positional(1, "tag-name"))
        val target = args.positional(2, "branch-or-commit")
        args.rejectUnknown("relay")
        args.rejectExtraPositionals(3)
        return move(dataDir, ref.address, args, ref.relays) { snapshot ->
            val full = RefTag.PREFIX_TAGS + name
            snapshot.commitOf(full)?.let { throw CliFailure("exists", "the tag $name exists already, at $it") }
            val commit =
                snapshot.commitOf(RefTag.PREFIX_HEADS + target)
                    ?: target.takeIf(GitCheckoutCommands::isCommitId)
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
        val ref = GitSupport.requireRepository(args)
        val branch = refName(args.positional(1, "branch"))
        val confirmed = args.bool("yes")
        args.rejectUnknown("relay")
        args.rejectExtraPositionals(2)
        if (!confirmed) return Output.error("bad_args", "git delete-branch removes $branch from the signed state and the repository's servers; pass --yes to go ahead")
        return move(dataDir, ref.address, args, ref.relays) { snapshot ->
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
        address: Address,
        args: Args,
        hints: List<NormalizedRelayUrl>,
        change: (GitRepositoryRefs.Snapshot) -> Pair<String, String?>,
    ): Int =
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val refs = GitRepositoryRefs(ctx.account(), OkHttpGitTransport { ctx.okhttp })
            // The announcement the store or the relays know says which relays to ask for the rest.
            val asked = GitSupport.readTargets(ctx, GitSupport.fetchRepo(ctx, address, args, hints), args, hints)
            val snapshot =
                when (val load = refs.load(address, asked)) {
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
            val fields = mapOf("repository" to address.toValue(), "ref" to ref, "commit" to commit, "previous_commit" to previous, "servers" to moved.done, "failed" to moved.failed)
            if (moved.done.isEmpty()) return@use Output.error("push_failed", "no server took $ref; the signed state was put back as it was", extra = fields)
            Output.emit(fields)
            0
        }
}
