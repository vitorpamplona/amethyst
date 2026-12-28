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
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PublishResult
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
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
 * (NIP-34), so a status from anyone else is refused here unless `--force` ([judge]).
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
        val (targetRef, msg) = args.targetAndMessage() ?: return Output.error("bad_args", "expected a note/nevent/64-hex target id")
        val item = GitItemRef.of(args, targetRef)
        val force = args.bool("force")
        RawEventSupport.rejectUnknown(args)

        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val target = item.fetch(ctx, args)
            ctx.emitStatus(target, item.hints, args, kind, force, msg)
        }
    }

    /** `applied` (1631) additionally carries merge-commit / applied-as-commits / applied-patch tags. */
    suspend fun applied(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val (targetRef, msg) = args.targetAndMessage() ?: return Output.error("bad_args", "expected a note/nevent/64-hex target id")
        val item = GitItemRef.of(args, targetRef)
        val force = args.bool("force")
        val mergeCommit = args.flag("merge-commit")
        val appliedAsCommits = args.listFlag("commit")
        val patchRefs = args.listFlag("patch").map { GitItemRef.of(args, it) }
        RawEventSupport.rejectUnknown(args)

        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val target = item.fetch(ctx, args)
            val appliedPatches =
                patchRefs.map { ref ->
                    val patch = ref.fetch(ctx, args) as? GitPatchEvent ?: return@use Output.error("not_found", "no patch (kind 1617) found for ${ref.text}")
                    EventHintBundle(patch)
                }
            ctx.emitStatus(target, item.hints, args, GitStatusAppliedEvent.KIND, force, msg, mergeCommit, appliedAsCommits, appliedPatches)
        }
    }

    // ------------------------------------------------------------------

    /** `TARGET [MESSAGE]` — the shape every status verb shares. */
    private fun Args.targetAndMessage(): Pair<String, String>? {
        val ref = positionalOrNull(0) ?: return null
        return ref to (positionalOrNull(1) ?: "")
    }

    /**
     * Whether a status by the caller on [target] would count: its author's or a confirmed member's
     * does. One that nobody would honour fails as `not_authorized`, before a signer is asked for
     * anything, unless [force]. Null when the repository's announcement could not be found to tell.
     */
    fun judge(
        ctx: Context,
        target: Event,
        repo: GitSupport.LoadedRepository?,
        force: Boolean,
    ): Boolean? {
        val authority = repo?.authority ?: GitAuthority.EMPTY
        if (authority.isMemberAt(ctx.identity.pubKeyHex, target, TimeUtils.now())) return true
        if (!authority.canJudge(target)) {
            Output.warn("[git] no announcement found for the repository, so whether readers will honour this status is unknown")
            return null
        }
        if (!force) {
            throw GitFailure("not_authorized", "only the author or a confirmed maintainer or moderator sets the status of ${target.id}: readers would ignore yours (--force publishes it anyway)", mapOf("target" to target.id))
        }
        return false
    }

    /**
     * Signs and sends the status the app's status buttons write ([GitTemplates.status]): filed under
     * every confirmed maintainer's coordinate, with the earliest unique commit, to the repository's relays.
     */
    private suspend fun Context.emitStatus(
        target: Event,
        hints: Set<NormalizedRelayUrl>,
        args: Args,
        kind: Int,
        force: Boolean,
        content: String,
        mergeCommit: String? = null,
        appliedAsCommits: List<String> = emptyList(),
        appliedPatches: List<EventHintBundle<GitPatchEvent>> = emptyList(),
    ): Int {
        val repo = GitSupport.repositoryFor(this, target, args, hints)
        val authorized = judge(this, target, repo, force)
        val sent = send(this, target, repo, args, kind, content, mergeCommit, appliedAsCommits, appliedPatches, hints)
        RawEventSupport.publishGuard(sent.ack, sent.event.id)?.let { return it }
        Output.emit(
            mapOf(
                "event_id" to sent.event.id,
                "kind" to kind,
                "status" to GitSupport.statusLabel(kind),
                "target" to target.id,
                "repository" to repo?.address?.toValue(),
                "authorized" to authorized,
            ) + RawEventSupport.ackFields(sent.ack),
        )
        return 0
    }

    class Sent(
        val event: Event,
        val ack: Map<NormalizedRelayUrl, PublishResult>,
    )

    /** Signs and publishes a status of [kind] on [target]; [judge] it first. */
    suspend fun send(
        ctx: Context,
        target: Event,
        repo: GitSupport.LoadedRepository?,
        args: Args,
        kind: Int,
        content: String = "",
        mergeCommit: String? = null,
        appliedAsCommits: List<String> = emptyList(),
        appliedPatches: List<EventHintBundle<GitPatchEvent>> = emptyList(),
        /** Where [target] was said to be, for one whose repository isn't found. */
        hints: Set<NormalizedRelayUrl> = emptySet(),
    ): Sent {
        val template =
            GitTemplates.status(kind, ActionSupport.hinted(ctx, target), ctx.signer.pubKey, repo?.authority ?: GitAuthority.EMPTY, content, mergeCommit, appliedAsCommits, appliedPatches)
                ?: error("unreachable status kind $kind")
        val signed = ctx.signer.sign(template)
        return Sent(signed, ctx.publish(signed, GitSupport.deliveryTargets(ctx, repo, args, hints)))
    }
}
