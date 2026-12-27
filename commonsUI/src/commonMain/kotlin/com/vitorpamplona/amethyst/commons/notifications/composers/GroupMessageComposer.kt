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
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.app_notification_added_to_group
import com.vitorpamplona.amethyst.commons.resources.app_notification_new_message
import com.vitorpamplona.amethyst.commons.resources.notification_added_to_private_group
import com.vitorpamplona.amethyst.commons.resources.notification_private_group
import com.vitorpamplona.amethyst.commons.ui.loadStringRes
import com.vitorpamplona.quartz.nip01Core.core.Event

/** What a notification from a private group says, on every platform. */
object GroupMessageComposer {
    class Text(
        val title: String,
        val body: String,
    )

    /** Whether the chat of a Marmot group shows [message]: not one from someone blocked, nor one that was reported. */
    fun isShown(
        account: Account,
        message: Event,
        sender: User,
    ): Boolean =
        !account.isHidden(message.pubKey) &&
            (LocalCache.getNoteIfExists(message.id)?.let(account::isAcceptable) ?: account.isAcceptable(sender))

    /**
     * A message in the group named [groupName] (null or blank when it has no name). Its text shows
     * only when [showText]: not behind the privacy lock, nor with previews turned off.
     */
    suspend fun message(
        groupName: String?,
        senderName: String,
        content: String,
        showText: Boolean,
    ): Text {
        val said = content.takeIf { showText && it.isNotBlank() } ?: loadStringRes(Res.string.app_notification_new_message)
        return Text(titleOf(groupName), "$senderName: $said")
    }

    /** The account was added to the group, by [inviterName] when the invite says who sent it. */
    suspend fun joined(
        groupName: String?,
        inviterName: String?,
    ): Text {
        val name = groupName?.takeIf { it.isNotBlank() }
        return Text(
            title = inviterName ?: titleOf(groupName),
            body = if (name != null) loadStringRes(Res.string.app_notification_added_to_group, name) else loadStringRes(Res.string.notification_added_to_private_group),
        )
    }

    /** The name of the group, or what to call one without a name. */
    suspend fun titleOf(groupName: String?): String = groupName?.takeIf { it.isNotBlank() } ?: loadStringRes(Res.string.notification_private_group)
}
