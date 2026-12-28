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
import com.vitorpamplona.amethyst.commons.buzz.actions.ForumPostTemplates
import com.vitorpamplona.quartz.buzz.forum.ForumCommentEvent
import com.vitorpamplona.quartz.buzz.forum.ForumPostEvent
import com.vitorpamplona.quartz.buzz.forum.ForumVoteEvent
import com.vitorpamplona.quartz.buzz.forum.tags.VoteDirection
import com.vitorpamplona.quartz.buzz.stream.CanvasEvent
import com.vitorpamplona.quartz.buzz.stream.tags.ExpectedRevisionTag
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl

/**
 * `amy buzz forum …` and `amy buzz canvas …`: thin verbs over the builders the app's forum
 * screens ([ForumPostEvent], [ForumCommentEvent], [ForumVoteEvent]) and its canvas editor
 * ([CanvasEvent] with `expected-revision`, as `BuzzCanvasWriter`) use, so a harness sends exactly
 * what the app sends. Reads are by `#h` (and `#e` for a forum thread).
 */
object BuzzForumCommands {
    private val FORUM_USAGE =
        """
        |amy buzz forum post RELAY GID <text>                       a forum post (45001)
        |amy buzz forum comment RELAY GID ROOT <text> [--parent ID] a comment (45003) on post ROOT
        |amy buzz forum vote RELAY GID TARGET up|down              a vote (45002) on a post or comment
        |amy buzz forum read RELAY GID [--root ID] [--timeout S]   posts, or one post's comments and votes
        """.trimMargin()

    private val CANVAS_USAGE =
        """
        |amy buzz canvas get RELAY GID [--timeout S]               the channel's canvas head (40100)
        |amy buzz canvas set RELAY GID <markdown> [--expected ID|none]
        |                                                         write a revision; default: assert the head
        """.trimMargin()

    suspend fun forum(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "buzz forum",
            tail,
            FORUM_USAGE,
            mapOf(
                "post" to { rest -> post(dataDir, rest) },
                "comment" to { rest -> comment(dataDir, rest) },
                "vote" to { rest -> vote(dataDir, rest) },
                "read" to { rest -> forumRead(dataDir, rest) },
            ),
        )

    suspend fun canvas(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "buzz canvas",
            tail,
            CANVAS_USAGE,
            mapOf(
                "get" to { rest -> canvasGet(dataDir, rest) },
                "set" to { rest -> canvasSet(dataDir, rest) },
            ),
        )

    private suspend fun post(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val usage = "buzz forum post RELAY GID <text>"
        val args = Args(rest)
        val text = args.positionalOrNull(2)?.takeIf { it.isNotBlank() } ?: return Output.error("bad_args", usage)
        return publishScoped(dataDir, args, usage) { _, groupId -> ForumPostTemplates.forumPost(groupId, text)!! }
    }

    private suspend fun comment(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val usage = "buzz forum comment RELAY GID ROOT <text> [--parent ID]"
        val args = Args(rest)
        val root = args.positionalOrNull(2) ?: return Output.error("bad_args", usage)
        val text = args.positionalOrNull(3)?.takeIf { it.isNotBlank() } ?: return Output.error("bad_args", usage)
        // A top-level comment's parent is the root, as ForumReplyNewMessageViewModel writes it.
        val parent = args.flag("parent") ?: root
        return publishScoped(dataDir, args, usage) { _, groupId ->
            ForumCommentEvent.build(groupId, text.trim(), rootEventId = root, parentEventId = parent)
        }
    }

    private suspend fun vote(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val usage = "buzz forum vote RELAY GID TARGET up|down"
        val args = Args(rest)
        val target = args.positionalOrNull(2) ?: return Output.error("bad_args", usage)
        val direction =
            when (args.positionalOrNull(3)) {
                "up" -> VoteDirection.UP
                "down" -> VoteDirection.DOWN
                else -> return Output.error("bad_args", usage)
            }
        return publishScoped(dataDir, args, usage) { _, groupId -> ForumVoteEvent.build(groupId, target, direction) }
    }

