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
import com.vitorpamplona.amethyst.cli.Context
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.amethyst.commons.nip34Git.merge.GitMergeEngine
import com.vitorpamplona.amethyst.commons.nip34Git.merge.GitMergeTargets
import com.vitorpamplona.amethyst.commons.nip34Git.proposal.GitProposalHost
import com.vitorpamplona.amethyst.commons.nip34Git.proposal.GitProposalResult
import com.vitorpamplona.amethyst.commons.nip34Git.proposal.GitProposalTarget
import com.vitorpamplona.amethyst.commons.nip34Git.proposal.GitProposals
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PublishResult
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip19Bech32.entities.NPub
import com.vitorpamplona.quartz.nip34Git.git.GitPerson
import com.vitorpamplona.quartz.nip34Git.git.OkHttpGitTransport
import com.vitorpamplona.quartz.nip34Git.merge.GraspTarget
import com.vitorpamplona.quartz.nip34Git.pr.GitPullRequestEvent
import com.vitorpamplona.quartz.nip34Git.pr.GitPullRequestUpdateEvent
import java.io.File
import kotlin.coroutines.cancellation.CancellationException

/**
 * The commit-pushing half of `amy git pr`, `amy git pr-update` and `amy git edit`: the same
 * [GitProposals] the app runs. Commits go to `refs/nostr/<event-id>` on the repository's GRASP
 * servers, and the event is published once they hold them, naming only those that do.
 */
object GitProposeCommands {
    /**
     * amy's [GitProposalHost]: its signer, its profile's name, and its publish. [only] (`--relay`)
     * replaces the repository's other relays and the outbox, but never the relays of the GRASP
     * servers that took the commits: a server drops them when their event doesn't reach it.
     */
    private class AmyHost(
        private val ctx: Context,
        private val name: String?,
        private val nip05: String?,
        private val servers: List<GraspTarget>,
        private val only: Set<NormalizedRelayUrl>,
    ) : GitProposalHost {
        override val signer: NostrSigner get() = ctx.signer

        override fun author(): GitPerson = GitMergeEngine.committer(name ?: "Anonymous", nip05 ?: "${NPub.create(ctx.identity.pubKeyHex)}@nostr")

        override suspend fun publish(
            event: Event,
            repositoryRelays: Set<NormalizedRelayUrl>,
            private: Boolean,
        ): Map<NormalizedRelayUrl, PublishResult> =
            ctx.publish(
                event,
                when {
                    only.isNotEmpty() -> only + holding(event)
                    private -> repositoryRelays
                    else -> repositoryRelays + ctx.outboxRelays()
                },
            )

        /** The relays of the GRASP servers [event] names, which hold its commits. */
        private fun holding(event: Event): List<NormalizedRelayUrl> {
            val named =
                when (event) {
                    is GitPullRequestEvent -> event.cloneUrls()
                    is GitPullRequestUpdateEvent -> event.cloneUrls()
                    else -> emptyList()
                }
            return servers.filter { it.cloneUrl in named }.map { it.relay }
        }
    }

    /** The repository at [locator] as a proposal target: its confirmed announcements, signed state and GRASP servers. */
    internal suspend fun targetOf(
        ctx: Context,
        locator: RepoLocator,
        args: Args,
    ): Pair<GitProposalTarget, GitProposals> {
        val repo = GitSupport.load(ctx, locator, args, withStates = true)
        val lead = repo.requireLead(locator.address.toValue())
        val target =
            GitProposalTarget(
                repo.address,
                lead,
                lead.relaysNorm().firstOrNull() ?: repo.relays.firstOrNull(),
                repo.confirmed,
                repo.state.signed,
                GitMergeTargets.of(repo.confirmed),
            )
        val me = ctx.identity.pubKeyHex
        val nip05 =
            GitItems
                .metadataOf(ctx, me)
                ?.contactMetaData()
                ?.nip05
                ?.takeIf { it.isNotBlank() }
        val host = AmyHost(ctx, GitItems.nameOf(ctx, me), nip05, target.targets.grasp, RawEventSupport.relayFlag(args))
        val proposals = GitProposals(host, OkHttpGitTransport { ctx.okhttp }, EventCache(), repo.authority, repo.httpAuth(ctx))
        return target to proposals
    }

    /** Runs [work], reporting a transport failure (an unreachable or refusing server) as `push_failed`. */
    internal suspend fun proposing(work: suspend () -> GitProposalResult): GitProposalResult =
        try {
            work()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            GitProposalResult.Failed(e.message ?: e::class.simpleName ?: "failed")
        }

    internal fun emit(
        result: GitProposalResult,
        extra: Map<String, Any?>,
    ): Int =
        when (result) {
            is GitProposalResult.Failed -> {
                Output.error("push_failed", result.reason)
            }

            is GitProposalResult.Published -> {
                // The commits are on the servers either way; a total relay rejection is still the exit code.
                RawEventSupport.publishGuard(result.acks, result.event.id, mapOf("servers" to result.servers) + extra)
                    ?: run {
                        Output.emit(mapOf("event_id" to result.event.id, "kind" to result.event.kind, "servers" to result.servers) + extra + RawEventSupport.ackFields(result.acks))
                        0
                    }
            }
        }

