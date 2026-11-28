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
package com.vitorpamplona.amethyst.commons.model.nip51Lists.subscribedMuteSetsList

import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.amethyst.commons.model.cache.NotePins
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.InMemorySubscribedMuteSetsRepository
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.SubscribedMuteSetsSavedCopy
import com.vitorpamplona.amethyst.commons.notices.MuteSetSubscriptionNotice
import com.vitorpamplona.amethyst.commons.notices.UserNoticeException
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.AddressBookmark
import com.vitorpamplona.quartz.nip51Lists.muteSet.MuteSetEvent
import com.vitorpamplona.quartz.nip51Lists.subscribedMuteSetsList.SubscribedMuteSetsListEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

class SubscribedMuteSetsListStateTest {
    private val alice = NostrSignerInternal(KeyPair("0000000000000000000000000000000000000000000000000000000000000007".hexToByteArray()))
    private val bob = NostrSignerInternal(KeyPair("0000000000000000000000000000000000000000000000000000000000000009".hexToByteArray()))

    private val setA = MuteSetEvent.createAddress(bob.pubKey, "a")
    private val setB = MuteSetEvent.createAddress(bob.pubKey, "b")
    private val setC = MuteSetEvent.createAddress(alice.pubKey, "c")
    private val hint = RelayUrlNormalizer.normalize("wss://relay.example.com")

    // The cache holds notes weakly; these keep each consumed one alive until the test reads it.
    private val pins = NotePins()

