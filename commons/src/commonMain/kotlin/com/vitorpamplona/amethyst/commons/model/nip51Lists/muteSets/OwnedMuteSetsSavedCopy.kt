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
package com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets

import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.amethyst.commons.util.KmpLock
import com.vitorpamplona.amethyst.commons.util.withLock
import com.vitorpamplona.quartz.nip01Core.core.supersedes
import com.vitorpamplona.quartz.nip51Lists.muteSet.MuteSetEvent

/** Where the saved copy of the account's own mute sets lives: `AccountSettings`. */
interface OwnedMuteSetsRepository {
    fun ownedMuteSets(): List<MuteSetEvent>

    /** Replaces the saved sets with [sets]. */
    fun updateOwnedMuteSetsTo(sets: List<MuteSetEvent>)
}

/**
 * The device's copy of the latest version of each mute set the account owns, so a cold start
 * (offline, or before relays answer) still lists them and the editor can edit them.
 *
 * The copy goes into the cache once, at account start ([restore]), so `OwnedMuteSetsState` reads
 * it as it reads any version. An edit then builds on the restored version, the latest this device
 * knows, as any offline edit of a replaceable event does.
 *
 * A saved set is dropped only when the cache knows a deletion of it ([dropDeleted]): never because
 * the cache does not hold it, since at a cold start it holds nothing until something loads. The
 * cache does not keep deletions across restarts, so dropping the copy is what stops a deleted set
 * from coming back at the next start.
 *
 * Unlike [SubscribedMuteSetsSavedCopy] there is no list to follow: every set the account signs is
 * one of its own.
 */
class OwnedMuteSetsSavedCopy(
    private val repository: OwnedMuteSetsRepository,
    private val cache: EventCache,
) {
    // Every read-modify-write of the saved sets runs under it: the collectors run on IO threads.
    private val lock = KmpLock()

    /**
     * Puts the saved sets into the cache, without a relay. A saved set the cache already knows a
     * deletion of (another session on this cache saw it) is dropped instead. A set the account also
     * subscribes to may already be there through [SubscribedMuteSetsSavedCopy]: the cache keeps one
     * copy of an event.
     */
    fun restore() {
        val sets =
            lock.withLock {
                retainLocked { !cache.hasBeenDeleted(it) }
                repository.ownedMuteSets()
            }
        sets.forEach { cache.justConsume(it, null, false) }
    }

    /** Saves each of [sets] that is newer than the saved version of its address, unless the cache knows it was deleted. */
    fun keep(sets: List<MuteSetEvent>) =
        lock.withLock {
            val saved = repository.ownedMuteSets()
            val byAddress = saved.associateByTo(LinkedHashMap()) { it.address() }
            sets.forEach { set ->
                val address = set.address()
                val current = byAddress[address]
                if ((current == null || set.supersedes(current)) && !cache.hasBeenDeleted(set)) byAddress[address] = set
            }
            val kept = byAddress.values.toList()
            if (kept != saved) repository.updateOwnedMuteSetsTo(kept)
        }

    /** Drops every saved set the cache knows a deletion of. */
    fun dropDeleted() = lock.withLock { retainLocked { !cache.hasBeenDeleted(it) } }

    private fun retainLocked(keep: (MuteSetEvent) -> Boolean) {
        val saved = repository.ownedMuteSets()
        val kept = saved.filter(keep)
        if (kept.size != saved.size) repository.updateOwnedMuteSetsTo(kept)
    }
}
