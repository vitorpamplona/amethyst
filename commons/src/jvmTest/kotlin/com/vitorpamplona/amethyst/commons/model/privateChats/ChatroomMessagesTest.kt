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

import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

/** A room's message set behaves as the copied set it was: same members, in the order they arrived. */
class ChatroomMessagesTest {
    private fun note(i: Int): Note {
        val id = "%064x".format(i)
        return Note(id).also { it.event = TextNoteEvent(id, "a".repeat(64), 1_000L + i, emptyArray(), "hi", "0".repeat(128)) }
    }

    @Test
    fun matchesACopiedSetThroughAddsAndRemovals() {
        val random = Random(4)
        val pool = (0 until 60).map(::note)
        repeat(50) { round ->
            val room = Chatroom()
            var expected: Set<Note> = setOf()
            repeat(200) {
                val some = List(1 + random.nextInt(5)) { pool.random(random) }
                when (random.nextInt(6)) {
                    0, 1, 2 -> {
                        assertEquals(some[0] !in expected, room.addMessageSync(some[0]))
                        expected = expected + some[0]
                    }

                    3 -> {
                        val fresh = some.filterTo(HashSet()) { it !in expected }
                        assertEquals(fresh, room.addMessagesSync(some))
                        expected = expected + fresh
                    }

                    4 -> {
                        assertEquals(some[0] in expected, room.removeMessageSync(some[0]))
                        expected = expected - some[0]
                    }

                    else -> {
                        val gone = some.toSet()
                        assertEquals(gone intersect expected, room.removeMessagesIf { it in gone })
                        expected = expected - gone
                    }
                }
                assertEquals(expected.toList(), room.messages.toList(), "round $round")
            }
        }
    }

    @Test
    fun aSnapshotIsNotChangedByLaterMessages() {
        val room = Chatroom()
        room.addMessageSync(note(1))
        val before = room.messages
        room.addMessageSync(note(2))
        assertEquals(listOf(note(1).idHex), before.map { it.idHex })
        assertEquals(2, room.messages.size)
    }
}
