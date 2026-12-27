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
package com.vitorpamplona.amethyst.commons.model

import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.persistentListOf

/**
 * Membership sets for the child lists of one [Note] that grew past [THRESHOLD], so a popular
 * note's dedupe check stays O(1) instead of scanning thousands of reactions per add. Null on the
 * note for nearly every note: lists that short are scanned. Read and written only under the
 * note's lock; once a set exists it is authoritative for its list.
 */
internal class NoteChildIndex {
    var replies: HashSet<Note>? = null
    var boosts: HashSet<Note>? = null
    var edits: HashSet<Note>? = null
    var timestamps: HashSet<Note>? = null
    var gatherers: HashSet<NotesGatherer>? = null
    val reactions = HashMap<String, HashSet<Note>>()
    val reports = HashMap<User, HashSet<Note>>()
    val labels = HashMap<String, HashSet<Note>>()

    companion object {
        const val THRESHOLD = 16
    }
}

/**
 * [list] plus [item] if it isn't there yet, else null. [index] is the list's membership set when
 * it has one; [onIndexNeeded] receives a new set the moment the list outgrows a scan.
 */
internal inline fun <T> appendIfAbsent(
    list: PersistentList<T>,
    item: T,
    index: HashSet<T>?,
    onIndexNeeded: (HashSet<T>) -> Unit,
): PersistentList<T>? {
    if (index != null) {
        if (!index.add(item)) return null
        return list.adding(item)
    }
    if (list.contains(item)) return null
    val next = list.adding(item)
    if (next.size > NoteChildIndex.THRESHOLD) onIndexNeeded(HashSet(next))
    return next
}

/** [list] without [item], or null when it wasn't there. */
internal fun <T> removeIfPresent(
    list: PersistentList<T>,
    item: T,
    index: HashSet<T>?,
): PersistentList<T>? {
    if (index != null) {
        if (!index.remove(item)) return null
    } else if (!list.contains(item)) {
        return null
    }
    return list.removing(item)
}

/** [map] with [item] appended to [key]'s bucket, or null when it was already there. */
internal inline fun <K, T> appendToBucket(
    map: PersistentMap<K, PersistentList<T>>,
    key: K,
    item: T,
    indexes: HashMap<K, HashSet<T>>?,
    onIndexNeeded: (HashSet<T>) -> Unit,
): PersistentMap<K, PersistentList<T>>? {
    val bucket = map[key] ?: persistentListOf()
    val next = appendIfAbsent(bucket, item, indexes?.get(key), onIndexNeeded) ?: return null
    return map.putting(key, next)
}

/** [map] with [item] dropped from [key]'s bucket (and an emptied bucket dropped), or null when it wasn't there. */
internal fun <K, T> removeFromBucket(
    map: PersistentMap<K, PersistentList<T>>,
    key: K,
    item: T,
    indexes: HashMap<K, HashSet<T>>?,
): PersistentMap<K, PersistentList<T>>? {
    val bucket = map[key] ?: return null
    val next = removeIfPresent(bucket, item, indexes?.get(key)) ?: return null
    return if (next.isEmpty()) {
        indexes?.remove(key)
        map.removing(key)
    } else {
        map.putting(key, next)
    }
}
