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
import com.vitorpamplona.amethyst.commons.model.nip51Lists.subscribedMuteSetsList.RefusingSigner
import com.vitorpamplona.quartz.nip01Core.core.AddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip19Bech32.entities.NNote
import com.vitorpamplona.quartz.nip51Lists.muteSet.MuteSetEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class OwnedMuteSetsStateTest {
    private val alice = NostrSignerInternal(KeyPair("0000000000000000000000000000000000000000000000000000000000000007".hexToByteArray()))
    private val bob = NostrSignerInternal(KeyPair("0000000000000000000000000000000000000000000000000000000000000009".hexToByteArray()))

    // The cache holds notes weakly; these keep each consumed one alive until the test reads it.
    private val pins = NotePins()

    private fun withState(
        signer: NostrSigner = alice,
        block: suspend (EventCache, OwnedMuteSetsState) -> Unit,
    ) = runTest {
        val cache = EventCache()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            block(cache, OwnedMuteSetsState(signer, cache, scope, OwnedMuteSetsSavedCopy(InMemoryOwnedMuteSetsRepository(), cache)))
        } finally {
            scope.cancel()
        }
    }

    /** Consumes [event] and tells the state, as Account's newEventBundles collector does. */
    private fun EventCache.consume(
        state: OwnedMuteSetsState,
        event: Event,
    ) {
        pins.consume(this, event)
        val note = if (event is AddressableEvent) getAddressableNoteIfExists(event.address()) else getNoteIfExists(event.id)
        state.newNotes(setOf(assertNotNull(note)))
    }

    private suspend fun OwnedMuteSetsState.awaitSets(predicate: (List<OwnedMuteSet>) -> Boolean) = withContext(Dispatchers.Default) { withTimeout(30_000) { flow.first(predicate) } }

    private fun <T : Event> MuteSetEditResult<T>.signed(): T = assertIs<MuteSetEditResult.Signed<T>>(this).event

    private suspend fun aliceSetWithForeignTags(): MuteSetEvent =
        alice.sign(
            EventTemplate<MuteSetEvent>(
                1_000,
                MuteSetEvent.KIND,
                arrayOf(
                    arrayOf("d", "s1"),
                    arrayOf("title", "Spam"),
                    arrayOf("word", "airdrop"),
                    arrayOf("p", bob.pubKey),
                    arrayOf("t", "giveaway"),
                    arrayOf("x-unknown", "kept", "as is"),
                    arrayOf("word", "Claim-Now"),
                ),
                "",
            ),
        )

    @Test
    fun createSanitisesTheInitialWordsAndSigns() =
        withState { _, state ->
            val words = listOf("  Airdrop ", "ab", "AIRDROP", "giveaway") + List(1_200) { "spam$it" }
            val event = state.create("  Crypto spam ", "Airdrops and giveaways", words).signed()

            assertEquals(MuteSetEvent.KIND, event.kind)
            assertEquals(alice.pubKey, event.pubKey)
            assertTrue(event.verify())
            assertTrue(event.dTag().isNotBlank())
            assertEquals("Crypto spam", event.title())
            assertEquals("Airdrops and giveaways", event.description())
            assertEquals(MuteSetWordRules.MAX_WORDS_PER_SET, event.words().size)
            assertEquals(listOf("airdrop", "giveaway", "spam0"), event.words().take(3))
        }

    @Test
    fun createRefusesABlankTitle() =
        withState { _, state ->
            assertEquals(MuteSetEditResult.BlankTitle, state.create("   ", null, listOf("airdrop")))
        }

    @Test
    fun addWordAppendsTheNormalisedWordAndKeepsEveryOtherTag() =
        withState { cache, state ->
            val v1 = aliceSetWithForeignTags()
            cache.consume(state, v1)

            val v2 = state.addWord("s1", "  GiveAway.XYZ ").signed()

            assertEquals(v1.tags.map { it.toList() } + listOf(listOf("word", "giveaway.xyz")), v2.tags.map { it.toList() })
            assertEquals(v1.content, v2.content)
            assertTrue(v2.createdAt > v1.createdAt)
        }

    @Test
    fun aRefusedWordSignsNothing() {
        val counting = RefusingSigner(alice)
        return withState(counting) { cache, state ->
            cache.consume(state, aliceSetWithForeignTags())

            assertEquals(MuteSetEditResult.WordRefused(MuteSetWordCheck.TooShort), state.addWord("s1", " ab "))
            assertEquals(MuteSetEditResult.WordRefused(MuteSetWordCheck.AlreadyThere), state.addWord("s1", "AIRDROP"))
            // The rule lowercases before comparing, so a word another client wrote with capitals counts.
            assertEquals(MuteSetEditResult.WordRefused(MuteSetWordCheck.AlreadyThere), state.addWord("s1", "claim-now"))
            assertEquals(MuteSetEditResult.NotFound, state.addWord("missing", "airdrop"))
            assertEquals(0, counting.signed)
        }
    }

    @Test
    fun addWordRefusesPastTheLimit() =
        withState { cache, state ->
            val full = alice.sign(MuteSetEvent.build("Big", null, List(MuteSetWordRules.MAX_WORDS_PER_SET) { "word$it" }, dTag = "big"))
            cache.consume(state, full)

            assertEquals(MuteSetEditResult.WordRefused(MuteSetWordCheck.ListFull), state.addWord("big", "one-more"))
        }

    @Test
    fun anEditIsAlwaysNewerThanTheVersionItReplaces() =
        withState { cache, state ->
            val future = TimeUtils.now() + 100
            val v1 = alice.sign(MuteSetEvent.build("Spam", null, listOf("airdrop"), dTag = "s1", createdAt = future))
            cache.consume(state, v1)

            assertEquals(future + 1, state.addWord("s1", "giveaway").signed().createdAt)
        }

    @Test
    fun removeWordRemovesTheExactWordAndKeepsTheRest() =
        withState { cache, state ->
            val v1 = aliceSetWithForeignTags()
            cache.consume(state, v1)

            val v2 = state.removeWord("s1", "Claim-Now").signed()

            assertEquals(v1.tags.map { it.toList() }.dropLast(1), v2.tags.map { it.toList() })
            assertEquals(MuteSetEditResult.Unchanged, state.removeWord("s1", "not-there"))
            assertEquals(MuteSetEditResult.NotFound, state.removeWord("missing", "airdrop"))
        }

    @Test
    fun renameChangesTitleAndDescriptionAndKeepsTheWords() =
        withState { cache, state ->
            val v1 = aliceSetWithForeignTags()
            cache.consume(state, v1)

            val v2 = state.rename("s1", " Scams ", "Wallet drainers").signed()

            assertEquals("Scams", v2.title())
            assertEquals("Wallet drainers", v2.description())
            assertEquals(v1.words(), v2.words())
            assertEquals("s1", v2.dTag())
            assertEquals(MuteSetEditResult.BlankTitle, state.rename("s1", " ", null))
            assertEquals(MuteSetEditResult.Unchanged, state.rename("s1", " Spam ", "  "))
            assertEquals(MuteSetEditResult.NotFound, state.rename("missing", "Title", null))
        }

    @Test
    fun deleteCarriesTheSetsAddressTag() =
        withState { cache, state ->
            val v1 = aliceSetWithForeignTags()
            cache.consume(state, v1)

            val deletion = state.delete("s1").signed()

            assertEquals(DeletionRequestEvent.KIND, deletion.kind)
            assertEquals(listOf(MuteSetEvent.createAddress(alice.pubKey, "s1").toValue()), deletion.deleteAddressIds())
            assertEquals(listOf(v1.id), deletion.deleteEventIds())
            assertEquals(MuteSetEditResult.NotFound, state.delete("missing"))
        }

    @Test
    fun theFlowFollowsTheAccountsOwnSets() =
        withState { cache, state ->
            val v1 = alice.sign(MuteSetEvent.build("Spam", null, listOf("airdrop"), dTag = "s1", createdAt = 1_000))
            cache.consume(state, v1)
            val first = state.awaitSets { it.isNotEmpty() }.single()
            assertEquals(OwnedMuteSet(v1.address(), "Spam", null, listOf("airdrop"), 1_000), first)
            assertEquals("s1", first.identifier)

            // Another key's set never shows, even when the list is recomputed after it.
            cache.consume(state, bob.sign(MuteSetEvent.build("Bob's", null, listOf("bobword"), dTag = "b1", createdAt = 1_500)))

            val v2 = alice.sign(MuteSetEvent.addWord(v1, "giveaway", createdAt = 2_000))
            cache.consume(state, v2)
            val replaced = state.awaitSets { sets -> sets.any { it.createdAt == 2_000L } }
            assertEquals(listOf(listOf("airdrop", "giveaway")), replaced.map { it.words })
            assertTrue(replaced.none { it.identifier == "b1" })

            cache.consume(state, alice.sign(DeletionRequestEvent.build(listOf(v2), createdAt = 3_000)))
            assertEquals(emptyList(), state.awaitSets { it.isEmpty() })
        }

    @Test
    fun theFlowIsSortedByTitle() =
        withState { cache, state ->
            cache.consume(state, alice.sign(MuteSetEvent.build("zebra", null, dTag = "z", createdAt = 1_000)))
            cache.consume(state, alice.sign(MuteSetEvent.build(null, null, dTag = "untitled", createdAt = 1_000)))
            cache.consume(state, alice.sign(MuteSetEvent.build("Apple", null, dTag = "a", createdAt = 1_000)))
            // Same title in another case: the identifier decides, so the order never flips.
            cache.consume(state, alice.sign(MuteSetEvent.build("apple", null, dTag = "a0", createdAt = 1_000)))

            val sets = state.awaitSets { it.size == 4 }
            assertEquals(listOf("a", "a0", "z", "untitled"), sets.map { it.identifier })
        }

    /** A set that reached the cache while nothing told the state: consumed before Account's collector listened. */
    @Test
    fun aSetTheStateWasNotToldOfIsListedOnceItReadsTheCacheAgain() =
        withState { cache, state ->
            cache.consume(state, alice.sign(MuteSetEvent.build("Spam", null, dTag = "s1", createdAt = 1_000)))
            // Listed: every read the state had to make is done, so only a new one can find the next set.
            state.awaitSets { it.size == 1 }

            pins.consume(cache, alice.sign(MuteSetEvent.build("Scams", null, dTag = "s2", createdAt = 1_000)))
            state.forceRefresh()

            assertEquals(listOf("s2", "s1"), state.awaitSets { it.size == 2 }.map { it.identifier })
        }

    /**
     * Account's collector of the cache's new notes, over a real cache: the flow keeps no bundle for
     * a collector that is not listening yet, so a set consumed before it listens arrives only through
     * the read it makes once it does. The chain is Account's; its place in Account's start is not.
     */
    @Test
    fun aSetConsumedBeforeTheCollectorListensIsListedOnceItDoes() =
        withState { cache, state ->
            withContext(Dispatchers.Default) {
                cache.consume(state, alice.sign(MuteSetEvent.build("Spam", null, dTag = "s1", createdAt = 1_000)))
                state.awaitSets { it.size == 1 }

                // Another collector sees the set's bundle go by; nothing keeps it for a later one.
                val missed = alice.sign(MuteSetEvent.build("Scams", null, dTag = "s2", createdAt = 1_000))
                val listening = CompletableDeferred<Unit>()
                val bundled =
                    async {
                        withTimeout(30_000) {
                            cache.live.newEventBundles
                                .onSubscription { listening.complete(Unit) }
                                .first { notes -> notes.any { it.event?.id == missed.id } }
                        }
                    }
                listening.await()
                pins.consume(cache, missed)
                bundled.await()

                val collector =
                    launch {
                        cache.live.newEventBundles
                            .onSubscription { state.forceRefresh() }
                            .collect(state::newNotes)
                    }
                try {
                    assertEquals(listOf("s2", "s1"), state.awaitSets { it.size == 2 }.map { it.identifier })
                } finally {
                    collector.cancel()
                }
            }
        }

    @Test
    fun aReplyIsAddedAsItsThreadsRoot() =
        withState { cache, state ->
            cache.consume(state, aliceSetWithForeignTags())
            val root = bob.sign(TextNoteEvent.build("root"))
            val reply = bob.sign(TextNoteEvent.build("reply", replyingTo = EventHintBundle(root)))
            pins.consume(cache, root)
            pins.consume(cache, reply)

            val added = state.addWord("s1", NNote.create(reply.id)).signed()

            assertEquals(listOf(root.id), added.mutedThreadIds())
        }
}
