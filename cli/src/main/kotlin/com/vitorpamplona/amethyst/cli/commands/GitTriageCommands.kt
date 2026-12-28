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
import com.vitorpamplona.amethyst.commons.actions.DeletionActions
import com.vitorpamplona.amethyst.commons.nip34Git.actions.GitTemplates
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import com.vitorpamplona.quartz.nip34Git.issue.GitIssueEvent
import com.vitorpamplona.quartz.nip34Git.patch.GitPatchEvent
import com.vitorpamplona.quartz.nip34Git.pr.GitPullRequestEvent
import com.vitorpamplona.quartz.nip34Git.review.GitReviewEvent
import com.vitorpamplona.quartz.nip34Git.review.isGitThreadResolution
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * `amy git rename|review|resolve|unresolve|cover-note` — the triage and review actions of the
 * app's issue / PR screen (its triage bar, review panel and inline review), built by the same
 * [GitTemplates]:
 *
 *   rename     TARGET TITLE               a subject label that retitles the item
 *   review     TARGET VERDICT [--summary] ACK, NACK, concept-ack, concept-nack or changes-required,
 *                                         quoting your own inline comments on it
 *   resolve    TARGET COMMENT_ID          marks the inline thread COMMENT_ID opens resolved
 *   unresolve  COMMENT_ID                 takes your resolution of it back
 *   cover-note TARGET [TEXT|stdin]        the summary shown above its description
 */
