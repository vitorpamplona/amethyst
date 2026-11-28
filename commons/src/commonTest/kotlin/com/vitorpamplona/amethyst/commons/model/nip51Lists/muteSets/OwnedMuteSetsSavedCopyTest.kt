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
import com.vitorpamplona.amethyst.commons.relayClient.account.metadata.filterLastPostsFromKey
import com.vitorpamplona.quartz.nip01Core.core.AddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip51Lists.muteSet.MuteSetEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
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
 * The saved copy of the account's own sets: a cold start lists them and can edit them before any
 * relay answers, the newest version is the one kept, and a seen deletion drops it for good.
 */
class OwnedMuteSetsSavedCopyTest {
    private val alice = NostrSignerInternal(KeyPair("0000000000000000000000000000000000000000000000000000000000000007".hexToByteArray()))
    private val hint = RelayUrlNormalizer.normalize("wss://relay.example.com")

    // The cache holds notes weakly; these keep each consumed one alive until the test reads it.
    private val pins = NotePins()

    private val repository = InMemoryOwnedMuteSetsRepository()
    private val scopes = mutableListOf<CoroutineScope>()

    /** One run of the app: a fresh cache over the same saved copy. Constructing the state restores the copy, as Account does. */
    private inner class Device {
        val cache = EventCache()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default).also { scopes.add(it) }
        val copy = OwnedMuteSetsSavedCopy(repository, cache)
        val state = OwnedMuteSetsState(alice, cache, scope, copy)

        /** Consumes [event] as if [relay] delivered it, and tells the state as Account's collector does. */
        fun deliver(
            event: Event,
            relay: NormalizedRelayUrl? = hint,
        ) {
            pins.consume(cache, event, relay)
            val note = if (event is AddressableEvent) cache.getOrCreateAddressableNote(event.address()) else cache.getNoteIfExists(event.id)
            state.newNotes(setOf(assertNotNull(note)))
        }

