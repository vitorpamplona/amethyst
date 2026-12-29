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

import com.vitorpamplona.amethyst.cli.Context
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
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.RelayBasedFilter
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip19Bech32.Nip19Parser
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip19Bech32.entities.NEvent
import com.vitorpamplona.quartz.nip28PublicChat.admin.ChannelCreateEvent
import com.vitorpamplona.quartz.nip28PublicChat.admin.ChannelMetadataEvent
import com.vitorpamplona.quartz.nip28PublicChat.message.ChannelMessageEvent
import com.vitorpamplona.quartz.nip53LiveActivities.chat.LiveActivitiesChatMessageEvent
import com.vitorpamplona.quartz.nip53LiveActivities.meetingSpaces.MeetingSpaceEvent
import com.vitorpamplona.quartz.nip53LiveActivities.streaming.LiveActivitiesEvent

/** The channels `amy chat` works on: naming one on the command line, loading it, and its JSON. */
internal object ChatChannels {
    /** A channel named on the command line, before anything is loaded. */
    sealed interface Ref {
        data class PublicChat(
            val id: HexKey,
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

    const val EXPECTED = "nevent1…/note1…/hex, ROOM@wss://relay, or naddr1…/30311:pk:d/30312:pk:d"

    /** A live stream and an audio room share one chat (kind 1311). */
    private val LIVE_KINDS = setOf(LiveActivitiesEvent.KIND, MeetingSpaceEvent.KIND)

    fun parse(input: String): Ref? {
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

    /** The kind a row of each chat is (the live filter also returns zaps, raids and clips). */
    fun messageKind(channel: Channel): Int =
        when (channel) {
            is PublicChatChannel -> ChannelMessageEvent.KIND
            is EphemeralChatChannel -> EphemeralChatEvent.KIND
            else -> LiveActivitiesChatMessageEvent.KIND
        }

    /** The app's open-chat filters for [channel], one or more per relay it is on. */
    fun filtersOf(channel: Channel): List<RelayBasedFilter> =
        when (channel) {
            is PublicChatChannel -> filterMessagesToPublicChat(channel, null)
            is EphemeralChatChannel -> filterMessagesToEphemeralChat(channel, null)
            is LiveActivitiesChannel -> filterMessagesToLiveActivities(channel, null)
            else -> emptyList()
        }

    /** The key [com.vitorpamplona.amethyst.cli.HeardChatStore] keeps [room]'s messages under. */
    fun heardKey(room: RoomId): String = "room:${roomKey(room)}"

    /** `ROOM@wss://relay/`, which [resolve] takes back. */
    fun roomKey(room: RoomId): String = "${room.id}@${room.relayUrl.url}"

    /**
     * Loads the channel [ref] names into [notes] the way the app learns it: a NIP-28 channel's
     * kind 40 (and its 41 updates) and a live activity's kind 30311 or an audio room's 30312, from the relays the reference
     * names, `--relay`, our outbox and the bootstrap set. An ephemeral room has nothing to load but
     * what this account heard in it lately.
     */
    suspend fun open(
        ctx: Context,
        notes: OneShotNoteCache,
        ref: Ref,
        extra: Set<NormalizedRelayUrl>,
        timeoutMs: Long,
    ): Channel {
        suspend fun where(hints: Set<NormalizedRelayUrl>) = hints + extra + ctx.outboxRelays() + ctx.bootstrapRelays()
        return when (ref) {
            is Ref.Ephemeral -> {
                val channel = notes.cache.getOrCreateEphemeralChannel(ref.room)
                notes.addAll(ctx.heardChats.read(heardKey(ref.room)))
                channel
            }

            is Ref.PublicChat -> {
                val filters =
                    listOf(
                        Filter(ids = listOf(ref.id), kinds = listOf(ChannelCreateEvent.KIND)),
                        Filter(kinds = listOf(ChannelMetadataEvent.KIND), tags = mapOf("e" to listOf(ref.id)), limit = 20),
                    )
                val stored = filters.flatMap { ctx.store.query<Event>(it) }
                val fetched = ctx.drain(where(ref.relays).associateWith { filters }, timeoutMs)
                notes.addAll(stored.map { null to it } + fetched)
                val channel = notes.cache.getOrCreatePublicChatChannel(ref.id)
                ref.relays.forEach { channel.addRelay(it) }
                fetched.forEach { (relay, event) -> if (event.id == ref.id) channel.addRelay(relay) }
                // Its own relays may hold a newer edit than the ones asked first.
                val unasked = channel.relays() - where(ref.relays)
                if (unasked.isNotEmpty()) notes.addAll(ctx.drain(unasked.associateWith { filters }, timeoutMs))
                channel
            }

            is Ref.Live -> {
                val filter = Filter(kinds = listOf(ref.address.kind), authors = listOf(ref.address.pubKeyHex), tags = mapOf("d" to listOf(ref.address.dTag)), limit = 1)
                notes.addAll(ctx.drain(where(ref.relays).associateWith { listOf(filter) }, timeoutMs))
                notes.cache.getOrCreateLiveChannel(ref.address).also { channel -> ref.relays.forEach { channel.addRelay(it) } }
            }
        }
    }

    /** What every chat verb prints about [channel]: its name first (`channel`), then what names and describes it. */
    fun json(channel: Channel): Map<String, Any?> {
        val base = mapOf("channel" to channel.toBestDisplayName(), "relays" to channel.relays().map { it.url })
        return base +
            when (channel) {
                is PublicChatChannel -> {
                    mapOf(
                        "id" to channel.idHex,
                        "kind" to ChannelCreateEvent.KIND,
                        "name" to channel.info.name,
                        "about" to channel.info.about,
                        "picture" to channel.info.picture,
                        "creator" to channel.event?.pubKey,
                    )
                }

                is EphemeralChatChannel -> {
                    mapOf("id" to roomKey(channel.roomId), "kind" to EphemeralChatEvent.KIND, "name" to channel.roomId.id, "about" to null, "picture" to null, "creator" to null)
                }

                is LiveActivitiesChannel -> {
                    mapOf(
                        "address" to channel.address.toValue(),
                        "kind" to channel.address.kind,
                        "name" to (channel.info?.title() ?: channel.meetingSpace?.room()),
                        "about" to (channel.info?.summary() ?: channel.meetingSpace?.summary()),
                        "picture" to (channel.info?.image() ?: channel.meetingSpace?.image()),
                        "creator" to channel.address.pubKeyHex,
                    )
                }

                else -> {
                    emptyMap()
                }
            }
    }
}
