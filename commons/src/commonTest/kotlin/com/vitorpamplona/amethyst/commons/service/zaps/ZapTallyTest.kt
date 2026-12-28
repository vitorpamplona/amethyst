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
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip61Nutzaps.nutzap.NutzapEvent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** What a total is made of: one entry per payment, and only the ones something vouches for. */
class ZapTallyTest {
    private val signer = NostrSignerInternal(KeyPair())
    private val alice = KeyPair().pubKey.toHexKey()
    private val bob = KeyPair().pubKey.toHexKey()

    private suspend fun entry(
        sats: Long,
        sender: HexKey?,
        standing: ZapStanding = ZapStanding.VERIFIED,
        at: Long = 1_700_000_000L,
        payment: String? = null,
        rail: ZapRail = ZapRail.LIGHTNING,
    ): ZapEntry {
        val event: Event = signer.sign<TextNoteEvent>(at, TextNoteEvent.KIND, arrayOf(arrayOf("n", "$sats$at$payment$standing")), "")
        return ZapEntry(event, rail, sender, null, sats * 1000, null, standing, paymentId = payment ?: event.id)
    }

    @Test
    fun onlyVouchedZapsAddUpAndForgedOnesAreNumbered() =
        runTest {
            val tally =
                ZapTally.of(
                    listOf(
                        entry(21, alice),
                        entry(5, bob, ZapStanding.CLAIMED, rail = ZapRail.NUTZAP),
                        entry(1_000, bob, ZapStanding.PENDING, rail = ZapRail.ONCHAIN),
                        entry(2_000, bob, ZapStanding.UNVERIFIABLE),
                        entry(9_000, bob, ZapStanding.FORGED),
                    ),
                )
            assertEquals(26_000L, tally.totalMillisats)
            assertEquals(4, tally.zaps.size)
            assertEquals(1, tally.forged)
        }

    @Test
    fun onePaymentCountsOnceAndKeepsItsBestStanding() =
        runTest {
            val tally = ZapTally.of(listOf(entry(21, alice, ZapStanding.UNVERIFIABLE, payment = "lnbc1"), entry(21, alice, payment = "lnbc1")))
            assertEquals(ZapStanding.VERIFIED, tally.zaps.single().standing)
            assertEquals(21_000L, tally.totalMillisats)
            // The same id on another rail is another payment.
            assertEquals(2, ZapTally.of(listOf(entry(21, alice, payment = "x"), entry(21, alice, payment = "x", rail = ZapRail.ONCHAIN))).zaps.size)
        }

    @Test
    fun sendersAreRankedAndHiddenOnesLeftOut() =
        runTest {
            val senders = ZapTally.of(listOf(entry(10, alice), entry(30, bob), entry(25, alice, at = 1_700_000_001L), entry(500, null))).bySender()
            assertEquals(listOf(alice, bob), senders.map { it.sender })
            assertEquals("35", senders.first().amount.toString())
        }

    @Test
    fun zapsAfterAGoalClosedDoNotCount() =
        runTest {
            val tally = ZapTally.of(listOf(entry(10, alice, at = 100), entry(20, alice, at = 101))).until(100)
            assertEquals(10_000L, tally.totalMillisats)
        }

    @Test
    fun aNoteIsAskedForByIdOnly() =
        runTest {
            val filters = ZapTally.filtersFor(entry(1, null).event, limit = 5)
            assertEquals(1, filters.size)
            assertTrue(filters.single().tags!!.containsKey("e"))
        }

    @Test
    fun aClaimTooLargeToCountDoesNotTurnTheTotalNegative() =
        runTest {
            val judge = ZapJudge({ ZapReceiptCheck.Verdict.Unverifiable("not asked") }, onchain = null, openPrivate = { null })
            val proof = """{"id":"00","amount":${Long.MAX_VALUE},"secret":"s","C":"02"}"""
            val nutzaps =
                listOf(1L, 2L).map { at ->
                    val event: Event = signer.sign<NutzapEvent>(1_700_000_000L + at, NutzapEvent.KIND, arrayOf(arrayOf("proof", proof), arrayOf("p", bob)), "")
                    assertNotNull(judge.judge(event))
                }
            assertEquals(listOf(Long.MAX_VALUE, Long.MAX_VALUE), nutzaps.map { it.amountMillisats })
            assertEquals(Long.MAX_VALUE, ZapTally.of(nutzaps).totalMillisats)
        }
}
