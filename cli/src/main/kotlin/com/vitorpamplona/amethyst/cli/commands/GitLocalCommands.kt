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
import com.vitorpamplona.amethyst.commons.nip34Git.local.LocalCommands
import com.vitorpamplona.amethyst.commons.nip34Git.local.LocalGitObjects
import com.vitorpamplona.amethyst.commons.nip34Git.local.LocalPatches
import com.vitorpamplona.amethyst.commons.nip34Git.local.SystemGit
import com.vitorpamplona.amethyst.commons.nip34Git.pr.GitPullRequestDiffs
import com.vitorpamplona.amethyst.commons.nip34Git.proposal.GitPatchSend
import com.vitorpamplona.amethyst.commons.nip34Git.proposal.GitProposalTarget
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip34Git.patch.GitPatchEvent
import com.vitorpamplona.quartz.nip34Git.pr.GitPullRequestEvent
import java.io.File

/**
 * The `amy git` verbs that work with a checkout on this computer: `pr --local` and
 * `pr-update --local` propose commits only it has, `send` sends them as a patch series (ngit's
 * `send`), and `checkout` brings a pull request into it. All run the user's own `git`.
 */
object GitLocalCommands {
    private const val FETCH_TIMEOUT_SEC = 300L

    /** A branch of a checkout, and where it left the repository's. */
    private class Tip(
        val dir: File,
        val branchName: String?,
        val commit: String,
        val mergeBase: String,
        val summary: String,
    )

    private fun repoDir(args: Args): File {
        val dir = File(args.flag("repo") ?: ".").absoluteFile
        require(dir.isDirectory) { "--repo $dir is not a folder" }
        requireNotNull(SystemGit.git(dir, "rev-parse", "--git-dir")) { "$dir is not a git checkout" }
        return dir
    }

    private fun currentBranch(dir: File): String? = SystemGit.git(dir, "symbolic-ref", "--quiet", "--short", "HEAD")?.trim()?.ifEmpty { null }

    /** [rev]'s commit (the checked-out one by default) and its merge base with the signed tip of [into]. */
    private suspend fun tipOf(
        dir: File,
        rev: String?,
        target: GitProposalTarget,
        into: String?,
    ): Tip {
        val commit = LocalGitObjects.resolve(dir, rev ?: "HEAD") ?: throw CliFailure("not_found", "$dir has no commit ${rev ?: "HEAD"}")
        val base = into ?: target.defaultBranch ?: throw CliFailure("bad_args", "--into: the repository signs no default branch")
        val head = target.signedState?.commitFor(base) ?: throw CliFailure("not_found", "the maintainers sign no tip for $base")
        val clones = target.targets.grasp.map { it.cloneUrl } + target.targets.others
        val mergeBase =
            LocalGitObjects.mergeBase(dir, head, commit, clones, base)
                ?: throw CliFailure("no_merge_base", "$dir shares no history with $base at $head: fetch the repository into it first")
        if (mergeBase == commit) throw CliFailure("nothing_to_send", "${rev ?: "HEAD"} has no commit that $base lacks")
        val summary = SystemGit.git(dir, "log", "-1", "--format=%s", commit)?.trim().orEmpty()
        return Tip(dir, rev ?: currentBranch(dir), commit, mergeBase, summary)
    }

