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
package com.vitorpamplona.amethyst.commons.chats.privateDM.rooms

import com.vitorpamplona.amethyst.commons.chats.privateDM.history.visibleDmNotes
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.chatMessageMarksRoomAsRead
import com.vitorpamplona.amethyst.commons.model.privateChatLastReadRoute
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip17Dm.base.ChatroomKey
import com.vitorpamplona.quartz.nip17Dm.base.ChatroomKeyable

/** One conversation, as a row of the Messages screen. */
class DmRoom(
    val key: ChatroomKey,
    /** The room's NIP-14 name, set by its newest message that carries one. */
    val subject: String?,
    val newest: Event,
    val messages: Int,
    /** Others' messages newer than the read marker and than our own last message. */
    val unread: Int,
    val lastReadAt: Long,
    /** In Known; false is a New Request ([Account.isKnownChatroom]). */
    val known: Boolean,
    val pinned: Boolean,
)

/**
 * The private conversations [events] (opened NIP-17 rumors and NIP-04 messages) make, as the
 * Messages screen lists them: one per set of people, pinned ones first, then by newest message,
 * without the rooms whose every member is hidden. A one-shot reader's version of the rooms the
 * app keeps live in `Account.chatroomList`, which this fills, so every rule about a room
 * ([Account.isKnownChatroom] and its read marker) is the app's.
 */
fun Account.dmRooms(events: List<Event>): List<DmRoom> {
    val notes = visibleDmNotes(events, cache)
    chatroomList.addAll(notes.map { it.second })
    val shown = notes.map { it.first }
    val pinned = settings.syncedSettings.chats.pinnedChatrooms.value
    return shown
        .filter { it is ChatroomKeyable && it.isIncluded(signer.pubKey) }
        .groupBy { (it as ChatroomKeyable).chatroomKey(signer.pubKey) }
        .filterKeys { !isAllHidden(it.users) }
        .mapNotNull { (key, messages) ->
            val room = chatroomList.rooms.get(key) ?: return@mapNotNull null
            val lastRead = loadLastRead(privateChatLastReadRoute(key))
            // Writing in a room is having read it, on whichever device it was written.
            val caughtUpAt = messages.filter { chatMessageMarksRoomAsRead(it, key, signer.pubKey) }.maxOfOrNull { it.createdAt } ?: 0
            DmRoom(
                key = key,
                subject = room.subject.value,
                newest = messages.maxBy { it.createdAt },
                messages = messages.size,
                unread = messages.count { !chatMessageMarksRoomAsRead(it, key, signer.pubKey) && it.createdAt > maxOf(lastRead, caughtUpAt) },
                lastReadAt = maxOf(lastRead, caughtUpAt),
                known = isKnownChatroom(key, room),
                pinned = key in pinned,
            )
        }.sortedWith(compareByDescending<DmRoom> { it.pinned }.thenByDescending { it.newest.createdAt })
}

/** Moves [room]'s read marker to its newest message, as opening it does. */
fun Account.markDmRoomAsRead(room: DmRoom) = markAsRead(privateChatLastReadRoute(room.key), room.newest.createdAt)
