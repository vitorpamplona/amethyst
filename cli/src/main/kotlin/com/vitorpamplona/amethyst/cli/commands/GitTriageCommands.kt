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
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import com.vitorpamplona.quartz.nip34Git.review.GitReviewEvent

/**
 * `amy git rename|review|resolve` — the triage and review actions of the app's issue / PR screen
 * (its triage bar, review panel and inline review), built by the same [GitTemplates]:
 *
 *   rename  TARGET TITLE               a subject label that retitles the item
 *   review  TARGET VERDICT [--summary] ACK, NACK, concept-ack, concept-nack or changes-required,
 *                                      quoting your own inline comments on it
 *   resolve TARGET COMMENT_ID          marks the inline thread COMMENT_ID opens resolved
 */
object GitTriageCommands {
    suspend fun rename(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = args.positional(0, "target-event-id")
        val title = args.positional(1, "title").trim()
        if (title.isEmpty()) return Output.error("bad_args", "git rename needs a non-empty title")
        val id = GitSupport.resolveEventId(ref) ?: return Output.error("bad_args", "expected a note/nevent/64-hex target id")
        args.rejectUnknown("relay")
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val target = GitSupport.fetchEvent(ctx, id, args) ?: return@use Output.error("not_found", "no event found for $ref")
            send(ctx, target, args, GitTemplates.rename(target, null, title), mapOf("title" to title))
        }
    }

    suspend fun review(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = args.positional(0, "target-event-id")
        val verdictArg = args.positional(1, "verdict")
        val verdict = parseVerdict(verdictArg) ?: return Output.error("bad_args", "verdict must be one of ${GitReviewEvent.Verdict.entries.joinToString { it.code }}")
        val summary = args.flag("summary").orEmpty()
        val id = GitSupport.resolveEventId(ref) ?: return Output.error("bad_args", "expected a note/nevent/64-hex target id")
        args.rejectUnknown("relay")
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val target = GitSupport.fetchEvent(ctx, id, args) ?: return@use Output.error("not_found", "no event found for $ref")
            // The inline comments this user left on the item: the review quotes them, as the app's does.
            val repliesFilter = Filter(kinds = listOf(CommentEvent.KIND), authors = listOf(ctx.signer.pubKey), tags = mapOf("E" to listOf(target.id)))
            ctx.drain(GitSupport.readTargets(ctx, repoOf(ctx, target, args), args).associateWith { listOf(repliesFilter) })
            val mine = GitTemplates.myInlineComments(ctx.store.query<Event>(repliesFilter), ctx.signer.pubKey)
            val template = GitTemplates.review(verdict, summary, EventHintBundle(target), mine.map { EventHintBundle(it) })
            send(ctx, target, args, template, mapOf("verdict" to verdict.code, "quoted_comments" to mine.size))
        }
    }

    suspend fun resolve(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = args.positional(0, "target-event-id")
        val commentRef = args.positional(1, "comment-id")
        val id = GitSupport.resolveEventId(ref) ?: return Output.error("bad_args", "expected a note/nevent/64-hex target id")
        val commentId = GitSupport.resolveEventId(commentRef) ?: return Output.error("bad_args", "expected a note/nevent/64-hex comment id")
        args.rejectUnknown("relay")
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val target = GitSupport.fetchEvent(ctx, id, args) ?: return@use Output.error("not_found", "no event found for $ref")
            val comment = GitSupport.fetchEvent(ctx, commentId, args) as? CommentEvent ?: return@use Output.error("not_found", "no comment (kind 1111) found for $commentRef")
            send(ctx, target, args, GitTemplates.resolveThread(EventHintBundle(target), EventHintBundle(comment)), mapOf("thread" to comment.id))
        }
    }

    /** `ack`, `concept-ack`, `Concept ACK`, `changes_required`… in any case. */
    internal fun parseVerdict(raw: String): GitReviewEvent.Verdict? {
        fun key(s: String) = s.lowercase().replace(Regex("[^a-z]"), "")
        return GitReviewEvent.Verdict.entries.firstOrNull { key(it.code) == key(raw) || key(it.name) == key(raw) }
    }

    private suspend fun repoOf(
        ctx: Context,
        target: Event,
        args: Args,
    ) = GitSupport.repositoryOf(target)?.let { GitSupport.fetchRepo(ctx, Address(it.kind, it.pubKeyHex, it.dTag), args) }

    private suspend fun <T : Event> send(
        ctx: Context,
        target: Event,
        args: Args,
        template: EventTemplate<T>,
        extra: Map<String, Any?>,
    ): Int {
        val signed = ctx.signer.sign(template)
        val targets = GitSupport.deliveryTargets(ctx, repoOf(ctx, target, args), args)
        val ack = ctx.publish(signed, targets)
        RawEventSupport.publishGuard(ack, signed.id)?.let { return it }
        Output.emit(mapOf("event_id" to signed.id, "kind" to signed.kind, "target" to target.id) + extra + RawEventSupport.ackFields(ack))
        return 0
    }
}
