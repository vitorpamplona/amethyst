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
package com.vitorpamplona.amethyst.commons.model.cordnGroups

import androidx.compose.runtime.Immutable
import com.vitorpamplona.cordn.spec02Envelopes.CordnDeliveredMessage
import com.vitorpamplona.quartz.nip01Core.core.HexKey

/**
 * A change to a cordn group's state that the timeline says in a line of its own: someone is now
 * in the group, someone is no longer in it, the group has a new name. cordn-web draws the same
 * rows (`createSystemMessagesFromStateChange`, "X added Y").
 *
 * Not a message: a Commit carries no envelope, and the room learns of one only as an epoch
 * advance, after which it re-reads the group ([CordnGroupChatroom.refreshFrom]). The event is the
 * difference between the two reads, placed at the [cursor] where the change surfaced, so it sorts
 * among the messages in the coordinator's order.
 *
 * [by] is who committed the change, from cordn-kmp's `Delivery.EpochAdvanced.committer` (or this
 * account, for a change it made through a call), so a row reads "Alice added Bob to the group" as
 * cordn-web's does. It is null when the committer is not known (an older cordn-kmp, a commit whose
 * sender leaf could not be read); then the row is worded without an actor ("Bob is now in the
 * group").
 *
 * The rows cannot be rebuilt after a restart: they are the difference between two MLS states, and
 * only the newest state is kept. So the runtime keeps them on disk beside the group's other files
 * ([CordnSystemEventCodec]), as cordn-web keeps its system messages in its message store.
 */
@Immutable
sealed interface CordnSystemEvent {
    /** Where in the stream this sorts: before any message at the same cursor or later. */
    val cursor: Long

    /** Who committed the change, when known. */
    val by: HexKey?

    data class MemberAdded(
        override val cursor: Long,
        val member: HexKey,
        override val by: HexKey? = null,
    ) : CordnSystemEvent

    data class MemberRemoved(
        override val cursor: Long,
        val member: HexKey,
        override val by: HexKey? = null,
    ) : CordnSystemEvent

    data class Renamed(
        override val cursor: Long,
        val name: String,
        override val by: HexKey? = null,
    ) : CordnSystemEvent

    /** The admin list changed: cordn-web and Staircase say "X changed group admins". */
    data class AdminsChanged(
        override val cursor: Long,
        override val by: HexKey? = null,
    ) : CordnSystemEvent

    /**
     * What a room read off its group, enough to tell what changed between two reads. [admins]
     * null is "not read yet", which never counts as a change.
     */
    data class Snapshot(
        val name: String?,
        val members: List<HexKey>,
        val admins: List<HexKey>? = null,
    )

    companion object {
        /**
         * The events that take [before] to [after], at [cursor]: additions in [after]'s leaf
         * order, then removals in [before]'s, then a rename. A name cleared to nothing is no
         * rename worth a row. [by] is who committed it, when known.
         */
        fun between(
            before: Snapshot,
            after: Snapshot,
            cursor: Long,
            by: HexKey? = null,
        ): List<CordnSystemEvent> {
            val out = mutableListOf<CordnSystemEvent>()
            val old = before.members.toSet()
            val new = after.members.toSet()
            after.members.forEach { if (it !in old) out.add(MemberAdded(cursor, it, by)) }
            before.members.forEach { if (it !in new) out.add(MemberRemoved(cursor, it, by)) }
            val name = after.name?.trim()
            if (!name.isNullOrEmpty() && name != before.name?.trim()) out.add(Renamed(cursor, name, by))
            if (before.admins != null && after.admins != null && before.admins.toSet() != after.admins.toSet()) out.add(AdminsChanged(cursor, by))
            return out
        }
    }
}

/**
 * Where each system event is drawn: above the oldest message at or after its cursor (the Commit
 * came before it), or, past the newest message, in [trailing], drawn under it.
 */
@Immutable
class CordnSystemPlacement(
    val above: Map<HexKey, List<CordnSystemEvent>>,
    val trailing: List<CordnSystemEvent>,
) {
    companion object {
        val EMPTY = CordnSystemPlacement(emptyMap(), emptyList())

        /** [messagesOldestFirst] in cursor order, as the room holds them. */
        fun of(
            messagesOldestFirst: List<CordnDeliveredMessage>,
            events: List<CordnSystemEvent>,
        ): CordnSystemPlacement {
            if (events.isEmpty()) return EMPTY
            val above = HashMap<HexKey, MutableList<CordnSystemEvent>>()
            val trailing = mutableListOf<CordnSystemEvent>()
            events.forEach { event ->
                val at = messagesOldestFirst.getOrNull(firstAtOrAfter(messagesOldestFirst, event.cursor))
                if (at == null) trailing.add(event) else above.getOrPut(at.envelope.id) { mutableListOf() }.add(event)
            }
            return CordnSystemPlacement(above, trailing)
        }

        /** The index of the first message at or past [cursor], or the size when none is: a binary search, since they are in cursor order. */
        private fun firstAtOrAfter(
            messages: List<CordnDeliveredMessage>,
            cursor: Long,
        ): Int {
            var low = 0
            var high = messages.size
            while (low < high) {
                val mid = (low + high) ushr 1
                if (messages[mid].cursor < cursor) low = mid + 1 else high = mid
            }
            return low
        }
    }
}
