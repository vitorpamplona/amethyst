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

/**
 * Puts a bundle's newest message of each room into the rows a chat list already shows.
 *
 * Each [merge] reads every shown row's key once and changes only the rows of the rooms the bundle
 * touched. Comparing every new room with every row, and copying the list for each row replaced, cost
 * rooms x rows: a page of DM history brings messages for hundreds of rooms at once.
 */
internal class ChatRowMerge(
    private val shown: List<Note>,
) {
    private val rows = ArrayList(shown)

    private var scans = 0

    /** Where each note sits in [rows]. Built after [SCANS_BEFORE_INDEX] replacements: most bundles touch one room. */
    private var positions: HashMap<Note, MutableList<Int>>? = null

    /**
     * For each room in [newest]: its shown rows older than its new message become that message, and
     * a room with no row gets one at the end. [keyOf] tells which room a shown row belongs to.
     */
    fun <K : Any> merge(
        newest: Map<K, Note>,
        keyOf: (Note) -> K?,
    ) {
        if (newest.isEmpty()) return

        val shownByRoom = HashMap<K, MutableList<Note>>()
        shown.forEach { row ->
            val key = keyOf(row)
            if (key != null && key in newest) shownByRoom.getOrPut(key) { ArrayList(1) }.add(row)
        }

        newest.forEach { (key, note) ->
            val roomRows = shownByRoom[key]
            if (roomRows == null) {
                add(note)
            } else {
                val createdAt = note.createdAt() ?: 0L
                roomRows.forEach { row ->
                    if (createdAt > (row.createdAt() ?: 0L)) replace(row, note)
                }
            }
        }
    }

    fun rows(): List<Note> = rows

    private fun add(note: Note) {
        positions?.getOrPut(note) { ArrayList(1) }?.add(rows.size)
        rows.add(note)
    }

    private fun replace(
        old: Note,
        new: Note,
    ) {
        if (positions == null && scans < SCANS_BEFORE_INDEX) {
            scans++
            for (i in rows.indices) {
                if (rows[i] == old) rows[i] = new
            }
            return
        }
        val index =
            positions ?: HashMap<Note, MutableList<Int>>(rows.size * 2).also { built ->
                rows.forEachIndexed { i, note -> built.getOrPut(note) { ArrayList(1) }.add(i) }
                positions = built
            }
        // Gone when another kind of chat already replaced this row.
        val at = index.remove(old) ?: return
        at.forEach { rows[it] = new }
        index.getOrPut(new) { ArrayList(at.size) }.addAll(at)
    }

    companion object {
        /** Building the index costs about this many passes over the rows. */
        private const val SCANS_BEFORE_INDEX = 8
    }
}
