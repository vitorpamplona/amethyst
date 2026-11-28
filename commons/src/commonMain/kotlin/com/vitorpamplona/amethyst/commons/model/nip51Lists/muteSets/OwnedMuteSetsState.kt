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
import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.amethyst.commons.model.cache.filter
import com.vitorpamplona.amethyst.commons.model.eventIdSet
import com.vitorpamplona.amethyst.commons.model.updateFlow
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip51Lists.muteSet.MuteSetEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The mute sets ([MuteSetEvent.KIND]) this account publishes, and the edits it can make to them.
 *
 * Owning a set hides nothing: the words apply only to the sets the account subscribes to.
 *
 * Each edit builds the new version, signs it and returns it; sending is the caller's job
 * (`Account.createMuteSet` and its siblings). The word rules ([MuteSetWordRules]) apply to the
 * words this client adds, never to words a set already holds.
 *
 * The [savedCopy] is restored into the cache as the state is built, so the sets are listed, and can
 * be edited, before any relay answers. Each version the cache gets is offered to it, and a seen
 * deletion drops the saved set.
 */
class OwnedMuteSetsState(
    private val signer: NostrSigner,
    private val cache: EventCache,
    scope: CoroutineScope,
    private val savedCopy: OwnedMuteSetsSavedCopy,
) {
    init {
        // Right away, not launched, and before the flows below first read the cache: an edit made
        // just after start must find the sets.
        savedCopy.restore()
    }

    private fun existingMuteSetNotes() = cache.addressables.filter(MuteSetEvent.KIND, signer.pubKey)

    private val muteSetVersions = MutableStateFlow(0)

    private val muteSetNotes: StateFlow<List<AddressableNote>> =
        muteSetVersions
            .map { existingMuteSetNotes() }
            .flowOn(Dispatchers.IO)
            .stateIn(scope, SharingStarted.Eagerly, emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    private val latestMuteSets: StateFlow<List<MuteSetEvent>> =
        muteSetNotes
            .transformLatest { emitAll(it.updateFlow<MuteSetEvent>()) }
            .flowOn(Dispatchers.IO)
            .stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** The account's own sets, by title (case-insensitive), untitled ones last, then by identifier so the order holds still. */
    val flow: StateFlow<List<OwnedMuteSet>> =
        latestMuteSets
            .map { it.toOwnedMuteSets() }
            .flowOn(Dispatchers.IO)
            .stateIn(scope, SharingStarted.Eagerly, emptyList())

    init {
        scope.launch(Dispatchers.IO) { latestMuteSets.collect(savedCopy::keep) }
    }

    /** The latest version of the account's set [identifier] in the cache, or null. */
    private fun getMuteSetEvent(identifier: String): MuteSetEvent? = cache.getAddressableNoteIfExists(MuteSetEvent.createAddress(signer.pubKey, identifier))?.event as? MuteSetEvent

    // The ids are read when a deletion arrives, not kept in a flow: muteSetNotes holds the same
    // note instances across versions, so a flow of their ids would keep the first version's.
    private fun DeletionRequestEvent.hasAnyDeletedMuteSets() = deleteAddressesWithKind(MuteSetEvent.KIND) || deletesAnyEventIn(muteSetNotes.value.eventIdSet())

    private fun refreshIfAnyOwnSetIn(notes: Set<Note>) {
        var changed = false
        var deleted = false
        notes.forEach { note ->
            val event = note.event
            if (event == null || event.pubKey != signer.pubKey) return@forEach
            if (event is MuteSetEvent) changed = true
            if (event is DeletionRequestEvent && event.hasAnyDeletedMuteSets()) deleted = true
        }
        // A deletion made here or on another device drops the saved set, or it would come back at
        // the next start: the cache does not keep deletions across restarts.
        if (deleted) savedCopy.dropDeleted()
        if (changed || deleted) muteSetVersions.update { it + 1 }
    }

    fun newNotes(newNotes: Set<Note>) = refreshIfAnyOwnSetIn(newNotes)

    fun deletedNotes(deletedNotes: Set<Note>) = refreshIfAnyOwnSetIn(deletedNotes)

    /**
     * A new set with [initialWords] run through [MuteSetWordRules.sanitize]. The caller sends the
     * result and reads the new set's address from it.
     */
    suspend fun create(
        title: String,
        description: String?,
        initialWords: List<String> = emptyList(),
    ): MuteSetEditResult<MuteSetEvent> {
        val cleanTitle = cleanTitle(title) ?: return MuteSetEditResult.BlankTitle
        return sign(MuteSetEvent.build(cleanTitle, description?.trim(), MuteSetWordRules.sanitize(initialWords)))
    }

    /**
     * A new version of [identifier] with this title and description. A null or blank description
     * removes it; asking for the title and description it already has signs nothing.
     */
    suspend fun rename(
        identifier: String,
        title: String,
        description: String?,
    ): MuteSetEditResult<MuteSetEvent> {
        val cleanTitle = cleanTitle(title) ?: return MuteSetEditResult.BlankTitle
        val cleanDescription = description?.trim()?.ifEmpty { null }
        val current = getMuteSetEvent(identifier) ?: return MuteSetEditResult.NotFound
        if (current.title() == cleanTitle && current.description() == cleanDescription) return MuteSetEditResult.Unchanged
        return sign(MuteSetEvent.updateMetadata(current, cleanTitle, cleanDescription, TimeUtils.nextCreatedAt(current.createdAt)))
    }

    /** A new version of [identifier] with [word] appended, if [MuteSetWordRules.check] accepts it. A refusal signs nothing. */
    suspend fun addWord(
        identifier: String,
        word: String,
    ): MuteSetEditResult<MuteSetEvent> {
        val current = getMuteSetEvent(identifier) ?: return MuteSetEditResult.NotFound
        return when (val check = MuteSetWordRules.check(current.words(), word)) {
            is MuteSetWordCheck.Accepted -> sign(MuteSetEvent.addWord(current, check.word, TimeUtils.nextCreatedAt(current.createdAt)))
            is MuteSetWordCheck.Refused -> MuteSetEditResult.WordRefused(check)
        }
    }

    /**
     * A new version of [identifier] without [word], matched exactly as the set holds it, so a word
     * another client wrote with capitals can be removed too.
     */
    suspend fun removeWord(
        identifier: String,
        word: String,
    ): MuteSetEditResult<MuteSetEvent> {
        val current = getMuteSetEvent(identifier) ?: return MuteSetEditResult.NotFound
        if (word !in current.words()) return MuteSetEditResult.Unchanged
        return sign(MuteSetEvent.removeWord(current, word, TimeUtils.nextCreatedAt(current.createdAt)))
    }

    /** A NIP-09 deletion of [identifier]: its address (`a`) and its latest version (`e`). */
    suspend fun delete(identifier: String): MuteSetEditResult<DeletionRequestEvent> {
        val current = getMuteSetEvent(identifier) ?: return MuteSetEditResult.NotFound
        return sign(DeletionRequestEvent.build(listOf(current)))
    }

    private fun cleanTitle(title: String) = title.trim().ifEmpty { null }

    private suspend fun <T : Event> sign(template: EventTemplate<T>) = MuteSetEditResult.Signed(signer.sign(template))

    private fun List<MuteSetEvent>.toOwnedMuteSets() =
        map {
            OwnedMuteSet(
                address = it.address(),
                title = it.title(),
                description = it.description(),
                words = it.words(),
                createdAt = it.createdAt,
            )
        }.sortedWith(compareBy(nullsLast(String.CASE_INSENSITIVE_ORDER)) { it: OwnedMuteSet -> it.title }.thenBy { it.identifier })
}

/** What an edit of an owned mute set produced. */
sealed interface MuteSetEditResult<out T : Event> {
    /** The signed event, ready to send. */
    data class Signed<T : Event>(
        val event: T,
    ) : MuteSetEditResult<T>

    /** The account has no set with that identifier in the cache. */
    data object NotFound : MuteSetEditResult<Nothing>

    /** The title is empty once trimmed. */
    data object BlankTitle : MuteSetEditResult<Nothing>

    /** The word rules refused the word; nothing was signed. */
    data class WordRefused(
        val reason: MuteSetWordCheck.Refused,
    ) : MuteSetEditResult<Nothing>

    /** The edit would not change the set (removing a word it does not hold, renaming to what it is); nothing was signed. */
    data object Unchanged : MuteSetEditResult<Nothing>
}
