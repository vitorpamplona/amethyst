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
import com.vitorpamplona.amethyst.commons.chats.publicChannels.buzzEditTemplate
import com.vitorpamplona.amethyst.commons.chats.publicChannels.carryBuzzAttachments
import com.vitorpamplona.amethyst.commons.model.nip25Reactions.ReactionAction
import com.vitorpamplona.quartz.buzz.lmLiveMentions.LiveMentionsDescriptor
import com.vitorpamplona.quartz.buzz.notifications.MemberAddedNotificationEvent
import com.vitorpamplona.quartz.buzz.notifications.MemberRemovedNotificationEvent
import com.vitorpamplona.quartz.buzz.notifications.notificationChannel
import com.vitorpamplona.quartz.buzz.notifications.notificationTarget
import com.vitorpamplona.quartz.buzz.stream.StreamMessageV2Event
import com.vitorpamplona.quartz.buzz.threading.buzzThreadAncestry
import com.vitorpamplona.quartz.buzz.threading.buzzThreadRootForReplyTo
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.relay.client.reqs.SubscriptionListener
import com.vitorpamplona.quartz.nip01Core.relay.client.single.newSubId
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip29RelayGroups.moderation.GroupDeleteEventEvent
import com.vitorpamplona.quartz.nip30CustomEmoji.EmojiUrlTag
import com.vitorpamplona.quartz.nipC7Chats.ChatEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * `amy buzz post|reply|edit|thread|react|delete|mentions|membership` — the Buzz message verbs,
 * each building the same quartz/commons event the app sends: a thread reply in Buzz's NIP-10 shape,
 * a 40003 edit, an `h`-scoped kind-7 reaction, a NIP-29 9005 removal, a NIP-LM live-mention read,
 * and the relay-signed 44100/44101 membership notices a member is sent when added or removed.
 */
object BuzzMessageCommands {
    private const val READ_TIMEOUT_MS = 8_000L

