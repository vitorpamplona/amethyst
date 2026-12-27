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
import com.vitorpamplona.amethyst.cli.Stdin
import com.vitorpamplona.amethyst.commons.nip34Git.actions.GitTemplates
import com.vitorpamplona.amethyst.commons.nip34Git.local.GitRepositoryName

/**
 * `amy git comment TARGET [BODY]` — reply to a NIP-34 issue, patch, pull
 * request, or repository with a NIP-22 kind:1111 comment (the modern
 * replacement for the deprecated kind:1622 git reply). TARGET is a
 * note/nevent/64-hex event id, the start of one, or a repository in any of its forms.
 * BODY comes from the argument or stdin.
 */
object GitCommentCommand {
    suspend fun comment(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val targetRef = args.positional(0, "target-event-or-repo")
        val bodyArg = args.positionalOrNull(1)
        val repoName = GitRepositoryName.parse(targetRef)
        val item = if (repoName == null) GitItemRef.of(args, targetRef) else null
        RawEventSupport.rejectUnknown(args)
        val body = (bodyArg?.takeIf { it != "-" } ?: Stdin.readTextInsteadOf("comment body")).trim()
        if (body.isBlank()) return Output.error("bad_args", "empty comment (pass BODY as an argument or on stdin)")

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val event = item?.fetch(ctx, args)
            // A comment on a comment goes where its issue, patch or PR is read, whatever client wrote it.
            val repo = if (event != null) GitSupport.repositoryFor(ctx, event, args) else repoName?.let { GitSupport.load(ctx, GitRepoArg.locator(ctx, it), args) }
            val target = event ?: repo?.lead ?: return Output.error("not_found", "no event or repository found for $targetRef")
            val template = GitTemplates.comment(body, ActionSupport.hinted(ctx, target))
            val signed = ctx.signer.sign(template)
            val targets = GitSupport.deliveryTargets(ctx, repo?.lead, args)
            val ack = ctx.publish(signed, targets)
            RawEventSupport.publishGuard(ack, signed.id)?.let { return it }
            Output.emit(
                mapOf(
                    "event_id" to signed.id,
                    "kind" to signed.kind,
                    "in_reply_to" to target.id,
                    "target_kind" to target.kind,
                ) + RawEventSupport.ackFields(ack),
            )
            return 0
        }
    }
}