object GitTriageCommands {
    suspend fun rename(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = GitItemRef.of(args, args.positional(0, "target-event-id"))
        val title = args.positional(1, "title").trim()
        if (title.isEmpty()) return Output.error("bad_args", "git rename needs a non-empty title")
        RawEventSupport.rejectUnknown(args)
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val target = ref.fetch(ctx, args)
            GitSupport.send(ctx, GitTemplates.rename(target, null, title), GitSupport.deliveryTargets(ctx, GitSupport.repositoryFor(ctx, target, args, ref.hints), args, ref.hints), mapOf("target" to target.id, "title" to title))
        }
    }

    suspend fun review(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = GitItemRef.of(args, args.positional(0, "target-event-id"))
        val verdict = parseVerdict(args.positional(1, "verdict")) ?: return Output.error("bad_args", "verdict must be one of ${GitReviewEvent.Verdict.entries.joinToString { it.code }}")
        val summary = args.flag("summary").orEmpty()
        RawEventSupport.rejectUnknown(args)
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val target = ref.fetch(ctx, args)
            val repo = GitSupport.repositoryFor(ctx, target, args, ref.hints)
            // The inline comments this user left on the item: the review quotes them, as the app's does.
            val repliesFilter = Filter(kinds = listOf(CommentEvent.KIND), authors = listOf(ctx.signer.pubKey), tags = mapOf("E" to listOf(target.id)))
            ctx.drain((repo?.relays ?: GitSupport.relaysToAsk(ctx, args, ref.hints)).associateWith { listOf(repliesFilter) })
            val mine = GitTemplates.myInlineComments(ctx.store.query<Event>(repliesFilter), ctx.signer.pubKey)
            val template = GitTemplates.review(verdict, summary, ActionSupport.hinted(ctx, target), mine.map { ActionSupport.hinted(ctx, it) })
            GitSupport.send(ctx, template, GitSupport.deliveryTargets(ctx, repo, args, ref.hints), mapOf("target" to target.id, "verdict" to verdict.code, "quoted_comments" to mine.size))
        }
    }

    suspend fun resolve(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = GitItemRef.of(args, args.positional(0, "target-event-id"))
        val commentRef = GitItemRef.of(args, args.positional(1, "comment-id"))
        RawEventSupport.rejectUnknown(args)
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val target = ref.fetch(ctx, args)
            val repo = GitSupport.repositoryFor(ctx, target, args, ref.hints)
            val comment = commentRef.fetchComment(ctx, args, target)
            if (target.id !in comment.rootEventIds()) return@use Output.error("bad_args", "${commentRef.text} is not in the thread of ${ref.text}")
            val template = GitTemplates.resolveThread(ActionSupport.hinted(ctx, target), ActionSupport.hinted(ctx, comment))
            GitSupport.send(ctx, template, GitSupport.deliveryTargets(ctx, repo, args, ref.hints), mapOf("target" to target.id, "thread" to comment.id))
        }
    }

    /** The app's "Reopen" on a resolved inline thread: deletes this account's own resolutions of it. */
    suspend fun unresolve(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = GitItemRef.of(args, args.positional(0, "comment-id"))
        RawEventSupport.rejectUnknown(args)
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val comment = ref.fetch(ctx, args) as? CommentEvent ?: return@use Output.error("not_found", "no comment (kind 1111) found for ${ref.text}")
            val repo = GitSupport.repositoryFor(ctx, comment, args, ref.hints)
            val filter = Filter(kinds = listOf(CommentEvent.KIND), tags = mapOf("e" to listOf(comment.id)))
            ctx.drain((repo?.relays ?: GitSupport.relaysToAsk(ctx, args, ref.hints)).associateWith { listOf(filter) })
            val (mine, others) =
                ctx.store
                    .query<CommentEvent>(filter)
                    .filter { it.isGitThreadResolution() }
                    .partition { it.pubKey == ctx.signer.pubKey }
            if (mine.isEmpty()) {
                val why = if (others.isEmpty()) "nobody has resolved ${ref.text}" else "${ref.text} was resolved by someone else; only they can take it back"
                return@use Output.error("not_found", why)
            }
            val targets = GitSupport.deletionTargets(ctx, repo, args, ref.hints)
            val deletion = DeletionActions.delete(mine, ctx.signer).first()
            val ack = ctx.publish(deletion, targets)
            RawEventSupport.publishGuard(ack, deletion.id)?.let { return@use it }
            Output.emit(
                mapOf(
                    "event_id" to deletion.id,
                    "thread" to comment.id,
                    "deleted" to mine.map { it.id },
                    // Another member's resolution still closes the thread.
                    "still_resolved_by" to others.map { it.pubKey }.distinct(),
                ) + RawEventSupport.ackFields(ack),
            )
            0
        }
    }

    suspend fun coverNote(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val ref = GitItemRef.of(args, args.positional(0, "target-event-id"))
        val textArg = TextArg.at(args, 1)
        RawEventSupport.rejectUnknown(args)
        val text = textArg.orStdin("cover note").trim()
        if (text.isEmpty()) return Output.error("bad_args", "empty cover note (pass TEXT as an argument or on stdin)")
        return Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val target = ref.fetch(ctx, args)
            if (target !is GitIssueEvent && target !is GitPatchEvent && target !is GitPullRequestEvent) return@use Output.error("bad_args", "${ref.text} is not an issue, patch or pull request")
            val loaded = GitReadCommands.loadItem(ctx, target, args, ref.hints)
            // Clients show only the ones a member signs: anyone else's would be sent for nobody.
            if (!loaded.authority.isMemberAt(ctx.signer.pubKey, target, TimeUtils.now())) {
                return@use Output.error("forbidden", "only its author or a member of the repository can set the cover note of ${ref.text}")
            }
            GitSupport.send(ctx, GitTemplates.coverNote(text, ActionSupport.hinted(ctx, target)), GitSupport.deliveryTargets(ctx, loaded.repo, args, ref.hints), mapOf("target" to target.id, "content" to text))
        }
    }

    /** `ack`, `concept-ack`, `Concept ACK`, `changes_required`… in any case. */
    internal fun parseVerdict(raw: String): GitReviewEvent.Verdict? {
        fun key(s: String) = s.lowercase().replace(Regex("[^a-z]"), "")
        return GitReviewEvent.Verdict.entries.firstOrNull { key(it.code) == key(raw) || key(it.name) == key(raw) }
    }
}
