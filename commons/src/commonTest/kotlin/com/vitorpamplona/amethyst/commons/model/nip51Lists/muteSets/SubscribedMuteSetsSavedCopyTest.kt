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
package com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets

import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.amethyst.commons.model.cache.NotePins
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.SubscribedMuteSet.State.Loaded
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.SubscribedMuteSet.State.Remembered
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.SubscribedMuteSet.State.Unavailable
import com.vitorpamplona.amethyst.commons.model.nip51Lists.subscribedMuteSetsList.MuteSetSubscriptionResult
import com.vitorpamplona.amethyst.commons.model.nip51Lists.subscribedMuteSetsList.NoListOnTheRelays
import com.vitorpamplona.amethyst.commons.model.nip51Lists.subscribedMuteSetsList.RefusingSigner
import com.vitorpamplona.amethyst.commons.model.nip51Lists.subscribedMuteSetsList.SubscribedMuteSetsListDecryptionCache
import com.vitorpamplona.amethyst.commons.model.nip51Lists.subscribedMuteSetsList.SubscribedMuteSetsListState
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.AddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.AddressBookmark
import com.vitorpamplona.quartz.nip51Lists.muteSet.MuteSetEvent
import com.vitorpamplona.quartz.nip51Lists.subscribedMuteSetsList.SubscribedMuteSetsListEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The saved copy of the subscription list and the subscribed sets: what a cold start shows, when a
 * row turns from Remembered to Loaded, and what drops a saved set.
 */
class SubscribedMuteSetsSavedCopyTest {
    private val alice = NostrSignerInternal(KeyPair("0000000000000000000000000000000000000000000000000000000000000007".hexToByteArray()))
    private val bob = NostrSignerInternal(KeyPair("0000000000000000000000000000000000000000000000000000000000000009".hexToByteArray()))
    private val hint = RelayUrlNormalizer.normalize("wss://relay.example.com")
    private val missing = MuteSetEvent.createAddress(bob.pubKey, "never-published")

    // The cache holds notes weakly; these keep each consumed one alive until the test reads it.
    private val pins = NotePins()

    private val repository = InMemorySubscribedMuteSetsRepository()
    private val scopes = mutableListOf<CoroutineScope>()

    /** One run of the app: a fresh cache over the same saved copy. Constructing it restores the copy, as Account does. */
    private inner class Device(
        signer: NostrSigner = alice,
    ) {
        val cache = EventCache()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default).also { scopes.add(it) }
        val copy = SubscribedMuteSetsSavedCopy(repository, cache)
        val list = SubscribedMuteSetsListState(signer, cache, SubscribedMuteSetsListDecryptionCache(signer), scope, copy, NoListOnTheRelays)
        val sets = SubscribedMuteSetsState(cache, list.flow, scope, copy)

        /** Consumes [event] as if [relay] delivered it, and tells the state as Account's collector does. */
        fun deliver(
            event: Event,
            relay: NormalizedRelayUrl? = hint,
        ): Boolean {
            val accepted = pins.consume(cache, event, relay)
            val note = if (event is AddressableEvent) cache.getOrCreateAddressableNote(event.address()) else cache.getNoteIfExists(event.id)
            sets.newNotes(setOf(assertNotNull(note)))
            return accepted
        }

