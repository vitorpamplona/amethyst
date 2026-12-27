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
import com.vitorpamplona.amethyst.commons.nip34Git.authority.GitAuthority
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip34Git.patch.GitPatchEvent
import com.vitorpamplona.quartz.nip34Git.status.GitStatusAppliedEvent
import com.vitorpamplona.quartz.nip34Git.status.GitStatusClosedEvent
import com.vitorpamplona.quartz.nip34Git.status.GitStatusDraftEvent
import com.vitorpamplona.quartz.nip34Git.status.GitStatusOpenEvent
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * `amy git open|applied|close|draft TARGET` — publish a NIP-34 status event
 * (kinds 1630 / 1631 / 1632 / 1633) against a patch, pull request, or issue.
 *
 *   open      1630 — mark open / reopen / ready-for-review
 *   applied   1631 — mark applied / merged (patches, PRs) or resolved (issues)
 *   close     1632 — close without applying
 *   draft     1633 — move back to draft
 *
 * The newest status from the root author or a repo maintainer is authoritative
 * (NIP-34). amy publishes the event; it does not enforce maintainership.
 */
object GitStatusCommands {
    suspend fun open(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int = simpleStatus(dataDir, rest, GitStatusOpenEvent.KIND)

    suspend fun close(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int = simpleStatus(dataDir, rest, GitStatusClosedEvent.KIND)

    suspend fun draft(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int = simpleStatus(dataDir, rest, GitStatusDraftEvent.KIND)

    /** open / close / draft share one shape: `TARGET [MESSAGE]`. */
    private suspend fun simpleStatus(
        dataDir: DataDir,
        rest: Array<String>,
        kind: Int,
    ): Int {
        val args = Args(rest)
        val ref = GitSupport.requireEventRef(args, 0, "target id")
        val msg = args.positionalOrNull(1).orEmpty()
        args.rejectUnknown("relay")
        args.rejectExtraPositionals(2)

        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val target = GitSupport.fetchEvent(ctx, ref, args) ?: return@use Output.error("not_found", "no event found for ${ref.input}")
            ctx.emitStatus(target, ref, args, kind, msg)
        }
    }

    /** `applied` (1631) additionally carries merge-commit / applied-as-commits / applied-patch tags. */
    suspend fun applied(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = GitSupport.requireEventRef(args, 0, "target id")
        val msg = args.positionalOrNull(1).orEmpty()
        val mergeCommit = args.flag("merge-commit")
        val appliedAsCommits = GitSupport.csv(args, "commit")
        val patchRefs = GitSupport.csv(args, "patch").map { requireNotNull(GitSupport.eventRef(it)) { "--patch expects note/nevent/64-hex ids, got '$it'" } }
        args.rejectUnknown("relay")
        args.rejectExtraPositionals(2)

        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val target = GitSupport.fetchEvent(ctx, ref, args) ?: return@use Output.error("not_found", "no event found for ${ref.input}")
            val appliedPatches =
                patchRefs.map { patch ->
                    val event = GitSupport.fetchEvent(ctx, patch, args) as? GitPatchEvent ?: return@use Output.error("not_found", "no patch (kind 1617) found for ${patch.input}")
                    EventHintBundle(event)
                }
            ctx.emitStatus(target, ref, args, GitStatusAppliedEvent.KIND, msg, mergeCommit, appliedAsCommits, appliedPatches)
        }
    }

    // ------------------------------------------------------------------

    /**
     * Signs and sends the status the app's status buttons write ([GitTemplates.status]): filed under
     * every confirmed maintainer's coordinate, with the earliest unique commit, to the repository's relays.
     */
    private suspend fun Context.emitStatus(
        target: Event,
        ref: GitSupport.EventRef,
        args: Args,
        kind: Int,
        content: String,
        mergeCommit: String? = null,
        appliedAsCommits: List<String> = emptyList(),
        appliedPatches: List<EventHintBundle<GitPatchEvent>> = emptyList(),
    ): Int {
        val home = GitSupport.homeOf(this, target, args, ref.relays)
        val authority = home.address?.let { GitSupport.authorityFor(this, it, home.lead, args, ref.relays) } ?: GitAuthority.EMPTY
        val template =
            GitTemplates.status(kind, ActionSupport.hinted(this, target), signer.pubKey, authority, content, mergeCommit, appliedAsCommits, appliedPatches)
                ?: error("unreachable status kind $kind")
        if (home.address != null && !authority.isMemberAt(signer.pubKey, target, TimeUtils.now())) {
            System.err.println("[git] warning: you neither opened this nor maintain ${home.address.toValue()}: clients won't count your status.")
        }
        return GitSupport.send(
            this,
            template,
            GitSupport.deliveryTargets(this, home, args),
            mapOf("status" to GitSupport.statusLabel(kind), "target" to target.id, "repository" to home.address?.toValue()),
        )
    }
}
