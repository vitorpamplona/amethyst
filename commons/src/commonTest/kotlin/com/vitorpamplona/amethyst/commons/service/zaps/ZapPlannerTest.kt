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
package com.vitorpamplona.amethyst.commons.service.zaps

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent
import com.vitorpamplona.quartz.nip57Zaps.tags.ZapRelaysTag
import com.vitorpamplona.quartz.nip75ZapGoals.ZapGoalEvent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The one zap path the app and amy share: who is paid, how much each, where the receipt goes, what the request says. */
class ZapPlannerTest {
    private val author = NostrSignerInternal(KeyPair())
    private val sender = NostrSignerInternal(KeyPair())
    private val splitA = KeyPair().pubKey.toHexKey()
    private val splitB = KeyPair().pubKey.toHexKey()

    private fun url(name: String): NormalizedRelayUrl = RelayUrlNormalizer.normalizeOrNull("wss://$name.example.com")!!

    private class FakeZapContext(
        override val signer: NostrSigner,
        val lnAddresses: Map<HexKey, String> = emptyMap(),
        val offers: Map<HexKey, String> = emptyMap(),
        val inboxes: Map<HexKey, Set<NormalizedRelayUrl>> = emptyMap(),
        val own: Set<NormalizedRelayUrl> = emptySet(),
        val groupHosts: Set<NormalizedRelayUrl> = emptySet(),
    ) : ZapContext {
        val lookups = mutableListOf<HexKey>()

        override suspend fun ownInboxRelays() = own

        override suspend fun relayGroupHostsFor(event: Event) = groupHosts

        override suspend fun lnAddressOf(pubKey: HexKey): String? {
            lookups += pubKey
            return lnAddresses[pubKey]
        }

        override suspend fun bolt12OfferOf(pubKey: HexKey) = offers[pubKey]

        override suspend fun inboxRelaysOf(pubKey: HexKey) = inboxes[pubKey].orEmpty()
    }

    private suspend fun note(vararg tags: Array<String>): Event = author.sign<TextNoteEvent>(1_700_000_000L, TextNoteEvent.KIND, arrayOf(*tags), "hello")

    private fun ZapRequestEvent.relaySet() = tags.firstNotNullOfOrNull(ZapRelaysTag::parse).orEmpty().toSet()

    private fun ZapRequestEvent.tag(name: String) = tags.firstOrNull { it.getOrNull(0) == name }

    @Test
    fun shareMillisatsSplitsByWeightInWholeSats() {
        val a = ZapPlanner.shareMillisats(10_000L, 1.0, 4.0)
        val b = ZapPlanner.shareMillisats(10_000L, 3.0, 4.0)
        assertEquals(0L, a % 1000)
        assertEquals(0L, b % 1000)
        assertTrue(a + b in 9_000L..11_000L)
        assertEquals(0L, ZapPlanner.shareMillisats(1_000L, 1.0, 0.0))
        assertEquals(1_000L, ZapPlanner.shareMillisats(1_234L, 1.0, 1.0))
    }

    @Test
    fun noSplitsPaysTheAuthor() =
        runTest {
            val ctx = FakeZapContext(sender, lnAddresses = mapOf(author.pubKey to "author@wallet.example"))
            val recipients = ZapPlanner.recipients(note(), ctx)
            assertEquals(listOf(ZapPlanner.Recipient(author.pubKey, "author@wallet.example")), recipients)
        }

    @Test
    fun anAuthorWithoutAnAddressStaysListedButIsNotPlanned() =
        runTest {
            val ctx = FakeZapContext(sender)
            val event = note()
            val recipients = ZapPlanner.recipients(event, ctx)
            assertEquals(1, recipients.size)
            assertNull(recipients[0].lnAddress)
            val planned = ZapPlanner.planEventZap(ctx, event, recipients, 1_000_000L, "", ZapReceiptEvent.ZapType.PUBLIC)
            assertTrue(planned.isEmpty())
        }

    @Test
    fun lnAddressOnlySplitsArePaidWithoutALookup() =
        runTest {
            val ctx = FakeZapContext(sender)
            val event = note(arrayOf("zap", "carol@damus.io"), arrayOf("zap", "dave@wallet.io"))
            val recipients = ZapPlanner.recipients(event, ctx)
            assertTrue(ctx.lookups.isEmpty())
            assertEquals(setOf("carol@damus.io", "dave@wallet.io"), recipients.map { it.lnAddress }.toSet())
            assertTrue(recipients.all { it.pubKey == null })

            val planned = ZapPlanner.planEventZap(ctx, event, recipients, 10_000_000L, "hi", ZapReceiptEvent.ZapType.PUBLIC)
            assertEquals(2, planned.size)
            // A split with no pubkey still zaps the event; the request names no `p` but the author's.
            planned.forEach { assertNotNull(it.request) }
        }

