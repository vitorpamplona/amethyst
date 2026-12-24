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
package com.vitorpamplona.amethyst.commons.nests.actions

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip25Reactions.ReactionEvent
import com.vitorpamplona.quartz.nip30CustomEmoji.EmojiUrlTag
import com.vitorpamplona.quartz.nip53LiveActivities.meetingSpaces.MeetingSpaceEvent
import com.vitorpamplona.quartz.nip53LiveActivities.meetingSpaces.endpoint
import com.vitorpamplona.quartz.nip53LiveActivities.meetingSpaces.image
import com.vitorpamplona.quartz.nip53LiveActivities.meetingSpaces.participants
import com.vitorpamplona.quartz.nip53LiveActivities.meetingSpaces.relays
import com.vitorpamplona.quartz.nip53LiveActivities.meetingSpaces.starts
import com.vitorpamplona.quartz.nip53LiveActivities.meetingSpaces.summary
import com.vitorpamplona.quartz.nip53LiveActivities.meetingSpaces.tags.StatusTag
import com.vitorpamplona.quartz.nip53LiveActivities.presence.MeetingRoomPresenceEvent
import com.vitorpamplona.quartz.nip53LiveActivities.streaming.tags.ParticipantTag
import com.vitorpamplona.quartz.nip53LiveActivities.streaming.tags.ROLE
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * The NIP-53 audio-room (nests) events, as the app's create / edit sheets, its presence
 * publisher and its reaction bar build them, and as `amy nest` builds them. Pure: the caller
 * signs and sends. Participant changes are in [RoomParticipantActions].
 */
object NestTemplates {
    /** The room's typed fields. Blank summary and image are left out. */
    data class Room(
        val name: String,
        val summary: String = "",
        val imageUrl: String = "",
        /** The moq relay's HTTP(S) service URL; a trailing `/` is dropped. */
        val serviceUrl: String,
        /** The moq endpoint; a trailing `/` is dropped. */
        val endpointUrl: String,
    )

    /** Why a [Room] can't be published as typed. */
    enum class Problem { NO_NAME, SERVICE_NOT_HTTP, ENDPOINT_NOT_HTTP, START_IN_PAST }

    /** The first problem with [room] (and its [startsAt], for a scheduled one), or null. */
    fun problem(
        room: Room,
        startsAt: Long? = null,
        now: Long = TimeUtils.now(),
    ): Problem? =
        when {
            room.name.isBlank() -> Problem.NO_NAME
            !room.serviceUrl.trim().startsWith("http") -> Problem.SERVICE_NOT_HTTP
            !room.endpointUrl.trim().startsWith("http") -> Problem.ENDPOINT_NOT_HTTP
            startsAt != null && startsAt < now -> Problem.START_IN_PAST
            else -> null
        }

    /**
     * A new room (kind 30312) hosted by [host]: live now, or planned for [startsAt]. [relays] are
     * where its presence, chat and role changes go (the app writes the host's outbox).
     */
    fun create(
        room: Room,
        host: HexKey,
        relays: List<NormalizedRelayUrl>,
        startsAt: Long? = null,
    ): EventTemplate<MeetingSpaceEvent> =
        MeetingSpaceEvent.build(
            room = room.name.trim(),
            status = if (startsAt != null) StatusTag.STATUS.PLANNED else StatusTag.STATUS.LIVE,
            service = room.serviceUrl.trim().trimEnd('/'),
            host = ParticipantTag(host, null, ROLE.HOST.code, null),
        ) {
            endpoint(room.endpointUrl.trim().trimEnd('/'))
            startsAt?.let { starts(it) }
            room.summary
                .trim()
                .takeIf { it.isNotBlank() }
                ?.let { summary(it) }
            room.imageUrl
                .trim()
                .takeIf { it.isNotBlank() }
                ?.let { image(it) }
            if (relays.isNotEmpty()) relays(relays)
        }

    /**
     * [original] with [room]'s fields and [status], at the same address. Keeps its participants
     * (the host first), its `relays` (without them the edit reaches only the host's outbox, not
     * the room's own relays) and its scheduled start.
     */
    fun edit(
        original: MeetingSpaceEvent,
        room: Room,
        status: StatusTag.STATUS,
    ): EventTemplate<MeetingSpaceEvent> {
        val allParticipants = original.participants()
        val host =
            allParticipants.firstOrNull { it.role.equals(ROLE.HOST.code, true) }
                ?: ParticipantTag(original.pubKey, null, ROLE.HOST.code, null)
        val others = allParticipants.filterNot { it.pubKey == host.pubKey }
        return MeetingSpaceEvent.build(
            room = room.name.trim(),
            status = status,
            service = room.serviceUrl.trim(),
            host = host,
            dTag = original.dTag(),
            createdAt = TimeUtils.nextCreatedAt(original.createdAt, TimeUtils.now()),
        ) {
            endpoint(room.endpointUrl.trim())
            original.starts()?.let { starts(it) }
            room.summary
                .trim()
                .takeIf { it.isNotBlank() }
                ?.let { summary(it) }
            room.imageUrl
                .trim()
                .takeIf { it.isNotBlank() }
                ?.let { image(it) }
            original.relays().takeIf { it.isNotEmpty() }?.let { relays(it) }
            if (others.isNotEmpty()) participants(others)
        }
    }

    /** [original]'s fields as a [Room], to edit or close it verbatim. */
    fun roomOf(original: MeetingSpaceEvent): Room =
        Room(
            name = original.room().orEmpty(),
            summary = original.summary().orEmpty(),
            imageUrl = original.image().orEmpty(),
            serviceUrl = original.service().orEmpty(),
            endpointUrl = original.endpoint().orEmpty(),
        )

    /** [original] ended, everything else verbatim: the host's "Close room" and close-on-leave. */
    fun close(original: MeetingSpaceEvent): EventTemplate<MeetingSpaceEvent> = edit(original, roomOf(original), StatusTag.STATUS.ENDED)

    /**
     * The listener's presence (kind 10312) in [room]: whether their hand is up, and, for a
     * speaker, whether they are muted, publishing audio and on stage. Null fields are left out.
     */
    fun presence(
        room: MeetingSpaceEvent,
        handRaised: Boolean,
        muted: Boolean? = null,
        publishing: Boolean? = null,
        onstage: Boolean? = null,
    ): EventTemplate<MeetingRoomPresenceEvent> = MeetingRoomPresenceEvent.build(root = room, handRaised = handRaised, muted = muted, publishing = publishing, onstage = onstage)

    /**
     * A reaction to [target] that may repeat: a live room wants the second tap of the same emoji
     * to fire another kind 7, which `ReactionAction.reactTo` refuses (it skips a reaction the user
     * already sent). A `:shortcode:url` reaction becomes a NIP-30 custom emoji.
     */
    fun reactAllowingRepeat(
        target: EventHintBundle<Event>,
        reaction: String,
    ): EventTemplate<ReactionEvent> {
        val emoji = if (reaction.startsWith(":")) EmojiUrlTag.decode(reaction) else null
        return if (emoji != null) ReactionEvent.build(emoji, target) else ReactionEvent.build(reaction, target)
    }
}
