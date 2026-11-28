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

import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.anyNotNullEvent
import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.AddressBookmark
import com.vitorpamplona.quartz.nip51Lists.muteSet.MuteSetEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The mute sets the account subscribes to, resolved against the cache, in subscription list order
 * ([subscriptions], from `SubscribedMuteSetsListState.flow`).
 *
 * A set resolves only when its event is in the cache; loading subscribed sets from relays is
 * `SubscribedMuteSetsEoseManager`'s job. A curator's deletion removes the set's note from the cache,
 * so the row turns [SubscribedMuteSet.State.Unavailable]; the cache refuses versions older than the
 * deletion and keeps a newer one, which makes the row [SubscribedMuteSet.State.Loaded] again.
 *
 * The [savedCopy]'s sets go into the cache at start, so their rows show and their words apply before
 * any relay answers ([SubscribedMuteSet.State.Remembered] until one delivers the set). Each version a
 * row resolves is saved, and a seen deletion drops the saved one.
 */
class SubscribedMuteSetsState(
    private val cache: EventCache,
    subscriptions: StateFlow<List<AddressBookmark>>,
    scope: CoroutineScope,
    private val savedCopy: SubscribedMuteSetsSavedCopy,
) {
    private class Subscription(
        val entry: AddressBookmark,
        // Also keeps the note alive: the cache holds notes weakly.
        val note: AddressableNote,
    )

    // Bumped when the cache holds a different note at a subscribed address than the one resolved.
    // EventCache's NIP-09 deletion removes an address's note from the cache but leaves the note
    // holding the deleted version, and the next version lands in a new note. If the cache ever
    // clears a deleted address's note in place, this re-resolution can go.
    private val resolutions = MutableStateFlow(0)

    private val resolved: StateFlow<List<Subscription>> =
        combine(subscriptions, resolutions) { entries, _ ->
            entries.map { Subscription(it, cache.getOrCreateAddressableNote(it.address)) }
        }.flowOn(Dispatchers.IO)
            .stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** One row per subscribed set, in subscription list order, with its state under the total limit. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val flow: StateFlow<List<SubscribedMuteSet>> =
        resolved
            .transformLatest { subscriptions ->
                if (subscriptions.isEmpty()) {
                    emit(emptyList())
                } else {
                    emitAll(
                        combine(
                            subscriptions.flatMap {
                                val flows = it.note.flow()
                                // Whether any relay delivered it: the restored version turns Loaded
                                // once one does. Not every relay: each would re-run the rows.
                                val delivered =
                                    flows.relays.stateFlow
                                        .map { state -> state.note.relays.isNotEmpty() }
                                        .distinctUntilChanged()
                                listOf(flows.metadata.stateFlow, delivered)
                            },
                        ) {
                            val sets = subscriptions.map { it.entry to (it.note.event as? MuteSetEvent) }
                            sets.forEach { (_, set) -> set?.let(savedCopy::keepSet) }
                            toRows(sets, remembered = subscriptions.filter { savedCopy.isRemembered(it.note) }.mapNotNullTo(HashSet()) { it.note.event?.id })
                        },
                    )
                }
            }.flowOn(Dispatchers.IO)
            .stateIn(scope, SharingStarted.Eagerly, emptyList())

    init {
        scope.launch(Dispatchers.IO) { savedCopy.restoreSets() }
    }

    private fun resolveAgainIfMoved(notes: Set<Note>) {
        // A curator's deletion of a saved set drops the copy, or the set would come back at the
        // next start: the cache does not keep deletions across restarts.
        if (notes.anyNotNullEvent { it is DeletionRequestEvent && savedCopy.hasSetBy(it.pubKey) }) savedCopy.dropDeleted()

        if (!notes.anyNotNullEvent { it is MuteSetEvent || it is DeletionRequestEvent }) return
        if (resolved.value.any { cache.getAddressableNoteIfExists(it.entry.address) !== it.note }) {
            resolutions.update { it + 1 }
        }
    }

    fun newNotes(newNotes: Set<Note>) = resolveAgainIfMoved(newNotes)

    fun deletedNotes(deletedNotes: Set<Note>) = resolveAgainIfMoved(deletedNotes)

    companion object {
        /**
         * The rows for [sets], each subscription entry with the version of its set the cache has
         * (null when none). Walking in order, a set that would take the applied words past
         * [MuteSetWordRules.MAX_SUBSCRIBED_WORDS_TOTAL] is over the limit, and so is every set
         * after it, however small. A set with no version counts as zero and does not stop the walk.
         * A set whose version is in [remembered] (event ids) and within the limit is
         * [SubscribedMuteSet.State.Remembered].
         */
        fun toRows(
            sets: List<Pair<AddressBookmark, MuteSetEvent?>>,
            remembered: Set<HexKey> = emptySet(),
        ): List<SubscribedMuteSet> {
            var total = 0
            var limitReached = false
            return sets.map { (entry, event) ->
                if (event == null) {
                    SubscribedMuteSet(
                        address = entry.address,
                        relayHint = entry.relayHint,
                        title = null,
                        description = null,
                        words = emptyList(),
                        rawWordCount = 0,
                        createdAt = null,
                        state = SubscribedMuteSet.State.Unavailable,
                    )
                } else {
                    val rawWords = event.words()
                    val words = MuteSetWordRules.wordsThatApply(rawWords)
                    limitReached = limitReached || total + words.size > MuteSetWordRules.MAX_SUBSCRIBED_WORDS_TOTAL
                    if (!limitReached) total += words.size
                    SubscribedMuteSet(
                        address = entry.address,
                        relayHint = entry.relayHint,
                        title = event.title(),
                        description = event.description(),
                        words = words,
                        rawWordCount = rawWords.size,
                        createdAt = event.createdAt,
                        state =
                            when {
                                limitReached -> SubscribedMuteSet.State.OverLimit
                                event.id in remembered -> SubscribedMuteSet.State.Remembered
                                else -> SubscribedMuteSet.State.Loaded
                            },
                    )
                }
            }
        }
    }
}
