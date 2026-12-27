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
import com.vitorpamplona.amethyst.commons.model.Channel
import com.vitorpamplona.amethyst.commons.model.emphChat.EphemeralChatChannel
import com.vitorpamplona.amethyst.commons.model.nip28PublicChats.PublicChatChannel
import com.vitorpamplona.amethyst.commons.model.nip53LiveActivities.LiveActivitiesChannel
import com.vitorpamplona.amethyst.commons.relayClient.channel.filterMessagesToEphemeralChat
import com.vitorpamplona.amethyst.commons.relayClient.channel.filterMessagesToLiveActivities
import com.vitorpamplona.amethyst.commons.relayClient.channel.filterMessagesToPublicChat
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotNoteCache
import com.vitorpamplona.quartz.experimental.ephemChat.chat.EphemeralChatEvent
import com.vitorpamplona.quartz.experimental.ephemChat.chat.RoomId
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.RelayBasedFilter
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip13Pow.pow
import com.vitorpamplona.quartz.nip19Bech32.Nip19Parser
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip19Bech32.entities.NEvent
import com.vitorpamplona.quartz.nip28PublicChat.admin.ChannelCreateEvent
import com.vitorpamplona.quartz.nip28PublicChat.admin.ChannelMetadataEvent
import com.vitorpamplona.quartz.nip28PublicChat.message.ChannelMessageEvent
import com.vitorpamplona.quartz.nip53LiveActivities.chat.LiveActivitiesChatMessageEvent
import com.vitorpamplona.quartz.nip53LiveActivities.meetingSpaces.MeetingSpaceEvent
import com.vitorpamplona.quartz.nip53LiveActivities.streaming.LiveActivitiesEvent

/**
 * `amy chat send|list CHANNEL`: the public chats other than NIP-29 groups and geohash cells, on
 * the app's own code: a NIP-28 channel (kind 42), an ephemeral relay room (kind 23333) and a live
 * activity's chat (kind 1311). Messages come from the app's chat composer template
 * ([ChatSupport.compose] → `channelMessageTemplate`) and go where the app sends them (the
 * channel's relays, else the app's routing); `list` reads with the app's channel filters into the
 * app's [Channel] model.
 */
