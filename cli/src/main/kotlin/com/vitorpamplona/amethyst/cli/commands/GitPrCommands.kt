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
import com.vitorpamplona.amethyst.commons.nip34Git.proposal.GitProposals
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip34Git.pr.GitPullRequestEvent

/**
 * `amy git pr REPO` (kind:1618) and `amy git pr-update PR` (kind:1619) —
 * branch-based NIP-34 contributions that reference a pushed tip by clone URL +
 * commit id instead of inlining a patch. Every form (`--commit/--clone` here,
 * `--source/--branch` in [GitProposeCommands], `--local` in [GitLocalCommands]) run the app's [GitProposals]: on a
 * repository with GRASP servers the commits are pushed there before the event goes out.
 */
object GitPrCommands {
    suspend fun pr(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        // --source: push the branch's commits to the GRASP servers first, as the app and ngit do.
        if (rest.any { it == "--source" || it.startsWith("--source=") }) return GitProposeCommands.open(dataDir, rest)
        // --local: the commits exist only in a checkout on this computer.
        if ("--local" in rest) return GitLocalCommands.open(dataDir, rest)
        val args = Args(rest)
        val ref = GitSupport.requireRepository(args)
        val addr = ref.address
        val currentCommit = args.flag("commit") ?: return Output.error("bad_args", "git pr requires --commit <tip-commit-id>")
        val cloneUrls = GitSupport.csv(args, "clone")
        if (cloneUrls.isEmpty()) return Output.error("bad_args", "git pr requires --clone <url>[,<url>] where the branch tip can be fetched")
        val subject = args.flag("subject")
        val branchName = args.flag("branch-name")
        val mergeBase = args.flag("merge-base")
        val into = args.flag("into")
        val labels = GitSupport.csv(args, "label")
        val eucOverride = args.flag("earliest-commit")
        val description = args.positionalOrNull(1) ?: ""
        args.rejectUnknown("relay")
        args.rejectExtraPositionals(2)

        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val (target, proposals) = GitProposeCommands.targetOf(ctx, addr, args, ref.relays) ?: return@use Output.error("not_found", "no repository announcement found for ${addr.toValue()}")
            if (target.announcements.none { it.earliestUniqueCommit() != null } && eucOverride == null) {
                return@use Output.error("bad_args", "repository announcement has no earliest-unique-commit; pass --earliest-commit <id>")
            }
            // The app's path ([GitProposals]): a repository with GRASP servers gets the commits pushed
            // there from --clone first; one without gets the event naming --clone as is.
            val result =
                GitProposeCommands.proposing {
                    proposals.openPullRequest(
                        target = target,
                        sourceClones = cloneUrls,
                        tip = currentCommit,
                        title = subject.orEmpty(),
                        description = description,
                        labels = labels,
                        branchName = branchName,
                        targetBranch = into,
                        knownMergeBase = mergeBase,
                        earliestUniqueCommitFallback = eucOverride,
                    )
                }
            GitProposeCommands.emit(
                result,
                mapOf("repository" to Address.assemble(addr.kind, addr.pubKeyHex, addr.dTag), "subject" to subject, "current_commit" to currentCommit),
            )
        }
    }

    suspend fun prUpdate(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        if (rest.any { it == "--source" || it.startsWith("--source=") }) return GitProposeCommands.update(dataDir, rest)
        if ("--local" in rest) return GitLocalCommands.update(dataDir, rest)
        val args = Args(rest)
        val ref = GitSupport.requireEventRef(args, 0, "pull-request id")
        val currentCommit = args.flag("commit") ?: return Output.error("bad_args", "git pr-update requires --commit <new-tip-commit-id>")
        val cloneUrls = GitSupport.csv(args, "clone")
        if (cloneUrls.isEmpty()) return Output.error("bad_args", "git pr-update requires --clone <url>[,<url>]")
        val mergeBase = args.flag("merge-base")
        val eucOverride = args.flag("earliest-commit")
        args.rejectUnknown("relay")
        args.rejectExtraPositionals(1)

        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val parent =
                GitSupport.fetchEvent(ctx, ref, args) as? GitPullRequestEvent
                    ?: return@use Output.error("not_found", "no pull request (kind 1618) found for ${ref.input}")
            val repoAddr =
                parent.repositoryAddress()
                    ?: return@use Output.error("bad_args", "pull request ${ref.input} carries no repository address")
            val (target, proposals) =
                GitProposeCommands.targetOf(ctx, repoAddr, args, ref.relays)
                    ?: return@use Output.error("not_found", "no repository announcement found for ${GitSupport.repoCoordinate(repoAddr)}")
            val euc = parent.earliestUniqueCommit() ?: eucOverride
            if (target.announcements.none { it.earliestUniqueCommit() != null } && euc == null) {
                return@use Output.error("bad_args", "no earliest-unique-commit available; pass --earliest-commit <id>")
            }
            val result =
                GitProposeCommands.proposing {
                    proposals.updatePullRequest(EventHintBundle(parent), target, cloneUrls, currentCommit, earliestUniqueCommitFallback = euc, knownMergeBase = mergeBase)
                }
            GitProposeCommands.emit(result, mapOf("pull_request" to parent.id, "current_commit" to currentCommit))
        }
    }
}