    /** `buzz post RELAY GID <text>`: a kind-9 channel message in Buzz's shape. */
    suspend fun post(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val usage = "buzz post RELAY GID <text> ${BuzzComposer.FLAGS_USAGE}"
        val relayUrl = args.positionalOrNull(0) ?: return Output.error("bad_args", usage)
        val groupId = args.positionalOrNull(1) ?: return Output.error("bad_args", usage)
        val relay = buzzRelay(relayUrl) ?: return Output.error("bad_args", "invalid relay url: $relayUrl")
        if (args.positionalOrNull(2) == null && args.flag("file") == null) return Output.error("bad_args", usage)
        val draft = BuzzComposer.parse(args, args.positionalOrNull(2).orEmpty())
        args.rejectExtraPositionals(3)
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val composed = draft.compose(ctx, relay, groupId)
            return publishOne(ctx, relay, ctx.signer.sign(composed.template), mapOf("group_id" to groupId) + composed.fields)
        }
    }

    /** `buzz reply RELAY GID PARENT <text>`: a thread reply to PARENT. */
    suspend fun reply(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val usage = "buzz reply RELAY GID PARENT <text> [--broadcast] ${BuzzComposer.FLAGS_USAGE}"
        val relay = args.positionalOrNull(0)?.let(::buzzRelay) ?: return Output.error("bad_args", usage)
        val groupId = args.positionalOrNull(1) ?: return Output.error("bad_args", usage)
        val parentId = args.positionalOrNull(2) ?: return Output.error("bad_args", usage)
        if (args.positionalOrNull(3) == null && args.flag("file") == null) return Output.error("bad_args", usage)
        val draft = BuzzComposer.parse(args, args.positionalOrNull(3).orEmpty())
        val broadcast = args.bool("broadcast")
        args.rejectExtraPositionals(4)
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val parent = fetchById(ctx, relay, parentId) ?: return Output.error("not_found", "message $parentId is not on ${relay.url}")
            val composed = draft.compose(ctx, relay, groupId, parent, broadcast)
            return publishOne(ctx, relay, ctx.signer.sign(composed.template), mapOf("group_id" to groupId, "reply_to" to parent.id) + composed.fields)
        }
    }

    /**
     * `buzz edit RELAY GID MSG <text> [--drop-attachments]`: a kind-40003 edit of MSG. Clients take
     * attachments only from the edit, so it carries the ones MSG has (a link the new text leaves out
     * is added back at its end), its custom emoji still in use, and a `p` for everyone the text cites.
     */
    suspend fun edit(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val usage = "buzz edit RELAY GID MSG <text> [--drop-attachments]"
        val args = Args(rest)
        val relay = args.positionalOrNull(0)?.let(::buzzRelay) ?: return Output.error("bad_args", usage)
        val groupId = args.positionalOrNull(1) ?: return Output.error("bad_args", usage)
        val msgId = args.positionalOrNull(2) ?: return Output.error("bad_args", usage)
        val text = args.positionalOrNull(3) ?: return Output.error("bad_args", usage)
        if (text.isBlank()) return Output.error("bad_args", "the new text must not be blank")
        val drop = args.bool("drop-attachments")
        args.rejectExtraPositionals(4)
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val original = fetchById(ctx, relay, msgId) ?: return Output.error("not_found", "message $msgId is not on ${relay.url}")
            // What the message shows now: an earlier edit's tags stand in for the original's.
            val shown = BuzzEdits.load(ctx, relay, groupId, listOf(original), READ_TIMEOUT_MS).of(original) ?: original
            val kept = carryBuzzAttachments(shown.tags, text, drop)
            val cited = BuzzComposer.cite(ctx, kept.text)
            val template =
                buzzEditTemplate(
                    channelId = groupId,
                    messageId = original.id,
                    message = cited.text,
                    mentions = cited.mentions,
                    attachments = kept.tags,
                    emojis = cited.emojis,
                    originalEmojis = (shown.tags + original.tags).mapNotNull(EmojiUrlTag::parse),
                )
            return publishOne(
                ctx,
                relay,
                ctx.signer.sign(template),
                mapOf("group_id" to groupId, "target" to original.id, "content" to template.content, "attachments" to kept.tags.map(BuzzComposer::attachmentRow)),
            )
        }
    }

    /**
     * `buzz thread RELAY GID MSG [--limit N]`: the whole thread MSG belongs to, oldest first: its
     * root, then every reply under it, each with the message it answers and its current text.
     */
    suspend fun thread(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val usage = "buzz thread RELAY GID MSG [--limit N] [--timeout SECS]"
        val relay = args.positionalOrNull(0)?.let(::buzzRelay) ?: return Output.error("bad_args", usage)
        val groupId = args.positionalOrNull(1) ?: return Output.error("bad_args", usage)
        val msgId = args.positionalOrNull(2) ?: return Output.error("bad_args", usage)
        val limit = args.intFlag("limit", 200)
        val timeoutMs = args.timeoutMs(8)
        args.rejectExtraPositionals(3)
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val message = fetchById(ctx, relay, msgId) ?: return Output.error("not_found", "message $msgId is not on ${relay.url}")
            val rootId = message.tags.buzzThreadRootForReplyTo(message.id)
            val root = if (rootId == message.id) message else fetchById(ctx, relay, rootId)
            val replies =
                ctx
                    .drain(
                        mapOf(relay to listOf(Filter(kinds = listOf(ChatEvent.KIND, StreamMessageV2Event.KIND), tags = mapOf("h" to listOf(groupId), "e" to listOf(rootId)), limit = limit))),
                        timeoutMs,
                        pendingOnAuthRequired = true,
                    ).map { it.second }
                    .distinctBy { it.id }
                    // An `e` tag without Buzz's markers is a quote, not a place in the thread.
                    .filter { it.tags.buzzThreadAncestry()?.first == rootId }
                    .sortedWith(compareBy({ it.createdAt }, { it.id }))
                    .takeLast(limit)
            val edits = BuzzEdits.load(ctx, relay, groupId, listOfNotNull(root) + replies, timeoutMs)

            fun threadRow(event: Event) = row(event) + mapOf("parent" to event.tags.buzzThreadAncestry()?.second, "edited_content" to edits.of(event)?.content)
            Output.emit(
                mapOf(
                    "relay" to relay.url,
                    "group_id" to groupId,
                    "root_id" to rootId,
                    "root" to root?.let(::threadRow),
                    "count" to replies.size,
                    "replies" to replies.map(::threadRow),
                ),
            )
            return 0
        }
    }

    /** `buzz react RELAY GID MSG [EMOJI]`: an `h`-scoped kind-7 reaction (default `+`). */
    suspend fun react(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val usage = "buzz react RELAY GID MSG [EMOJI]"
        val relay = args.positionalOrNull(0)?.let(::buzzRelay) ?: return Output.error("bad_args", usage)
        val groupId = args.positionalOrNull(1) ?: return Output.error("bad_args", usage)
        val msgId = args.positionalOrNull(2) ?: return Output.error("bad_args", usage)
        val emoji = args.positionalOrNull(3) ?: "+"
        args.rejectExtraPositionals(4)
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val target = fetchById(ctx, relay, msgId) ?: return Output.error("not_found", "message $msgId is not on ${relay.url}")
            val signed = ReactionAction.reactTo(EventHintBundle(target, relay), emoji, ctx.signer)
            return publishOne(ctx, relay, signed, mapOf("group_id" to groupId, "target" to target.id, "reaction" to emoji))
        }
    }

    /** `buzz delete RELAY GID MSG [MSG…]`: a NIP-29 kind-9005 removal (my own message, or as owner/admin). */
    suspend fun delete(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val usage = "buzz delete RELAY GID MSG [MSG…]"
        val ids = Args(rest).positional.drop(2)
        if (ids.isEmpty()) return Output.error("bad_args", usage)
        return publishToBuzz(dataDir, rest, usage, words = Int.MAX_VALUE) { _, groupId, _ ->
            GroupDeleteEventEvent.build(groupId, ids)
        }
    }

    /**
     * `buzz mentions RELAY [--live SECS] [--since T] [--limit N] [--kinds K,K]`: my NIP-LM mentions.
     * Reads the marked filter's history (up to the relay's cap), then with `--live` keeps it open for
     * SECS and reports each mention as it arrives, plus the CLOSED reason if the relay ended it.
     */
    suspend fun mentions(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val usage = "buzz mentions RELAY [--live SECS] [--since T] [--limit N] [--kinds K,K]"
        val relay = args.positionalOrNull(0)?.let(::buzzRelay) ?: return Output.error("bad_args", usage)
        val liveSecs = args.longFlag("live", 0)
        val since = args.flag("since")?.toLongOrNull()
        val limit = args.intFlag("limit", 50)
        val kinds =
            args.flag("kinds")?.split(',')?.map { it.trim().toIntOrNull() ?: return Output.error("bad_args", "--kinds takes numbers") }
        args.rejectExtraPositionals(1)
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val descriptor =
                LiveMentionsDescriptor.from(ctx.relayInfo(relay))
                    ?: return Output.error("unsupported", "${relay.url} does not advertise ${LiveMentionsDescriptor.EXTENSION}")
            val me = listOf(ctx.signer.pubKey)
            val chosen = kinds ?: descriptor.kinds
            if (chosen.none { it in descriptor.kinds }) return Output.error("bad_args", "the relay serves mentions of kinds ${descriptor.kinds} only")
            // The marked filter must be the only one in its REQ (NIP-LM), so history and live are two REQs.
            val history = ctx.drain(mapOf(relay to listOf(descriptor.filter(me, chosen, since, limit))), 8_000).map { it.second }.distinctBy { it.id }
            val matcher = Filter(kinds = chosen, tags = mapOf("p" to me))
            val live =
                if (liveSecs > 0) {
                    watchLive(ctx, relay, descriptor.filter(me, chosen, since = TimeUtils.now()), liveSecs * 1000) { matcher.match(it) }
                } else {
                    null
                }
            Output.emit(
                buildMap {
                    put("relay", relay.url)
                    put("kinds", chosen.filter { it in descriptor.kinds })
                    put("history", history.sortedByDescending { it.createdAt }.map(::row))
                    if (live != null) {
                        put("live", live.events.filter { e -> history.none { it.id == e.id } }.map(::row))
                        put("closed", live.closed)
                    }
                },
            )
            return 0
        }
    }

    /**
     * `buzz membership RELAY [--live SECS] [--since T]`: the relay-signed 44100 (added) / 44101
     * (removed) notices addressed to me, and with `--live` the ones that arrive in the next SECS.
     */
    suspend fun membership(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val usage = "buzz membership RELAY [--live SECS] [--since T]"
        val relay = args.positionalOrNull(0)?.let(::buzzRelay) ?: return Output.error("bad_args", usage)
        val liveSecs = args.longFlag("live", 0)
        val since = args.flag("since")?.toLongOrNull()
        args.rejectExtraPositionals(1)
        args.rejectUnknown()

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val kinds = listOf(MemberAddedNotificationEvent.KIND, MemberRemovedNotificationEvent.KIND)
            val me = listOf(ctx.signer.pubKey)
            val history = ctx.drain(mapOf(relay to listOf(Filter(kinds = kinds, tags = mapOf("p" to me), since = since, limit = 200))), 8_000).map { it.second }.distinctBy { it.id }
            val filter = Filter(kinds = kinds, tags = mapOf("p" to me), since = TimeUtils.now())
            val live = if (liveSecs > 0) watchLive(ctx, relay, filter, liveSecs * 1000) { filter.copy(since = null).match(it) } else null
            Output.emit(
                buildMap {
                    put("relay", relay.url)
                    put("history", history.sortedByDescending { it.createdAt }.map(::membershipRow))
                    if (live != null) {
                        put("live", live.events.filter { e -> history.none { it.id == e.id } }.map(::membershipRow))
                        put("closed", live.closed)
                    }
                },
            )
            return 0
        }
    }

    private fun membershipRow(event: Event): Map<String, Any?> =
        mapOf(
            "id" to event.id,
            "kind" to event.kind,
            "type" to if (event.kind == MemberAddedNotificationEvent.KIND) "added" else "removed",
            "channel" to event.tags.notificationChannel(),
            "target" to event.tags.notificationTarget(),
            "author" to event.pubKey,
            "created_at" to event.createdAt,
        )

    internal fun row(event: Event): Map<String, Any?> =
        mapOf(
            "id" to event.id,
            "kind" to event.kind,
            "author" to event.pubKey,
            "created_at" to event.createdAt,
            "content" to event.content,
            "tags" to event.tags.map { it.toList() },
        )

    internal suspend fun fetchById(
        ctx: Context,
        relay: NormalizedRelayUrl,
        id: HexKey,
    ): Event? =
        ctx
            .drain(mapOf(relay to listOf(Filter(ids = listOf(id), limit = 1))), 8_000)
            .map { it.second }
            .firstOrNull { it.id == id }

    internal suspend fun publishOne(
        ctx: Context,
        relay: NormalizedRelayUrl,
        signed: Event,
        extra: Map<String, Any?> = emptyMap(),
    ): Int {
        val ack = ctx.publish(signed, setOf(relay))
        RawEventSupport.publishGuard(ack, signed.id, extra)?.let { return it }
        Output.emit(mapOf("event_id" to signed.id, "kind" to signed.kind, "relay" to relay.url, "published" to true) + extra)
        return 0
    }

    class LiveResult(
        val events: List<Event>,
        val closed: String?,
    )

    /**
     * Keeps [filter] open on [relay] for [forMs] and returns what arrived that [accept]s, verified,
     * and the relay's CLOSED reason when it ended the subscription first. The connection is already
     * authenticated by the history read the callers make first, so the live REQ is not refused.
     */
    internal suspend fun watchLive(
        ctx: Context,
        relay: NormalizedRelayUrl,
        filter: Filter,
        forMs: Long,
        ephemeral: Boolean = false,
        accept: (Event) -> Boolean,
    ): LiveResult {
        val events = ConcurrentLinkedQueue<Event>()
        val closed = CompletableDeferred<String>()
        val subId = newSubId()
        val listener =
            object : SubscriptionListener {
                override suspend fun onEvent(
                    event: Event,
                    isLive: Boolean,
                    relay: NormalizedRelayUrl,
                    forFilters: List<Filter>?,
                ) {
                    // The store takes no ephemeral event, so one is only verified.
                    if (accept(event) && (if (ephemeral) event.verify() else ctx.verifyAndStore(event))) events.add(event)
                }

                override fun onClosed(
                    message: String,
                    relay: NormalizedRelayUrl,
                    forFilters: List<Filter>?,
                ) {
                    // The pool answers an auth-required CLOSED itself and sends the REQ again.
                    if (!message.startsWith("auth-required")) closed.complete(message)
                }
            }
        ctx.client.subscribe(subId, mapOf(relay to listOf(filter)), listener)
        val reason =
            try {
                withTimeoutOrNull(forMs) { closed.await() }
            } finally {
                ctx.client.unsubscribe(subId)
            }
        return LiveResult(events.distinctBy { it.id }, reason)
    }
}
