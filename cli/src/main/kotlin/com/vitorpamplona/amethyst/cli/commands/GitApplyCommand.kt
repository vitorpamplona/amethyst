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
import com.vitorpamplona.amethyst.commons.nip34Git.local.SystemGit
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip34Git.patch.GitPatchEvent
import java.io.File

/**
 * `amy git apply PATCH_ID` — fetch a NIP-34 kind:1617 patch and apply it to the
 * local git working tree (the `nak git patch apply` / `ngit pr apply` surface).
 * The patch content is `git format-patch` output, so by default it is fed to
 * `git am` (applied as a commit); `--check` dry-runs `git apply --check` and
 * `--print` just emits the patch without touching the tree.
 *
 * This shells out to `git`, like `git init` — it operates on the local checkout.
 */
object GitApplyCommand {
    /** Safety ceiling for the local `git am`/`git apply` invocation so a wedged git can't hang the CLI. */
    private const val GIT_TIMEOUT_SEC = 60L

    suspend fun apply(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = GitSupport.requireEventRef(args, 0, "patch id")
        val patchRef = ref.input
        val wholeSeries = args.bool("series")
        val repoDir = File(args.flag("repo") ?: ".").absoluteFile
        val check = args.bool("check")
        val print = args.bool("print")
        args.rejectUnknown("relay")
        args.rejectExtraPositionals(1)

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val patch =
                GitSupport.fetchEvent(ctx, ref, args) as? GitPatchEvent
                    ?: return Output.error("not_found", "no patch (kind 1617) found for $patchRef")
            val series = if (wholeSeries) seriesOf(ctx, patch, args, ref.relays) else listOf(patch)
            // One mailbox, so git takes every patch or, on a conflict, leaves the branch as it was.
            val content = if (wholeSeries) series.joinToString("") { asMail(it) } else patch.content
            val subject = patch.subject()
            val seriesFields = if (wholeSeries) mapOf("series" to series.map { it.id }) else emptyMap()

            if (print) {
                Output.emit(mapOf("patch_id" to patch.id, "subject" to subject, "content" to content) + seriesFields)
                return 0
            }

            val (mode, gitArgs) =
                if (check) {
                    "check" to arrayOf("apply", "--check", "-")
                } else {
                    "am" to arrayOf("am", "--")
                }
            // Someone's own unfinished `git am` would make this one fail, and its abort would undo theirs.
            if (mode == "am" && amInProgress(repoDir)) {
                return Output.error("am_in_progress", "a git am or rebase is in progress in $repoDir; finish it (git am --continue) or drop it (git am --abort) first", extra = mapOf("patch_id" to patch.id))
            }
            val result = SystemGit.run(repoDir, listOf("git", *gitArgs), GIT_TIMEOUT_SEC, input = content)
            val output = result.output
            if (result.code != 0) {
                // Leave the tree clean on a failed `git am` so a retry isn't blocked.
                if (mode == "am" && amInProgress(repoDir)) SystemGit.git(repoDir, "am", "--abort")
                return Output.error(
                    "apply_failed",
                    "git $mode failed for patch ${patch.id}",
                    extra = mapOf("patch_id" to patch.id, "mode" to mode, "git_output" to output.trim()),
                )
            }
            Output.emit(
                mapOf(
                    "patch_id" to patch.id,
                    "subject" to subject,
                    "mode" to mode,
                    "applied" to (mode == "am"),
                    "git_output" to output.trim(),
                ) + seriesFields,
            )
            return 0
        }
    }

    /** The series [patch] starts, or is in, from its first patch. */
    private suspend fun seriesOf(
        ctx: Context,
        patch: GitPatchEvent,
        args: Args,
        hints: Set<NormalizedRelayUrl>,
    ): List<GitPatchEvent> {
        val root = patch.seriesRootId()?.takeIf { it != patch.id }?.let { GitSupport.fetchEvent(ctx, it, args, hints) as? GitPatchEvent } ?: patch
        val home = GitSupport.homeOf(ctx, root, args, hints)
        val relays = GitSupport.readTargets(ctx, home.lead, args, hints)
        val filter = Filter(kinds = listOf(GitPatchEvent.KIND), authors = listOf(root.pubKey), tags = mapOf("e" to listOf(root.id)))
        ctx.drain(relays.associateWith { listOf(filter) })
        val series = GitMergeCommand.seriesOf(ctx, root, ctx.store.query(filter), relays)
        // A cover letter opens a series but changes nothing.
        return series.filter { !it.isCoverLetter() }.ifEmpty { throw CliFailure("not_found", "${patch.id} is a cover letter with no patches after it") }
    }

    /** [patch] as one mail of a mailbox: `format-patch` output is one already, a bare diff gets the line that starts it. */
    private fun asMail(patch: GitPatchEvent): String {
        val content = patch.content.trimEnd('\n') + "\n\n"
        return if (content.startsWith("From ")) content else "From ${patch.commit() ?: "0".repeat(40)} Mon Sep 17 00:00:00 2001\n$content"
    }

    /** Whether a `git am`, or a rebase that applies patches, is stopped halfway in [repoDir]: git keeps its place there. */
    private fun amInProgress(repoDir: File): Boolean = SystemGit.git(repoDir, "rev-parse", "--git-path", "rebase-apply")?.trim()?.let { repoDir.resolve(it).exists() } ?: false
}
