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
package com.vitorpamplona.amethyst.commons.chats.rooms.dal

import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.util.replace
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * [ChatRowMerge] replaced a loop over every new room, then every shown row, that copied the list per
 * replacement. [reference] is that loop, kept as the oracle: the rows must come out the same, in the
 * same order.
 */
class ChatRowMergeTest {
    private val sig = "0".repeat(128)

    private fun note(
        id: Int,
        createdAt: Long?,
    ) = Note("%064x".format(id)).also {
        if (createdAt != null) it.event = TextNoteEvent(it.idHex, "%064x".format(1), createdAt, emptyArray(), "", sig)
    }

    /** One kind of chat: the newest message per room, and the room of a row. */
    private class Kind(
        val newest: Map<String, Note>,
        val roomOf: Map<Note, String>,
    )

    private fun reference(
        oldList: List<Note>,
        kinds: List<Kind>,
    ): List<Note> {
        var myNewList = oldList
        kinds.forEach { kind ->
            kind.newest.forEach { newNotePair ->
                var hasUpdated = false
                oldList.forEach { oldNote ->
                    if (newNotePair.key == kind.roomOf[oldNote]) {
                        hasUpdated = true
                        if ((newNotePair.value.createdAt() ?: 0L) > (oldNote.createdAt() ?: 0L)) {
                            myNewList = myNewList.replace(oldNote, newNotePair.value)
                        }
                    }
                }
                if (!hasUpdated) myNewList = myNewList.plus(newNotePair.value)
            }
        }
        return myNewList
    }

    private fun merged(
        oldList: List<Note>,
        kinds: List<Kind>,
    ): List<Note> {
        val merge = ChatRowMerge(oldList)
        kinds.forEach { kind -> merge.merge(kind.newest) { kind.roomOf[it] } }
        return merge.rows()
    }

    private fun check(
        oldList: List<Note>,
        kinds: List<Kind>,
        message: String,
    ) = assertEquals(reference(oldList, kinds).map { it.idHex }, merged(oldList, kinds).map { it.idHex }, message)

    @Test
    fun sameRowsAsComparingEveryRoomWithEveryRow() {
        repeat(3_000) { seed ->
            val random = Random(seed)
            // Few rooms, notes and dates, so rooms with two rows, rows in two kinds of chat, equal
            // dates, undated placeholders and new messages that are already rows all come up.
            val notes = List(14) { note(it, if (random.nextInt(8) == 0) null else random.nextLong(6)) }
            val oldList = List(random.nextInt(10)) { notes[random.nextInt(notes.size)] }.let { if (random.nextBoolean()) it.distinct() else it }
            val kinds =
                List(1 + random.nextInt(3)) {
                    Kind(
                        newest = (0 until random.nextInt(5)).associate { "room${random.nextInt(6)}" to notes[random.nextInt(notes.size)] },
                        roomOf = notes.filter { random.nextInt(4) > 0 }.associateWith { "room${random.nextInt(6)}" },
                    )
                }
            check(oldList, kinds, "seed $seed")
        }
    }

    @Test
    fun sameRowsWhenABundleTouchesManyRooms() {
        repeat(300) { seed ->
            val random = Random(seed)
            val notes = List(150) { note(it, if (random.nextInt(20) == 0) null else random.nextLong(40)) }
            val oldList = List(80) { notes[random.nextInt(notes.size)] }
            val kinds =
                List(3) {
                    Kind(
                        newest = (0 until 30).associate { "room${random.nextInt(60)}" to notes[random.nextInt(notes.size)] },
                        roomOf = notes.associateWith { "room${random.nextInt(60)}" },
                    )
                }
            check(oldList, kinds, "seed $seed")
        }
    }

    @Test
    fun aNewerMessageTakesItsRoomsRowAndAnOlderOneDoesNot() {
        val a = note(1, 10)
        val b = note(2, 20)
        val newer = note(3, 30)
        val older = note(4, 5)
        val other = note(5, 1)
        val roomOf = mapOf(a to "a", b to "b")
        val merge = ChatRowMerge(listOf(a, b))
        merge.merge(mapOf("a" to newer, "b" to older, "c" to other)) { roomOf[it] }
        assertEquals(listOf(newer, b, other), merge.rows())
    }

    @Test
    fun anEmptyBundleKeepsTheRowsWithoutAskingForTheirRooms() {
        val rows = listOf(note(1, 10), note(2, 20))
        val merge = ChatRowMerge(rows)
        merge.merge(emptyMap<String, Note>()) { error("no room to look for") }
        assertEquals(rows, merge.rows())
    }
}
