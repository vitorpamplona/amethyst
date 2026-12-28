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
package com.vitorpamplona.amethyst.commons.lists.actions

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.BookmarkListEvent
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.OldBookmarkListEvent
import com.vitorpamplona.quartz.nip51Lists.followSet.FollowSetEvent
import com.vitorpamplona.quartz.nip51Lists.muteList.MuteListEvent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ListDraftTest {
    private val signer = NostrSignerInternal(KeyPair())
    private val alice = "a".repeat(64)
    private val bob = "b".repeat(64)

    private fun p(
        key: String,
        vararg rest: String,
    ) = arrayOf("p", key, *rest)

    private suspend fun set(
        public: List<Array<String>>,
        private: List<Array<String>> = emptyList(),
    ): FollowSetEvent = ListDraft.newSet("friends", public, private).sign(FollowSetEvent.KIND, signer)!!

    private suspend fun privateOf(event: Event) = ListDraft.of(event, signer).privateTags.map { it.toList() }

    @Test
    fun anEntryKeptPrivateDoesNotBecomePublicUnlessMoved() =
        runTest {
            val list = set(emptyList(), listOf(p(alice, "wss://a.example/")))
            val added = ListDraft.of(list, signer)
            assertFalse(added.add(p(alice), ListSide.PUBLIC))
            assertNull(added.sign<FollowSetEvent>(FollowSetEvent.KIND, signer))

            val moved = ListDraft.of(list, signer)
            assertTrue(moved.add(p(alice), ListSide.PUBLIC, move = true))
            val next = moved.sign<FollowSetEvent>(FollowSetEvent.KIND, signer)!!
            // It keeps the hint it had, and the private half is empty, not an encrypted empty list.
            assertEquals(listOf("p", alice, "wss://a.example/"), next.tags.single { it[0] == "p" }.toList())
            assertEquals("", next.content)
            assertTrue(next.createdAt > list.createdAt)
        }

    @Test
    fun aPublicEditKeepsTheCiphertextAndUnknownTags() =
        runTest {
            val list = set(listOf(p(alice), arrayOf("x-other", "1")), listOf(p(bob)))
            val draft = ListDraft.of(list, signer)
            assertTrue(draft.remove(p(alice)))
            val next = draft.sign<FollowSetEvent>(FollowSetEvent.KIND, signer)!!
            assertEquals(list.content, next.content)
            assertEquals(listOf("d", "x-other"), next.tags.map { it[0] })
        }

    @Test
    fun removeCoversBothHalvesOrOnlyTheOneNamed() =
        runTest {
            val draft = ListDraft.of(set(listOf(p(alice)), listOf(p(bob))), signer)
            assertFalse(draft.remove(p(bob), ListSide.PUBLIC))
            assertTrue(draft.remove(p(bob)))
            assertEquals(ListSide.PUBLIC, draft.sideOf(p(alice)))
            assertNull(draft.sideOf(p(bob)))
        }

    @Test
    fun headersAreReplacedKeptOrCleared() =
        runTest {
            val draft = ListDraft.newSet("d")
            draft.setHeaders("One", "Text", "https://i.example/a.png")
            val first = draft.sign<FollowSetEvent>(FollowSetEvent.KIND, signer)!!
            val edit = ListDraft.of(first, signer)
            edit.setHeaders("Two", null, "")
            val next = edit.sign<FollowSetEvent>(FollowSetEvent.KIND, signer)!!
            assertEquals(listOf(listOf("d", "d"), listOf("title", "Two"), listOf("description", "Text")), next.tags.map { it.toList() })

            val same = ListDraft.of(next, signer)
            same.setHeaders("Two", "Text", null)
            assertFalse(same.changed)
        }

    @Test
    fun aNewVersionIsDatedAfterItsDeletion() =
        runTest {
            val far = 4_000_000_000L
            val draft = ListDraft.newSet("friends")
            assertTrue(draft.sign<FollowSetEvent>(FollowSetEvent.KIND, signer, notBefore = far)!!.createdAt > far)
        }

    @Test
    fun aListThatCannotBeReadIsNotEdited() =
        runTest {
            val other = NostrSignerInternal(KeyPair())
            val list = set(emptyList(), listOf(p(alice)))
            assertFailsWith<SignerExceptions> { ListDraft.of(list, other) }
        }

    @Test
    fun muteWritesPrivatelyAndUnmuteFindsItInAnyCase() =
        runTest {
            val word = MuteListActions.word(" Airdrop ")!!
            val first = MuteListActions.mute(null, listOf(MuteListActions.user(alice), word), signer)
            val list = assertNotNull(first.event)
            assertTrue(list.tags.none { it[0] == "p" || it[0] == "word" })
            assertEquals(2, privateOf(list).size)

            assertNull(MuteListActions.mute(list, listOf(MuteListActions.user(alice)), signer).event)

            val undone = MuteListActions.unmute(list, listOf(MuteListActions.word("airdrop")!!, MuteListActions.user(bob)), signer)
            assertEquals(1, undone.changed.size)
            assertEquals(listOf(listOf("p", alice)), privateOf(undone.event!!).map { it.take(2) })
        }

    @Test
    fun unmuteWithoutAListChangesNothing() =
        runTest {
            assertNull(MuteListActions.unmute(null, listOf(MuteListActions.user(alice)), signer).event)
            assertNull(MuteListActions.unblock(null, listOf(MuteListActions.user(alice)), signer).event)
        }

    @Test
    fun hashtagsLoseTheirSignAndBlanksAreRefused() {
        assertEquals(listOf("t", "bitcoin"), MuteListActions.hashtag(" #Bitcoin")!!.toList())
        assertNull(MuteListActions.hashtag("#"))
        assertNull(MuteListActions.word("  "))
    }

    @Test
    fun migrationKeepsTheNewListAndEachBookmarksHalf() =
        runTest {
            val old = ListDraft.newSet(OldBookmarkListEvent.createBookmarkAddress(signer.pubKey).dTag, listOf(arrayOf("e", alice)), listOf(arrayOf("e", bob)))
            val oldList = old.sign<OldBookmarkListEvent>(OldBookmarkListEvent.KIND, signer)!!
            val current = ListDraft.of(null, signer)
            current.add(arrayOf("e", alice), ListSide.PRIVATE)
            current.setHeader("title", "Mine")
            val currentList: BookmarkListEvent = current.sign(BookmarkListEvent.KIND, signer)!!

            val merged = assertNotNull(BookmarkMigration.merge(oldList, currentList, signer))
            // `alice` was private already: the public copy in the old list does not expose it.
            assertEquals(listOf(listOf("title", "Mine")), merged.tags.map { it.toList() })
            assertEquals(setOf(alice, bob), privateOf(merged).map { it[1] }.toSet())
            assertNull(BookmarkMigration.merge(oldList, merged, signer))
        }

    @Test
    fun anUnblockedPersonLeavesTheLegacyListOnly() =
        runTest {
            val block: FollowSetEvent = ListDraft.newSet(FollowSetEvent.BLOCK_LIST_D_TAG, privateEntries = listOf(p(alice), p(bob))).sign(FollowSetEvent.KIND, signer)!!
            val edit = MuteListActions.unblock(block, listOf(MuteListActions.user(alice)), signer)
            assertEquals(listOf(listOf("p", bob)), privateOf(edit.event!!))
            assertEquals(MuteListEvent.KIND, MuteListActions.mute(null, listOf(MuteListActions.user(alice)), signer).event!!.kind)
        }
}
