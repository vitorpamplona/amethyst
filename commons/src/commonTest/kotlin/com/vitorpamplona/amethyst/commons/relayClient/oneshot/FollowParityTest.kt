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
package com.vitorpamplona.amethyst.commons.relayClient.oneshot

import com.vitorpamplona.amethyst.commons.actions.FollowActions
import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.nip02FollowLists.Kind3FollowListState
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip02FollowList.ContactListEvent
import com.vitorpamplona.quartz.nip02FollowList.tags.ContactTag
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayInfo
import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayType
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/**
 * The app's follow ([Kind3FollowListState], over its cache) and amy's (`amy follow`: the
 * one-shot cache's user and [FollowActions]) write the same kind:3.
 */
class FollowParityTest {
    // Keys no other LocalCache test uses: the app's state reads the global cache.
    private fun signer(n: Int) = NostrSignerInternal(KeyPair(n.toString(16).padStart(64, '0').hexToByteArray()))

    private val me = signer(0xf011)
    private val alice = signer(0xf012)
    private val bob = signer(0xf013)

    private val bobsOutbox = relay("bob-follow-out")

    @Test
    fun amysFollowIsTheAppsFollow() =
        runTest {
            val existing = ContactListEvent.createFromScratch(listOf(ContactTag(alice.pubKey, relay("alice-hint"), "al")), emptyMap(), me, createdAt = 1_000)
            val bobsList = AdvertisedRelayListEvent.create(listOf(AdvertisedRelayInfo(bobsOutbox, AdvertisedRelayType.WRITE)), bob)

            // The app: its cache holds my list and Bob's relay list.
            LocalCache.justConsume(existing, null, true)
            LocalCache.justConsume(bobsList, bobsOutbox, true)
            val state = Kind3FollowListState(me, LocalCache, backgroundScope, AccountSettings(KeyPair()))
            val apps = state.follow(LocalCache.getOrCreateUser(bob.pubKey))

            // amy: the same list, Bob's relay list fetched into the one-shot cache.
            val access = FakeRelayAccess().apply { publish(relay("bootstrap"), bobsList) }
            val notes = OneShotNoteCache(access, timeoutMs = 1)
            notes.addUsers(listOf(bob.pubKey), fetchMissing = true)
            val amys = FollowActions.buildFollow(me, bob.pubKey, existing, notes.user(bob.pubKey).bestRelayHint())

            assertEquals(apps.tags.map { it.toList() }, amys.tags.map { it.toList() })
            assertEquals(apps.content, amys.content)
            // The hint travels with the new follow, and the old follow keeps its own.
            assertEquals(listOf("p", bob.pubKey, bobsOutbox.url), amys.tags.last().toList())
            assertEquals(listOf("p", alice.pubKey, relay("alice-hint").url, "al"), amys.tags.first().toList())

            val appsUnfollow = assertNotNull(state.unfollow(LocalCache.getOrCreateUser(alice.pubKey)))
            val amysUnfollow = assertNotNull(FollowActions.buildUnfollow(me, alice.pubKey, existing))
            assertEquals(appsUnfollow.tags.map { it.toList() }, amysUnfollow.tags.map { it.toList() })
        }
}
