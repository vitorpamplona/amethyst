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

import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.amethyst.commons.util.KmpLock
import com.vitorpamplona.amethyst.commons.util.withLock
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.supersedes
import com.vitorpamplona.quartz.nip51Lists.muteSet.MuteSetEvent
import com.vitorpamplona.quartz.nip51Lists.subscribedMuteSetsList.SubscribedMuteSetsListEvent
import com.vitorpamplona.quartz.utils.Log

/** Where the saved copy of the subscription list and the subscribed sets lives: `AccountSettings`. */
interface SubscribedMuteSetsRepository {
    fun subscribedMuteSetsList(): SubscribedMuteSetsListEvent?

    /** Saves [newList] if it may replace the saved one (the backup guard decides). */
    fun updateSubscribedMuteSetsListTo(newList: SubscribedMuteSetsListEvent?)

    fun subscribedMuteSets(): List<MuteSetEvent>

    /** Replaces the saved sets with [sets]. */
    fun updateSubscribedMuteSetsTo(sets: List<MuteSetEvent>)
}

/**
 * The device's copy of the subscription list and of each subscribed set, so a cold start (offline,
 * or before relays answer) still applies the sets, and an edit of the list never builds on "no
 * list" when the list simply has not loaded yet.
 *
 * The copy goes into the cache once, at account start ([restoreList], [restoreSets]), so every flow
 * that reads the cache works unchanged. A row whose set is the restored version and that no relay
 * has delivered this session is [SubscribedMuteSet.State.Remembered] ([isRemembered]).
 *
 * A saved set is dropped only when the saved list, read in full, no longer holds it ([listRead]), or
 * when the cache knows a deletion of it ([dropDeleted]). Never because its row is unavailable: at a
 * cold start every row is, until something loads. The cache does not keep deletions across
 * restarts, so dropping the copy is what stops a deleted set from coming back at the next start.
 */
class SubscribedMuteSetsSavedCopy(
    private val repository: SubscribedMuteSetsRepository,
    private val cache: EventCache,
) {
    // Every read-modify-write of the saved sets runs under it: the list and the set collectors run
    // on IO threads.
    private val lock = KmpLock()

    // The ids of the set versions restoreSets() put into the cache.
    private var restoredIds: Set<HexKey> = emptySet()

    // The addresses of the saved list, as last read in full; null until it is.
    private var listedAddresses: Set<Address>? = null

    // The last version the backup guard was logged holding back, so each is logged once.
    private var heldBackId: HexKey? = null

    /** The saved subscription list: what an edit builds on before the cache has one. */
    fun savedList(): SubscribedMuteSetsListEvent? = repository.subscribedMuteSetsList()

    /** Puts the saved list into the cache, as `MuteListState` does with its backup. */
    fun restoreList() {
        repository.subscribedMuteSetsList()?.let {
            Log.i(MuteSetsLog.TAG) { "Restored the saved subscription list ${MuteSetsLog.version(it)}" }
            cache.justConsume(it, null, false)
        }
    }

    /**
     * Puts the saved sets into the cache, without a relay: a restored set stays
     * [SubscribedMuteSet.State.Remembered] until one delivers it. A saved set the cache already
     * knows a deletion of (another account's session saw it) is dropped instead.
     */
    fun restoreSets() {
        val sets =
            lock.withLock {
                logDeleted(retainLocked { !cache.hasBeenDeleted(it) })
                repository.subscribedMuteSets().also { restoredIds = it.mapTo(HashSet()) { set -> set.id } }
            }
        if (sets.isNotEmpty()) Log.i(MuteSetsLog.TAG) { "Restored the saved subscribed sets: sets=${sets.size}" }
        sets.forEach { cache.justConsume(it, null, false) }
    }

    /** Whether [note] shows the version [restoreSets] put there, and no relay has delivered it this session. */
    fun isRemembered(note: Note): Boolean {
        val id = note.event?.id ?: return false
        return note.relays.isEmpty() && lock.withLock { id in restoredIds }
    }

    fun keepList(list: SubscribedMuteSetsListEvent) {
        val before = repository.subscribedMuteSetsList()
        repository.updateSubscribedMuteSetsListTo(list)
        val after = repository.subscribedMuteSetsList()
        when {
            after?.id == list.id -> {
                if (before?.id != list.id) Log.i(MuteSetsLog.TAG) { "Saved subscription list is now ${MuteSetsLog.version(list)}" }
            }
            // Newer, and not taken: the guard holds it back because it drops entries the saved one has.
            after != null && list.createdAt > after.createdAt && list.id != heldBackId -> {
                heldBackId = list.id
                Log.i(MuteSetsLog.TAG) { "Subscription list ${MuteSetsLog.version(list)}, signed elsewhere, held back: the backup guard keeps the saved ${MuteSetsLog.version(after)}" }
            }
        }
    }

    /**
     * [addresses] are every entry of the saved list, read in full (its private part decrypted, or
     * none). Saved sets it does not hold are dropped: the account unsubscribed, here or elsewhere. A
     * list read only in part (the signer refused or timed out) must not come here, or a decryption
     * failure would wipe the copy.
     */
    fun listRead(addresses: Set<Address>) =
        lock.withLock {
            val before = listedAddresses
            listedAddresses = addresses
            val dropped = retainLocked { it.address() in addresses }
            if (dropped > 0) Log.i(MuteSetsLog.TAG) { "Dropped saved subscribed sets the subscription list no longer holds: sets=$dropped" }
            // A set subscribed to while its event was already cached: the rows offered it as soon as
            // the new list reached them, which can be before this read, and keepSet turned it away.
            addresses.forEach { address ->
                if (before?.contains(address) != true) {
                    (cache.getAddressableNoteIfExists(address)?.event as? MuteSetEvent)?.let(::keepSetLocked)
                }
            }
        }

    /** Saves [set] when it is subscribed and newer than the saved version of its address. */
    fun keepSet(set: MuteSetEvent) = lock.withLock { keepSetLocked(set) }

    private fun keepSetLocked(set: MuteSetEvent) {
        val saved = repository.subscribedMuteSets()
        // The usual case: the rows re-emit the version already saved.
        if (saved.any { it.id == set.id }) return
        val address = set.address()
        if (listedAddresses?.contains(address) == false) return
        if (cache.hasBeenDeleted(set)) return
        val index = saved.indexOfFirst { it.address() == address }
        when {
            index < 0 -> repository.updateSubscribedMuteSetsTo(saved + set)
            set.supersedes(saved[index]) -> repository.updateSubscribedMuteSetsTo(saved.toMutableList().also { it[index] = set })
        }
    }

    /** Drops every saved set the cache knows a deletion of. */
    fun dropDeleted() = lock.withLock { logDeleted(retainLocked { !cache.hasBeenDeleted(it) }) }

    private fun logDeleted(dropped: Int) {
        if (dropped > 0) Log.i(MuteSetsLog.TAG) { "Dropped saved subscribed sets their curators deleted: sets=$dropped" }
    }

    /** Whether any saved set is by [curator]. */
    fun hasSetBy(curator: HexKey): Boolean = repository.subscribedMuteSets().any { it.pubKey == curator }

    /** Keeps the saved sets that [keep] accepts; returns how many were dropped. */
    private fun retainLocked(keep: (MuteSetEvent) -> Boolean): Int {
        val saved = repository.subscribedMuteSets()
        val kept = saved.filter(keep)
        if (kept.size != saved.size) repository.updateSubscribedMuteSetsTo(kept)
        return saved.size - kept.size
    }
}
