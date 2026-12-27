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
import com.vitorpamplona.amethyst.commons.nip34Git.pr.GitPullRequestDiffs
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip34Git.patch.GitDiffFile
import com.vitorpamplona.quartz.nip34Git.patch.GitPatchEvent
import com.vitorpamplona.quartz.nip34Git.patch.ParsedPatch
import com.vitorpamplona.quartz.nip34Git.patch.UnifiedDiffParser
import com.vitorpamplona.quartz.nip34Git.pr.GitPullRequestEvent
import kotlin.coroutines.cancellation.CancellationException

/**
 * `amy git diff TARGET [--stat] [--name-only] [--revision N]` — what a pull request or a patch
 * series changes, as the app's changes screen shows it: a PR's tip against its merge base, read
 * from the servers that hold it, or the diffs its patches carry. The line numbers are the ones
 * `amy git comment --path --line` takes (`--removed` for a deleted line's old number).
 *
 * Revision 1 is the original; each later one is a push to the PR, or a new version of the series.
 */
object GitDiffCommand {
    suspend fun diff(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = GitSupport.requireEventRef(args, 0, "pull request or patch id")
        val stat = args.bool("stat")
        val nameOnly = args.bool("name-only")
        val asked = args.flag("revision")?.let { requireNotNull(it.toIntOrNull()) { "--revision expects a number, got '$it'" } }
        args.rejectUnknown("relay")
        args.rejectExtraPositionals(1)
        require(asked == null || asked > 0) { "--revision counts from 1, the original" }
        if (stat && nameOnly) return Output.error("bad_args", "--stat and --name-only don't go together")

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val target = GitSupport.fetchEvent(ctx, ref, args) ?: return Output.error("not_found", "no event found for ${ref.input}")
            if (target !is GitPullRequestEvent && target !is GitPatchEvent) return Output.error("bad_args", "${ref.input} is not a pull request or patch")
            val loaded = GitReadCommands.loadItem(ctx, target, args, ref.relays)
            val revisions = 1 + if (target is GitPullRequestEvent) loaded.details.updates.size else loaded.details.seriesRevisions.size
            val revision = asked ?: revisions
            if (revision !in 1..revisions) return Output.error("not_found", "${ref.input} has $revisions revision${if (revisions == 1) "" else "s"}, not $revision")
            val head = mapOf("event_id" to target.id, "subject" to GitReadCommands.summary(loaded.details)["subject"], "revision" to revision, "revisions" to revisions)

            fun files(patch: ParsedPatch): List<Any?> =
                when {
                    nameOnly -> patch.files.map { it.displayPath }
                    stat -> patch.files.map(::statOf)
                    else -> patch.files.map(::fileOf)
                }

            if (target is GitPullRequestEvent) {
                val update = loaded.details.updates.getOrNull(revision - 2)
                val tip = if (update == null) target.currentCommit() else update.currentCommit()
                val base = if (update == null) target.mergeBase() else update.mergeBase()
                return pullRequestDiff(ctx, loaded, target, tip, base, update?.cloneUrls().orEmpty()) { patch ->
                    head + mapOf("event_id" to target.id) + commitFields(tip, base) + totals(listOf(patch)) + mapOf("files" to files(patch))
                }
            }

            val root: Event = if (revision == 1) target else loaded.details.seriesRevisions[revision - 2]
            // A series can be upgraded to a pull request: its diff is then the pull request's.
            if (root is GitPullRequestEvent) {
                val pr = GitReadCommands.loadItem(ctx, root, args, ref.relays)
                val tip = pr.details.currentCommit
                val base = pr.details.mergeBase
                return pullRequestDiff(ctx, pr, root, tip, base, pr.details.cloneUrls) { patch ->
                    head + mapOf("revision_event_id" to root.id) + commitFields(tip, base) + totals(listOf(patch)) + mapOf("files" to files(patch))
                }
            }
            val first = root as GitPatchEvent
            val known = ctx.store.query<GitPatchEvent>(Filter(kinds = listOf(GitPatchEvent.KIND), authors = listOf(first.pubKey), tags = mapOf("e" to listOf(first.id))))
            val series = GitMergeCommand.seriesOf(ctx, first, known, loaded.relays).map { it to UnifiedDiffParser.parse(it.content) }
            Output.emit(
                head + mapOf("revision_event_id" to first.id.takeIf { it != target.id }) + totals(series.map { it.second }) +
                    mapOf(
                        "patches" to
                            series.map { (patch, parsed) ->
                                mapOf("event_id" to patch.id, "subject" to patch.subject(), "commit" to patch.commit(), "files" to files(parsed))
                            },
                    ),
            )
            return 0
        }
    }

    private suspend fun pullRequestDiff(
        ctx: Context,
        loaded: GitReadCommands.LoadedItem,
        pullRequest: GitPullRequestEvent,
        tip: String?,
        base: String?,
        cloneUrls: List<String>,
        fields: (ParsedPatch) -> Map<String, Any?>,
    ): Int {
        if (tip.isNullOrBlank()) return Output.error("not_found", "the pull request names no commit")
        val lead = loaded.home.lead
        val clones = (cloneUrls + pullRequest.cloneUrls() + lead?.clones().orEmpty()).distinct()
        val patch =
            try {
                GitPullRequestDiffs.compute(GitSupport.gitClient(ctx, listOfNotNull(lead)), clones, tip, base)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return Output.error("unreachable", "no server named by the pull request or its repository sent the change: ${e.message ?: e}", mapOf("current_commit" to tip, "clone" to clones))
            }
        Output.emit(fields(patch))
        return 0
    }

    private fun commitFields(
        tip: String?,
        base: String?,
    ) = mapOf("current_commit" to tip, "merge_base" to base?.takeIf { it.isNotBlank() })

    private fun totals(patches: List<ParsedPatch>): Map<String, Any?> =
        mapOf(
            "file_count" to patches.flatMap { patch -> patch.files.map { it.displayPath } }.distinct().size,
            "additions" to patches.sumOf { it.totalAdditions },
            "deletions" to patches.sumOf { it.totalDeletions },
        )

    internal fun statOf(file: GitDiffFile): Map<String, Any?> =
        mapOf(
            "path" to file.displayPath,
            "old_path" to file.oldPath.takeIf { it != file.newPath && file.newPath != null },
            "change" to file.change.name.lowercase(),
            "binary" to file.isBinary,
            "additions" to file.additions,
            "deletions" to file.deletions,
        )

    internal fun fileOf(file: GitDiffFile): Map<String, Any?> =
        statOf(file) +
            mapOf(
                "hunks" to
                    file.hunks.map { hunk ->
                        mapOf(
                            "header" to hunk.header,
                            "lines" to
                                hunk.lines.map {
                                    mapOf("type" to it.type.name.lowercase(), "old" to it.oldNumber, "new" to it.newNumber, "text" to it.content)
                                },
                        )
                    },
            )
}
