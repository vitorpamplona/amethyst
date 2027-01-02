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
package com.vitorpamplona.amethyst.commons.model.observables

import com.vitorpamplona.amethyst.commons.feeds.DatedNote
import com.vitorpamplona.amethyst.commons.feeds.DatedNoteOrder
import com.vitorpamplona.amethyst.commons.feeds.mergedNewestFirst
import com.vitorpamplona.amethyst.commons.model.Note

/**
 * A set of notes kept newest first. A change is only written down; the next [list] sorts what came
 * since and merges it in, so a burst of notes costs one merge and a read with no change costs nothing.
 *
 * Not thread-safe: its owner holds a lock. The lists it returns never change.
 */
internal class NotesByDate(
    notes: Collection<Note>,
) {
    private var sorted: List<DatedNote> = notes.map(::dated).sortedWith(DatedNoteOrder)

    // Not merged yet, with the date each one had when it arrived.
    private val added = LinkedHashMap<Note, DatedNote>()

    // Their entry in [sorted], if any, no longer counts: removed, or [added] again with a new date.
    private val stale = HashSet<Note>()

    fun add(note: Note) {
        added[note] = dated(note)
    }

    /** [note] is here already and may have a new date: a newer version of an addressable event. */
    fun update(note: Note) {
        stale.add(note)
        add(note)
    }

    fun remove(note: Note) {
        stale.add(note)
        added.remove(note)
    }

    fun list(): List<DatedNote> {
        if (added.isEmpty() && stale.isEmpty()) return sorted
        val kept = if (stale.isEmpty()) sorted else sorted.filter { it.note !in stale }
        sorted = mergedNewestFirst(kept, added.values.sortedWith(DatedNoteOrder))
        added.clear()
        stale.clear()
        return sorted
    }

    private fun dated(note: Note) = DatedNote(note, note.createdAt() ?: 0L)
}