    @Test
    fun pubkeySplitsKeepTheirWeightsAndNeverFallBackToTheAuthor() =
        runTest {
            val ctx = FakeZapContext(sender, lnAddresses = mapOf(splitA to "a@wallet.example", author.pubKey to "author@wallet.example"))
            val event = note(arrayOf("zap", splitA, "", "2"), arrayOf("zap", splitB, "", "3"))
            val recipients = ZapPlanner.recipients(event, ctx)
            assertEquals(listOf(2.0, 3.0), recipients.map { it.weight })
            assertEquals(listOf("a@wallet.example", null), recipients.map { it.lnAddress })

            val planned = ZapPlanner.planEventZap(ctx, event, recipients, 10_000_000L, "", ZapReceiptEvent.ZapType.PUBLIC, totalWeight = 5.0)
            assertEquals(1, planned.size)
            assertEquals(splitA, planned[0].recipient.pubKey)
            assertEquals(4_000_000L, planned[0].amountMillisats, "2 of 5 shares of 10k sats")
        }

    @Test
    fun receiptsGoToTheSendersInboxNotTheOutbox() =
        runTest {
            val ctx =
                FakeZapContext(
                    sender,
                    lnAddresses = mapOf(author.pubKey to "author@wallet.example"),
                    own = setOf(url("my-inbox")),
                    inboxes = mapOf(author.pubKey to setOf(url("author-inbox"))),
                )
            val event = note()
            val request = ZapPlanner.eventZapRequest(ctx, event, author.pubKey, 21_000L, "author@wallet.example", "gm", ZapReceiptEvent.ZapType.PUBLIC)!!
            assertEquals(setOf(url("my-inbox"), url("author-inbox")), request.relaySet())
            assertEquals(sender.pubKey, request.pubKey)
            assertEquals("21000", request.tag("amount")?.get(1))
            assertEquals(ZapPlanner.lnurlTagFor("author@wallet.example"), request.tag("lnurl")?.get(1))
            assertTrue(request.tag("lnurl")!![1].startsWith("lnurl1"))
        }

    @Test
    fun aGroupMessagesReceiptGoesToTheGroupsHosts() =
        runTest {
            val ctx = FakeZapContext(sender, own = setOf(url("my-inbox")), groupHosts = setOf(url("group-host")))
            val relays = ZapPlanner.eventReceiptRelays(note(), null, ctx)
            assertEquals(setOf(url("group-host")), relays)
        }

    @Test
    fun aPollVoteCarriesItsOption() =
        runTest {
            val ctx = FakeZapContext(sender)
            val request = ZapPlanner.eventZapRequest(ctx, note(), null, 1_000L, null, "", ZapReceiptEvent.ZapType.PUBLIC, pollOption = 2)!!
            assertEquals("2", request.tag("poll_option")?.get(1))
            assertNull(request.tag("lnurl"))
        }

    @Test
    fun aNonZapSignsNoRequest() =
        runTest {
            val ctx = FakeZapContext(sender)
            assertNull(ZapPlanner.eventZapRequest(ctx, note(), null, 1_000L, "a@b.com", "", ZapReceiptEvent.ZapType.NONZAP))
            assertNull(ZapPlanner.profileZapRequest(ctx, author.pubKey, 1_000L, "a@b.com", "", ZapReceiptEvent.ZapType.NONZAP))
        }

    @Test
    fun anAnonymousZapIsNotSignedByTheSender() =
        runTest {
            val ctx = FakeZapContext(sender)
            val request = ZapPlanner.profileZapRequest(ctx, author.pubKey, 1_000L, "a@b.com", "", ZapReceiptEvent.ZapType.ANONYMOUS)!!
            assertTrue(request.pubKey != sender.pubKey)
            assertNotNull(request.tag("anon"))
        }

    @Test
    fun aProfileZapsReceiptGoesToBothInboxes() =
        runTest {
            val ctx = FakeZapContext(sender, own = setOf(url("my-inbox")), inboxes = mapOf(author.pubKey to setOf(url("their-inbox"))))
            val request = ZapPlanner.profileZapRequest(ctx, author.pubKey, 5_000L, "a@b.com", "", ZapReceiptEvent.ZapType.PUBLIC)!!
            assertEquals(setOf(url("my-inbox"), url("their-inbox")), request.relaySet())
            assertNull(request.tag("e"))
            assertEquals(author.pubKey, request.tag("p")?.get(1))
        }

    @Test
    fun aGoalsOwnRelaysGetTheReceipt() =
        runTest {
            val goal = author.sign(ZapGoalEvent.build("Roof", 21_000L, listOf(url("goal"))))
            val ctx = FakeZapContext(sender, own = setOf(url("mine")), inboxes = mapOf(author.pubKey to setOf(url("theirs"))))
            assertEquals(setOf(url("goal"), url("mine"), url("theirs")), ZapPlanner.eventReceiptRelays(goal, author.pubKey, ctx))
        }
}
