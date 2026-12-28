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
package com.vitorpamplona.amethyst.commons.publicChats.actions

import com.vitorpamplona.amethyst.commons.model.nip28PublicChats.PublicChatChannel
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.events.ETag
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip28PublicChat.admin.ChannelCreateEvent
import com.vitorpamplona.quartz.nip28PublicChat.admin.ChannelHideMessageEvent
import com.vitorpamplona.quartz.nip28PublicChat.admin.ChannelMetadataEvent
import com.vitorpamplona.quartz.nip28PublicChat.admin.ChannelMuteUserEvent
import com.vitorpamplona.quartz.nip28PublicChat.base.ChannelDataNorm
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * NIP-28 public channels: creating one (kind 40), its creator's metadata updates (kind 41) and a
 * reader's own moderation (43 hides messages, 44 mutes people), as the app's channel form and
 * `amy chat` build them. Pure: the callers sign and send to the channel's relays.
 */
object PublicChatTemplates {
    fun create(info: ChannelDataNorm): EventTemplate<ChannelCreateEvent> = ChannelCreateEvent.build(info.name, info.about, info.picture, info.relays)

    /**
     * The next metadata of [channel]. A kind 41 replaces the whole of it, so [info] is every field,
     * not only the changed ones: see [merged]. It is dated after the version it replaces, or an edit
     * in the same second as the last one would lose to it.
     */
    fun edit(
        channel: PublicChatChannel,
        info: ChannelDataNorm,
    ): EventTemplate<ChannelMetadataEvent> {
        val relay = channel.relays().firstOrNull()
        val createdAt = TimeUtils.nextCreatedAt(channel.updatedMetadataAt)
        val event = channel.event
        return if (event != null) {
            ChannelMetadataEvent.build(info, EventHintBundle(event, relay), createdAt)
        } else {
            ChannelMetadataEvent.build(info, ETag(channel.idHex, relay), createdAt)
        }
    }

    /** [current] with only the given fields changed: null keeps a field, blank (or an empty list) clears it. */
    fun merged(
        current: ChannelDataNorm,
        name: String? = null,
        about: String? = null,
        picture: String? = null,
        relays: List<NormalizedRelayUrl>? = null,
    ) = ChannelDataNorm(
        name = name ?: current.name,
        about = about ?: current.about,
        picture = picture ?: current.picture,
        relays = relays ?: current.relays,
    )

    /** Whether [user] may edit [channel]: NIP-28 honors a kind 41 from the kind-40 author only. */
    fun canEdit(
        channel: PublicChatChannel,
        user: HexKey,
    ): Boolean = channel.event?.pubKey == user

    fun hideMessages(
        channel: EventHintBundle<ChannelCreateEvent>,
        messages: List<HexKey>,
        reason: String = "",
    ): EventTemplate<ChannelHideMessageEvent> = ChannelHideMessageEvent.build(reason, messages.distinct().map { ETag(it) }, channel)

    fun muteUsers(
        channel: EventHintBundle<ChannelCreateEvent>,
        users: List<HexKey>,
        reason: String = "",
    ): EventTemplate<ChannelMuteUserEvent> = ChannelMuteUserEvent.build(reason, users.distinct().map { PTag(it) }, channel)
}
