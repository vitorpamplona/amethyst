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
import com.vitorpamplona.amethyst.commons.lists.actions.ListTemplates
import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.NoteState
import com.vitorpamplona.amethyst.commons.model.cache.ICacheProvider
import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.amethyst.commons.util.throttleLatest
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.OldBookmarkListEvent
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.AddressBookmark
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.BookmarkIdTag
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.EventBookmark
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combineTransform
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@Stable
class OldBookmarkListState(
    val signer: NostrSigner,
    val cache: ICacheProvider,
    val scope: CoroutineScope,
) {
    @Stable
    class BookmarkList(
        val public: List<Note> = emptyList(),
        val private: List<Note> = emptyList(),
    )

    val bookmarkList = cache.getOrCreateAddressableNote(getBookmarkListAddress())

    fun getBookmarkListAddress() = OldBookmarkListEvent.createBookmarkAddress(signer.pubKey)

    fun getBookmarkListFlow(): StateFlow<NoteState> = bookmarkList.flow().metadata.stateFlow

    fun getBookmarkList(): OldBookmarkListEvent? = liveList(bookmarkList)

    /**
     * [note]'s list, unless a NIP-09 deletion took it: the cache drops a deleted address from its
     * index but leaves the event on the note this state holds.
     */
    private fun liveList(note: Note): OldBookmarkListEvent? = (note.event as? OldBookmarkListEvent)?.takeUnless { cache.hasBeenDeleted(it) }

    fun publicBookmarks(note: Note): List<BookmarkIdTag> = liveList(note)?.publicBookmarks() ?: emptyList()

    suspend fun privateBookmarks(note: Note): List<BookmarkIdTag> = liveList(note)?.privateBookmarks(signer) ?: emptyList()

    init {
        // A deletion, from here or another device, changes what [liveList] returns without
        // changing the note, so nothing else would tell the flows below to read it again.
        scope.launch {
            cache.getEventStream().deletedEventBundles.collect { deleted ->
                if (bookmarkList in deleted) bookmarkList.flow().metadata.invalidateData()
            }
        }
    }

    @OptIn(FlowPreview::class)
    val publicBookmarks: StateFlow<List<BookmarkIdTag>> =
        getBookmarkListFlow()
            .map { noteState ->
                publicBookmarks(noteState.note)
            }.onStart {
                emit(publicBookmarks(bookmarkList))
            }.throttleLatest(100)
            .flowOn(Dispatchers.IO)
            .stateIn(
                scope,
                SharingStarted.Eagerly,
                emptyList(),
            )

    @OptIn(FlowPreview::class)
    val privateBookmarks: StateFlow<List<BookmarkIdTag>> =
        getBookmarkListFlow()
            .map { noteState ->
                privateBookmarks(noteState.note)
            }.onStart {
                emit(privateBookmarks(bookmarkList))
            }.throttleLatest(100)
            .flowOn(Dispatchers.IO)
            .stateIn(
                scope,
                SharingStarted.Eagerly,
                emptyList(),
            )

    val publicBookmarkEventIdSet =
        publicBookmarks
            .map { bookmark ->
                bookmark
                    .mapNotNull {
                        if (it is EventBookmark) it.eventId else null
                    }.toSet()
            }.flowOn(Dispatchers.IO)
            .stateIn(
                scope,
                SharingStarted.Eagerly,
                emptyList(),
            )

    val publicBookmarkAddressIdSet =
        publicBookmarks
            .map { bookmark ->
                bookmark
                    .mapNotNull {
                        if (it is AddressBookmark) it.address else null
                    }.toSet()
            }.flowOn(Dispatchers.IO)
            .stateIn(
                scope,
                SharingStarted.Eagerly,
                emptyList(),
            )

    val privateBookmarkEventIdSet =
        privateBookmarks
            .map { bookmark ->
                bookmark
                    .mapNotNull {
                        if (it is EventBookmark) it.eventId else null
                    }.toSet()
            }.flowOn(Dispatchers.IO)
            .stateIn(
                scope,
                SharingStarted.Eagerly,
                emptyList(),
            )

    val privateBookmarkAddressIdSet =
        privateBookmarks
            .map { bookmark ->
                bookmark
                    .mapNotNull {
                        if (it is AddressBookmark) it.address else null
                    }.toSet()
            }.flowOn(Dispatchers.IO)
            .stateIn(
                scope,
                SharingStarted.Eagerly,
                emptyList(),
            )

    fun bookmarkList(
        privateBookmarks: List<BookmarkIdTag>,
        publicBookmarks: List<BookmarkIdTag>,
    ): BookmarkList =
        BookmarkList(
            public =
                publicBookmarks
                    .mapNotNull {
                        when (it) {
                            is EventBookmark -> cache.checkGetOrCreateNote(it.eventId)
                            is AddressBookmark -> cache.getOrCreateAddressableNote(it.address)
                        }
                    }.reversed(),
            private =
                privateBookmarks
                    .mapNotNull {
                        when (it) {
                            is EventBookmark -> cache.checkGetOrCreateNote(it.eventId)
                            is AddressBookmark -> cache.getOrCreateAddressableNote(it.address)
                        }
                    }.reversed(),
        )

    @OptIn(FlowPreview::class)
    val bookmarks: StateFlow<BookmarkList> =
        combineTransform(privateBookmarks, publicBookmarks) { private, public ->
            emit(bookmarkList(private, public))
        }.onStart {
            emit(bookmarkList(privateBookmarks.value, publicBookmarks.value))
        }.flowOn(Dispatchers.IO)
            .stateIn(
                scope,
                SharingStarted.Eagerly,
                BookmarkList(),
            )

    fun isInPrivateBookmarks(note: Note): Boolean {
        if (!signer.isWriteable()) return false

        return if (note is AddressableNote) {
            privateBookmarkAddressIdSet.value.contains(note.address)
        } else {
            privateBookmarkEventIdSet.value.contains(note.idHex)
        }
    }

    fun isInPublicBookmarks(note: Note): Boolean =
        if (note is AddressableNote) {
            publicBookmarkAddressIdSet.value.contains(note.address)
        } else {
            publicBookmarkEventIdSet.value.contains(note.idHex)
        }

    /**
     * The old list without [note] in its private or public part, or null when there is no old
     * list. Nothing is ever added to this kind: it only shrinks until the user deletes it.
     */
    suspend fun removeBookmark(
        note: Note,
        isPrivate: Boolean,
    ): OldBookmarkListEvent? {
        val currentList = getBookmarkList() ?: return null
        val idTag = ListTemplates.bookmarkIdTag((note as? AddressableNote)?.address, note.idHex, note.relayHintUrl())
        return OldBookmarkListEvent.remove(currentList, idTag, isPrivate, signer)
    }

    suspend fun removeDeletedBookmarks(
        deletedEventIds: Set<String>,
        deletedAddresses: Set<Address>,
    ): OldBookmarkListEvent? {
        val currentList = getBookmarkList() ?: return null
        if (deletedEventIds.isEmpty() && deletedAddresses.isEmpty()) return null

        val newPublicTags = filterOutDeletedBookmarks(currentList.tags, deletedEventIds, deletedAddresses)
        val oldPrivateTags = currentList.privateTags(signer)

        return if (oldPrivateTags == null) {
            if (newPublicTags.size == currentList.tags.size) return null
            OldBookmarkListEvent.resign(
                content = currentList.content,
                tags = newPublicTags,
                signer = signer,
            )
        } else {
            val newPrivateTags = filterOutDeletedBookmarks(oldPrivateTags, deletedEventIds, deletedAddresses)
            if (newPublicTags.size == currentList.tags.size && newPrivateTags.size == oldPrivateTags.size) return null
            OldBookmarkListEvent.resign(
                tags = newPublicTags,
                privateTags = newPrivateTags,
                signer = signer,
            )
        }
    }
}