        suspend fun awaitSets(predicate: (List<OwnedMuteSet>) -> Boolean) = withContext(Dispatchers.Default) { withTimeout(5_000) { state.flow.first(predicate) } }
    }

    private fun withDevices(block: suspend () -> Unit) =
        runTest {
            try {
                block()
            } finally {
                scopes.forEach { it.cancel() }
            }
        }

    private suspend fun awaitSaved(predicate: (List<MuteSetEvent>) -> Boolean) =
        withContext(Dispatchers.Default) {
            withTimeout(5_000) {
                while (!predicate(repository.sets)) delay(10)
            }
        }

    private suspend fun aliceSet(
        dTag: String,
        words: List<String>,
        createdAt: Long = 1_000,
    ) = alice.sign(MuteSetEvent.build("Set $dTag", null, words, dTag = dTag, createdAt = createdAt))

    private fun <T : Event> MuteSetEditResult<T>.signed(): T = assertIs<MuteSetEditResult.Signed<T>>(this).event

    @Test
    fun aRestartListsTheSavedSetsBeforeAnyRelayAnswersAndTheEditorCanEditThem() =
        withDevices {
            val first = Device()
            val set = aliceSet("spam", listOf("airdrop"))
            first.deliver(set)
            awaitSaved { it.map { saved -> saved.id } == listOf(set.id) }

            // The next start, with no relay reachable: only the saved copy.
            val restarted = Device()
            val listed = restarted.awaitSets { it.isNotEmpty() }.single()
            assertEquals(set.address(), listed.address)
            assertEquals(listOf("airdrop"), listed.words)
            assertTrue(
                restarted.cache
                    .getAddressableNoteIfExists(set.address())!!
                    .relays
                    .isEmpty(),
                "restoring the copy records no relay",
            )

            // Every edit finds the restored version and builds on it.
            val added = restarted.state.addWord("spam", "giveaway").signed()
            assertEquals(listOf("airdrop", "giveaway"), added.words())
            assertTrue(added.createdAt > set.createdAt)
            assertEquals(
                emptyList(),
                restarted.state
                    .removeWord("spam", "airdrop")
                    .signed()
                    .words(),
            )
            assertEquals(
                "Renamed",
                restarted.state
                    .rename("spam", "Renamed", null)
                    .signed()
                    .title(),
            )
            assertEquals(
                listOf(set.address().toValue()),
                restarted.state
                    .delete("spam")
                    .signed()
                    .deleteAddressIds(),
            )
        }

    @Test
    fun aNewerVersionReplacesTheSavedOneAndAnOlderOneDoesNot() =
        withDevices {
            val v1 = aliceSet("spam", listOf("airdrop"), createdAt = 1_000)
            val v2 = alice.sign(MuteSetEvent.addWord(v1, "giveaway", createdAt = 2_000))
            repository.sets = listOf(v1)
            val device = Device()
            device.awaitSets { it.singleOrNull()?.createdAt == 1_000L }

            device.deliver(v2)
            device.awaitSets { it.singleOrNull()?.createdAt == 2_000L }
            awaitSaved { it.map { saved -> saved.id } == listOf(v2.id) }

            // An older version offered later, as a slow relay would, is not saved over the newer one.
            device.copy.keep(listOf(v1))
            assertEquals(listOf(v2.id), repository.sets.map { it.id })
        }

    @Test
    fun aSetDeletedHereLeavesTheCopyAndDoesNotComeBackAtTheNextStart() =
        withDevices {
            val set = aliceSet("spam", listOf("airdrop"))
            repository.sets = listOf(set)
            val device = Device()
            device.awaitSets { it.size == 1 }

            // What Account.deleteMuteSet sends and consumes.
            device.deliver(device.state.delete("spam").signed(), relay = null)

            device.awaitSets { it.isEmpty() }
            awaitSaved { it.isEmpty() }
            val restarted = Device()
            restarted.copy.restore()
            assertNull(restarted.cache.getAddressableNoteIfExists(set.address())?.event, "the deleted set is not restored")
            assertEquals(emptyList(), restarted.state.flow.value)
        }

    /**
     * Deleted on another device while this one was offline: this one learns it from the kind 5,
     * which the account-data request asks for among the account's latest events.
     */
    @Test
    fun aSetDeletedFromAnotherDeviceLeavesWhenItsDeletionArrives() =
        withDevices {
            val set = aliceSet("spam", listOf("airdrop"), createdAt = TimeUtils.now() - 60)
            repository.sets = listOf(set)
            val device = Device()
            device.awaitSets { it.size == 1 }

            val elsewhere = alice.sign(DeletionRequestEvent.build(listOf(set), createdAt = TimeUtils.now()))
            assertTrue(
                filterLastPostsFromKey(hint, listOf(alice.pubKey), since = TimeUtils.oneMonthAgo()).any { it.filter.match(elsewhere) },
                "the account-data request asks for the account's own deletions",
            )
            device.deliver(elsewhere)

            device.awaitSets { it.isEmpty() }
            awaitSaved { it.isEmpty() }
            val restarted = Device()
            restarted.copy.restore()
            assertNull(restarted.cache.getAddressableNoteIfExists(set.address())?.event)
        }

    @Test
    fun aDeletionTheCacheAlreadyKnowsDropsTheSetInsteadOfRestoringIt() =
        withDevices {
            val set = aliceSet("spam", listOf("airdrop"))
            repository.sets = listOf(set)
            val device = Device()
            device.awaitSets { it.size == 1 }
            device.deliver(alice.sign(DeletionRequestEvent.buildAddressOnly(listOf(set), createdAt = 2_000)))
            awaitSaved { it.isEmpty() }

            // Saved again behind the cache's back: restoring on this cache must not bring it back.
            repository.sets = listOf(set)
            device.copy.restore()

            assertEquals(emptyList(), repository.sets)
        }

    @Test
    fun anotherAccountsSetIsNotSaved() =
        withDevices {
            val device = Device()
            val bob = NostrSignerInternal(KeyPair())
            device.deliver(bob.sign(MuteSetEvent.build("Bob's", null, listOf("airdrop"), dTag = "bob")))
            val own = aliceSet("spam", listOf("airdrop"))
            device.deliver(own)

            awaitSaved { it.isNotEmpty() }
            assertEquals(listOf(own.id), repository.sets.map { it.id })
        }
}