        suspend fun awaitRows(predicate: (List<SubscribedMuteSet>) -> Boolean) = withContext(Dispatchers.Default) { withTimeout(30_000) { sets.flow.first(predicate) } }
    }

    private fun withDevice(block: suspend () -> Unit) =
        runTest {
            try {
                block()
            } finally {
                scopes.forEach { it.cancel() }
            }
        }

    private suspend fun awaitUntil(condition: () -> Boolean) =
        withContext(Dispatchers.Default) {
            withTimeout(30_000) {
                while (!condition()) delay(10)
            }
        }

    private suspend fun awaitSaved(predicate: (List<MuteSetEvent>) -> Boolean) = awaitUntil { predicate(repository.sets) }

    /**
     * The list state alone, over the saved copy. It restores the saved list as it is built, so a
     * test that sets [repository]'s list afterwards has it in the saved copy and not in the cache.
     */
    private fun listOnly(): SubscribedMuteSetsListState {
        val cache = EventCache()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default).also { scopes.add(it) }
        return SubscribedMuteSetsListState(alice, cache, SubscribedMuteSetsListDecryptionCache(alice), scope, SubscribedMuteSetsSavedCopy(repository, cache), NoListOnTheRelays)
    }

    private suspend fun bobSet(
        dTag: String,
        words: List<String>,
        createdAt: Long = 1_000,
    ) = bob.sign(MuteSetEvent.build("Set $dTag", null, words, dTag = dTag, createdAt = createdAt))

    private suspend fun savedList(vararg addresses: Address) = SubscribedMuteSetsListEvent.create(privateMuteSets = addresses.map { AddressBookmark(it, hint) }, signer = alice, createdAt = 500)

    private suspend fun SubscribedMuteSetsListEvent.privateAddresses(signer: NostrSigner = alice) = privateSubscribedMuteSets(signer)!!.map { it.address }

    @Test
    fun aColdStartShowsTheSavedSetsAsRememberedWithTheirWords() =
        withDevice {
            val set = bobSet("a", listOf("airdrop", "giveaway"))
            repository.list = savedList(set.address())
            repository.sets = listOf(set)

            val device = Device()
            val row = device.awaitRows { it.singleOrNull()?.state == Remembered }.single()

            assertEquals(listOf("airdrop", "giveaway"), row.appliedWords)
            assertTrue(Remembered.applies)
            assertTrue(
                device.cache
                    .getAddressableNoteIfExists(set.address())!!
                    .relays
                    .isEmpty(),
                "restoring the copy records no relay",
            )
        }

    @Test
    fun aRelayDeliveringTheSameVersionTurnsTheRowLoaded() =
        withDevice {
            val set = bobSet("a", listOf("airdrop"))
            repository.list = savedList(set.address())
            repository.sets = listOf(set)
            val device = Device()
            device.awaitRows { it.singleOrNull()?.state == Remembered }

            device.deliver(set)

            assertEquals(listOf("airdrop"), device.awaitRows { it.singleOrNull()?.state == Loaded }.single().appliedWords)
            assertEquals(listOf(set.id), repository.sets.map { it.id })
        }

    @Test
    fun aNewerVersionTurnsTheRowLoadedAndReplacesTheSavedOne() =
        withDevice {
            val v1 = bobSet("a", listOf("airdrop"))
            repository.list = savedList(v1.address())
            repository.sets = listOf(v1)
            val device = Device()
            device.awaitRows { it.singleOrNull()?.state == Remembered }

            val v2 = bob.sign(MuteSetEvent.addWord(v1, "giveaway", createdAt = 2_000))
            device.deliver(v2)

            val row = device.awaitRows { it.singleOrNull()?.createdAt == 2_000L }.single()
            assertEquals(Loaded, row.state)
            assertEquals(listOf("airdrop", "giveaway"), row.words)
            awaitSaved { it.map { set -> set.id } == listOf(v2.id) }
        }

    /** The rows over [copy], for [set] already in a cache, as a set the account also owns is: the owned sets' copy restored it, with no relay. */
    private inner class OwnedAndSubscribed(
        val set: MuteSetEvent,
        copyRepository: SubscribedMuteSetsRepository = repository,
    ) {
        val cache = EventCache().also { pins.consume(it, set, relay = null) }
        val copy = SubscribedMuteSetsSavedCopy(copyRepository, cache)
        val subscriptions = MutableStateFlow<List<AddressBookmark>>(emptyList())
        val sets = SubscribedMuteSetsState(cache, subscriptions, CoroutineScope(SupervisorJob() + Dispatchers.Default).also { scopes.add(it) }, copy)

        fun subscribe() {
            subscriptions.value = listOf(AddressBookmark(set.address(), hint))
        }

        suspend fun awaitState(state: SubscribedMuteSet.State) = withContext(Dispatchers.Default) { withTimeout(30_000) { sets.flow.first { it.singleOrNull()?.state == state } } }.single().state
    }

    /**
     * Rows computed before the restore show the cached set Loaded. The restore then consumes an
     * event the cache already holds, which moves no note: only the restored ids can make the rows
     * computed again.
     */
    @Test
    fun aCachedSetRestoredAfterTheRowsWereComputedTurnsRemembered() =
        withDevice {
            // Keeps no set the rows offer, so the restore launched at construction finds none.
            val keepsNoSet =
                object : SubscribedMuteSetsRepository by repository {
                    override fun updateSubscribedMuteSetsTo(sets: List<MuteSetEvent>) = Unit
                }
            val device = OwnedAndSubscribed(bobSet("a", listOf("airdrop")), keepsNoSet)
            device.subscribe()
            assertEquals(Loaded, device.awaitState(Loaded))

            repository.sets = listOf(device.set)
            device.copy.restoreSets()

            assertEquals(Remembered, device.awaitState(Remembered))

            // Not pinned there: a relay delivering it still makes it Loaded.
            pins.consume(device.cache, device.set, hint)
            assertEquals(Loaded, device.awaitState(Loaded))
        }

    @Test
    fun aCachedSetRestoredBeforeTheRowsAreComputedIsRemembered() =
        withDevice {
            val set = bobSet("a", listOf("airdrop"))
            repository.sets = listOf(set)
            val device = OwnedAndSubscribed(set)
            awaitUntil { device.cache.getAddressableNoteIfExists(set.address())?.let(device.copy::isRemembered) == true }

            device.subscribe()

            assertEquals(Remembered, device.awaitState(Remembered))
        }

    @Test
    fun aSetThatLoadsFromARelayIsSaved() =
        withDevice {
            val set = bobSet("a", listOf("airdrop"))
            repository.list = savedList(set.address())
            val device = Device()
            assertEquals(Unavailable, device.awaitRows { it.size == 1 }.single().state)

            device.deliver(set)

            assertEquals(Loaded, device.awaitRows { it.singleOrNull()?.state == Loaded }.single().state)
            awaitSaved { it.map { saved -> saved.id } == listOf(set.id) }
        }

    @Test
    fun aSeenDeletionDropsTheSavedSetAndItDoesNotComeBackAfterARestart() =
        withDevice {
            val set = bobSet("a", listOf("airdrop"), createdAt = 1_000)
            repository.list = savedList(set.address())
            repository.sets = listOf(set)
            val device = Device()
            device.awaitRows { it.singleOrNull()?.state == Remembered }

            device.deliver(bob.sign(DeletionRequestEvent.buildAddressOnly(listOf(set), createdAt = 2_000)))

            assertEquals(Unavailable, device.awaitRows { it.singleOrNull()?.state == Unavailable }.single().state)
            awaitSaved { it.isEmpty() }

            // The next start: a fresh cache knows no deletion. Restoring the sets again is what
            // Device's constructor already started; doing it here makes the check independent of timing.
            val restarted = Device()
            restarted.copy.restoreSets()
            assertNull(restarted.cache.getAddressableNoteIfExists(set.address())?.event, "the deleted set is not restored")
            assertEquals(Unavailable, restarted.awaitRows { it.size == 1 }.single().state)
        }

    @Test
    fun aDeletionTheCacheAlreadyKnowsDropsTheSetInsteadOfRestoringIt() =
        withDevice {
            val set = bobSet("a", listOf("airdrop"), createdAt = 1_000)
            repository.list = savedList(set.address())
            repository.sets = listOf(set)
            val device = Device()
            device.awaitRows { it.singleOrNull()?.state == Remembered }
            device.deliver(bob.sign(DeletionRequestEvent.build(listOf(set), createdAt = 2_000)))
            awaitSaved { it.isEmpty() }

            // Saved again behind the cache's back, as by an older build: restore must not bring it back.
            repository.sets = listOf(set)
            device.copy.restoreSets()

            assertEquals(emptyList(), repository.sets)
            assertNull(device.cache.getAddressableNoteIfExists(set.address())?.event)
        }

    @Test
    fun aSetAlreadyCachedWhenSubscribedToIsSavedOnceTheListIsRead() =
        withDevice {
            val set = bobSet("a", listOf("airdrop"))
            val device = Device()
            device.deliver(set)

            // The rows offer it as soon as the new list reaches them, before the list is read.
            device.copy.listRead(emptySet())
            device.copy.keepSet(set)
            assertEquals(emptyList(), repository.sets)

            device.copy.listRead(setOf(set.address()))
            assertEquals(listOf(set.id), repository.sets.map { it.id })
        }

    @Test
    fun unsubscribingDropsTheSavedSetAndKeepsTheOthers() =
        withDevice {
            val a = bobSet("a", listOf("airdrop"))
            val b = bobSet("b", listOf("phishing"))
            repository.list = savedList(a.address(), b.address())
            repository.sets = listOf(a, b)
            val device = Device()
            device.awaitRows { rows -> rows.size == 2 && rows.all { it.state == Remembered } }

            val next = assertIs<MuteSetSubscriptionResult.Signed>(device.list.unsubscribe(a.address())).event
            device.deliver(next, relay = null)

            awaitSaved { it.map { set -> set.id } == listOf(b.id) }
            assertEquals(listOf(b.address()), device.awaitRows { it.size == 1 }.map { it.address })
        }

    @Test
    fun anUnavailableRowAtStartDropsNothing() =
        withDevice {
            val a = bobSet("a", listOf("airdrop"))
            repository.list = savedList(a.address(), missing)
            repository.sets = listOf(a)

            val device = Device()
            val rows = device.awaitRows { it.size == 2 && it[0].state == Remembered }
            assertEquals(Unavailable, rows[1].state)

            // What the list collector does, run here so the check does not race it.
            device.list.updateSavedCopy()
            assertEquals(listOf(a.id), repository.sets.map { it.id })
        }

    @Test
    fun aListTheSignerCannotDecryptDropsNoSavedSet() =
        withDevice {
            val a = bobSet("a", listOf("airdrop"))
            val public = MuteSetEvent.createAddress(bob.pubKey, "public")
            // A version with one public entry and the private one, which this signer refuses to decrypt.
            val list = SubscribedMuteSetsListEvent.create(listOf(AddressBookmark(public, hint)), listOf(AddressBookmark(a.address(), hint)), alice, createdAt = 500)
            repository.list = list
            repository.sets = listOf(a)

            val device = Device(RefusingSigner(alice, refuseDecrypt = true))
            assertEquals(listOf(public), device.awaitRows { it.size == 1 }.map { it.address }, "only the public entry was read")

            // What the list collector does, run here so the check does not race it.
            device.list.updateSavedCopy()
            assertEquals(listOf(a.id), repository.sets.map { it.id })
        }

    @Test
    fun subscribingWithTheListOnlyInTheSavedCopyBuildsOnIt() =
        withDevice {
            val a = bobSet("a", listOf("airdrop"))
            val b = bobSet("b", listOf("phishing"))
            val saved = savedList(a.address())
            val list = listOnly()
            repository.list = saved
            assertNull(list.getSubscribedMuteSetsList())

            val next = assertIs<MuteSetSubscriptionResult.Signed>(list.subscribe(b.address(), hint)).event

            assertEquals(listOf(a.address(), b.address()), next.privateAddresses())
            assertTrue(next.createdAt > saved.createdAt)
            assertEquals(MuteSetSubscriptionResult.AlreadySubscribed, list.subscribe(a.address(), hint))
        }

    @Test
    fun unsubscribingWithTheListOnlyInTheSavedCopyBuildsOnIt() =
        withDevice {
            val a = bobSet("a", listOf("airdrop"))
            val b = bobSet("b", listOf("phishing"))
            val saved = savedList(a.address(), b.address())
            val list = listOnly()
            repository.list = saved
            assertNull(list.getSubscribedMuteSetsList())

            val next = assertIs<MuteSetSubscriptionResult.Signed>(list.unsubscribe(a.address())).event

            assertEquals(listOf(b.address()), next.privateAddresses())
            assertTrue(next.createdAt > saved.createdAt)
            assertEquals(MuteSetSubscriptionResult.NotSubscribed, list.unsubscribe(missing))
        }

    @Test
    fun withNeitherACachedNorASavedListSubscribingStartsANewOne() =
        withDevice {
            val a = bobSet("a", listOf("airdrop"))
            val list = listOnly()

            val next = assertIs<MuteSetSubscriptionResult.Signed>(list.subscribe(a.address(), hint)).event

            assertEquals(listOf(a.address()), next.privateAddresses())
        }

    @Test
    fun theListTheCacheGetsIsSaved() =
        withDevice {
            val a = bobSet("a", listOf("airdrop"))
            val device = Device()

            val next = assertIs<MuteSetSubscriptionResult.Signed>(device.list.subscribe(a.address(), hint)).event
            device.deliver(next, relay = null)

            awaitUntil { repository.list?.id == next.id }
        }
}
