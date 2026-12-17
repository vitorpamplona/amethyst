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
package com.vitorpamplona.amethyst.commons.model.trustedAssertions

import com.vitorpamplona.amethyst.commons.model.AccountSettings
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.nip85TrustedAssertions.TrustProviderListDecryptionCache
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip85TrustedAssertions.list.TrustProviderListEvent
import com.vitorpamplona.quartz.nip85TrustedAssertions.list.tags.ProviderTypes
import com.vitorpamplona.quartz.nip85TrustedAssertions.list.tags.ServiceProviderTag
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Before the user's kind 10040 comes from the relays (and with no backup of it: a transient login
 * keeps none), the rank provider is unknown, not "none": "none" made the trust network on disk be
 * deleted and downloaded again a second later, on every launch. A user with no list runs on the
 * house observer's, until they publish one of their own.
 */
class TrustProviderListWaitTest {
    private val relay = RelayUrlNormalizer.normalize("wss://scores.example.com")

    private fun state(
        keys: KeyPair,
        scope: CoroutineScope,
        waitMs: Long,
        // Its own observer per test: LocalCache is shared, and a house list one test stores would
        // stand in for every other test's user.
        house: HexKey = KeyPair().pubKey.toHexKeyString(),
    ): TrustProviderListState {
        val signer = NostrSignerInternal(keys)
        return TrustProviderListState(signer, LocalCache, TrustProviderListDecryptionCache(signer), scope, AccountSettings(keys), listWaitMs = waitMs, houseObserver = house)
    }

    /** Stores [house]'s kind 10040 naming a fresh rank provider, and returns that provider. */
    private fun publishHouseList(house: KeyPair): ServiceProviderTag =
        runBlocking {
            val provider = ServiceProviderTag(ProviderTypes.rank, KeyPair().pubKey.toHexKeyString(), relay)
            LocalCache.justConsume(TrustProviderListEvent.create(provider, isPrivate = false, signer = NostrSignerInternal(house)), null, wasVerified = true)
            provider
        }

    @Test
    fun aListThatArrivesWhileWaitingResolvesToItsProvider() {
        val keys = KeyPair()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            runBlocking {
                val lists = state(keys, scope, waitMs = 60_000)
                Thread.sleep(300)
                assertNull(lists.resolvedRankProvider.value, "not loaded yet must read as unknown, not as no provider")

                val provider = ServiceProviderTag(ProviderTypes.rank, KeyPair().pubKey.toHexKeyString(), relay)
                LocalCache.justConsumeMyOwnEvent(TrustProviderListEvent.create(provider, isPrivate = false, signer = NostrSignerInternal(keys)))

                val resolved = withTimeout(5_000) { lists.resolvedRankProvider.first { it != null } }
                assertEquals(provider, resolved?.provider)
                assertEquals(provider, withTimeout(5_000) { lists.liveOwnRankProvider.first { it != null } })
            }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun aUserWithNoListAndNoHouseListStaysUnknown() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            runBlocking {
                val lists = state(KeyPair(), scope, waitMs = 100)
                Thread.sleep(600)
                // "None" would delete the house network on disk while its list is still on the way.
                assertNull(lists.resolvedRankProvider.value, "no house list yet must stay unknown")
                assertFalse(lists.usesHouseDefault.value)
            }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun aUserWithNoListRunsOnTheHouseList() {
        val house = KeyPair()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            runBlocking {
                val lists = state(KeyPair(), scope, waitMs = 100, house = house.pubKey.toHexKeyString())
                val provider = publishHouseList(house)
                val resolved = withTimeout(5_000) { lists.resolvedRankProvider.first { it != null } }
                assertEquals(provider, resolved?.provider)
                assertEquals(provider, withTimeout(5_000) { lists.liveUserRankProvider.first { it != null } })
                assertTrue(withTimeout(5_000) { lists.usesHouseDefault.first { it } })
                // The front page ranks through the user's own key: the house view is no lens there.
                assertNull(lists.liveOwnRankProvider.value)
            }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun aHouseListThatArrivesAfterTheWaitResolvesAtOnce() {
        val house = KeyPair()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            runBlocking {
                val lists = state(KeyPair(), scope, waitMs = 1_500, house = house.pubKey.toHexKeyString())
                Thread.sleep(1_800)
                assertNull(lists.resolvedRankProvider.value)
                // Offline at launch, online later: the wait for the user's own list is already over.
                val provider = publishHouseList(house)
                val resolved = withTimeout(1_000) { lists.resolvedRankProvider.first { it != null } }
                assertEquals(provider, resolved?.provider)
            }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun anEmptyListOfTheUsersTurnsTheHouseListOff() {
        val house = KeyPair()
        val keys = KeyPair()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            runBlocking {
                val lists = state(keys, scope, waitMs = 100, house = house.pubKey.toHexKeyString())
                publishHouseList(house)
                withTimeout(5_000) { lists.usesHouseDefault.first { it } }

                // What Remove provider publishes while the house list stands in.
                val empty = assertNotNull(lists.withoutScoreProvider(), "turning the house view off needs a list of the user's own")
                assertTrue(empty.tags.isEmpty() && empty.content.isEmpty())
                LocalCache.justConsumeMyOwnEvent(empty)

                val resolved = withTimeout(5_000) { lists.resolvedRankProvider.first { it != null && it.provider == null } }
                assertNull(resolved?.provider, "an empty list of the user's own means no Web of Trust")
                assertFalse(withTimeout(5_000) { lists.usesHouseDefault.first { !it } })
                assertNull(withTimeout(5_000) { lists.liveUserRankProvider.first { it == null } })
            }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun withNoListAnywhereThereIsNothingToRemove() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            runBlocking { assertNull(state(KeyPair(), scope, waitMs = 100).withoutScoreProvider()) }
        } finally {
            scope.cancel()
        }
    }
}

private fun ByteArray.toHexKeyString(): String = joinToString("") { "%02x".format(it) }
