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
package com.vitorpamplona.amethyst.commons.model.nip34Git

import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.NoteState
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.nip34Git.DEFAULT_GRASP_RELAYS
import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip34Git.grasp.UserGraspListEvent
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * The account's GRASP servers (NIP-34 kind 10317), as the relays the app asks for repository
 * announcements. Works like the search relay list: ngit's defaults ([DEFAULT_GRASP_RELAYS]) stand
 * in only while the user has no kind 10317 at all. Once one exists it is the whole answer, so a
 * server the user takes out of it is no longer asked, and an empty list means "none".
 *
 * The list's relays are the user's own choice, so [flowNoDefaults] joins the trusted relays (Tor
 * routing, NIP-42 AUTH); the defaults join only the assumed relays, which Tor routing alone reads.
 */
class GraspRelayListState(
    val signer: NostrSigner,
    val cache: LocalCache,
    val scope: CoroutineScope,
    val settings: AccountSettings,
) {
    // Creates a long-term reference for this note so that the GC doesn't collect the note itself
    val graspListNote = cache.getOrCreateAddressableNote(getGraspListAddress())

    fun getGraspListAddress() = UserGraspListEvent.createAddress(signer.pubKey)

    fun getGraspListFlow(): StateFlow<NoteState> = graspListNote.flow().metadata.stateFlow

    fun getGraspList(): UserGraspListEvent? = graspListNote.event as? UserGraspListEvent

    /** The newest list: the cached event, or the copy saved on disk before the relays answer. */
    fun graspListEvent(note: Note): UserGraspListEvent? = note.event as? UserGraspListEvent ?: settings.backupGraspList

    /** The user's servers in preference order, or [DEFAULT_GRASP_RELAYS] when there is no list. */
    fun relaysOrDefaults(note: Note): Set<NormalizedRelayUrl> = graspListEvent(note)?.graspsNorm()?.toSet() ?: DEFAULT_GRASP_RELAYS

    fun relaysNoDefaults(note: Note): Set<NormalizedRelayUrl> = graspListEvent(note)?.graspsNorm()?.toSet() ?: emptySet()

    /** See `Nip65RelayListState.assumedDefaults`. Empty as soon as any kind 10317 exists. */
    fun assumedDefaults(note: Note): Set<NormalizedRelayUrl> = if (graspListEvent(note) == null) DEFAULT_GRASP_RELAYS else emptySet()

    /** The relays to ask for repository announcements. */
    val flow: StateFlow<Set<NormalizedRelayUrl>> =
        getGraspListFlow()
            .map { relaysOrDefaults(it.note) }
            .onStart { emit(relaysOrDefaults(graspListNote)) }
            .flowOn(Dispatchers.IO)
            .stateIn(scope, SharingStarted.Eagerly, relaysOrDefaults(graspListNote))

    /** What the user's own list holds; empty when there is none. */
    val flowNoDefaults: StateFlow<Set<NormalizedRelayUrl>> =
        getGraspListFlow()
            .map { relaysNoDefaults(it.note) }
            .onStart { emit(relaysNoDefaults(graspListNote)) }
            .flowOn(Dispatchers.IO)
            .stateIn(scope, SharingStarted.Eagerly, relaysNoDefaults(graspListNote))

    val assumedDefaultsFlow: StateFlow<Set<NormalizedRelayUrl>> =
        getGraspListFlow()
            .map { assumedDefaults(it.note) }
            .onStart { emit(assumedDefaults(graspListNote)) }
            .flowOn(Dispatchers.IO)
            .stateIn(scope, SharingStarted.Eagerly, assumedDefaults(graspListNote))

    /** True once the user has a kind 10317, even an empty one: the Git screen stops asking for it. */
    val hasListFlow: StateFlow<Boolean> =
        getGraspListFlow()
            .map { graspListEvent(it.note) != null }
            .onStart { emit(graspListEvent(graspListNote) != null) }
            .flowOn(Dispatchers.IO)
            .stateIn(scope, SharingStarted.Eagerly, graspListEvent(graspListNote) != null)

    /** Signs a new kind 10317 holding [relays] in this order. */
    suspend fun saveRelayList(relays: List<NormalizedRelayUrl>): UserGraspListEvent = signer.sign(UserGraspListEvent.buildNorm(relays))

    init {
        settings.backupGraspList?.let {
            Log.d("AccountRegisterObservers") { "Loading saved GRASP list ${it.toJson()}" }
            @OptIn(DelicateCoroutinesApi::class)
            scope.launch(Dispatchers.IO) { LocalCache.justConsumeMyOwnEvent(it) }
        }

        scope.launch(Dispatchers.IO) {
            getGraspListFlow().collect {
                (it.note.event as? UserGraspListEvent)?.let { event -> settings.updateGraspList(event) }
            }
        }
    }
}
