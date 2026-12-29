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

import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.nip51Lists.bookmarkSets.BookmarkSet
import com.vitorpamplona.amethyst.commons.model.nip51Lists.followSets.PeopleList
import com.vitorpamplona.amethyst.commons.model.nip51Lists.interestSets.InterestSet
import com.vitorpamplona.amethyst.commons.model.nip51Lists.subscribedMuteSetsList.RefusingSigner
import com.vitorpamplona.amethyst.commons.muteSets.MuteSetScreenHarness
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.AddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.AddressBookmark
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.EventBookmark
import com.vitorpamplona.quartz.nip51Lists.bookmarkSet.BookmarkSetEvent
import com.vitorpamplona.quartz.nip51Lists.followSet.FollowSetEvent
import com.vitorpamplona.quartz.nip51Lists.gitRepositoryList.GitRepositoryListEvent
import com.vitorpamplona.quartz.nip51Lists.interestSet.InterestSetEvent
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.UserTag
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull

/**
 * The screens hold what they could decrypt of a set, so its private entries are missing after a
 * signer timed out or refused. Renaming or cloning from there would drop them.
 */
class PrivateSetEditTest {
    private val harness = MuteSetScreenHarness()
    private val signer = RefusingSigner(NostrSignerInternal(harness.keyPair))
    private val account = harness.account(signer)
    private val then = TimeUtils.now() - 100
    private val friend = "a".repeat(64)
    private val noteId = "b".repeat(64)

    @AfterTest
    fun tearDown() = harness.close()

    private fun seed(event: Event) {
        harness.pin((event as AddressableEvent).address())
        LocalCache.justConsumeMyOwnEvent(event)
    }

    private inline fun <reified T : Event> lastPublished(kind: Int) = harness.published(kind).last() as T

    @Test
    fun renamingAnInterestSetKeepsTheHashtagsTheAppCouldNotRead() =
        runBlocking {
            seed(InterestSetEvent.create("Old", listOf("nostr"), listOf("secret"), "set", signer, then))
            signer.refuseDecrypt = true

            account.interestSets.renameInterestSet("New", InterestSet("set", "Old", setOf("nostr")), account)

            signer.refuseDecrypt = false
            val renamed = lastPublished<InterestSetEvent>(InterestSetEvent.KIND)
            assertEquals("set", renamed.dTag())
            assertEquals("New", renamed.title())
            assertEquals(listOf("nostr"), renamed.publicHashtags())
            assertEquals(listOf("secret"), renamed.privateHashtags(signer))
        }

    @Test
    fun aCloneHoldsThePrivateEntriesOrIsNotMade() =
        runBlocking {
            seed(InterestSetEvent.create("Tags", listOf("nostr"), listOf("secret"), "tags", signer, then))
            seed(BookmarkSetEvent.create("Marks", publicBookmarks = emptyList(), privateBookmarks = listOf(EventBookmark(noteId)), dTag = "marks", signer = signer, createdAt = then))
            seed(FollowSetEvent.createListWithDescription("people", "People", privateMembers = listOf(UserTag(friend, null)), signer = signer, createdAt = then))

            val clones: List<suspend () -> Unit> =
                listOf(
                    { account.interestSets.cloneInterestSet(InterestSet("tags", "Tags", setOf("nostr")), "Copy", account) },
                    { account.bookmarkSets.cloneBookmarkList(BookmarkSet("marks", "Marks", null, null), "Copy", null, account) },
                    { account.followSets.cloneFollowSet(PeopleList("people", "People", null, null), "Copy", null, account) },
                )

            signer.refuseDecrypt = true
            clones.forEach { clone -> assertFailsWith<SignerExceptions.ManuallyUnauthorizedException> { clone() } }

            signer.refuseDecrypt = false
            clones.forEach { it() }
            assertEquals(listOf("secret"), lastPublished<InterestSetEvent>(InterestSetEvent.KIND).privateHashtags(signer))
            assertEquals(listOf(noteId), lastPublished<BookmarkSetEvent>(BookmarkSetEvent.KIND).privateBookmarks(signer)?.map { (it as EventBookmark).eventId })
            assertEquals(listOf(friend), lastPublished<FollowSetEvent>(FollowSetEvent.KIND).privateMembers(signer)?.map { (it as UserTag).pubKey })
        }

    @Test
    fun unfollowingAPrivateRepositoryTheAppCouldNotReadRemovesIt() =
        runBlocking {
            signer.refuseDecrypt = true
            val secret = Address(GitRepositoryEvent.KIND, friend, "secret")
            val other = Address(GitRepositoryEvent.KIND, friend, "other")
            seed(GitRepositoryListEvent.create(privateRepositories = listOf(AddressBookmark(secret), AddressBookmark(other)), signer = signer, createdAt = then))
            harness.pin(secret)
            val note = LocalCache.getOrCreateAddressableNote(secret)
            assertFailsWith<SignerExceptions.ManuallyUnauthorizedException> { account.gitRepositoryListState.removeRepository(note) }

            signer.refuseDecrypt = false
            val left = assertNotNull(account.gitRepositoryListState.removeRepository(note))
            assertEquals(listOf(other), left.privateRepositories(signer)?.map { it.address })
        }
}