    private fun withState(
        signer: NostrSigner = alice,
        relays: FakeRelays = FakeRelays(pins),
        repository: InMemorySubscribedMuteSetsRepository = InMemorySubscribedMuteSetsRepository(),
        block: suspend (EventCache, SubscribedMuteSetsListState) -> Unit,
    ) = runTest {
        val cache = EventCache()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            block(cache, SubscribedMuteSetsListState(signer, cache, SubscribedMuteSetsListDecryptionCache(signer), scope, SubscribedMuteSetsSavedCopy(repository, cache), relays.finder(cache)))
        } finally {
            scope.cancel()
        }
    }

    private suspend fun SubscribedMuteSetsListState.awaitEntries(predicate: (List<AddressBookmark>) -> Boolean) = withContext(Dispatchers.Default) { withTimeout(5_000) { flow.first(predicate) } }

    private fun MuteSetSubscriptionResult.signed() = assertIs<MuteSetSubscriptionResult.Signed>(this).event

    /** Signs with [this] and consumes the result, as `Account.sendMyPublicAndPrivateOutbox` does. */
    private suspend fun MuteSetSubscriptionResult.sent(cache: EventCache) = signed().also { pins.consume(cache, it) }

    private fun List<AddressBookmark>.addresses() = map { it.address }

    @Test
    fun subscribingWithNoListCreatesOneWithASinglePrivateEntry() =
        withState { _, state ->
            val list = state.subscribe(setA, hint).signed()

            assertEquals(SubscribedMuteSetsListEvent.KIND, list.kind)
            assertEquals(alice.pubKey, list.pubKey)
            assertTrue(list.verify())
            assertTrue(list.tags.none { it[0] == "a" }, "no public entry")
            assertEquals(emptyList(), list.publicSubscribedMuteSets())
            val private = list.privateSubscribedMuteSets(alice)!!
            assertEquals(listOf(setA), private.addresses())
            assertEquals(hint, private.single().relayHint)
        }

    @Test
    fun aSecondSubscriptionKeepsTheFirstAndTheFlowListsThemInOrder() =
        withState { cache, state ->
            val first = state.subscribe(setA, hint).sent(cache)
            state.awaitEntries { it.isNotEmpty() }

            val second = state.subscribe(setB, null).sent(cache)

            assertTrue(second.createdAt > first.createdAt)
            assertEquals(listOf(setA, setB), second.privateSubscribedMuteSets(alice)!!.addresses())
            val entries = state.awaitEntries { it.size == 2 }
            assertEquals(listOf(setA, setB), entries.addresses())
            assertEquals(listOf(hint, null), entries.map { it.relayHint })
        }

    @Test
    fun theFlowListsPublicEntriesFirstThenPrivateOnesOncePerAddress() =
        withState { cache, state ->
            // Another client's list: public entries, one of them repeated in the private part.
            val list =
                SubscribedMuteSetsListEvent.create(
                    publicMuteSets = listOf(AddressBookmark(setB), AddressBookmark(setA)),
                    privateMuteSets = listOf(AddressBookmark(setA), AddressBookmark(setC)),
                    signer = alice,
                )
            pins.consume(cache, list)

            assertEquals(listOf(setB, setA, setC), state.awaitEntries { it.size == 3 }.addresses())
        }

    @Test
    fun subscribingAgainSignsNothing() {
        val counting = RefusingSigner(alice)
        return withState(counting) { cache, state ->
            val first = state.subscribe(setA, hint).sent(cache)
            val signed = counting.signed

            assertEquals(MuteSetSubscriptionResult.AlreadySubscribed, state.subscribe(setA, null))

            // A public entry another client wrote counts too.
            pins.consume(cache, SubscribedMuteSetsListEvent.add(first, AddressBookmark(setB), isPrivate = false, signer = alice))
            assertEquals(MuteSetSubscriptionResult.AlreadySubscribed, state.subscribe(setB, hint))
            assertEquals(signed, counting.signed)
        }
    }

    @Test
    fun unsubscribingRemovesThatEntryAndLeavesTheOthers() {
        val counting = RefusingSigner(alice)
        return withState(counting) { cache, state ->
            assertEquals(MuteSetSubscriptionResult.NotSubscribed, state.unsubscribe(setA), "no list on the relays")

            state.subscribe(setA, hint).sent(cache)
            state.subscribe(setB, hint).sent(cache)
            state.subscribe(setC, null).sent(cache)

            val list = state.unsubscribe(setB).sent(cache)

            assertEquals(listOf(setA, setC), list.privateSubscribedMuteSets(alice)!!.addresses())
            assertEquals(listOf(setA, setC), state.awaitEntries { it.size == 2 }.addresses())

            val signed = counting.signed
            assertEquals(MuteSetSubscriptionResult.NotSubscribed, state.unsubscribe(setB))
            assertEquals(signed, counting.signed)
        }
    }

    @Test
    fun aSignerThatRefusesToDecryptSignsNothing() {
        val refusing = RefusingSigner(alice, refuseDecrypt = true)
        return withState(refusing) { cache, state ->
            pins.consume(cache, SubscribedMuteSetsListEvent.create(AddressBookmark(setA), isPrivate = true, signer = alice))

            val subscribe = assertIs<MuteSetSubscriptionResult.Failed>(state.subscribe(setB, hint))
            assertIs<SignerExceptions.ManuallyUnauthorizedException>(subscribe.cause)
            val unsubscribe = assertIs<MuteSetSubscriptionResult.Failed>(state.unsubscribe(setA))
            assertIs<SignerExceptions.ManuallyUnauthorizedException>(unsubscribe.cause)
            assertEquals(0, refusing.signed)
        }
    }

    @Test
    fun aSignerThatRefusesToSignGivesTheFailure() {
        val refusing = RefusingSigner(alice, refuseSignKinds = setOf(SubscribedMuteSetsListEvent.KIND))
        return withState(refusing) { _, state ->
            val result = assertIs<MuteSetSubscriptionResult.Failed>(state.subscribe(setA, hint))
            assertIs<SignerExceptions.ManuallyUnauthorizedException>(result.cause)
            assertEquals(0, refusing.signed)
        }
    }

    private val setD = MuteSetEvent.createAddress(alice.pubKey, "d")

    /** The account's list on its relays, written on another device: three private entries. */
    private suspend fun listOnTheRelays() = SubscribedMuteSetsListEvent.create(privateMuteSets = listOf(AddressBookmark(setA), AddressBookmark(setB), AddressBookmark(setC)), signer = alice, createdAt = 1_000)

    @Test
    fun aSubscribeBeforeTheListArrivesBuildsOnTheListTheRelaysHold() {
        val relays = FakeRelays(pins, list = null)
        return withState(relays = relays) { _, state ->
            relays.list = listOnTheRelays()

            val list = state.subscribe(setD, hint).signed()

            assertEquals(listOf(setA, setB, setC, setD), list.privateSubscribedMuteSets(alice)!!.addresses())
            assertTrue(list.createdAt > 1_000)
            assertEquals(1, relays.lookups)
        }
    }

    @Test
    fun anUnsubscribeBeforeTheListArrivesRemovesTheEntryFromTheListTheRelaysHold() {
        val relays = FakeRelays(pins, list = null)
        return withState(relays = relays) { _, state ->
            relays.list = listOnTheRelays()

            val list = state.unsubscribe(setB).signed()

            assertEquals(listOf(setA, setC), list.privateSubscribedMuteSets(alice)!!.addresses())
        }
    }

    @Test
    fun whenEveryRelayAnswersWithoutAListASubscribeStartsOne() {
        val relays = FakeRelays(pins, list = null)
        return withState(relays = relays) { _, state ->
            val list = state.subscribe(setA, hint).signed()

            assertEquals(listOf(setA), list.privateSubscribedMuteSets(alice)!!.addresses())
            assertEquals(1, relays.lookups)
            assertEquals(MuteSetSubscriptionResult.NotSubscribed, state.unsubscribe(setB), "nothing to remove from")
        }
    }

    @Test
    fun whenNoRelayAnswersNothingIsSigned() {
        val counting = RefusingSigner(alice)
        val relays = FakeRelays(pins, answering = false)
        return withState(counting, relays) { _, state ->
            val subscribe = assertIs<MuteSetSubscriptionResult.Failed>(state.subscribe(setA, hint))
            assertEquals(MuteSetSubscriptionNotice.ListNotLoaded, assertIs<UserNoticeException>(subscribe.cause).notice)
            val unsubscribe = assertIs<MuteSetSubscriptionResult.Failed>(state.unsubscribe(setA))
            assertEquals(MuteSetSubscriptionNotice.ListNotLoaded, assertIs<UserNoticeException>(unsubscribe.cause).notice)
            assertEquals(0, counting.signed)

            // Once a relay answers, the same tap works.
            relays.answering = true
            relays.list = listOnTheRelays()
            assertEquals(
                listOf(setA, setB, setC, setD),
                state
                    .subscribe(setD, null)
                    .signed()
                    .privateSubscribedMuteSets(alice)!!
                    .addresses(),
            )
        }
    }

    @Test
    fun aListInTheCacheIsEditedWithoutALookup() {
        val relays = FakeRelays(pins, answering = false)
        return withState(relays = relays) { cache, state ->
            pins.consume(cache, listOnTheRelays())

            assertEquals(
                4,
                state
                    .subscribe(setD, null)
                    .signed()
                    .privateSubscribedMuteSets(alice)!!
                    .size,
            )
            assertEquals(0, relays.lookups)
        }
    }

    @Test
    fun aSavedListIsEditedWithoutALookup() {
        val relays = FakeRelays(pins, answering = false)
        val repository = InMemorySubscribedMuteSetsRepository()
        return withState(relays = relays, repository = repository) { _, state ->
            // Saved after the state restored the copy at start: in the saved copy, not in the cache.
            repository.list = listOnTheRelays()

            assertEquals(
                4,
                state
                    .subscribe(setD, null)
                    .signed()
                    .privateSubscribedMuteSets(alice)!!
                    .size,
            )
            assertEquals(
                2,
                state
                    .unsubscribe(setB)
                    .signed()
                    .privateSubscribedMuteSets(alice)!!
                    .size,
            )
            assertEquals(0, relays.lookups)
        }
    }

    @Test
    fun onlyAMuteSetCanBeSubscribedTo() =
        withState { _, state ->
            assertFailsWith<IllegalArgumentException> { state.subscribe(Address(30000, bob.pubKey, "follows"), null) }
        }
}
