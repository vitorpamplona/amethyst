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
package com.vitorpamplona.amethyst.commons.model.cache

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip02FollowList.ContactListEvent
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import java.lang.ref.WeakReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Issue #5032: a profile's followers tab observed every follow list that tags the profile, and the
 * observer kept each one, with all its tags, for as long as the profile screen lived. A popular
 * profile has thousands of followers whose lists run to thousands of tags, and a few such profiles
 * in the back stack filled a 512 MB heap.
 */
class EventCacheObserveAuthorsTest {
    private val target = NostrSignerInternal(KeyPair("0000000000000000000000000000000000000000000000000000000000000007".hexToByteArray()))
    private val bob = NostrSignerInternal(KeyPair("0000000000000000000000000000000000000000000000000000000000000009".hexToByteArray()))
    private val carol = NostrSignerInternal(KeyPair("000000000000000000000000000000000000000000000000000000000000000b".hexToByteArray()))

    private val followers = Filter(kinds = listOf(ContactListEvent.KIND), tags = mapOf("p" to listOf(target.pubKey)))

    /**
     * Runs full collections until [ref] clears, for up to five seconds of real time. The cache's
     * [LocalCacheFlow] holds the newest note for its one-second batching window on its own
     * dispatcher, so a single collection right after the insert would still find it there.
     */
    private fun <T : Any> collectedWithin5s(ref: WeakReference<T>): T? {
        val deadline = System.nanoTime() + 5_000_000_000L
        while (System.nanoTime() < deadline) {
            val sentinel = WeakReference(Any())
            while (sentinel.get() != null) System.gc()
            if (ref.get() == null) return null
            Thread.sleep(50)
        }
        return ref.get()
    }

    /** Consumes [follower]'s follow list, which tags [target], and hands back only a weak handle to it. */
    private suspend fun consumeFollowList(
        cache: EventCache,
        follower: NostrSignerInternal,
    ): WeakReference<Event> {
        val tags = arrayOf(arrayOf("p", target.pubKey)) + Array(500) { arrayOf("p", "%064x".format(it)) }
        val event = follower.sign<ContactListEvent>(1_000, ContactListEvent.KIND, tags, "")
        cache.justConsume(event, null, true)
        return WeakReference(event)
    }

    @Test
    fun withNoObserverTheCacheLetsAFollowListGo() =
        runTest {
            val cache = EventCache()
            val list = consumeFollowList(cache, bob)

            assertNull(collectedWithin5s(list), "the cache itself must hold follow lists only weakly")
        }

    @Test
    fun observingFollowersDoesNotKeepTheirFollowListsAlive() =
        runTest {
            val cache = EventCache()
            cache.observerScanContext = UnconfinedTestDispatcher(testScheduler)
            var last: Set<HexKey> = emptySet()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                cache.observeAuthors(followers).collect { last = it }
            }

            val list = consumeFollowList(cache, bob)

            assertNull(collectedWithin5s(list), "the followers observer kept the whole follow list alive")
            assertEquals(setOf(bob.pubKey), last)
        }

    @Test
    fun listsFollowersCachedBeforeAndAfterObserving() =
        runTest {
            val cache = EventCache()
            cache.observerScanContext = UnconfinedTestDispatcher(testScheduler)
            consumeFollowList(cache, bob)

            var last: Set<HexKey> = emptySet()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                cache.observeAuthors(followers).collect { last = it }
            }
            assertEquals(setOf(bob.pubKey), last)

            consumeFollowList(cache, carol)
            assertEquals(setOf(bob.pubKey, carol.pubKey), last)
        }

    @Test
    fun aFollowListThatDoesNotTagTheProfileIsNotAFollower() =
        runTest {
            val cache = EventCache()
            cache.observerScanContext = UnconfinedTestDispatcher(testScheduler)
            var last: Set<HexKey>? = null
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                cache.observeAuthors(followers).collect { last = it }
            }

            val elsewhere = carol.sign<ContactListEvent>(1_000, ContactListEvent.KIND, arrayOf(arrayOf("p", bob.pubKey)), "")
            cache.justConsume(elsewhere, null, true)

            assertEquals(emptySet(), last)
        }

    @Test
    fun aDeletedFollowListDropsItsAuthor() =
        runTest {
            val cache = EventCache()
            cache.observerScanContext = UnconfinedTestDispatcher(testScheduler)
            var last: Set<HexKey> = emptySet()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                cache.observeAuthors(followers).collect { last = it }
            }

            val list = bob.sign<ContactListEvent>(1_000, ContactListEvent.KIND, arrayOf(arrayOf("p", target.pubKey)), "")
            cache.justConsume(list, null, true)
            consumeFollowList(cache, carol)
            assertEquals(setOf(bob.pubKey, carol.pubKey), last)

            cache.justConsume(bob.sign(DeletionRequestEvent.build(listOf(list), createdAt = 2_000)), null, true)

            assertEquals(setOf(carol.pubKey), last)
        }
}
