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
@file:OptIn(ExperimentalAtomicApi::class)

package com.vitorpamplona.amethyst.commons.model.observables

import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.quartz.nip01Core.core.AddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import kotlin.concurrent.Volatile
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/**
 * The authors of the events matching [filter], kept current as the cache changes: what
 * [EventListMatchingFilter] lists, reduced to who wrote it. It keeps each note's id and its
 * author's key, never the note, so the matches stay as collectable as the cache leaves them.
 *
 * Membership is by note id, as in [EventListMatchingFilter], so a newer version of an addressable
 * keeps its author listed even when that version no longer matches, and removing the note drops
 * the author unless another listed note has the same one. Lock-free by copy-on-write, with the
 * same [start] handshake. [update] gets each published map, note id to author: building the set
 * of authors is left to the consumer, which sees only the maps that survive its conflation.
 *
 * The shape to copy, or generalise to any projection of the event, for an observer whose
 * consumer reads only a small part of each match.
 */
class AuthorSetMatchingFilter(
    private val filter: Filter,
    private val atOnce: (filter: Filter) -> List<Note>,
    private val update: (Map<HexKey, HexKey>) -> Unit,
) : Observable {
    init {
        // Authors carry no created_at to keep the newest by, so a limit would have nothing to cut on.
        require(filter.limit == null) { "AuthorSetMatchingFilter does not support a filter limit" }
    }

    /** Note id to its author's key. Never mutated once published. */
    private val state = AtomicReference<Map<HexKey, HexKey>>(emptyMap())

    // Ids [remove] was given while [start] ran: its scan may have collected them before they went.
    private val removedWhileStarting = AtomicReference<Set<HexKey>>(emptySet())

    // False until [start] has published its first map.
    @Volatile
    private var started = false

    override fun new(
        event: Event,
        note: Note,
    ) {
        // The "version" note of an addressable is never stored, the AddressableNote is, and the
        // author of a newer version is the one already listed.
        if (event is AddressableEvent && note !is AddressableNote) return
        // Before the match: a listed note changes nothing here, and matching a follow list's tags
        // walks up to thousands of them.
        if (note.idHex in state.load()) return
        if (!filter.match(event)) return

        if (state.publish { if (note.idHex in it) null else it.withEntry(note.idHex, event.pubKey) }) send()
    }

    override fun remove(note: Note) {
        if (!started) removedWhileStarting.publish { it + note.idHex }
        if (state.publish { if (note.idHex in it) it.without(listOf(note.idHex)) else null }) send()
    }

    /**
     * Fills the map from the cache and publishes it. [register] hands this observer to the cache
     * first, so an event inserted while the scan runs reaches [new] and is merged in, and a note
     * removed meanwhile is left out.
     */
    fun start(register: () -> Unit) {
        register()
        val notes = atOnce(filter)
        val scanned = HashMap<HexKey, HexKey>(capacityFor(notes.size))
        for (note in notes) {
            val author = note.event?.pubKey ?: continue
            scanned[note.idHex] = author
        }
        state.publish { live ->
            val removed = removedWhileStarting.load()
            if (live.isEmpty() && removed.isEmpty()) {
                scanned
            } else {
                HashMap<HexKey, HexKey>(capacityFor(scanned.size + live.size)).apply {
                    putAll(scanned)
                    putAll(live)
                    removed.forEach { remove(it) }
                }
            }
        }
        // A removal that landed after the merge read the set, but found nothing to remove yet.
        state.publish { live -> removedWhileStarting.load().takeIf { r -> r.any { it in live } }?.let { live.without(it) } }
        started = true
        removedWhileStarting.store(emptySet())
        send()
    }

    /**
     * Sends the current map, once [start] has published. Like [EventListMatchingFilter], it sends
     * again until the state stops moving, so the newest map is always the last one sent.
     */
    private fun send() {
        if (!started) return
        var sent: Map<HexKey, HexKey>? = null
        while (true) {
            val now = state.load()
            if (now === sent) return
            sent = now
            update(now)
        }
    }

    private companion object {
        fun capacityFor(size: Int) = (size / 0.75f).toInt() + 1

        /** A copy of this map plus one entry, sized for it: `Map.plus` copies into a LinkedHashMap. */
        fun Map<HexKey, HexKey>.withEntry(
            key: HexKey,
            value: HexKey,
        ): Map<HexKey, HexKey> = HashMap<HexKey, HexKey>(capacityFor(size + 1)).also { it.putAll(this) }.apply { put(key, value) }

        /** A copy of this map without [keys], sized for it. */
        fun Map<HexKey, HexKey>.without(keys: Collection<HexKey>): Map<HexKey, HexKey> = HashMap(this).apply { keys.forEach { remove(it) } }

        /**
         * Publishes [next] of the current value with compare-and-set, retrying on a lost race.
         * A null [next] leaves the value as it is. Returns whether it published.
         */
        inline fun <T> AtomicReference<T>.publish(next: (T) -> T?): Boolean {
            while (true) {
                val current = load()
                val value = next(current) ?: return false
                if (compareAndSet(current, value)) return true
            }
        }
    }
}
