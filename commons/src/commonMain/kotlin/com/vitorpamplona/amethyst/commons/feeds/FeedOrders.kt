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
package com.vitorpamplona.amethyst.commons.feeds

import com.vitorpamplona.amethyst.commons.feeds.Card
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.notifications.ChannelInviteCard
import com.vitorpamplona.amethyst.commons.notifications.ConcordDirectInviteNotificationCard
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.utils.cache.ICacheOperations

val DefaultFeedOrderEvent: Comparator<Event> =
    compareByDescending<Event> { it.createdAt }.thenBy { it.id }

val DefaultFeedOrderCard: Comparator<Card> =
    compareByDescending<Card> { it.createdAt() }.thenBy { it.id() }

/**
 * Notifications order: unanswered channel invites first, then newest-first like everything else.
 *
 * An invite is a standing question — it stays actionable until it is answered — so ranking it purely by
 * `created_at` would let a week of reactions bury a decision the user still has to make, and a long
 * enough feed could page it off the end entirely. Everything else on the tab is a dated event and keeps
 * the ordinary ordering. Pending is the only state that reaches a card: answering one drops it from the
 * projection, so it never lingers at the top.
 */
val NotificationFeedOrderCard: Comparator<Card> =
    compareBy<Card> { if (it is ChannelInviteCard || it is ConcordDirectInviteNotificationCard) 0 else 1 }
        .thenByDescending { it.createdAt() }
        .thenBy { it.id() }

/**
 * The order [sortedByDefaultFeedOrder] sorts by, as a comparator, for
 * [AdditiveFeedFilter.mergeOrder]: newest first, a note without a date as if from 1970, then by id.
 * It reads the date live, so it is for comparing (a merge), not for sorting a large list.
 */
val DefaultFeedMergeOrder: Comparator<Note> =
    compareByDescending<Note> { it.createdAt() ?: 0L }.thenBy { it.idHex }

// Snapshots createdAt once per note so the comparator stays consistent even if
// another thread swaps a Note's event mid-sort (e.g. a newer AddressableEvent
// arriving from a relay). Avoids TimSort's "Comparison method violates its
// general contract!" IllegalArgumentException.
fun Iterable<Note>.sortedByDefaultFeedOrder(): List<Note> {
    val keyed = ArrayList<DatedNote>(if (this is Collection<*>) size else 16)
    for (note in this) keyed.add(DatedNote(note, note.createdAt() ?: 0L))
    keyed.sortWith(DatedNoteOrder)
    return keyed.map { it.note }
}

/** A note and the date it had when this was made: a primitive, where a Pair<Note, Long> boxed one per note. */
class DatedNote(
    val note: Note,
    val createdAt: Long,
)

/** [DefaultFeedMergeOrder] over dates that can't move. */
val DatedNoteOrder: Comparator<DatedNote> =
    Comparator { a, b ->
        val byDate = b.createdAt.compareTo(a.createdAt)
        if (byDate != 0) byDate else a.note.idHex.compareTo(b.note.idHex)
    }

/** Two lists in [DatedNoteOrder] as one. */
fun mergedNewestFirst(
    a: List<DatedNote>,
    b: List<DatedNote>,
): List<DatedNote> {
    if (a.isEmpty()) return b
    if (b.isEmpty()) return a
    val merged = ArrayList<DatedNote>(a.size + b.size)
    var i = 0
    var j = 0
    while (i < a.size && j < b.size) {
        if (DatedNoteOrder.compare(a[i], b[j]) <= 0) merged.add(a[i++]) else merged.add(b[j++])
    }
    while (i < a.size) merged.add(a[i++])
    while (j < b.size) merged.add(b[j++])
    return merged
}

/**
 * The first note of [sortedByDefaultFeedOrder] in one pass, without sorting or copying: newest
 * `createdAt`, ties broken by the smaller id.
 */
fun Iterable<Note>.newestByDefaultFeedOrder(): Note? {
    var best: Note? = null
    var bestTime = 0L
    for (note in this) {
        val time = note.createdAt() ?: 0L
        if (best == null || time > bestTime || (time == bestTime && note.idHex < best.idHex)) {
            best = note
            bestTime = time
        }
    }
    return best
}

/**
 * The first note of [sortedByDefaultFeedOrder] among the ones [accept] takes, in one pass. [accept]
 * is asked only about a note that would replace the best one so far, so a check that is expensive per
 * note (a channel's mutes, reports, thread root) runs on a handful of a channel's messages, not on
 * all of them.
 */
inline fun ICacheOperations<HexKey, Note>.newestByDefaultFeedOrder(crossinline accept: (Note) -> Boolean): Note? {
    var best: Note? = null
    var bestTime = 0L
    forEach { _, note ->
        val time = note.createdAt() ?: 0L
        val current = best
        if ((current == null || time > bestTime || (time == bestTime && note.idHex < current.idHex)) && accept(note)) {
            best = note
            bestTime = time
        }
    }
    return best
}