    /** `amy git pr REPO --local [--repo PATH] [--branch B] [--into B] [--subject S] [--label L,..] [DESCRIPTION]`. */
    suspend fun open(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        args.bool("local")
        val repository = GitSupport.requireRepository(args)
        val address = repository.address
        val branch = args.flag("branch")
        val into = args.flag("into")
        val subject = args.flag("subject")
        val labels = GitSupport.csv(args, "label")
        val description = args.positionalOrNull(1).orEmpty()
        val dir = repoDir(args)
        args.rejectUnknown("relay")
        args.rejectExtraPositionals(2)
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val (target, proposals) = GitProposeCommands.targetOf(ctx, address, args, repository.relays) ?: return@use Output.error("not_found", "no announcement for ${address.toValue()}")
            val tip = tipOf(dir, branch, target, into)
            val objects = LocalGitObjects.between(dir, tip.mergeBase, tip.commit)
            GitProposeCommands.emit(
                GitProposeCommands.proposing {
                    proposals.openPullRequestFromLocal(target, objects, tip.commit, tip.mergeBase, subject ?: tip.summary, description, labels, branchName = tip.branchName, targetBranch = into)
                },
                mapOf("repository" to address.toValue(), "tip" to tip.commit, "merge_base" to tip.mergeBase, "subject" to (subject ?: tip.summary)),
            )
        }
    }

    /** `amy git pr-update PR --local [--repo PATH] [--branch B]`: the PR moved to the checkout's commits. */
    suspend fun update(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        args.bool("local")
        val ref = GitSupport.requireEventRef(args, 0, "pull-request id")
        val branch = args.flag("branch")
        val dir = repoDir(args)
        args.rejectUnknown("relay")
        args.rejectExtraPositionals(1)
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val pr = GitSupport.fetchEvent(ctx, ref, args) as? GitPullRequestEvent ?: return@use Output.error("not_found", "no pull request (kind 1618) for ${ref.input}")
            val address = pr.repositoryAddress() ?: return@use Output.error("bad_args", "${ref.input} names no repository")
            val (target, proposals) = GitProposeCommands.targetOf(ctx, address, args, ref.relays) ?: return@use Output.error("not_found", "no announcement for ${address.toValue()}")
            val tip = tipOf(dir, branch, target, pr.targetBranch())
            val objects = LocalGitObjects.between(dir, tip.mergeBase, tip.commit)
            GitProposeCommands.emit(
                GitProposeCommands.proposing { proposals.updatePullRequestFromLocal(EventHintBundle(pr), target, objects, tip.commit, tip.mergeBase) },
                mapOf("pull_request" to pr.id, "tip" to tip.commit, "merge_base" to tip.mergeBase),
            )
        }
    }

    /**
     * `amy git send REPO [BASE] [--repo PATH] [--title T] [--description D] [--revision-of ID]`: the
     * commits after BASE (default: where the branch left the repository's default one) as a patch
     * series with a cover letter, or as a new version of an earlier series.
     */
    suspend fun send(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val repository = GitSupport.requireRepository(args)
        val address = repository.address
        val range = args.positionalOrNull(1)
        val title = args.flag("title")
        val description = args.flag("description").orEmpty()
        val revisionOf = args.flag("revision-of")?.let { requireNotNull(GitSupport.eventRef(it)) { "--revision-of expects a note/nevent/64-hex, got '$it'" } }
        val dir = repoDir(args)
        args.rejectUnknown("relay")
        args.rejectExtraPositionals(2)
        val base = range?.removeSuffix("..HEAD")?.removeSuffix("..")
        require(base == null || (".." !in base && base.isNotEmpty() && !base.startsWith("-"))) { "the range is BASE, or BASE..HEAD: the commits sent end at HEAD" }
        require(revisionOf == null || (title == null && description.isEmpty())) { "a new version has no cover letter, so --title and --description don't go with --revision-of" }

        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val (target, proposals) = GitProposeCommands.targetOf(ctx, address, args, repository.relays) ?: return@use Output.error("not_found", "no announcement for ${address.toValue()}")
            val original =
                revisionOf?.let {
                    GitSupport.fetchEvent(ctx, it, args) as? GitPatchEvent ?: return@use Output.error("not_found", "no patch (kind 1617) found for ${it.input}")
                }
            val from = if (base == null) tipOf(dir, null, target, null).mergeBase else LocalGitObjects.resolve(dir, base) ?: return@use Output.error("not_found", "$dir has no commit $base")
            // Counted before they are read: a wrong BASE can mean the whole history.
            val commits = SystemGit.git(dir, "rev-list", "--count", "$from..HEAD")?.trim()?.toIntOrNull() ?: 0
            if (commits > GitPatchSend.MAX_PATCHES) {
                return@use Output.error("too_big", "$commits commits are too many for patches (${GitPatchSend.MAX_PATCHES} at most): open a pull request with `amy git pr --local`")
            }
            val patches =
                LocalPatches.read(dir, from, numbered = if (original == null) true else null)
                    ?: return@use Output.error("not_a_series", "no commits after $from, or one is a merge or a first commit, which can't go as a patch: open a pull request with `amy git pr --local`")
            if (!GitPatchSend.fitsAsPatches(patches)) {
                return@use Output.error("too_big", "the commits are too many or too large for patches, or touch a submodule: open a pull request with `amy git pr --local`")
            }
            val shownTitle = title ?: patches.first().summary
            GitProposeCommands.emit(
                GitProposeCommands.proposing { proposals.sendPatches(target, patches, shownTitle, description, currentBranch(dir), original?.let { EventHintBundle(it) }) },
                mapOf(
                    "repository" to address.toValue(),
                    "title" to shownTitle.takeIf { original == null },
                    "revision_of" to original?.id,
                    "patch_count" to patches.size,
                    "commits" to patches.map { it.commit },
                ),
            )
        }
    }

    /**
     * `amy git checkout PR [--repo PATH] [--branch NAME] [--print]`: fetches the pull request's
     * latest tip from the servers it names and checks it out on ngit's branch for it.
     */
    suspend fun checkout(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = GitSupport.requireEventRef(args, 0, "pull request id")
        val branchFlag = args.flag("branch")
        val print = args.bool("print")
        val dir = if (print && args.flag("repo") == null) null else repoDir(args)
        args.rejectUnknown("relay")
        args.rejectExtraPositionals(1)

        return Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val target = GitSupport.fetchEvent(ctx, ref, args) ?: return@use Output.error("not_found", "no event found for ${ref.input}")
            if (target is GitPatchEvent) return@use Output.error("bad_args", "${ref.input} is a patch: put it on the branch you are on with `amy git apply ${ref.input} --series`")
            if (target !is GitPullRequestEvent) return@use Output.error("bad_args", "${ref.input} is not a pull request")
            val loaded = GitReadCommands.loadItem(ctx, target, args, ref.relays)
            val tip = loaded.details.currentCommit
            val branch = branchFlag ?: GitCheckoutCommands.ngitBranch(target.id, target.branchName())
            val urls =
                (
                    loaded.details.cloneUrls +
                        loaded.home.lead
                            ?.clones()
                            .orEmpty()
                ).distinct().filter(GitCheckoutCommands::isFetchableUrl)
            val commands = urls.firstNotNullOfOrNull { GitCheckoutCommands.gitFetchAndCheckout(it, tip, branch) } ?: return@use Output.error("not_found", "the pull request names no commit and server git can fetch from")
            val fields = mapOf("event_id" to target.id, "branch" to branch, "commit" to tip, "commands" to commands)
            if (dir == null || print) {
                Output.emit(fields + mapOf("checked_out" to false))
                return@use 0
            }

            val auth = GitSupport.gitAuth(ctx, listOfNotNull(loaded.home.lead))
            val errors = LinkedHashMap<String, String>()
            val from =
                GitPullRequestDiffs.candidateUrls(urls).plus(urls).distinct().firstOrNull { url ->
                    // In the environment, not on the command line: other users can read a process's arguments.
                    val header = auth?.header(url)?.let { mapOf("GIT_CONFIG_COUNT" to "1", "GIT_CONFIG_KEY_0" to "http.extraHeader", "GIT_CONFIG_VALUE_0" to "Authorization: $it") }.orEmpty()
                    val fetched = LocalCommands.run(dir, listOf("git", "fetch", "--no-tags", "--", url, tip!!), FETCH_TIMEOUT_SEC, noLoginWindow = true, environment = header)
                    if (fetched.code != 0) errors[url] = fetched.output.trim()
                    fetched.code == 0
                } ?: return@use Output.error("unreachable", "no server sent $tip", fields + mapOf("errors" to errors))
            val out = LocalCommands.run(dir, listOf("git", "checkout", "-b", branch, "FETCH_HEAD"))
            if (out.code != 0) return@use Output.error("checkout_failed", "git could not create the branch $branch: ${out.output.trim()}", fields + mapOf("clone_url" to from))
            Output.emit(fields + mapOf("checked_out" to true, "clone_url" to from))
            0
        }
    }
}
