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
package com.vitorpamplona.amethyst.commons.nip34Git.follow

import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.AddressBookmark
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GitRepositoryFollowsTest {
    private val signer = NostrSignerInternal(KeyPair())
    private val open = AddressBookmark(Address(GitRepositoryEvent.KIND, "1".repeat(64), "open"))
    private val secret = AddressBookmark(Address(GitRepositoryEvent.KIND, "2".repeat(64), "secret"))

    @Test
    fun aPrivateRepositoryNeverAppearsInPublicTags() =
        runTest {
            val first = GitRepositoryFollows.follow(null, secret, isPrivate = true, signer)
            val both = GitRepositoryFollows.follow(first, open, isPrivate = false, signer)

            assertEquals(listOf(open.address), both.publicRepositories().map { it.address })
            assertEquals(listOf(secret.address), both.privateRepositories(signer)?.map { it.address })
            assertFalse(both.toJson().contains("secret"))
        }

    @Test
    fun theCacheKeepsTheListForTheNextFollowToBuildOn() =
        runTest {
            val cache = EventCache()
            val list = GitRepositoryFollows.follow(null, open, isPrivate = false, signer)

            assertTrue(cache.justConsume(list, null, wasVerified = true))
            assertEquals(list, cache.getAddressableNoteIfExists(list.address())?.event)
        }

    @Test
    fun unfollowingOneKeepsTheOther() =
        runTest {
            val both = GitRepositoryFollows.follow(GitRepositoryFollows.follow(null, secret, true, signer), open, false, signer)

            val withoutOpen = assertNotNull(GitRepositoryFollows.unfollow(both, open, followedPrivately = false, signer))
            assertTrue(withoutOpen.publicRepositories().isEmpty())
            assertEquals(listOf(secret.address), withoutOpen.privateRepositories(signer)?.map { it.address })
            assertTrue(withoutOpen.createdAt > both.createdAt)

            val withoutSecret = assertNotNull(GitRepositoryFollows.unfollow(both, secret, followedPrivately = true, signer))
            assertEquals(listOf(open.address), withoutSecret.publicRepositories().map { it.address })
            assertTrue(withoutSecret.privateRepositories(signer).orEmpty().isEmpty())
        }

    @Test
    fun unfollowingWhatIsNotFollowedSignsNothing() =
        runTest {
            val list = GitRepositoryFollows.follow(null, open, false, signer)
            assertNull(GitRepositoryFollows.unfollow(list, secret, followedPrivately = false, signer))
        }
}
