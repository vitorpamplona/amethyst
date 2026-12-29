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

import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.UserContext
import com.vitorpamplona.quartz.nip01Core.core.Event
import kotlin.test.Test
import kotlin.test.assertEquals

class MarmotRoomOrderTest {
    private val peer = "b".repeat(64)
    private val context = UserContext { addr -> AddressableNote(addr) }

    private fun room(
        id: String,
        newestAt: Long?,
        pinned: Boolean = false,
    ): MarmotRoom {
        val newest =
            newestAt?.let { at ->
                val event = Event(id.repeat(64), peer, at, 9, emptyArray(), "hi", "")
                Note(event.id).also { it.loadEvent(event, User(peer, context), emptyList()) }
            }
        return MarmotRoom(id, newest, unread = 0, lastReadAt = 0, known = true, pinned = pinned, muted = false, archived = false)
    }

    /** `amy marmot group list` crashed on this mix: a chat nobody wrote in next to one with messages. */
    @Test
    fun aChatWithoutMessagesSortsAfterTheOnesWithSome() {
        val rooms = listOf(room("a", null), room("b", 100), room("c", 200), room("d", null, pinned = true))
        assertEquals(listOf("d", "c", "b", "a"), rooms.sortedWith(MARMOT_ROOM_ORDER).map { it.nostrGroupId })
    }
}
