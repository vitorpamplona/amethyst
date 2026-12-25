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

import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.AddressBookmark
import com.vitorpamplona.quartz.nip51Lists.muteSet.MuteSetEvent
import com.vitorpamplona.quartz.nip51Lists.subscribedMuteSetsList.SubscribedMuteSetsListEvent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * The subscription list ([SubscribedMuteSetsListEvent.KIND]) is kept at its address. Without its
 * branch in justConsumeInnerInner it was dropped as "Event Not Supported" and the account never saw
 * its own subscriptions.
 */
class EventCacheSubscribedMuteSetsListTest {
    private val alice = NostrSignerInternal(KeyPair("0000000000000000000000000000000000000000000000000000000000000007".hexToByteArray()))

    private val pins = NotePins()

    @Test
    fun theSubscriptionListIsStoredAtItsAddress() =
        runTest {
            val cache = EventCache()
            val set = AddressBookmark(MuteSetEvent.createAddress(alice.pubKey, "s1"))
            val list = SubscribedMuteSetsListEvent.create(set, isPrivate = true, signer = alice)

            assertTrue(pins.consume(cache, list))

            val stored = assertIs<SubscribedMuteSetsListEvent>(cache.getAddressableNoteIfExists(SubscribedMuteSetsListEvent.createAddress(alice.pubKey))?.event)
            assertEquals(list.id, stored.id)
        }

    @Test
    fun aNewerVersionReplacesTheOlderOneAndAnOlderOneIsIgnored() =
        runTest {
            val cache = EventCache()
            val v1 = SubscribedMuteSetsListEvent.create(AddressBookmark(MuteSetEvent.createAddress(alice.pubKey, "s1")), isPrivate = true, signer = alice, createdAt = 1_000)
            val v2 = SubscribedMuteSetsListEvent.add(v1, AddressBookmark(MuteSetEvent.createAddress(alice.pubKey, "s2")), isPrivate = true, signer = alice)

            pins.consume(cache, v2)
            pins.consume(cache, v1)

            assertEquals(v2.id, cache.getAddressableNoteIfExists(v1.address())?.event?.id)
        }
}
