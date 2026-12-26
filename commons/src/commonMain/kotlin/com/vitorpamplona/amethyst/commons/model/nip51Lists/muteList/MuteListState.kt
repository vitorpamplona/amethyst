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
package com.vitorpamplona.amethyst.commons.model.nip51Lists.muteList

import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.NoteState
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteList.MuteListDecryptionCache
import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip51Lists.muteList.MuteListEvent
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.EventTag
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.HashtagTag
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.MuteTag
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.UserTag
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.WordTag
import com.vitorpamplona.quartz.nip51Lists.privateTagsForEdit
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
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

class MuteListState(
    val signer: NostrSigner,
    val cache: LocalCache,
    val decryptionCache: MuteListDecryptionCache,
    val scope: CoroutineScope,
    val settings: AccountSettings,
) {
    // Creates a long-term reference for this note so that the GC doesn't collect the note it self
    val muteListNote = cache.getOrCreateAddressableNote(getMuteListAddress())

    fun getMuteListAddress() = MuteListEvent.createAddress(signer.pubKey)

    fun getMuteListFlow(): StateFlow<NoteState> = muteListNote.flow().metadata.stateFlow

    fun getMuteList(): MuteListEvent? = muteListNote.event as? MuteListEvent

    suspend fun muteListWithBackup(note: Note): List<MuteTag> {
        val event = note.event as? MuteListEvent ?: settings.backupMuteList
        return event?.let { decryptionCache.mutedUsersAndWords(it) } ?: emptyList()
    }

    val flow =
        getMuteListFlow()
            .map { muteListWithBackup(it.note) }
            .onStart { emit(muteListWithBackup(muteListNote)) }
            .flowOn(Dispatchers.IO)
            .stateIn(
                scope,
                SharingStarted.Eagerly,
                emptyList(),
            )

    suspend fun hideUser(pubkeyHex: String): MuteListEvent {
        val muteList = getMuteList()

        return if (muteList != null) {
            addPrivately(muteList, UserTag(pubkeyHex))
        } else {
            MuteListEvent.create(
                mute = UserTag(pubkeyHex),
                isPrivate = true,
                signer = signer,
            )
        }
    }

    /**
     * [hideUser] for several people in one new version of the list: one encryption and one
     * signature, so a refusal leaves none of them muted rather than some.
     */
    suspend fun hideUsers(pubkeys: List<String>): MuteListEvent? {
        if (pubkeys.isEmpty()) return null
        val mutes = pubkeys.map { UserTag(it) }
        val muteList = getMuteList() ?: return MuteListEvent.create(privateMutes = mutes, signer = signer)
        val cache = decryptionCache.cachedPrivateLists
        val privateTags = cache.privateTagsForEdit(muteList) + mutes.map { it.toTagArray() }
        return MuteListEvent
            .resign(publicTags = muteList.tags, privateTags = privateTags, signer = signer, createdAt = TimeUtils.nextCreatedAt(muteList.createdAt))
            .also { cache.put(it, privateTags) }
    }

    suspend fun showUser(pubkeyHex: String): MuteListEvent? {
        val muteList = getMuteList()

        return if (muteList != null) {
            removeEverywhere(muteList, listOf(UserTag(pubkeyHex)))
        } else {
            null
        }
    }

    suspend fun hideWord(word: String): MuteListEvent {
        val muteList = getMuteList()

        return if (muteList != null) {
            addPrivately(muteList, WordTag(word))
        } else {
            MuteListEvent.create(
                mute = WordTag(word),
                isPrivate = true,
                signer = signer,
            )
        }
    }

    suspend fun showWord(word: String): MuteListEvent? {
        val muteList = getMuteList()

        return if (muteList != null) {
            removeEverywhere(muteList, listOf(WordTag(word)))
        } else {
            null
        }
    }

    suspend fun hideHashtag(hashtag: String): MuteListEvent {
        val muteList = getMuteList()

        return if (muteList != null) {
            addPrivately(muteList, HashtagTag(hashtag))
        } else {
            MuteListEvent.create(
                mute = HashtagTag(hashtag),
                isPrivate = true,
                signer = signer,
            )
        }
    }

    suspend fun showHashtag(hashtag: String): MuteListEvent? {
        val muteList = getMuteList()

        return if (muteList != null) {
            removeEverywhere(muteList, listOf(HashtagTag(hashtag)))
        } else {
            null
        }
    }

    suspend fun hideThread(rootHex: HexKey): MuteListEvent {
        val muteList = getMuteList()
        return if (muteList != null) {
            addPrivately(muteList, EventTag(rootHex))
        } else {
            MuteListEvent.create(
                mute = EventTag(rootHex),
                isPrivate = true,
                signer = signer,
            )
        }
    }

    suspend fun showThread(rootHex: HexKey): MuteListEvent? {
        val muteList = getMuteList()
        return if (muteList != null) {
            removeEverywhere(muteList, listOf(EventTag(rootHex)))
        } else {
            null
        }
    }

    suspend fun showUsers(pubkeys: List<String>): MuteListEvent? {
        if (pubkeys.isEmpty()) return null
        val muteList = getMuteList() ?: return null
        return removeEverywhere(muteList, pubkeys.map { UserTag(it) })
    }

    suspend fun showWords(words: List<String>): MuteListEvent? {
        if (words.isEmpty()) return null
        val muteList = getMuteList() ?: return null
        return removeEverywhere(muteList, words.map { WordTag(it) })
    }

    // Built on the plaintext the screen already decrypted, and the new version's is kept: an edit
    // costs the signer an encryption and a signature, not two more decryptions.
    private suspend fun addPrivately(
        muteList: MuteListEvent,
        mute: MuteTag,
    ) = MuteListEvent.add(muteList, mute, isPrivate = true, signer = signer, cache = decryptionCache.cachedPrivateLists)

    private suspend fun removeEverywhere(
        muteList: MuteListEvent,
        mutes: List<MuteTag>,
    ) = MuteListEvent.removeAll(muteList, mutes, signer = signer, cache = decryptionCache.cachedPrivateLists)

    init {
        settings.backupMuteList?.let { event ->
            Log.d("AccountRegisterObservers") { "Loading saved mute list ${event.toJson()}" }
            @OptIn(DelicateCoroutinesApi::class)
            scope.launch(Dispatchers.IO) {
                LocalCache.justConsumeMyOwnEvent(event)
            }
        }

        scope.launch(Dispatchers.IO) {
            Log.d("AccountRegisterObservers", "Mute List Collector Start")
            getMuteListFlow().collect {
                Log.d("AccountRegisterObservers") { "Updating Mute List for ${signer.pubKey}" }
                (it.note.event as? MuteListEvent)?.let {
                    settings.updateMuteList(it)
                }
            }
        }
    }
}
