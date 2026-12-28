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
        |amy buzz forum post RELAY GID <text> [--mention P,P]       a forum post (45001)
        |amy buzz forum comment RELAY GID ROOT <text> [--parent ID] [--mention P,P]
        |                                                         a comment (45003) on post ROOT
        |amy buzz forum vote RELAY GID TARGET up|down              a vote (45002) on a post or comment
        |amy buzz forum read RELAY GID [--root ID] [--limit N] [--timeout S]
        |                                                         posts, or one post, its comments and votes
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
        val usage = "buzz forum post RELAY GID <text> [--mention P,P]"
        val text = Args(rest).positionalOrNull(2)?.takeIf { it.isNotBlank() } ?: return Output.error("bad_args", usage)
        val mentions = BuzzComposer.mentionsOf(Args(rest).flag("mention")) ?: return Output.error("bad_args", "--mention takes pubkeys (hex or npub), comma separated")
        return publishToBuzz(dataDir, rest, usage, words = 3, allowedFlags = arrayOf("mention")) { _, groupId, _ -> ForumPostTemplates.forumPost(groupId, text, mentions)!! }
    }

    private suspend fun comment(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val usage = "buzz forum comment RELAY GID ROOT <text> [--parent ID] [--mention P,P]"
        val relay = args.positionalOrNull(0)?.let(::buzzRelay) ?: return Output.error("bad_args", usage)
        val groupId = args.positionalOrNull(1) ?: return Output.error("bad_args", usage)
        val root = args.positionalOrNull(2) ?: return Output.error("bad_args", usage)
        val text = args.positionalOrNull(3)?.takeIf { it.isNotBlank() } ?: return Output.error("bad_args", usage)
        // A top-level comment's parent is the root, as ForumReplyNewMessageViewModel writes it.
        val parent = args.flag("parent") ?: root
        val mentions = BuzzComposer.mentionsOf(args.flag("mention")) ?: return Output.error("bad_args", "--mention takes pubkeys (hex or npub), comma separated")
        args.rejectExtraPositionals(4)
        args.rejectUnknown()
        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            // The author answered is told, as the app does; a post this relay no longer has names nobody.
            val answered = BuzzMessageCommands.fetchById(ctx, relay, parent)?.pubKey?.takeIf { it != ctx.signer.pubKey }
            val tagged = (listOfNotNull(answered) + mentions).distinct()
            val signed = ctx.signer.sign(ForumCommentEvent.build(groupId, text.trim(), rootEventId = root, parentEventId = parent, mentions = tagged))
            return BuzzMessageCommands.publishOne(ctx, relay, signed, mapOf("group_id" to groupId, "root" to root, "parent" to parent, "mentions" to tagged))
        }
    }

    private suspend fun vote(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val usage = "buzz forum vote RELAY GID TARGET up|down"
        val target = Args(rest).positionalOrNull(2) ?: return Output.error("bad_args", usage)
        val direction =
            when (Args(rest).positionalOrNull(3)) {
                "up" -> VoteDirection.UP
                "down" -> VoteDirection.DOWN
                else -> return Output.error("bad_args", usage)
            }
        return publishToBuzz(dataDir, rest, usage, words = 4) { _, groupId, _ -> ForumVoteEvent.build(groupId, target, direction) }
    }

    private suspend fun forumRead(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val usage = "buzz forum read RELAY GID [--root ID] [--limit N] [--timeout S]"
        val relayUrl = args.positionalOrNull(0) ?: return Output.error("bad_args", usage)
        val groupId = args.positionalOrNull(1) ?: return Output.error("bad_args", usage)
        val relay = buzzRelay(relayUrl) ?: return Output.error("bad_args", "invalid relay url: $relayUrl")
        val root = args.flag("root")
        val timeoutSecs = args.flag("timeout")?.toLongOrNull() ?: 8
        val limit = args.intFlag("limit", if (root == null) 100 else 200)
        args.rejectExtraPositionals(2)
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val filter =
                if (root == null) {
                    Filter(kinds = listOf(ForumPostEvent.KIND), tags = mapOf("h" to listOf(groupId)), limit = limit)
                } else {
                    Filter(
                        kinds = listOf(ForumCommentEvent.KIND, ForumVoteEvent.KIND),
                        tags = mapOf("h" to listOf(groupId), "e" to listOf(root)),
                        limit = limit,
                    )
                }
            val events =
                ctx
                    .drain(mapOf(relay to listOf(filter)), timeoutSecs * 1000, pendingOnAuthRequired = true)
                    .map { it.second }
                    .distinctBy { it.id }
                    .sortedBy { it.createdAt }
            val post = root?.let { BuzzMessageCommands.fetchById(ctx, relay, it) }
            val rows = events.map(BuzzMessageCommands::row)
            Output.emit(
                buildMap {
                    put("group_id", groupId)
                    put("relay", relay.url)
                    put("root", root)
                    put("count", rows.size)
                    put("events", rows)
                    if (root != null) {
                        put("post", post?.let(BuzzMessageCommands::row))
                        put("votes", tally(events.filterIsInstance<ForumVoteEvent>()))
                    }
                },
            )
            return 0
        }
    }

    /** Votes per post or comment: a voter counts once, by their newest vote. */
    private fun tally(votes: List<ForumVoteEvent>): Map<String, Map<String, Int>> =
        votes
            .sortedByDescending { it.createdAt }
            .distinctBy { it.pubKey to it.target() }
            .groupBy { it.target() }
            .mapNotNull { (target, cast) ->
                target?.let { it to mapOf("up" to cast.count { v -> v.direction() == VoteDirection.UP }, "down" to cast.count { v -> v.direction() == VoteDirection.DOWN }) }
            }.toMap()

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
        val relay = buzzRelay(relayUrl) ?: return Output.error("bad_args", "invalid relay url: $relayUrl")
        val timeoutSecs = args.flag("timeout")?.toLongOrNull() ?: 8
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
        val relay = buzzRelay(relayUrl) ?: return Output.error("bad_args", "invalid relay url: $relayUrl")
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
