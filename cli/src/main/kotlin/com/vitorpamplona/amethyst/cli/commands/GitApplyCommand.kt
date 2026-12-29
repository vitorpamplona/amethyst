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
import com.vitorpamplona.amethyst.commons.nip34Git.local.LocalGitCheckout
import com.vitorpamplona.amethyst.commons.nip34Git.local.LocalGitPatches
import com.vitorpamplona.amethyst.commons.nip34Git.local.LocalGitRepository
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip34Git.patch.GitPatchEvent
import com.vitorpamplona.quartz.nip34Git.status.GitStatusAppliedEvent
import kotlin.coroutines.cancellation.CancellationException

/**
 * `amy git apply PATCH_ID` — commit a NIP-34 kind:1617 patch to the local checkout (the
 * `nak git patch apply` / `ngit pr apply` surface). The content is `git format-patch` output, so it
 * goes to `git am --3way`; with `--series` so do the patches after it, in order. `--check` tries it on
 * a copy of HEAD's index and `--print` just emits it: neither touches the checkout.
 *
 * It never starts over a `git am` or rebase of the user's, and undoes its own when it fails, unless
 * `--keep` asks for the conflict to resolve by hand.
 */
object GitApplyCommand {
    suspend fun apply(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = GitItemRef.of(args, args.positional(0, "patch-event-id"))
        val dir = GitLocal.dir(args.flag("repo"))
        val check = args.bool("check")
        val print = args.bool("print")
        val whole = args.bool("series")
        val keep = args.bool("keep")
        val markApplied = args.bool("mark-applied")
        val force = args.bool("force")
        RawEventSupport.rejectUnknown(args)
        if (markApplied && (check || print)) return Output.error("bad_args", "--mark-applied needs the patch applied: leave out --check and --print")
        if (keep && (check || print)) return Output.error("bad_args", "--keep is for a patch that is applied: leave out --check and --print")

        // Reading a patch needs no account; saying it was applied does, and is asked for before anything changes.
        (if (markApplied) Context.open(dataDir) else Context.openOrAnonymous(dataDir)).use { ctx ->
            ctx.prepare()
            val patch = ref.fetch(ctx, args) as? GitPatchEvent ?: return Output.error("not_found", "no patch (kind 1617) found for ${ref.text}")
            val series = if (whole) seriesFrom(ctx, patch, args, ref.hints) else listOf(patch)
            if (series.isEmpty()) return Output.error("not_found", "${patch.id} is a cover letter and no patch of its series was found")
            if (!whole && patch.isCoverLetter()) return Output.error("bad_args", "${patch.id} is a cover letter: pass --series to apply its patches")
            val about =
                mapOf("patch_id" to patch.id, "subject" to patch.subject()) +
                    (if (whole) mapOf("patches" to series.map { it.id }) else emptyMap())

            if (print) {
                Output.emit(about + mapOf("content" to series.joinToString("\n") { it.content.trimEnd('\n') + "\n" }.takeIf { whole }.let { it ?: patch.content }))
                return 0
            }
            val git = GitLocal.git
            val root = LocalGitCheckout(git).root(dir) ?: return Output.error("bad_args", "$dir is not in a git repository")
            val patches = LocalGitPatches(git, root)
            val contents = series.map { it.content }
            if (check) return tryOut(patches, LocalGitRepository(git, root), contents, about)

            if (patches.isSessionOpen()) {
                return Output.error("am_in_progress", "a git am or rebase is waiting to be finished in $root: finish it (--continue) or give it up (--abort) first", about)
            }
            val repo = if (markApplied) GitSupport.repositoryFor(ctx, patch, args, ref.hints) else null
            val authorized = if (markApplied) GitStatusCommands.judge(ctx, patch, repo, force) else null

            val applied = patches.apply(contents, keepSession = keep)
            val result =
                about +
                    mapOf(
                        "mode" to "am",
                        "applied" to applied.ok,
                        "commits" to applied.commits,
                        "git_output" to applied.output.trim(),
                    )
            if (!applied.ok) {
                val what = if (applied.sessionOpen) ": resolve the conflicts, then run `git am --continue`" else ""
                return Output.error(
                    "apply_failed",
                    "git am failed for patch ${patch.id}$what",
                    result + mapOf("conflicts" to applied.conflicts, "session_open" to applied.sessionOpen),
                )
            }
            if (!markApplied) {
                Output.emit(result)
                return 0
            }
            return mark(ctx, args, patch, ref.hints, series, repo, result, applied.commits, authorized)
        }
    }