object ChatCommands {
    val USAGE: String =
        """
        |Public chats (NIP-28 channels, ephemeral rooms, live-activity chat):
        |  chat send CHANNEL TEXT [--reply-to ID]     post as the app's chat composer does
        |    [--cw REASON] [--expiration TS]          (mentions, q, custom emoji, reply shape)
        |    [--relay URL[,URL…]] [--timeout S]
        |  chat list CHANNEL [--limit N]              the newest messages, oldest first
        |    [--relay URL[,URL…]] [--timeout S]       (default --limit 50)
        |    [--activity]                             also a live chat's zaps, raids and clips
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
            "chat <send|list> …",
            mapOf(
                "send" to { rest -> send(dataDir, rest) },
                "list" to { rest -> list(dataDir, rest) },
            ),
            help = USAGE,
        )

    /** A channel named on the command line, before anything is loaded. */
    private sealed interface Ref {
        data class PublicChat(
            val id: String,
            val relays: Set<NormalizedRelayUrl>,
        ) : Ref

        data class Ephemeral(
            val room: RoomId,
        ) : Ref

        data class Live(
            val address: Address,
            val relays: Set<NormalizedRelayUrl>,
        ) : Ref
    }

    /** The live activities with a kind-1311 chat: streams and audio rooms. */
    private val LIVE_KINDS = setOf(LiveActivitiesEvent.KIND, MeetingSpaceEvent.KIND)

    private fun parseRef(input: String): Ref? {
        val trimmed = input.trim().removePrefix("nostr:")
        val at = trimmed.lastIndexOf('@')
        if (at > 0 && "://" in trimmed.substring(at)) {
            val relay = RelayUrlNormalizer.normalizeOrNull(trimmed.substring(at + 1)) ?: return null
            return Ref.Ephemeral(RoomId(trimmed.substring(0, at), relay))
        }
        if (LIVE_KINDS.any { trimmed.startsWith("$it:") }) {
            return Address.parse(trimmed)?.let { Ref.Live(it, emptySet()) }
        }
        return when (val entity = Nip19Parser.uriToRoute(trimmed)?.entity) {
            is NAddress -> if (entity.kind in LIVE_KINDS) Ref.Live(entity.address(), entity.relay.toSet()) else null
            is NEvent -> Ref.PublicChat(entity.hex, entity.relay.toSet())
            else -> ChatSupport.eventId(trimmed)?.let { Ref.PublicChat(it, emptySet()) }
        }
    }

    /** The kinds a row of each chat is (the live filter also returns zaps, raids and clips). */
    private fun messageKind(channel: Channel): Int =
        when (channel) {
            is PublicChatChannel -> ChannelMessageEvent.KIND
            is EphemeralChatChannel -> EphemeralChatEvent.KIND
            else -> LiveActivitiesChatMessageEvent.KIND
        }

    private fun filtersOf(channel: Channel): List<RelayBasedFilter> =
        when (channel) {
            is PublicChatChannel -> filterMessagesToPublicChat(channel, null)
            is EphemeralChatChannel -> filterMessagesToEphemeralChat(channel, null)
            is LiveActivitiesChannel -> filterMessagesToLiveActivities(channel, null)
            else -> emptyList()
        }

    /**
     * Loads the channel [ref] names into [notes] the way the app learns it: a NIP-28 channel's
     * kind 40 (and its 41 updates) and a live activity's kind 30311, from the relays the reference
     * names, `--relay`, our outbox and the bootstrap set. An ephemeral room has nothing to load.
     */
    private suspend fun open(
        ctx: Context,
        notes: OneShotNoteCache,
        ref: Ref,
        extra: Set<NormalizedRelayUrl>,
        timeoutMs: Long,
    ): Channel {
        suspend fun where(hints: Set<NormalizedRelayUrl>) = hints + extra + ctx.outboxRelays() + ctx.bootstrapRelays()
        return when (ref) {
            is Ref.Ephemeral -> {
                notes.cache.getOrCreateEphemeralChannel(ref.room)
            }

            is Ref.PublicChat -> {
                val filters =
                    listOf(
                        Filter(ids = listOf(ref.id), kinds = listOf(ChannelCreateEvent.KIND)),
                        Filter(kinds = listOf(ChannelMetadataEvent.KIND), tags = mapOf("e" to listOf(ref.id)), limit = 20),
                    )
                val stored = ctx.store.query<Event>(filters[0])
                val fetched = ctx.drain(where(ref.relays).associateWith { filters }, timeoutMs)
                notes.addAll(stored.map { null to it } + fetched)
                notes.cache.getOrCreatePublicChatChannel(ref.id).also { channel -> ref.relays.forEach { channel.addRelay(it) } }
            }

            is Ref.Live -> {
                val filter = Filter(kinds = listOf(ref.address.kind), authors = listOf(ref.address.pubKeyHex), tags = mapOf("d" to listOf(ref.address.dTag)), limit = 1)
                notes.addAll(ctx.drain(where(ref.relays).associateWith { listOf(filter) }, timeoutMs))
                notes.cache.getOrCreateLiveChannel(ref.address).also { channel -> ref.relays.forEach { channel.addRelay(it) } }
            }
        }
    }

    private suspend fun send(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        val args = Args(rest)
        val usage = "chat send CHANNEL TEXT [--reply-to ID] [--cw REASON] [--expiration TS] [--relay URL[,URL…]] [--pow BITS [--pow-timeout S]] [--timeout S]"
        val refInput = args.positionalOrNull(0) ?: return Output.error("bad_args", usage)
        val text = args.positionalOrNull(1) ?: return Output.error("bad_args", usage)
        if (text.isBlank()) return Output.error("bad_args", "message text must not be blank")
        val ref = parseRef(refInput) ?: return Output.error("bad_args", "not a channel: $refInput (nevent1…/note1…/hex, ROOM@wss://relay, or naddr1…/30311:pk:d)")
        val replyId = args.flag("reply-to")?.let { ChatSupport.eventId(it) ?: return Output.error("bad_args", "not an event id: $it") }
        val warning = args.flag("cw")
        val expiration = args.flag("expiration")?.let { it.toLongOrNull() ?: return Output.error("bad_args", "--expiration must be a unix time") }
        val extra = RawEventSupport.relayFlag(args)
        val timeoutMs = args.timeoutMs(8)
        val pow = NotePostFlags.parsePow(args)
        args.rejectUnknown()
        args.rejectExtraPositionals(2)

        Context.open(dataDir).use { ctx ->
            ctx.prepare()
            val notes = OneShotNoteCache(NoteSupport.access(ctx), timeoutMs)
            val channel = open(ctx, notes, ref, extra, timeoutMs)
            val reply =
                replyId?.let { id ->
                    ChatSupport.findInChannel(ctx, notes, id, channel.relays() + extra, timeoutMs)
                        ?: return Output.error("not_found", "no message $id in ${channel.toBestDisplayName()}")
                }
            val template =
                ChatSupport.compose(ctx, notes, channel, text, reply, warning = warning, expiresAt = expiration, timeoutMs = timeoutMs)
                    ?: return Output.error("bad_args", "not a public chat: $refInput")
            val signed = ChatSupport.signMined(ctx, template, pow) ?: return 124
            notes.addMine(signed)
            // As the app's chat composer: the channel's relays, else the app's routing for the event.
            val relays = channel.relays().ifEmpty { NoteSupport.planner(ctx, notes).computeRelayListToBroadcast(signed) }
            if (relays.isEmpty()) return Output.error("no_relays", "no relay known for ${channel.toBestDisplayName()}; pass --relay")
            val ack = ctx.publish(signed, relays)
            RawEventSupport.publishGuard(ack, signed.id)?.let { return it }
            Output.emit(
                mapOf(
                    "event_id" to signed.id,
                    "kind" to signed.kind,
                    "channel" to channel.toBestDisplayName(),
                    "reply_to" to reply?.idHex,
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
        val usage = "chat list CHANNEL [--limit N] [--activity] [--relay URL[,URL…]] [--timeout S]"
        val refInput = args.positionalOrNull(0) ?: return Output.error("bad_args", usage)
        val ref = parseRef(refInput) ?: return Output.error("bad_args", "not a channel: $refInput")
        val limit = args.intFlag("limit", 50)
        val extra = RawEventSupport.relayFlag(args)
        val timeoutMs = args.timeoutMs(8)
        val activity = args.bool("activity")
        args.rejectUnknown()
        args.rejectExtraPositionals(1)

        Context.openOrAnonymous(dataDir).use { ctx ->
            ctx.prepare()
            val notes = OneShotNoteCache(NoteSupport.access(ctx), timeoutMs)
            val channel = open(ctx, notes, ref, extra, timeoutMs)
            extra.forEach { channel.addRelay(it) }
            val filters = filtersOf(channel)
            if (filters.isEmpty()) return Output.error("no_relays", "no relay known for ${channel.toBestDisplayName()}; pass --relay")
            ChatSupport.loadAllPages(ctx, notes, filters, timeoutMs, atLeast = limit)
            val kind = messageKind(channel)
            val messages = ChatSupport.messages(channel, Int.MAX_VALUE).filter { activity || it.event?.kind == kind }.takeLast(limit)
            Output.emit(
                mapOf(
                    "channel" to channel.toBestDisplayName(),
                    "relays" to channel.relays().map { it.url },
                    "count" to messages.size,
                    "messages" to messages.map { ChatSupport.messageJson(it) },
                ),
            )
            return 0
        }
    }
}
