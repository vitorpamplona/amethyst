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

import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.tags.events.ETag
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent
import com.vitorpamplona.quartz.nip57Zaps.validate.LnurlEndpointInfo
import com.vitorpamplona.quartz.nip57Zaps.validate.LnurlEndpointResolver
import com.vitorpamplona.quartz.nip57Zaps.validate.LnurlForm
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A zap receipt (kind 9735) is credited to a note, shown, and notified only once it is bound to
 * its embedded zap request and validated against the recipient's LNURL provider (NIP-57
 * Appendix F). Anyone can sign a receipt; only the recipient's provider's one counts.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class EventCacheZapReceiptBindingTest {
    private fun signer(n: Int) = NostrSignerInternal(KeyPair(n.toString(16).padStart(64, '0').hexToByteArray()))

    private val bob = signer(2) // the author of the zapped note
    private val alice = signer(3) // the zapper
    private val bobsProvider = signer(4) // bob's LNURL provider
    private val mallory = signer(5) // an attacker, with a lightning wallet of her own
    private val mallorysProvider = signer(6)

    private val bobsLud16 = "bob@bob.example.com"
    private val mallorysLud16 = "mallory@mallory.example.com"

    // Mainnet 100,000 sat invoice, from LnInvoiceUtilTest.
    private val invoice =
        "lnbc1m1pjt9u0qsp553q90pj5mafzv20w45eqavned9tgwhl4q99n9s5ppcw24nzw3zeqpp5002kd3ktym67du86kj665fgaev7ka8ys7j5yz5fg686lr5e2gfkshp5dkk27nnuax05az3pk2r6ytxtvwn5j4xzsq9ajprhc7crjkmgvr3qxqyjw5qcqpjrzjqtzxvfsuxe4l92pf97tt4rcgpy2xalkmlwexh899wqxf83l8nwv4xzh0gvqq89qqqqqqqqlgqqqqq0gqvs9qxpqysgqx5mz04wd7kqu5zhhel9enr036hjrp4gga0nz084p2asjl36a0zmrk6mhqa249zsgqref2rlvhffm73u7rxgr47gden6rugup4ksvpzsqvds4pz"

    /** A host that already knows both providers, so receipts are validated on the spot. */
    private fun knownProviders(testScope: CoroutineScope? = null) =
        object : LocalCacheHost by LocalCacheHost.Default {
            override val scope: CoroutineScope get() = testScope ?: LocalCacheHost.Default.scope

            override fun lnurlEndpoint(lnurlpUrl: String): LnurlEndpointInfo? =
                when (lnurlpUrl) {
                    LnurlForm.toUrl(bobsLud16) -> LnurlEndpointInfo(bobsProvider.pubKey, true)
                    LnurlForm.toUrl(mallorysLud16) -> LnurlEndpointInfo(mallorysProvider.pubKey, true)
                    else -> null
                }
        }

    private fun newCache() =
        EventCache().also {
            it.appHost = knownProviders()
            it.lnurlEndpointResolver = LnurlEndpointResolver { null }
        }

    private suspend fun EventCache.profile(
        who: NostrSignerInternal,
        lud16: String?,
    ) {
        val content = if (lud16 == null) "{\"name\":\"x\"}" else "{\"name\":\"x\",\"lud16\":\"$lud16\"}"
        justConsume(who.sign<MetadataEvent>(1_000, MetadataEvent.KIND, emptyArray(), content), null, true)
    }

    private suspend fun bobsNote(): TextNoteEvent = bob.sign(1_000, TextNoteEvent.KIND, emptyArray(), "hi")

    private suspend fun zapRequest(
        from: NostrSignerInternal,
        e: HexKey?,
        p: HexKey,
        createdAt: Long = 1_100,
    ): ZapRequestEvent =
        from.sign(
            createdAt,
            ZapRequestEvent.KIND,
            listOfNotNull(
                e?.let { arrayOf("e", it) },
                arrayOf("p", p),
                arrayOf("amount", "100000000"),
                arrayOf("relays", "wss://relay.example.com/"),
            ).toTypedArray(),
            "",
        )

    private suspend fun receipt(
        signedBy: NostrSignerInternal,
        request: ZapRequestEvent,
        e: HexKey?,
        p: HexKey,
        createdAt: Long = 1_200,
    ): ZapReceiptEvent =
        signedBy.sign(
            createdAt,
            ZapReceiptEvent.KIND,
            listOfNotNull(
                e?.let { arrayOf("e", it) },
                arrayOf("p", p),
                arrayOf("bolt11", invoice),
                arrayOf("description", request.toJson()),
            ).toTypedArray(),
            "",
        )

    private fun Note.creditedReceipts() = zaps.values.filterNotNull().map { it.idHex }

    @Test
    fun aGenuineReceiptIsCredited() =
        runTest {
            val cache = newCache()
            cache.profile(bob, bobsLud16)
            val note = bobsNote().also { cache.justConsume(it, null, true) }

            val genuine = receipt(bobsProvider, zapRequest(alice, note.id, bob.pubKey), note.id, bob.pubKey)
            cache.justConsume(genuine, null, true)

            assertEquals(listOf(genuine.id), cache.getNoteIfExists(note.id)!!.creditedReceipts())
            assertEquals(100_000, cache.getNoteIfExists(note.id)!!.zapsAmount.toInt())
        }

    @Test
    fun aReceiptThatPaysSomeoneElseThanItsRequestNamesIsDropped() =
        runTest {
            val cache = newCache()
            cache.profile(bob, bobsLud16)
            cache.profile(mallory, mallorysLud16)
            val note = bobsNote().also { cache.justConsume(it, null, true) }

            // A real zap request to bob, wrapped in a receipt that names mallory (her provider signs).
            val forged = receipt(mallorysProvider, zapRequest(alice, note.id, bob.pubKey), note.id, mallory.pubKey)
            cache.justConsume(forged, null, true)

            assertTrue(cache.getNoteIfExists(note.id)!!.creditedReceipts().isEmpty())
            assertNull(cache.getNoteIfExists(forged.id)?.event, "an unbound receipt is not shown")
        }

    @Test
    fun aReceiptForAnotherNoteThanItsRequestIsDropped() =
        runTest {
            val cache = newCache()
            cache.profile(bob, bobsLud16)
            val note = bobsNote().also { cache.justConsume(it, null, true) }
            val otherNote = bob.sign<TextNoteEvent>(1_001, TextNoteEvent.KIND, emptyArray(), "other").also { cache.justConsume(it, null, true) }

            // bob's provider really signed a zap of otherNote; the copy points its `e` at note.
            val moved = receipt(bobsProvider, zapRequest(alice, otherNote.id, bob.pubKey), note.id, bob.pubKey)
            cache.justConsume(moved, null, true)

            assertTrue(cache.getNoteIfExists(note.id)!!.creditedReceipts().isEmpty())
        }

    @Test
    fun aSelfPaidZapTaggingSomeoneElsesNoteIsNotThatNotesZap() =
        runTest {
            val cache = newCache()
            cache.profile(bob, bobsLud16)
            cache.profile(mallory, mallorysLud16)
            val note = bobsNote().also { cache.justConsume(it, null, true) }

            // Mallory pays her own wallet, "zapping" bob's note (or poll) with a request that names her.
            val selfPaid = receipt(mallorysProvider, zapRequest(mallory, note.id, mallory.pubKey), note.id, mallory.pubKey)
            cache.justConsume(selfPaid, null, true)

            assertTrue(cache.getNoteIfExists(note.id)!!.creditedReceipts().isEmpty())
            assertEquals(0, cache.getNoteIfExists(note.id)!!.zapsAmount.toInt())
        }

    @Test
    fun aRecipientWithoutAKnownLightningAddressIsNotCredited() =
        runTest {
            val cache = newCache()
            cache.profile(bob, null)
            val note = bobsNote().also { cache.justConsume(it, null, true) }

            val unverifiable = receipt(mallory, zapRequest(alice, note.id, bob.pubKey), note.id, bob.pubKey)
            cache.justConsume(unverifiable, null, true)

            assertTrue(cache.getNoteIfExists(note.id)!!.creditedReceipts().isEmpty())
            assertNull(cache.getNoteIfExists(unverifiable.id)?.event, "an unvalidated receipt is not shown")
        }

    @Test
    fun aProviderWithoutANostrPubkeyVouchesForNothing() =
        runTest {
            val cache = newCache()
            cache.appHost =
                object : LocalCacheHost by LocalCacheHost.Default {
                    override fun lnurlEndpoint(lnurlpUrl: String) = LnurlEndpointInfo(nostrPubkey = null, allowsNostr = false)
                }
            cache.profile(bob, bobsLud16)
            val note = bobsNote().also { cache.justConsume(it, null, true) }

            val anyone = receipt(mallory, zapRequest(alice, note.id, bob.pubKey), note.id, bob.pubKey)
            cache.justConsume(anyone, null, true)

            assertTrue(cache.getNoteIfExists(note.id)!!.creditedReceipts().isEmpty())
        }

    @Test
    fun aForgedReceiptCannotTakeTheGenuineOnesSlot() =
        runTest {
            val cache = newCache()
            cache.profile(bob, bobsLud16)
            val note = bobsNote().also { cache.justConsume(it, null, true) }
            val request = zapRequest(alice, note.id, bob.pubKey)

            // The same zap request, re-wrapped by a key that is not bob's provider, arrives first.
            val forged = receipt(mallory, request, note.id, bob.pubKey, createdAt = 1_150)
            cache.justConsume(forged, null, true)
            val genuine = receipt(bobsProvider, request, note.id, bob.pubKey)
            cache.justConsume(genuine, null, true)

            assertEquals(listOf(genuine.id), cache.getNoteIfExists(note.id)!!.creditedReceipts())
        }

    @Test
    fun aReceiptThatArrivesBeforeItsNoteIsCreditedOnceTheNoteShowsItsAuthor() =
        runTest {
            val cache = newCache()
            cache.profile(bob, bobsLud16)
            cache.profile(mallory, mallorysLud16)
            val note = bobsNote()

            val genuine = receipt(bobsProvider, zapRequest(alice, note.id, bob.pubKey), note.id, bob.pubKey)
            val selfPaid = receipt(mallorysProvider, zapRequest(mallory, note.id, mallory.pubKey, createdAt = 1_101), note.id, mallory.pubKey)
            cache.justConsume(genuine, null, true)
            cache.justConsume(selfPaid, null, true)
            assertTrue(cache.getNoteIfExists(note.id)!!.creditedReceipts().isEmpty(), "nothing to judge by before the note loads")

            cache.justConsume(note, null, true)

            assertEquals(listOf(genuine.id), cache.getNoteIfExists(note.id)!!.creditedReceipts())
        }

    @Test
    fun aHintedAuthorDoesNotLetASelfPaidZapLandBeforeTheNoteLoads() =
        runTest {
            val cache = newCache()
            cache.profile(bob, bobsLud16)
            cache.profile(mallory, mallorysLud16)
            val note = bobsNote()

            // Before bob's note loads, an `e` tag Mallory wrote hints that she is its author.
            cache.getOrCreateNote(ETag(note.id, null, mallory.pubKey))
            assertEquals(mallory.pubKey, cache.getNoteIfExists(note.id)!!.author?.pubkeyHex)

            val selfPaid = receipt(mallorysProvider, zapRequest(mallory, note.id, mallory.pubKey), note.id, mallory.pubKey)
            cache.justConsume(selfPaid, null, true)
            cache.justConsume(note, null, true)

            assertTrue(cache.getNoteIfExists(note.id)!!.creditedReceipts().isEmpty(), "a hint says nothing about who wrote the note")
        }

    @Test
    fun aReceiptThatArrivesBeforeTheRecipientsProfileIsCreditedOnceTheProfileLoads() =
        runTest {
            val cache = newCache()
            val note = bobsNote().also { cache.justConsume(it, null, true) }

            val genuine = receipt(bobsProvider, zapRequest(alice, note.id, bob.pubKey), note.id, bob.pubKey)
            cache.justConsume(genuine, null, true)
            assertTrue(cache.getNoteIfExists(note.id)!!.creditedReceipts().isEmpty(), "no lightning address to check it against yet")

            // Relays don't send the receipt again once the subscription is past EOSE.
            cache.profile(bob, bobsLud16)

            assertEquals(listOf(genuine.id), cache.getNoteIfExists(note.id)!!.creditedReceipts())
        }

    @Test
    fun aReceiptThatFailsLaterValidationNeverReachesObservers() =
        runTest {
            val cache = EventCache()
            // Bob's provider isn't known yet: the lookup runs on this test's scheduler and answers
            // with someone else's key, so the receipt fails.
            cache.appHost =
                knownProviders(this).let { known ->
                    object : LocalCacheHost by known {
                        override fun lnurlEndpoint(lnurlpUrl: String): LnurlEndpointInfo? = null
                    }
                }
            cache.lnurlEndpointResolver = LnurlEndpointResolver { LnurlEndpointInfo(mallorysProvider.pubKey, true) }
            cache.profile(bob, bobsLud16)
            val note = bobsNote().also { cache.justConsume(it, null, true) }

            val seen = mutableListOf<Event>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                cache.observeNewEvents<Event>(Filter(kinds = listOf(ZapReceiptEvent.KIND))).collect { seen += it }
            }

            val receipt = receipt(bobsProvider, zapRequest(alice, note.id, bob.pubKey), note.id, bob.pubKey)
            cache.justConsume(receipt, null, true)
            advanceUntilIdle()

            assertTrue(seen.isEmpty(), "a receipt is announced (and pushed) only after it validates")
            assertNull(cache.getNoteIfExists(receipt.id)?.event)
            assertTrue(cache.getNoteIfExists(note.id)!!.creditedReceipts().isEmpty())
        }

    @Test
    fun aReceiptThatPassesLaterValidationIsCreditedAndAnnounced() =
        runTest {
            val cache = EventCache()
            cache.appHost =
                knownProviders(this).let { known ->
                    object : LocalCacheHost by known {
                        override fun lnurlEndpoint(lnurlpUrl: String): LnurlEndpointInfo? = null
                    }
                }
            cache.lnurlEndpointResolver = LnurlEndpointResolver { LnurlEndpointInfo(bobsProvider.pubKey, true) }
            cache.profile(bob, bobsLud16)
            val note = bobsNote().also { cache.justConsume(it, null, true) }

            val seen = mutableListOf<Event>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                cache.observeNewEvents<Event>(Filter(kinds = listOf(ZapReceiptEvent.KIND))).collect { seen += it }
            }

            val receipt = receipt(bobsProvider, zapRequest(alice, note.id, bob.pubKey), note.id, bob.pubKey)
            cache.justConsume(receipt, null, true)
            advanceUntilIdle()

            assertEquals(listOf(receipt.id), seen.map { it.id })
            assertNotNull(cache.getNoteIfExists(receipt.id)?.event)
            assertEquals(listOf(receipt.id), cache.getNoteIfExists(note.id)!!.creditedReceipts())
        }

    @Test
    fun claimedNutzapAmountsStayOutOfTheZapTotal() =
        runTest {
            val cache = newCache()
            val note = bobsNote().also { cache.justConsume(it, null, true) }
            val target = cache.getNoteIfExists(note.id)!!

            val source = cache.getOrCreateNote("ab".repeat(32))
            source.loadEvent(alice.sign<TextNoteEvent>(1_300, TextNoteEvent.KIND, emptyArray(), "nutzap stand-in"), cache.getOrCreateUser(alice.pubKey), listOf(target))
            target.addNutzap(source, Long.MAX_VALUE)

            assertEquals(1, target.nutzaps.size, "still listed")
            assertEquals(0, target.zapsAmount.toInt())
        }
}
