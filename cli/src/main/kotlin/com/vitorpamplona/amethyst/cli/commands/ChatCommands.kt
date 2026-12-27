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
import com.vitorpamplona.amethyst.commons.model.LiveHiddenUsers
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.emphChat.EphemeralChatChannel
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.RelayBasedFilter
import com.vitorpamplona.quartz.nip13Pow.pow
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/**
 * `amy chat …`: the public chats other than NIP-29 groups and geohash cells, on the app's own code:
 * a NIP-28 channel (kind 42), an ephemeral relay room (kind 23333) and a live activity's chat (kind
 * 1311). Messages come from the app's chat composer template ([ChatSupport.compose] →
 * `channelMessageTemplate`) and go where the app sends them (the channel's relays, else the app's
 * routing); reads use the app's channel filters into the app's
 * [com.vitorpamplona.amethyst.commons.model.Channel] model. This object talks and reads; creating,
 * joining and finding channels is in [ChatChannelCommands].
 */
object ChatCommands {
    val USAGE: String =
        """
        |Public chats (NIP-28 channels, ephemeral rooms, live-activity chat):
        |  chat send CHANNEL TEXT [--reply-to ID]     post as the app's chat composer does
        |    [--cw REASON] [--expiration TS]          (mentions, q, custom emoji, reply shape);
        |    [--geohash HASH] [--imeta 'URL k=v'|…]   --imeta attaches uploaded files, whose URL
        |    [--pow BITS [--pow-timeout S]]           is added to the text when it isn't there
        |    [--relay URL[,URL…]] [--timeout S]
        |  chat list CHANNEL [--limit N]              the newest messages, oldest first (default
        |    [--since TS] [--until TS]                --limit 50), without the people and words
        |    [--include-hidden]                       you hide. An ephemeral room lists what
        |    [--relay URL[,URL…]] [--timeout S]       `chat listen` heard in the last day
        |    [--activity]                             also a live chat's zaps, raids and clips
        |  chat listen CHANNEL [--seconds N]          what arrives while listening (default 30 s):
        |    [--limit N] [--include-hidden]           the only way to hear an ephemeral room, whose
        |    [--relay URL[,URL…]] [--timeout S]       messages no relay stores
        |  chat show CHANNEL                          name, about, picture, creator, relays, link,
        |    [--relay URL[,URL…]] [--timeout S]       and whether you joined or muted it
        |  chat browse [--following | --hashtag T]    NIP-28 channels, most recently active first
        |    [--limit N] [--relay URL[,URL…]] [--timeout S]
        |
        |  chat create --name N [--about A]           a new NIP-28 channel (kind 40), joined too
        |    [--picture URL]                          unless --no-join. --channel-relays is where
        |    [--channel-relays URL,URL] [--no-join]   it lives (default: your outbox)
        |  chat edit CHANNEL [--name N] [--about A]   change your channel (kind 41): what you leave
        |    [--picture URL]                          out stays, an empty value clears it
        |    [--channel-relays URL,URL]
        |  chat join | leave CHANNEL                  your joined channels (kind 10005) and
        |                                             ephemeral rooms (kind 10023), privately
        |  chat joined [--timeout S]                  what you joined, with names and relays
        |  chat mute | unmute CHANNEL                 no notifications from a NIP-28 channel (a
        |                                             synced setting, like the app's)
        |  chat hide-message CHANNEL ID[,ID…]         NIP-28 kind 43, --reason TEXT
        |  chat mute-user CHANNEL USER[,USER…]        NIP-28 kind 44, --reason TEXT
        |
        |  CHANNEL: a NIP-28 channel (its kind-40 nevent1…/note1…/hex id), an
        |  ephemeral room ROOM@wss://relay, or a live activity or room
        |  (naddr1…, 30311:pk:d or 30312:pk:d).
        |  --relay adds where to look for the channel (and an ephemeral room's host).
        """.trimMargin()

    suspend fun dispatch(
        dataDir: DataDir,
        tail: Array<String>,
    ): Int =
        route(
            "chat",
            tail,
            "chat <send|list|listen|show|browse|create|edit|join|leave|joined|mute|unmute|hide-message|mute-user> …",
            mapOf(
                "send" to { rest -> send(dataDir, rest) },
                "list" to { rest -> list(dataDir, rest) },
                "listen" to { rest -> listen(dataDir, rest) },
                "show" to { rest -> ChatChannelCommands.show(dataDir, rest) },
                "browse" to { rest -> ChatChannelCommands.browse(dataDir, rest) },
                "create" to { rest -> ChatChannelCommands.create(dataDir, rest) },
                "edit" to { rest -> ChatChannelCommands.edit(dataDir, rest) },
                "join" to { rest -> ChatChannelCommands.membership(dataDir, rest, join = true) },
                "leave" to { rest -> ChatChannelCommands.membership(dataDir, rest, join = false) },
                "joined" to { rest -> ChatChannelCommands.joined(dataDir, rest) },
                "mute" to { rest -> ChatChannelCommands.mute(dataDir, rest, mute = true) },
                "unmute" to { rest -> ChatChannelCommands.mute(dataDir, rest, mute = false) },
                "hide-message" to { rest -> ChatChannelCommands.hideMessage(dataDir, rest) },
                "mute-user" to { rest -> ChatChannelCommands.muteUser(dataDir, rest) },
            ),
            help = USAGE,
        )

