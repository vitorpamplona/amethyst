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
import com.vitorpamplona.amethyst.commons.nip34Git.actions.GitTemplates
import com.vitorpamplona.amethyst.commons.nip34Git.local.GitRepositoryName
import com.vitorpamplona.amethyst.commons.nip34Git.local.GitSafety
import com.vitorpamplona.quartz.nip34Git.patch.GitPatchEvent
import com.vitorpamplona.quartz.nip34Git.pr.GitPullRequestEvent

/**
 * `amy git comment TARGET [BODY]` — reply to a NIP-34 issue, patch, pull
 * request, or repository with a NIP-22 kind:1111 comment (the modern
 * replacement for the deprecated kind:1622 git reply). TARGET is a
 * note/nevent/64-hex event id, the start of one, or a repository in any of its forms.
 * BODY comes from the argument or stdin.
 *
 * With `--path` and `--line` it is an inline review comment on a patch's or PR's change, which
 * `git review` quotes and `git resolve` closes.
 */
object GitCommentCommand {
    suspend fun comment(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val targetRef = args.positional(0, "target-event-or-repo")
        val text = TextArg.at(args, 1)
        val repoName = GitRepositoryName.parse(targetRef)
        val item = if (repoName == null) GitItemRef.of(args, targetRef) else null
        val path = args.flag("path")
        val lines = args.flag("line")?.let(::parseLines)
        val removed = args.bool("removed")
        val commit = args.flag("commit")
        val imetas = GitSupport.imetas(args)
        RawEventSupport.rejectUnknown(args)
        if ((path == null) != (lines == null)) return Output.error("bad_args", "an inline comment needs both --path FILE and --line N[-M]")
        if (path == null && (removed || commit != null)) return Output.error("bad_args", "--removed and --commit go with --path and --line")
        if (path != null && imetas.isNotEmpty()) return Output.error("bad_args", "--imeta does not go on an inline comment")
        if (commit != null && !GitSafety.isCommitId(commit)) return Output.error("bad_args", "--commit needs a full commit id, got '$commit'")
        val body = text.orStdin("comment body").trim()
        if (body.isBlank()) return Output.error("bad_args", "empty comment (pass BODY as an argument or on stdin)")
        GitSupport.requireLinked(imetas, body)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val event = item?.fetch(ctx, args)
            // A comment on a comment goes where its issue, patch or PR is read, whatever client wrote it.
            val hints = item?.hints.orEmpty()
            val repo = if (event != null) GitSupport.repositoryFor(ctx, event, args, hints) else repoName?.let { GitSupport.load(ctx, GitRepoArg.locator(ctx, it), args) }
            val target = event ?: repo?.lead ?: return Output.error("not_found", "no event or repository found for $targetRef")
            val hinted = ActionSupport.hinted(ctx, target)
            val answered = mapOf("in_reply_to" to target.id, "target_kind" to target.kind)
            if (path == null || lines == null) {
                return GitSupport.send(ctx, GitTemplates.comment(body, hinted, imetas), GitSupport.deliveryTargets(ctx, repo, args, hints), answered)
            }

            if (target !is GitPullRequestEvent && target !is GitPatchEvent) return Output.error("bad_args", "$targetRef is not a pull request or patch: only a change has lines to comment on")
            // The lines are read at a commit: the tip the reviewer sees, unless they say another.
            val loaded = GitReadCommands.loadItem(ctx, target, args, hints)
            val at = commit ?: loaded.details.currentCommit
            val template = GitTemplates.inlineComment(body, hinted, path, lines.first, lines.last, removed, at, loaded.authority.coordinatesToTag(target))
            return GitSupport.send(
                ctx,
                template,
                GitSupport.deliveryTargets(ctx, loaded.repo, args, hints),
                answered + mapOf("path" to path, "start_line" to lines.first, "end_line" to lines.last, "removed_side" to removed, "commit" to at),
            )
        }
    }

    /** `42` or `42-48`: line numbers from 1. */
    private fun parseLines(raw: String): IntRange {
        val bounds = raw.split('-').map { it.trim().toIntOrNull() }
        val start = bounds.first()
        val end = bounds.last()
        require(bounds.size <= 2 && start != null && end != null && start >= 1 && end >= start) { "--line expects N or N-M, got '$raw'" }
        return start..end
    }
}
