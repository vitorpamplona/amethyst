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
package com.vitorpamplona.amethyst.commons.model.privateChats

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.ListChange
import com.vitorpamplona.quartz.nip17Dm.base.ChatroomKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.onSubscription

/** Whether [room] is still a message request: the New Requests tab's rule, [Account.isKnownChatroom], negated. */
fun Account.isMessageRequest(room: ChatroomKey): Boolean = !isKnownChatroom(room, chatroomList.getOrCreatePrivateChatroom(room))

/**
 * [isMessageRequest] as it changes: re-read whenever the follow list, the trust network, the pinned
 * rooms or the room's own messages (a reply of mine) do.
 */
fun Account.messageRequestFlow(room: ChatroomKey): Flow<Boolean> =
    combine(
        kind3FollowList.flow,
        trustVerdicts,
        settings.syncedSettings.chats.pinnedChatrooms,
        // Starts once subscribed, so a message landing in between is not missed.
        chatroomList.getOrCreatePrivateChatroom(room).changesFlow().onSubscription { emit(ListChange.SetAddition(emptySet())) },
    ) { _, _, _, _ -> isMessageRequest(room) }.distinctUntilChanged()

/**
 * Whether a message's remote media waits for a tap. Loading it shows the user's IP address to
 * whoever hosts the file, so a stranger could learn it by sending an image: in a message request
 * nothing of theirs loads on its own. My own messages always load.
 */
fun holdsRemoteMedia(
    isMessageRequest: Boolean,
    isMine: Boolean,
): Boolean = isMessageRequest && !isMine