    private suspend fun send(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest, valueFlags = setOf("reply-to"))
        val usage = "chat send CHANNEL TEXT [--reply-to ID] [--cw REASON] [--expiration TS] [--geohash HASH] [--imeta 'URL k=v'|…] [--relay URL[,URL…]] [--pow BITS [--pow-timeout S]] [--timeout S]"
        val refInput = args.positionalOrNull(0) ?: return Output.error("bad_args", usage)
        val typed = args.positionalOrNull(1) ?: return Output.error("bad_args", usage)
        val ref = ChatChannels.parse(refInput) ?: return Output.error("bad_args", "not a channel: $refInput (${ChatChannels.EXPECTED})")
        val replyId = args.flag("reply-to")?.let { ChatSupport.eventId(it) ?: return Output.error("bad_args", "not an event id: $it") }
        val warning = args.flag("cw")
        val expiration = args.flag("expiration")?.let { it.toLongOrNull() ?: return Output.error("bad_args", "--expiration must be a unix time") }
        val geohash = args.flag("geohash")?.let { ChatSupport.geohash(it) ?: return Output.error("bad_args", "--geohash must be a geohash, not '$it'") }
        val attachments = ChatSupport.attachments(args)
        val text = ChatSupport.withAttachmentUrls(typed, attachments)
        if (text.isBlank()) return Output.error("bad_args", "message text must not be blank")
        val extra = RawEventSupport.relayFlag(args)
        val timeoutMs = args.timeoutMs(8)
        val pow = NotePostFlags.parsePow(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(2)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val notes = OneShotNoteCache(NoteSupport.access(ctx), timeoutMs)
            val channel = ChatChannels.open(ctx, notes, ref, extra, timeoutMs)
            val reply =
                replyId?.let { id ->
                    ChatSupport.findInChannel(ctx, notes, id, channel.relays() + extra, timeoutMs)
                        ?: return Output.error("not_found", "no message $id in ${channel.toBestDisplayName()}" + if (ref is ChatChannels.Ref.Ephemeral) "; relays don't store this room, so it must have been heard with `chat listen` in the last day" else "")
                }
            val template =
                ChatSupport.compose(ctx, notes, channel, text, reply, warning = warning, expiresAt = expiration, geohash = geohash, attachments = attachments, timeoutMs = timeoutMs)
                    ?: return Output.error("bad_args", "not a public chat: $refInput")
            val signed = ChatSupport.signMined(ctx, template, pow) ?: return 124
            notes.addMine(signed)
            // As the app's chat composer: the channel's relays, else the app's routing for the event.
            val relays = channel.relays().ifEmpty { NoteSupport.planner(ctx, notes).computeRelayListToBroadcast(signed) }
            if (relays.isEmpty()) return Output.error("no_relays", "no relay known for ${channel.toBestDisplayName()}; pass --relay")
            val ack = ctx.publish(signed, relays)
            RawEventSupport.publishGuard(ack, signed.id)?.let { return it }
            if (channel is EphemeralChatChannel) ctx.heardChats.add(ChatChannels.heardKey(channel.roomId), listOf(channel.roomId.relayUrl to signed))
            Output.emit(
                mapOf(
                    "event_id" to signed.id,
                    "kind" to signed.kind,
                    "channel" to channel.toBestDisplayName(),
                    "reply_to" to reply?.idHex,
                    "content" to signed.content,
                    "tags" to signed.tags.map { it.toList() },
                    "pow" to signed.pow(),
                ) + RawEventSupport.ackFields(ack),
            )
            return 0
        }
    }

    private suspend fun list(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val usage = "chat list CHANNEL [--limit N] [--since TS] [--until TS] [--activity] [--include-hidden] [--relay URL[,URL…]] [--timeout S]"
        val refInput = args.positionalOrNull(0) ?: return Output.error("bad_args", usage)
        val ref = ChatChannels.parse(refInput) ?: return Output.error("bad_args", "not a channel: $refInput (${ChatChannels.EXPECTED})")
        val limit = args.intFlag("limit", 50)
        val since = args.flag("since")?.let { it.toLongOrNull() ?: return Output.error("bad_args", "--since must be a unix time") }
        val until = args.flag("until")?.let { it.toLongOrNull() ?: return Output.error("bad_args", "--until must be a unix time") }
        val includeHidden = args.bool("include-hidden")
        val extra = RawEventSupport.relayFlag(args)
        val timeoutMs = args.timeoutMs(8)
        val activity = args.bool("activity")
        args.rejectUnknown()
        args.rejectExtraPositionals(1)

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val notes = OneShotNoteCache(NoteSupport.access(ctx), timeoutMs)
            val channel = ChatChannels.open(ctx, notes, ref, extra, timeoutMs)
            extra.forEach { channel.addRelay(it) }
            val filters =
                ChatChannels.filtersOf(channel).map { relayFilter ->
                    if (since == null && until == null) relayFilter else RelayBasedFilter(relayFilter.relay, relayFilter.filter.copy(since = since ?: relayFilter.filter.since, until = until))
                }
            if (filters.isEmpty()) return Output.error("no_relays", "no relay known for ${channel.toBestDisplayName()}; pass --relay")
            val hidden =
                coroutineScope {
                    // Asked for beside the messages, not after them.
                    val hidden = if (includeHidden) null else async { ChatSupport.hiddenUsers(ctx, timeoutMs) }
                    ChatSupport.loadAllPages(ctx, notes, filters, timeoutMs, atLeast = limit)
                    hidden?.await()
                }
            val kind = ChatChannels.messageKind(channel)
            val all =
                ChatSupport.messages(channel, Int.MAX_VALUE).filter {
                    val event = it.event
                    event != null && (activity || event.kind == kind) && (since == null || event.createdAt >= since) && (until == null || event.createdAt <= until)
                }
            emitMessages(ctx, all, limit, hidden, timeoutMs, ChatChannels.json(channel))
            return 0
        }
    }

    /** `chat listen CHANNEL [--seconds N]`: the channel's messages that arrive while the subscription is open. */
    private suspend fun listen(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val usage = "chat listen CHANNEL [--seconds N] [--limit N] [--include-hidden] [--relay URL[,URL…]] [--timeout S]"
        val refInput = args.positionalOrNull(0) ?: return Output.error("bad_args", usage)
        val ref = ChatChannels.parse(refInput) ?: return Output.error("bad_args", "not a channel: $refInput (${ChatChannels.EXPECTED})")
        val seconds = args.longFlag("seconds", 30L)
        if (seconds < 1) return Output.error("bad_args", "--seconds must be at least 1")
        val limit = args.intFlag("limit", 50)
        val includeHidden = args.bool("include-hidden")
        val extra = RawEventSupport.relayFlag(args)
        val timeoutMs = args.timeoutMs(8)
        args.rejectUnknown()
        args.rejectExtraPositionals(1)

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val notes = OneShotNoteCache(NoteSupport.access(ctx), timeoutMs)
            val channel = ChatChannels.open(ctx, notes, ref, extra, timeoutMs)
            extra.forEach { channel.addRelay(it) }
            val since = TimeUtils.now()
            val filters = ChatChannels.filtersOf(channel).groupBy({ it.relay }, { it.filter.copy(since = since) })
            if (filters.isEmpty()) return Output.error("no_relays", "no relay known for ${channel.toBestDisplayName()}; pass --relay")
            val (heard, hidden) =
                coroutineScope {
                    val hidden = if (includeHidden) null else async { ChatSupport.hiddenUsers(ctx, timeoutMs) }
                    LiveListen.collect(ctx, filters, seconds) to hidden?.await()
                }
            notes.addAll(heard)
            if (channel is EphemeralChatChannel) ctx.heardChats.add(ChatChannels.heardKey(channel.roomId), heard)
            val ids = heard.mapTo(HashSet()) { it.second.id }
            val kind = ChatChannels.messageKind(channel)
            val messages = ChatSupport.messages(channel, Int.MAX_VALUE).filter { it.idHex in ids && it.event?.kind == kind }
            emitMessages(ctx, messages, limit, hidden, timeoutMs, ChatChannels.json(channel) + mapOf("listened_seconds" to seconds))
            return 0
        }
    }

    /** The newest [limit] of [all] [hidden] doesn't hide, with [fields] in front. */
    private suspend fun emitMessages(
        ctx: Context,
        all: List<Note>,
        limit: Int,
        hidden: LiveHiddenUsers?,
        timeoutMs: Long,
        fields: Map<String, Any?>,
    ) {
        val shown = if (hidden == null) all else all.filter { !it.isHiddenFor(hidden) }
        val messages = shown.takeLast(limit)
        val renderCtx = ChatSupport.renderContext(ctx, messages, timeoutMs)
        Output.emit(
            fields +
                mapOf(
                    "count" to messages.size,
                    "hidden_count" to all.size - shown.size,
                    "messages" to messages.map { ChatSupport.messageJson(it, renderCtx) },
                ),
        )
    }
}