    /** `amy git pr REPO --source URL --branch NAME [--into BRANCH] [--subject S] [--label L,..] [DESCRIPTION]`. */
    suspend fun open(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val repoArg = GitRepoArg.of(args, rest = 1, strict = true)
        val source = args.flag("source") ?: return Output.error("bad_args", "--source <clone url of the branch>")
        val branch = args.flag("branch") ?: return Output.error("bad_args", "--branch <name> to propose")
        val into = args.flag("into")
        val subject = args.flag("subject") ?: branch
        val labels = args.listFlag("label")
        val text = TextArg.of(repoArg.textOrNull(0), args.flag("file"), "file")
        RawEventSupport.rejectUnknown(args)
        val description = text.orNull().orEmpty()
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val (target, proposals) = targetOf(ctx, repoArg.resolve(ctx), args)
            val branches = runCatching { proposals.branches(source) }.getOrElse { return@use Output.error("push_failed", "cannot read $source: ${it.message}") }
            val tip = branches.firstOrNull { it.first == branch }?.second ?: return@use Output.error("not_found", "$source has no branch $branch")
            emit(proposing { proposals.openPullRequest(target, listOf(source), tip, subject, description, labels, branchName = branch, targetBranch = into) }, mapOf("tip" to tip))
        }
    }

    /** `amy git pr-update PR --source URL [--branch NAME]`: the PR moved to that branch's tip. */
    suspend fun update(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = GitItemRef.of(args, args.positional(0, "pull-request-id"))
        val source = args.flag("source") ?: return Output.error("bad_args", "--source <clone url of the branch>")
        val branchFlag = args.flag("branch")
        RawEventSupport.rejectUnknown(args)
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val pr = ref.fetch(ctx, args) as? GitPullRequestEvent ?: return@use Output.error("not_found", "no pull request (kind 1618) for ${ref.text}")
            val locator = GitSupport.locatorOf(ctx, pr, args, ref.hints) ?: return@use Output.error("bad_args", "${ref.text} names no repository")
            val (target, proposals) = targetOf(ctx, locator, args)
            val branch = branchFlag ?: pr.branchName() ?: return@use Output.error("bad_args", "--branch: the PR names none")
            val branches = runCatching { proposals.branches(source) }.getOrElse { return@use Output.error("push_failed", "cannot read $source: ${it.message}") }
            val tip = branches.firstOrNull { it.first == branch }?.second ?: return@use Output.error("not_found", "$source has no branch $branch")
            emit(proposing { proposals.updatePullRequest(EventHintBundle(pr), target, listOf(source), tip) }, mapOf("pull_request" to pr.id, "tip" to tip))
        }
    }

    /**
     * `amy git edit REPO --path P (--file LOCAL | --text T | --delete) --message M [--branch B]`: a
     * commit that sets or deletes one file on the branch's tip (the default branch when none), opened as a PR.
     */
    suspend fun edit(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest, booleanFlags = setOf("delete"))
        val repoArg = GitRepoArg.of(args)
        val path = args.flag("path")?.split('/')?.filter { it.isNotEmpty() } ?: return Output.error("bad_args", "--path <file in the repository>")
        if (!GitProposals.isSafePath(path)) return Output.error("bad_args", "--path must name a file in the repository, not .git or ..")
        val file = args.flag("file")?.let { File(it) }
        if (file != null && !file.isFile) return Output.error("bad_args", "--file $file is not a readable file")
        val text = args.flag("text")
        val delete = args.bool("delete")
        if (listOf(file != null, text != null, delete).count { it } != 1) return Output.error("bad_args", "git edit takes one of --file <local file>, --text <content> or --delete")
        val bytes = if (delete) null else file?.readBytes() ?: text?.encodeToByteArray()
        val subject = args.flag("subject")
        val description = args.flag("description").orEmpty()
        val message = args.flag("message") ?: return Output.error("bad_args", "--message <commit message>")
        val branchFlag = args.flag("branch")
        RawEventSupport.rejectUnknown(args)
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val (target, proposals) = targetOf(ctx, repoArg.resolve(ctx), args)
            val branch = branchFlag ?: target.defaultBranch ?: return@use Output.error("bad_args", "--branch: the repository signs no default branch")
            val parent = target.signedState?.commitFor(branch) ?: return@use Output.error("not_found", "the maintainers sign no tip for $branch")
            val clones = target.targets.grasp.map { it.cloneUrl } + target.targets.others
            emit(proposing { proposals.proposeEdit(target, clones, branch, parent, mapOf(path to bytes), message, description, subject) }, mapOf("parent" to parent))
        }
    }
}
