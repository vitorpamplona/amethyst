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

import com.vitorpamplona.amethyst.commons.feeds.AdditiveFeedFilter
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.notifications.CardFeedContentState
import com.vitorpamplona.amethyst.commons.notifications.MultiSetCard
import com.vitorpamplona.amethyst.commons.service.lnurl.HttpLnurlEndpointResolver
import com.vitorpamplona.amethyst.commons.service.lnurl.LnurlHttpResponse
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent
import com.vitorpamplona.quartz.nip57Zaps.validate.LnurlEndpointCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * Receipts wait for their recipient's LNURL provider. All of one person's wait on the same request,
 * so when it failed, hung, or the provider had changed its key, all their zaps were lost until the
 * app restarted.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class EventCacheLateZapCreditTest {
    private fun signer(i: Int) = NostrSignerInternal(KeyPair("%064x".format(i).hexToByteArray()))

    private val bob = signer(2)
    private val alice = signer(3)
    private val provider = signer(4)
    private val newProvider = signer(5)

    // Mainnet 100,000 sat invoice, from LnInvoiceUtilTest.
    private val invoice =
        "lnbc1m1pjt9u0qsp553q90pj5mafzv20w45eqavned9tgwhl4q99n9s5ppcw24nzw3zeqpp5002kd3ktym67du86kj665fgaev7ka8ys7j5yz5fg686lr5e2gfkshp5dkk27nnuax05az3pk2r6ytxtvwn5j4xzsq9ajprhc7crjkmgvr3qxqyjw5qcqpjrzjqtzxvfsuxe4l92pf97tt4rcgpy2xalkmlwexh899wqxf83l8nwv4xzh0gvqq89qqqqqqqqlgqqqqq0gqvs9qxpqysgqx5mz04wd7kqu5zhhel9enr036hjrp4gga0nz084p2asjl36a0zmrk6mhqa249zsgqref2rlvhffm73u7rxgr47gden6rugup4ksvpzsqvds4pz"

    @BeforeTest
    @AfterTest
    fun clear() = LnurlEndpointCache.clear()

    private inner class Inbox(
        test: TestScope,
        answer: suspend (call: Int) -> LnurlHttpResponse,
    ) {
        var calls = 0
        val cache =
            EventCache().also {
                it.attachShell(
                    object : LocalCacheHost by LocalCacheHost {
                        override val scope = test.backgroundScope

                        override fun lnurlEndpoint(lnurlpUrl: String) = LnurlEndpointCache.get(lnurlpUrl)
                    },
                    HttpLnurlEndpointResolver { answer(++calls) },
                )
            }
        lateinit var post: Note
        val receipts = mutableListOf<Note>()

        suspend fun open() =
            apply {
                cache.justConsume(bob.sign<MetadataEvent>(1_000, MetadataEvent.KIND, emptyArray(), "{\"lud16\":\"bob@example.com\"}"), null, true)
                val event = bob.sign<TextNoteEvent>(1_000, TextNoteEvent.KIND, emptyArray(), "hi")
                post = cache.getOrCreateNote(event.id)
                cache.justConsume(event, null, true)
            }

        suspend fun receive(
            count: Int,
            from: Int = 0,
            signer: NostrSignerInternal = provider,
        ) = repeat(count) { i ->
            val request =
                alice.sign<ZapRequestEvent>(
                    1_100L + from + i,
                    ZapRequestEvent.KIND,
                    arrayOf(arrayOf("e", post.idHex), arrayOf("p", bob.pubKey), arrayOf("amount", "100000000")),
                    "",
                )
            val receipt =
                signer.sign<ZapReceiptEvent>(
                    1_200L + from + i,
                    ZapReceiptEvent.KIND,
                    arrayOf(arrayOf("e", post.idHex), arrayOf("p", bob.pubKey), arrayOf("bolt11", invoice), arrayOf("description", request.toJson())),
                    "",
                )
            receipts += cache.getOrCreateNote(receipt.id)
            cache.justConsume(receipt, null, true)
        }

        fun credited() = post.zaps.values.count { it != null }
    }

    private fun says(signer: NostrSignerInternal) = LnurlHttpResponse(200, "", "{\"allowsNostr\":true,\"nostrPubkey\":\"${signer.pubKey}\"}")

    @Test
    fun aFailedLookupIsRetriedAndCreditsEveryReceiptThatWaited() =
        runTest {
            val inbox = Inbox(this) { call -> if (call == 1) throw IOException("timeout") else says(provider) }.open()
            inbox.receive(20)
            runCurrent()
            assertEquals(0, inbox.credited())

            advanceTimeBy(6.seconds)
            assertEquals(20, inbox.credited())
            assertEquals(2, inbox.calls)
        }

    @Test
    fun aLookupThatNeverAnswersIsCutOffAndRetried() =
        runTest {
            val inbox = Inbox(this) { call -> if (call == 1) awaitCancellation() else says(provider) }.open()
            inbox.receive(20)
            runCurrent()
            inbox.receive(20, from = 100)
            advanceTimeBy(HttpLnurlEndpointResolver.FETCH_TIMEOUT + 6.seconds)

            assertEquals(40, inbox.credited())
            assertEquals(2, inbox.calls)
        }

    @Test
    fun anErrorAnswerIsNotTakenForAProviderWithoutAKey() =
        runTest {
            val inbox = Inbox(this) { call -> if (call == 1) LnurlHttpResponse(200, "", "{\"status\":\"ERROR\",\"reason\":\"busy\"}") else says(provider) }.open()
            inbox.receive(1, signer = alice)
            advanceTimeBy(6.seconds)

            assertEquals(2, inbox.calls)
            assertEquals(0, inbox.credited(), "the forged receipt is judged by the real key")
        }

    @Test
    fun aDeadProviderIsNotAskedForeverAndTheNextReceiptBringsTheOthersBack() =
        runTest {
            var down = true
            val inbox = Inbox(this) { if (down) throw IOException("down") else says(provider) }.open()
            inbox.receive(3)
            advanceTimeBy(2.hours)
            val calls = inbox.calls
            assertEquals(6, calls)
            advanceTimeBy(24.hours)
            assertEquals(calls, inbox.calls)

            down = false
            inbox.receive(1, from = 100)
            runCurrent()
            assertEquals(4, inbox.credited())
        }

    @Test
    fun aNewReceiptDuringALongPauseAsksAgain() =
        runTest {
            var down = true
            val inbox = Inbox(this) { if (down) throw IOException("down") else says(provider) }.open()
            inbox.receive(1)
            advanceTimeBy(5.minutes)
            down = false
            inbox.receive(1, from = 100)
            runCurrent()
            assertEquals(2, inbox.credited())
        }

    @Test
    fun aProviderThatChangedItsKeyIsAskedAgain() =
        runTest {
            val inbox = Inbox(this) { call -> says(if (call == 1) provider else newProvider) }.open()
            inbox.receive(1)
            runCurrent()
            inbox.receive(20, from = 100, signer = newProvider)
            runCurrent()

            assertEquals(21, inbox.credited())
            assertEquals(2, inbox.calls)
        }

    @Test
    fun forgedReceiptsAreDroppedWithOneCheck() =
        runTest {
            val inbox = Inbox(this) { says(provider) }.open()
            inbox.receive(1)
            runCurrent()
            inbox.receive(20, from = 100, signer = alice)
            runCurrent()
            inbox.receive(20, from = 200, signer = alice)
            runCurrent()

            assertEquals(1, inbox.credited())
            assertEquals(2, inbox.calls)
            assertTrue(inbox.receipts.drop(1).all { it.event == null })
        }

    private class Receipts(
        val all: () -> List<Note>,
    ) : AdditiveFeedFilter<Note>() {
        override fun feedKey(): Any = "receipts"

        override fun limit() = 100

        override fun feed() = all()

        override fun applyFilter(newItems: Set<Note>) = newItems

        override fun sort(items: Set<Note>) = items.toList()
    }

    @Test
    fun aZapCreditedAfterTheFeedWasBuiltGetsItsCard() =
        runTest {
            val inbox = Inbox(this) { call -> if (call == 1) throw IOException("timeout") else says(provider) }.open()
            inbox.receive(2)
            runCurrent()

            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                // A mention the feed can show at once, so the first build counts as done.
                val mention = inbox.cache.getOrCreateNote("%064x".format(77)).also { it.event = TextNoteEvent(it.idHex, alice.pubKey, 1_000, emptyArray(), "hey", "0".repeat(128)) }
                val feed = CardFeedContentState(Receipts { inbox.receipts + mention }, scope)

                fun zaps() = feed.visibleNotes().filterIsInstance<MultiSetCard>().sumOf { it.zapEvents.size }

                // Blocks: suspending would let the test's clock run on to the retry.
                fun waitUntil(ready: () -> Boolean) {
                    val deadline = System.nanoTime() + 20.seconds.inWholeNanoseconds
                    while (!ready()) {
                        check(System.nanoTime() < deadline) { "timed out" }
                        Thread.sleep(20)
                    }
                }

                feed.refresh()
                waitUntil { feed.visibleNotes().isNotEmpty() }
                assertEquals(0, zaps())

                val late = mutableSetOf<Note>()
                backgroundScope.launchCollect(inbox.cache, late)
                runCurrent()
                advanceTimeBy(6.seconds)
                assertEquals(inbox.receipts.toSet(), late.toSet())

                feed.updateFeedWith(late)
                waitUntil { zaps() == 2 }
            } finally {
                scope.cancel()
            }
        }

    private fun CoroutineScope.launchCollect(
        cache: EventCache,
        into: MutableSet<Note>,
    ) = launch { cache.lateZapCredits.collect { into += it } }
}