    private suspend fun forumRead(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val usage = "buzz forum read RELAY GID [--root ID] [--timeout S]"
        val relayUrl = args.positionalOrNull(0) ?: return Output.error("bad_args", usage)
        val groupId = args.positionalOrNull(1) ?: return Output.error("bad_args", usage)
        val relay = normalizeGroupRelay(relayUrl) ?: return Output.error("bad_args", "invalid relay url: $relayUrl")
        val root = args.flag("root")
        val timeoutSecs = args.longFlag("timeout", 8, min = 0)
        args.rejectUnknown("root", "timeout")

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val filter =
                if (root == null) {
                    Filter(kinds = listOf(ForumPostEvent.KIND), tags = mapOf("h" to listOf(groupId)), limit = 100)
                } else {
                    Filter(
                        kinds = listOf(ForumCommentEvent.KIND, ForumVoteEvent.KIND),
                        tags = mapOf("h" to listOf(groupId), "e" to listOf(root)),
                        limit = 200,
                    )
                }
            val events =
                ctx
                    .drain(mapOf(relay to listOf(filter)), timeoutSecs * 1000, pendingOnAuthRequired = true)
                    .map { it.second }
                    .distinctBy { it.id }
                    .sortedBy { it.createdAt }
                    .map { mapOf("id" to it.id, "kind" to it.kind, "author" to it.pubKey, "content" to it.content, "tags" to it.tags.map { t -> t.toList() }) }
            Output.emit(mapOf("group_id" to groupId, "relay" to relay.url, "root" to root, "count" to events.size, "events" to events))
            return 0
        }
    }

    private suspend fun fetchCanvasHead(
        ctx: Context,
        relay: NormalizedRelayUrl,
        groupId: String,
        timeoutSecs: Long,
    ): CanvasEvent? =
        ctx
            .drain(mapOf(relay to listOf(Filter(kinds = listOf(CanvasEvent.KIND), tags = mapOf("h" to listOf(groupId)), limit = 20))), timeoutSecs * 1000, pendingOnAuthRequired = true)
            .map { it.second }
            .filterIsInstance<CanvasEvent>()
            .fold(null as CanvasEvent?) { head, next -> if (next.isNewerHeadThan(head)) next else head }

    private suspend fun canvasGet(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val usage = "buzz canvas get RELAY GID [--timeout S]"
        val relayUrl = args.positionalOrNull(0) ?: return Output.error("bad_args", usage)
        val groupId = args.positionalOrNull(1) ?: return Output.error("bad_args", usage)
        val relay = normalizeGroupRelay(relayUrl) ?: return Output.error("bad_args", "invalid relay url: $relayUrl")
        val timeoutSecs = args.longFlag("timeout", 8, min = 0)
        args.rejectUnknown("timeout")
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val head = fetchCanvasHead(ctx, relay, groupId, timeoutSecs)
            Output.emit(
                mapOf(
                    "group_id" to groupId,
                    "relay" to relay.url,
                    "head" to head?.id,
                    "author" to head?.pubKey,
                    "created_at" to head?.createdAt,
                    "content" to head?.content,
                ),
            )
            return 0
        }
    }

    private suspend fun canvasSet(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val usage = "buzz canvas set RELAY GID <markdown> [--expected ID|none]"
        val relayUrl = args.positionalOrNull(0) ?: return Output.error("bad_args", usage)
        val groupId = args.positionalOrNull(1) ?: return Output.error("bad_args", usage)
        val markdown = args.positionalOrNull(2) ?: return Output.error("bad_args", usage)
        val relay = normalizeGroupRelay(relayUrl) ?: return Output.error("bad_args", "invalid relay url: $relayUrl")
        val expectedFlag = args.flag("expected")
        args.rejectUnknown("expected")
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            // As the app's editor: assert the head it loaded (none when the channel has no canvas).
            val head = fetchCanvasHead(ctx, relay, groupId, 6)
            val expected = expectedFlag ?: head?.id ?: ExpectedRevisionTag.NONE
            val createdAt = CanvasEvent.writeCreatedAt(head?.createdAt) ?: return Output.error("conflict", "the canvas head is too far in the future to write after")
            val signed = ctx.signer.sign(CanvasEvent.build(groupId, markdown, createdAt, expectedRevision = expected))
            val ack = ctx.publish(signed, setOf(relay))
            RawEventSupport.publishGuard(ack, signed.id)?.let { return it }
            Output.emit(mapOf("event_id" to signed.id, "kind" to signed.kind, "group_id" to groupId, "expected" to expected, "previous_head" to head?.id, "published" to true))
            return 0
        }
    }
}
