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
package com.vitorpamplona.amethyst.commons.model.marmotGroups

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.marmotGroupLastReadRoute
import com.vitorpamplona.quartz.nip01Core.core.HexKey

/** One Marmot chat as a row of the Messages screen. */
class MarmotRoom(
    val nostrGroupId: HexKey,
    val newest: Note?,
    /** Others' messages newer than the read marker and than our own last message. */
    val unread: Int,
    val lastReadAt: Long,
    /** In Known; false is a New Request ([MarmotGroupChatroom.isKnown]). */
    val known: Boolean,
    val pinned: Boolean,
    val muted: Boolean,
    val archived: Boolean,
)

/**
 * Pinned chats first, then by newest message; a chat without one goes last. `0L`, not `0`: a
 * comparator's selector is an untyped `Comparable`, so `0` would be an Int, which can't be compared
 * with the Long of the next chat.
 */
internal val MARMOT_ROOM_ORDER: Comparator<MarmotRoom> =
    compareByDescending<MarmotRoom> { it.pinned }.thenByDescending { it.newest?.createdAt() ?: 0L }

/**
 * The Marmot chats [groupIds] as the Messages screen lists them: pinned ones first, then by newest
 * message. A one-shot reader's version of [MarmotGroupList.knownSplit] with each row's unread count
 * and chat settings; the account must have restored its Marmot state.
 */
fun Account.marmotRooms(groupIds: Collection<HexKey>): List<MarmotRoom> {
    val following = followingKeySet()
    val settings = marmotChatSettings.state.value
    return groupIds
        .filterNot { marmotGroupList.isHidden(it) }
        .map { id ->
            val room = marmotGroupList.getOrCreateGroup(id)
            val messages = room.messages
            // Writing in a chat is having read it, on whichever device it was written.
            val writtenAt = messages.filter { it.author?.pubkeyHex == signer.pubKey }.maxOfOrNull { it.createdAt() ?: 0 } ?: 0
            val lastRead = maxOf(loadLastRead(marmotGroupLastReadRoute(id)), writtenAt)
            MarmotRoom(
                nostrGroupId = id,
                newest = room.newestMessage,
                unread = messages.count { it.author?.pubkeyHex != signer.pubKey && (it.createdAt() ?: 0) > lastRead },
                lastReadAt = lastRead,
                known = room.isKnown(following),
                pinned = settings.isPinned(id),
                muted = settings.isMuted(id),
                archived = settings.isArchived(id),
            )
        }.sortedWith(MARMOT_ROOM_ORDER)
}

/** Moves the read marker of [room] to its newest message, as opening it does. */
fun Account.markMarmotRoomAsRead(room: MarmotRoom) {
    room.newest?.createdAt()?.let { markAsRead(marmotGroupLastReadRoute(room.nostrGroupId), it) }
}
