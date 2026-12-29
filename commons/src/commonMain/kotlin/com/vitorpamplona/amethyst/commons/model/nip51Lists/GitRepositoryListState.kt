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
package com.vitorpamplona.amethyst.commons.model.nip51Lists

import androidx.compose.runtime.Stable
import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.NoteState
import com.vitorpamplona.amethyst.commons.model.cache.ICacheProvider
import com.vitorpamplona.amethyst.commons.nip34Git.follow.GitRepositoryFollows
import com.vitorpamplona.amethyst.commons.nip34Git.repository.repositoryRelays
import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.amethyst.commons.util.throttleLatest
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.AddressBookmark
import com.vitorpamplona.quartz.nip51Lists.gitRepositoryList.GitRepositoryListEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn

/**
 * Account state for the user's bookmarked (starred) git repositories — NIP-51
 * kind 10018. Public repositories are followed in public tags; private ones
 * (GRASP-08) in the encrypted section, so their coordinates never show.
 */
@Stable
class GitRepositoryListState(
    val signer: NostrSigner,
    val cache: ICacheProvider,
    val scope: CoroutineScope,
) {
    // Long-term reference so the GC keeps the note alive.
    val repositoryList = cache.getOrCreateAddressableNote(getListAddress())

    fun getListAddress() = GitRepositoryListEvent.createAddress(signer.pubKey)

    fun getListFlow(): StateFlow<NoteState> = repositoryList.flow().metadata.stateFlow

    fun getList(): GitRepositoryListEvent? = repositoryList.event as? GitRepositoryListEvent

    private fun publicAddresses(note: Note): Set<Address> = (note.event as? GitRepositoryListEvent)?.publicRepositories()?.map { it.address }?.toSet() ?: emptySet()

    @OptIn(FlowPreview::class)
    val publicRepositoryAddressSet: StateFlow<Set<Address>> =
        getListFlow()
            .map { publicAddresses(it.note) }
            .onStart { emit(publicAddresses(repositoryList)) }
            .throttleLatest(100)
            .flowOn(Dispatchers.IO)
            .stateIn(scope, SharingStarted.Eagerly, emptySet())

    /** The private section's repositories (decrypted with the user's own key) and the relays each was saved with. */
    @OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
    private val privateRepositoryHints: StateFlow<Map<Address, Set<NormalizedRelayUrl>>> =
        getListFlow()
            .throttleLatest(100)
            .mapLatest { state -> privateHints(state.note) }
            .flowOn(Dispatchers.IO)
            .stateIn(scope, SharingStarted.Eagerly, emptyMap())

    /**
     * Where private repositories are followed. Read off [privateRepositoryHints], so whoever sees an
     * address here already finds its [privatelyFollowedRelays].
     */
    val privateRepositoryAddressSet: StateFlow<Set<Address>> =
        privateRepositoryHints
            .map { it.keys }
            .stateIn(scope, SharingStarted.Eagerly, emptySet())

    private suspend fun privateHints(note: Note): Map<Address, Set<NormalizedRelayUrl>> =
        (note.event as? GitRepositoryListEvent)?.let { list ->
            runCatching { list.privateRepositories(signer) }.getOrNull()?.groupBy({ it.address }, { it.relayHint })?.mapValues { (_, hints) -> hints.filterNotNull().toSet() }
        } ?: emptyMap()

    /**
     * The only relays that may be asked about [address] when it is followed privately: the one it was
     * saved with and those its announcement names, once loaded. Null when it is followed publicly or
     * not at all.
     */
    fun privatelyFollowedRelays(address: Address): Set<NormalizedRelayUrl>? {
        if (address.kind != GitRepositoryEvent.KIND) return null
        val hints = privateRepositoryHints.value[address] ?: return null
        if (address in publicRepositoryAddressSet.value) return null
        return hints + (cache.getOrCreateAddressableNote(address).event as? GitRepositoryEvent)?.repositoryRelays().orEmpty()
    }

    /** Every followed repository, public and private: what the star and the dashboard show. */
    val repositoryAddressSet: StateFlow<Set<Address>> =
        combine(publicRepositoryAddressSet, privateRepositoryAddressSet) { public, private -> public + private }
            .stateIn(scope, SharingStarted.Eagerly, emptySet())

    fun isBookmarked(address: Address): Boolean = repositoryAddressSet.value.contains(address)

    /**
     * Adds [note]'s address to the list, creating it if needed: to the encrypted section for a
     * private repository (GRASP-08), whose coordinate must not appear in public tags, else publicly.
     */
    suspend fun addRepository(note: AddressableNote): GitRepositoryListEvent {
        // A private repository is only ever read from the relay saved with it: one of its own.
        val privateRelays = note.privateGitRelays()
        val hint = if (privateRelays != null) privateRelays.firstOrNull() else note.relayHintUrl()
        return GitRepositoryFollows.follow(getList(), AddressBookmark(note.address, hint), privateRelays != null, signer)
    }

    /** Removes [note]'s address from the list: from the private section too when it is followed there. */
    suspend fun removeRepository(note: AddressableNote): GitRepositoryListEvent? {
        val list = getList() ?: return null
        val bookmark = AddressBookmark(note.address, note.relayHintUrl())
        // Not known as followed at all: it may be in the private section the signer didn't let us read.
        val followedPrivately =
            note.address in privateRepositoryAddressSet.value ||
                (list.publicRepositories().none { it.address == note.address } && list.privateTagsForEdit(signer).any { AddressBookmark.parse(it)?.address == note.address })
        return GitRepositoryFollows.unfollow(list, bookmark, followedPrivately, signer)
    }
}
