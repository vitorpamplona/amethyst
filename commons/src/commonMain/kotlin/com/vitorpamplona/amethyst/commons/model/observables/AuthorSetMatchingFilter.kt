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
 * [EventListMatchingFilter] lists, reduced to who wrote it.
 *
 * It keeps a note's id and its author's key, never the note: the cache holds notes weakly, and an
 * observer that listed them kept every matching event alive for as long as it was registered. For
 * a profile's followers (every follow list that tags the profile) that was thousands of lists of
 * up to thousands of tags each, per profile in the back stack, and it filled the heap (#5032).
 *
 * Membership is by note id, as in [EventListMatchingFilter], so a newer version of an addressable
 * keeps its author listed even when that version no longer matches, and removing the note drops
 * the author unless another listed note has the same one. Lock-free by copy-on-write, like
 * [EventListMatchingFilter], whose [start] handshake this follows.
 */
class AuthorSetMatchingFilter(
    private val filter: Filter,
    private val atOnce: (filter: Filter) -> List<Note>,
    private val update: (Set<HexKey>) -> Unit,
) : Observable {
    /** Note id to its author's key. */
    private val state = AtomicReference<Map<HexKey, HexKey>>(emptyMap())

    // Ids [remove] was given while [start] ran: its scan may have collected them before they went.
    private val removedWhileStarting = AtomicReference<Set<HexKey>>(emptySet())

    // False until [start] has published its first set.
    @Volatile
    private var started = false

    override fun new(
        event: Event,
        note: Note,
    ) {
        // The "version" note of an addressable is never stored, the AddressableNote is, and the
        // author of a newer version is the one already listed.
        if (event is AddressableEvent && note !is AddressableNote) return
        if (!filter.match(event)) return

        while (true) {
            val current = state.load()
            if (note.idHex in current) return
            if (state.compareAndSet(current, current + (note.idHex to event.pubKey))) {
                send()
                return
            }
        }
    }

    override fun remove(note: Note) {
        if (!started) {
            while (true) {
                val removed = removedWhileStarting.load()
                if (removedWhileStarting.compareAndSet(removed, removed + note.idHex)) break
            }
        }
        while (true) {
            val current = state.load()
            if (note.idHex !in current) return
            if (state.compareAndSet(current, current - note.idHex)) {
                send()
                return
            }
        }
    }

    /** [start] for an observer no cache delivers to: a test, or a set built once. */
    fun init() = start {}

    /**
     * Fills the set from the cache and publishes it. [register] hands this observer to the cache
     * first, so an event inserted while the scan runs reaches [new] and is merged in, and a note
     * removed meanwhile is left out.
     */
    fun start(register: () -> Unit) {
        register()
        val scanned = HashMap<HexKey, HexKey>()
        for (note in atOnce(filter)) {
            val author = note.event?.pubKey ?: continue
            scanned[note.idHex] = author
        }
        while (true) {
            val current = state.load()
            val next = HashMap(scanned)
            next.putAll(current)
            removedWhileStarting.load().forEach { next.remove(it) }
            if (state.compareAndSet(current, next)) break
        }
        started = true
        // A removal that landed after the merge read the set, but found nothing to remove yet.
        val late = removedWhileStarting.load()
        removedWhileStarting.store(emptySet())
        while (late.isNotEmpty()) {
            val current = state.load()
            if (late.none { it in current }) break
            if (state.compareAndSet(current, current - late)) break
        }
        send()
    }

    /**
     * Sends the current authors, once [start] has published. Like [EventListMatchingFilter], it
     * sends again until the state stops moving, so the newest set is always the last one sent.
     */
    private fun send() {
        if (!started) return
        var sent = state.load()
        update(sent.values.toSet())
        while (true) {
            val now = state.load()
            if (now === sent) return
            sent = now
            update(now.values.toSet())
        }
    }
}
