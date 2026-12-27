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
package com.vitorpamplona.amethyst.commons.notifications.composers

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.notifications.NotificationContent
import com.vitorpamplona.amethyst.commons.notifications.NotificationDraft
import com.vitorpamplona.amethyst.commons.notifications.NotificationMessage
import com.vitorpamplona.amethyst.commons.notifications.NotificationRoutes
import com.vitorpamplona.amethyst.commons.notifications.dal.NotificationFeedFilter
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.app_notification_new_message
import com.vitorpamplona.amethyst.commons.ui.loadStringRes
import com.vitorpamplona.quartz.nip01Core.core.Event

/**
 * A NIP-29 relay-group message that is for the account
 * ([NotificationFeedFilter.isRelayGroupMessageForMe]): titled with the group's name, "sender: text"
 * as the body, and a tap opens the group.
 */
object RelayGroupNotificationComposer {
    /** [hideText] is the privacy lock on messages: the body then says only that a message came. */
    fun compose(
        account: Account,
        event: Event,
        hideText: Boolean = false,
    ): NotificationDraft? {
        val note = LocalCache.getNoteIfExists(event.id) ?: return null
        if (!account.isAcceptable(note)) return null
        val channel = LocalCache.getRelayGroupChannelForContent(note) ?: return null

        val sender = LocalCache.getOrCreateUser(event.pubKey)
        val citedUsers = if (hideText) emptyList() else NotificationContent.renderNoteText(event.content).citedUsers
        val accountNpub = NotificationRoutes.accountNpub(account)
        // The group's kind-39000 naddr opens the chatroom without loading the message on tap.
        val uri =
            channel.toNAddr()?.let { NotificationRoutes.relayGroupUri(it, accountNpub) }
                ?: NotificationRoutes.noteUri(note, accountNpub)

        return NotificationDraft(
            id = event.id,
            users = listOf(sender) + citedUsers,
            notes = listOf(note),
            isComplete = {
                sender.metadataOrNull()?.bestName() != null &&
                    citedUsers.all { it.metadataOrNull()?.bestName() != null }
            },
        ) {
            val rendered = if (hideText) null else NotificationContent.renderNoteText(event.content)
            val text = rendered?.text?.takeIf { it.isNotBlank() } ?: loadStringRes(Res.string.app_notification_new_message)
            NotificationMessage(
                topic = NotificationFeedFilter.relayGroupMessageTopic(note, account.signer.pubKey),
                id = event.id,
                title = channel.toBestDisplayName(),
                body = "${sender.toBestDisplayName()}: $text",
                time = event.createdAt,
                pictureUrl = sender.profilePicture() ?: channel.profilePicture(),
                uri = uri,
                bigPictureUrl = rendered?.imageUrl,
            )
        }
    }
}
