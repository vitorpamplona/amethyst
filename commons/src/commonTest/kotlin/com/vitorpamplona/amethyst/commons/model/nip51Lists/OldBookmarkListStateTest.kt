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

import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.Channel
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.cache.ICacheEventStream
import com.vitorpamplona.amethyst.commons.model.cache.ICacheProvider
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.hints.HintIndexer
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.OldBookmarkListEvent
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.AddressBookmark
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.EventBookmark
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class OldBookmarkListStateTest {
    private val signer = NostrSignerInternal(KeyPair())
    private val keptId = "a".repeat(64)
    private val removedId = "b".repeat(64)
    private val article = Address(30023, "c".repeat(64), "article")

    private class Cache : ICacheProvider {
        val addressables = mutableMapOf<Address, AddressableNote>()
        val notes = mutableMapOf<HexKey, Note>()
        val deleted = mutableSetOf<HexKey>()

        override val relayHints = HintIndexer()

        override fun getAnyChannel(note: Note): Channel? = null

        override fun getUserIfExists(pubkey: HexKey): User? = null

        override fun countUsers(predicate: (String, User) -> Boolean): Int = 0

        override fun getNoteIfExists(hexKey: HexKey): Note? = notes[hexKey]

        override fun checkGetOrCreateNote(hexKey: HexKey): Note = notes.getOrPut(hexKey) { Note(hexKey) }

        override fun getOrCreateAddressableNote(address: Address): AddressableNote = addressables.getOrPut(address) { AddressableNote(address) }

        val deletions = MutableSharedFlow<Set<Note>>(extraBufferCapacity = 8)

        override fun getEventStream(): ICacheEventStream =
            object : ICacheEventStream {
                override val newEventBundles = MutableSharedFlow<Set<Note>>()
                override val deletedEventBundles = deletions
            }

        override fun hasBeenDeleted(event: Any): Boolean = event is Event && event.id in deleted

        override fun getOrCreateUser(pubkey: HexKey): User = User(pubkey) { addr -> AddressableNote(addr) }

        override fun consumeEmbedded(event: Event) = Unit

        override fun justConsumeMyOwnEvent(event: Event): Boolean = false
    }

    private suspend fun stateWith(list: OldBookmarkListEvent): Pair<OldBookmarkListState, Cache> {
        val cache = Cache()
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val state = OldBookmarkListState(signer, cache, scope)
        state.bookmarkList.loadEvent(list, cache.getOrCreateUser(signer.pubKey), emptyList())
        scope.cancel()
        return state to cache
    }

    @Test
    fun removesAPublicPostEvenWhenTheListCarriesARelayHint() =
        runTest {
            val list =
                OldBookmarkListEvent.create(
                    publicBookmarks = listOf(EventBookmark(keptId), EventBookmark(removedId, "wss://relay.example/".normalizeRelayUrl())),
                    signer = signer,
                )
            val (state, cache) = stateWith(list)

            val updated = assertNotNull(state.removeBookmark(cache.checkGetOrCreateNote(removedId), isPrivate = false))

            assertEquals(listOf(keptId), updated.publicBookmarkedEventIds())
        }

    @Test
    fun removesAPrivateArticleAndLeavesThePublicPart() =
        runTest {
            val list =
                OldBookmarkListEvent.create(
                    publicBookmarks = listOf(EventBookmark(keptId)),
                    privateBookmarks = listOf(AddressBookmark(article), EventBookmark(removedId)),
                    signer = signer,
                )
            val (state, cache) = stateWith(list)

            val updated = assertNotNull(state.removeBookmark(cache.getOrCreateAddressableNote(article), isPrivate = true))

            assertEquals(listOf(keptId), updated.publicBookmarkedEventIds())
            val private = assertNotNull(updated.privateBookmarks(signer))
            assertEquals(listOf(removedId), private.filterIsInstance<EventBookmark>().map { it.eventId })
            assertEquals(emptyList(), private.filterIsInstance<AddressBookmark>())
        }

    @Test
    fun aDeletedListReadsAsNoList() =
        runTest {
            val list = OldBookmarkListEvent.create(publicBookmarks = listOf(EventBookmark(keptId)), signer = signer)
            val (state, cache) = stateWith(list)
            assertEquals(1, state.publicBookmarks(state.bookmarkList).size)

            cache.deleted += list.id

            assertNull(state.getBookmarkList())
            assertEquals(emptyList(), state.publicBookmarks(state.bookmarkList))
            assertNull(state.removeBookmark(cache.checkGetOrCreateNote(keptId), isPrivate = false))
        }

    @Test
    fun aDeletionFromAnywhereEmptiesTheBookmarks() =
        runTest {
            val list = OldBookmarkListEvent.create(publicBookmarks = listOf(EventBookmark(keptId)), signer = signer)
            val cache = Cache()
            val scope = CoroutineScope(Dispatchers.Unconfined)
            val state = OldBookmarkListState(signer, cache, scope)
            state.bookmarkList.loadEvent(list, cache.getOrCreateUser(signer.pubKey), emptyList())
            state.bookmarkList
                .flow()
                .metadata
                .invalidateData()
            state.publicBookmarks.first { it.size == 1 }

            // What the cache does when it consumes a kind 5 naming the list: the note keeps its event.
            cache.deleted += list.id
            cache.deletions.emit(setOf(state.bookmarkList))

            state.publicBookmarks.first { it.isEmpty() }
            scope.cancel()
        }

    @Test
    fun noListMeansNothingToRemove() =
        runTest {
            val cache = Cache()
            val scope = CoroutineScope(Dispatchers.Unconfined)
            val state = OldBookmarkListState(signer, cache, scope)
            scope.cancel()

            assertNull(state.removeBookmark(cache.checkGetOrCreateNote(removedId), isPrivate = false))
        }
}
