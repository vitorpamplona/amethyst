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
import com.vitorpamplona.amethyst.commons.nip34Git.checkout.GitCheckoutCommands
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip34Git.patch.GitPatchEvent
import com.vitorpamplona.quartz.nip34Git.pr.GitPullRequestEvent

/**
 * `amy git comment TARGET [BODY]` — reply to a NIP-34 issue, patch, pull request, another
 * comment, or a repository with a NIP-22 kind:1111 comment. TARGET is a note/nevent/64-hex event
 * id, or any form of repository reference. BODY comes from the argument or stdin.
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
        val path = args.flag("path")
        val lines = args.flag("line")?.let(::parseLines)
        val removed = args.bool("removed")
        val commit = args.flag("commit")
        val body = GitSupport.text(args, 1, "comment").orEmpty().trim()
        val imetas = GitSupport.imetas(args, body)
        args.rejectUnknown("relay")
        args.rejectExtraPositionals(2)
        if (body.isBlank()) return Output.error("bad_args", "empty comment (pass BODY as an argument or on stdin)")
        if ((path == null) != (lines == null)) return Output.error("bad_args", "an inline comment needs both --path FILE and --line N[-M]")
        if (path == null && (removed || commit != null)) return Output.error("bad_args", "--removed and --commit go with --path and --line")
        if (path != null && imetas.isNotEmpty()) return Output.error("bad_args", "--imeta does not go on an inline comment")
        require(commit == null || GitCheckoutCommands.isCommitId(commit)) { "--commit needs a full commit id, got '$commit'" }

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val (target, home) = resolveTarget(ctx, targetRef, args) ?: return Output.error("not_found", "no event or repository found for $targetRef")
            val hint = ActionSupport.hinted(ctx, target)
            val answered = mapOf("in_reply_to" to target.id, "target_kind" to target.kind)
            if (path == null || lines == null) {
                return GitSupport.send(ctx, GitTemplates.comment(body, hint, imetas), GitSupport.deliveryTargets(ctx, home, args), answered)
            }

            if (target !is GitPullRequestEvent && target !is GitPatchEvent) return Output.error("bad_args", "$targetRef is not a pull request or patch: only a change has lines to comment on")
            // The lines are read at a commit: the tip the reviewer sees, unless they say another.
            val loaded = GitReadCommands.loadItem(ctx, target, args, home.hints)
            val at = commit ?: loaded.details.currentCommit
            val template = GitTemplates.inlineComment(body, hint, path, lines.first, lines.last, removed, at, loaded.authority.coordinatesToTag(target))
            return GitSupport.send(
                ctx,
                template,
                GitSupport.deliveryTargets(ctx, home, args),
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

    /** Resolve TARGET as an event id first, then fall back to a repository. */
    private suspend fun resolveTarget(
        ctx: Context,
        input: String,
        args: Args,
    ): Pair<Event, GitSupport.Home>? {
        GitSupport.eventRef(input)?.let { ref ->
            GitSupport.fetchEvent(ctx, ref, args)?.let { return it to GitSupport.homeOf(ctx, it, args, ref.relays) }
        }
        val ref = GitSupport.repositoryRef(input) ?: return null
        val repo = GitSupport.fetchRepo(ctx, ref.address, args, ref.relays) ?: return null
        return repo to GitSupport.Home(ref.address, repo, ref.relays.toSet())
    }
}