    /** Publishes the applied status for [commits], which stay whatever becomes of it. */
    private suspend fun mark(
        ctx: Context,
        args: Args,
        patch: GitPatchEvent,
        hints: Set<NormalizedRelayUrl>,
        series: List<GitPatchEvent>,
        repo: GitSupport.LoadedRepository?,
        result: Map<String, Any?>,
        commits: List<String>,
        authorized: Boolean?,
    ): Int {
        val target = series.firstOrNull { it.id == patch.id } ?: patch
        val retry = "amy git applied ${target.id} --commit ${commits.joinToString(",")}"
        val sent =
            try {
                GitStatusCommands.send(
                    ctx,
                    target,
                    repo,
                    args,
                    GitStatusAppliedEvent.KIND,
                    appliedAsCommits = commits,
                    appliedPatches = series.filter { it.id != target.id }.map { EventHintBundle(it) },
                    hints = hints,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return Output.error("not_marked", "applied, but the status could not be signed: ${e.message}. Retry with `$retry`", result + mapOf("retry" to retry))
            }
        RawEventSupport.publishGuard(sent.ack, sent.event.id, result + mapOf("retry" to retry))?.let { return it }
        Output.emit(result + mapOf("status_event_id" to sent.event.id, "authorized" to authorized) + RawEventSupport.ackFields(sent.ack))
        return 0
    }

    private fun tryOut(
        patches: LocalGitPatches,
        repository: LocalGitRepository,
        contents: List<String>,
        about: Map<String, Any?>,
    ): Int {
        val trial = patches.tryOut(contents)
        val result =
            about +
                mapOf(
                    "mode" to "check",
                    "applied" to false,
                    "clean" to trial.clean,
                    "three_way" to trial.threeWay,
                    "conflicts" to trial.conflicts,
                    "dirty" to repository.isDirty(),
                    "git_output" to trial.output.trim(),
                )
        if (!trial.applies) return Output.error("apply_failed", "patch ${about["patch_id"]} does not apply to HEAD", result)
        Output.emit(result)
        return 0
    }

    /** [first] and the patches after it, without the cover letter, which has nothing to apply. */
    private suspend fun seriesFrom(
        ctx: Context,
        first: GitPatchEvent,
        args: Args,
        hints: Set<NormalizedRelayUrl>,
    ): List<GitPatchEvent> {
        val relays = GitSupport.repositoryFor(ctx, first, args, hints)?.relays ?: RawEventSupport.queryTargets(ctx, args)
        // ngit tags every patch with the series' first one, not with the one before it.
        val rootId = first.seriesRootId()?.takeIf { it != first.id && !first.isRootRevision() }
        val root = rootId?.let { GitSupport.fetchEvent(ctx, it, args, relays + hints) as? GitPatchEvent }?.takeIf { it.pubKey == first.pubKey } ?: first
        val filter = Filter(kinds = listOf(GitPatchEvent.KIND), authors = listOf(root.pubKey), tags = mapOf("e" to listOf(root.id)))
        ctx.drain(relays.associateWith { listOf(filter) }, GitSupport.RELAY_IDLE_MS)
        val series = GitItems.seriesOf(ctx, root, ctx.store.query<GitPatchEvent>(filter), relays)
        // One that forks off the series isn't in its chain.
        val fromFirst = series.dropWhile { it.id != first.id }.ifEmpty { listOf(first) }
        return fromFirst.filterNot { it.isCoverLetter() }
    }
}
