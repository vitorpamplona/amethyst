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
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.SubscribedMuteSet.State.OverLimit
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.SubscribedMuteSet.State.Unavailable
import com.vitorpamplona.quartz.nip01Core.core.AddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.AddressBookmark
import com.vitorpamplona.quartz.nip51Lists.muteSet.MuteSetEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SubscribedMuteSetsStateTest {
    private val alice = NostrSignerInternal(KeyPair("0000000000000000000000000000000000000000000000000000000000000007".hexToByteArray()))
    private val bob = NostrSignerInternal(KeyPair("0000000000000000000000000000000000000000000000000000000000000009".hexToByteArray()))
    private val hint = RelayUrlNormalizer.normalize("wss://relay.example.com")

    // The cache holds notes weakly; these keep each consumed one alive until the test reads it.
    private val pins = NotePins()

    private val subscriptions = MutableStateFlow<List<AddressBookmark>>(emptyList())

    private fun withState(block: suspend (EventCache, SubscribedMuteSetsState) -> Unit) =
        runTest {
            val cache = EventCache()
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                block(cache, SubscribedMuteSetsState(cache, subscriptions, scope, SubscribedMuteSetsSavedCopy(InMemorySubscribedMuteSetsRepository(), cache)))
            } finally {
                scope.cancel()
            }
        }

    /** Consumes [event] and tells the state, as Account's newEventBundles collector does. Returns what the cache returned. */
    private fun EventCache.consume(
        state: SubscribedMuteSetsState,
        event: Event,
    ): Boolean {
        val accepted = pins.consume(this, event)
        val note = if (event is AddressableEvent) getOrCreateAddressableNote(event.address()) else getNoteIfExists(event.id)
        state.newNotes(setOf(assertNotNull(note)))
        return accepted
    }

    private suspend fun SubscribedMuteSetsState.awaitRows(predicate: (List<SubscribedMuteSet>) -> Boolean) = withContext(Dispatchers.Default) { withTimeout(30_000) { flow.first(predicate) } }

    private fun subscribe(vararg sets: MuteSetEvent) = subscriptions.update { it + sets.map { set -> AddressBookmark(set.address(), hint) } }

    private suspend fun bobSet(
        dTag: String,
        words: List<String>,
        createdAt: Long = 1_000,
    ) = bob.sign(MuteSetEvent.build("Set $dTag", "About $dTag", words, dTag = dTag, createdAt = createdAt))

    private fun words(
        count: Int,
        prefix: String,
    ) = List(count) { "$prefix$it" }

    @Test
    fun aSetInTheCacheIsLoadedAndOneThatIsNotIsUnavailable() =
        withState { cache, state ->
            val loaded = bobSet("a", listOf(" Airdrop ", "giveaway"))
            val missing = MuteSetEvent.createAddress(alice.pubKey, "never-seen")
            cache.consume(state, loaded)
            subscriptions.value = listOf(AddressBookmark(loaded.address(), hint), AddressBookmark(missing, null))

            val rows = state.awaitRows { it.size == 2 && it[0].state == Loaded }

            assertEquals(
                SubscribedMuteSet(loaded.address(), hint, "Set a", "About a", listOf("airdrop", "giveaway"), 2, 1_000, Loaded),
                rows[0],
            )
            assertEquals(bob.pubKey, rows[0].curator)
            assertEquals(listOf("airdrop", "giveaway"), rows[0].appliedWords)
            assertEquals(SubscribedMuteSet(missing, null, null, null, emptyList(), 0, null, Unavailable), rows[1])
            assertEquals(emptyList(), rows[1].appliedWords)
        }

    @Test
    fun aSetThatArrivesAfterSubscribingTurnsLoaded() =
        withState { cache, state ->
            val set = bobSet("a", listOf("airdrop"))
            subscribe(set)
            assertEquals(Unavailable, state.awaitRows { it.size == 1 }.single().state)

            cache.consume(state, set)

            assertEquals(Loaded, state.awaitRows { it.singleOrNull()?.state == Loaded }.single().state)
        }

    @Test
    fun aNewerVersionOfTheSetUpdatesTheRow() =
        withState { cache, state ->
            val v1 = bobSet("a", listOf("airdrop"))
            cache.consume(state, v1)
            subscribe(v1)
            state.awaitRows { it.singleOrNull()?.state == Loaded }

            cache.consume(state, bob.sign(MuteSetEvent.addWord(v1, "giveaway", createdAt = 2_000)))

            val row = state.awaitRows { it.singleOrNull()?.createdAt == 2_000L }.single()
            assertEquals(listOf("airdrop", "giveaway"), row.words)
        }

    @Test
    fun theReadRuleCapsASetAtTheFirstThousandWordsAndKeepsTheRawCount() =
        withState { cache, state ->
            val raw = listOf("  Airdrop ", "ab", "AIRDROP", "giveaway") + words(1_200, "spam")
            val set = bobSet("big", raw)
            cache.consume(state, set)
            subscribe(set)

            val row = state.awaitRows { it.singleOrNull()?.state == Loaded }.single()

            assertEquals(MuteSetWordRules.MAX_WORDS_PER_SET, row.words.size)
            assertEquals(listOf("airdrop", "giveaway", "spam0"), row.words.take(3))
            assertEquals(raw.size, row.rawWordCount)
        }

    // The per-set cap is 1,000 words, so six full sets are the fewest that pass the 5,000 total.
    @Test
    fun theTotalLimitStopsAtTheFirstSetThatWouldPassItAndEverySetAfter() =
        withState { cache, state ->
            val full = (1..6).map { bobSet("full$it", words(1_000, "w${it}x")) }
            val small = bobSet("small", words(10, "small"))
            (full + small).forEach { cache.consume(state, it) }
            subscribe(*full.toTypedArray(), small)

            val rows = state.awaitRows { it.size == 7 && it.none { row -> row.state == Unavailable } }
            assertEquals(listOf(Loaded, Loaded, Loaded, Loaded, Loaded, OverLimit, OverLimit), rows.map { it.state })
            assertEquals(MuteSetWordRules.MAX_SUBSCRIBED_WORDS_TOTAL, rows.sumOf { it.appliedWords.size })
            // Over the limit, a row still carries its words for a screen; they just do not apply.
            assertEquals(1_000, rows[5].words.size)
            assertEquals(emptyList(), rows[5].appliedWords)

            // Unsubscribing from the first lets the sixth in; the small one would still pass the total.
            subscriptions.update { it.drop(1) }
            val after = state.awaitRows { it.size == 6 }
            assertEquals(listOf(Loaded, Loaded, Loaded, Loaded, Loaded, OverLimit), after.map { it.state })
        }

    @Test
    fun anUnavailableSetCountsAsZeroAndDoesNotStopTheWalk() =
        runTest {
            val first = bobSet("first", words(1_000, "f"))
            val gone = AddressBookmark(MuteSetEvent.createAddress(bob.pubKey, "gone"))
            val last = bobSet("last", words(10, "l"))

            val rows = SubscribedMuteSet.fromSubscriptions(listOf(AddressBookmark(first.address()) to first, gone to null, AddressBookmark(last.address()) to last))

            assertEquals(listOf(Loaded, Unavailable, Loaded), rows.map { it.state })
        }

    @Test
    fun aSetExactlyAtTheTotalApplies() =
        runTest {
            val sets = (1..5).map { AddressBookmark(MuteSetEvent.createAddress(bob.pubKey, "s$it")) to bobSet("s$it", words(1_000, "s${it}x")) }

            val rows = SubscribedMuteSet.fromSubscriptions(sets)

            assertTrue(rows.all { it.state == Loaded })
            assertEquals(MuteSetWordRules.MAX_SUBSCRIBED_WORDS_TOTAL, rows.sumOf { it.appliedWords.size })
        }

    /**
     * What the cache does: a curator's deletion (`a` tag) drops the set's note, a version older
     * than the deletion is refused, and a newer one is stored again at the address.
     */
    @Test
    fun aDeletedSetIsUnavailableUntilAVersionNewerThanTheDeletionArrives() =
        withState { cache, state ->
            val v1 = bobSet("a", listOf("airdrop"), createdAt = 1_000)
            cache.consume(state, v1)
            subscribe(v1)
            state.awaitRows { it.singleOrNull()?.state == Loaded }

            cache.consume(state, bob.sign(DeletionRequestEvent.build(listOf(v1), createdAt = 2_000)))
            assertEquals(Unavailable, state.awaitRows { it.singleOrNull()?.state == Unavailable }.single().state)

            val older = bobSet("a", listOf("airdrop", "older"), createdAt = 1_500)
            assertFalse(cache.consume(state, older), "the cache refuses a version the deletion covers")
            assertEquals(
                Unavailable,
                state.flow.value
                    .single()
                    .state,
            )

            val newer = bobSet("a", listOf("airdrop", "back"), createdAt = 3_000)
            assertTrue(cache.consume(state, newer), "the cache keeps a version newer than the deletion")
            val row = state.awaitRows { it.singleOrNull()?.state == Loaded }.single()
            assertEquals(3_000L, row.createdAt)
            assertEquals(listOf("airdrop", "back"), row.words)
        }

    @Test
    fun anAddressOnlyDeletionMakesTheSetUnavailableToo() =
        withState { cache, state ->
            val v1 = bobSet("a", listOf("airdrop"), createdAt = 1_000)
            cache.consume(state, v1)
            subscribe(v1)
            state.awaitRows { it.singleOrNull()?.state == Loaded }

            cache.consume(state, bob.sign(DeletionRequestEvent.buildAddressOnly(listOf(v1), createdAt = 2_000)))

            assertEquals(Unavailable, state.awaitRows { it.singleOrNull()?.state == Unavailable }.single().state)
        }

    @Test
    fun anotherKeysDeletionLeavesTheSetLoaded() =
        withState { cache, state ->
            val v1 = bobSet("a", listOf("airdrop"), createdAt = 1_000)
            cache.consume(state, v1)
            subscribe(v1)
            state.awaitRows { it.singleOrNull()?.state == Loaded }

            val forged = alice.sign(DeletionRequestEvent.buildAddressOnly(listOf(v1), createdAt = 2_000))
            cache.consume(state, forged)

            assertEquals(v1.id, cache.getAddressableNoteIfExists(v1.address())?.event?.id)
            assertEquals(Loaded, state.awaitRows { it.singleOrNull() != null }.single().state)
        }

    /** A curator's deletion that reached the cache while nothing told the state: consumed before Account's collector listened. */
    @Test
    fun aDeletionTheStateWasNotToldOfShowsOnceItReadsTheCacheAgain() =
        withState { cache, state ->
            val v1 = bobSet("a", listOf("airdrop"), createdAt = 1_000)
            cache.consume(state, v1)
            subscribe(v1)
            state.awaitRows { it.singleOrNull()?.state == Loaded }

            pins.consume(cache, bob.sign(DeletionRequestEvent.build(listOf(v1), createdAt = 2_000)))
            state.forceRefresh()

            assertEquals(Unavailable, state.awaitRows { it.singleOrNull()?.state == Unavailable }.single().state)
        }
}
