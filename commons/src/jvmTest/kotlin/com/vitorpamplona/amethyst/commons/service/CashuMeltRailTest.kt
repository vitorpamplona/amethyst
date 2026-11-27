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
package com.vitorpamplona.amethyst.commons.service

import com.vitorpamplona.amethyst.commons.cashu.MeltFunding
import com.vitorpamplona.amethyst.commons.cashu.MeltSettlement
import com.vitorpamplona.amethyst.commons.cashu.MeltWallet
import com.vitorpamplona.amethyst.commons.cashu.ops.MeltAbortedException
import com.vitorpamplona.amethyst.commons.cashu.ops.MeltNotPaidException
import com.vitorpamplona.amethyst.commons.cashu.ops.MeltRecordAbortedException
import com.vitorpamplona.amethyst.commons.cashu.ops.MeltUnconfirmedException
import com.vitorpamplona.amethyst.commons.notices.CashuMeltNotice
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The cashu rail's decision table, the part a split's money depends on: which failure counts
 * as paid, which is only reported, and that a wallet that cannot fund the whole list melts
 * nothing. The wallet is a fake that answers as each case needs, so what is pinned here is
 * the rail's decisions alone.
 */
class CashuMeltRailTest {
    private data class Item(
        val invoice: String,
        val sats: Long,
    )

    /** A wallet with a fixed funding answer, whose melt of a given invoice fails, or never answers, as told. */
    private class FakeWallet(
        private val funding: MeltFunding,
        private val failures: Map<String, Throwable> = emptyMap(),
        private val stalled: Set<String> = emptySet(),
    ) : MeltWallet {
        val melted = mutableListOf<Pair<String, String>>()

        override fun planMeltFunding(amountsSats: List<Long>) = funding

        override suspend fun settle(
            mintUrl: String,
            invoice: String,
        ): MeltSettlement {
            if (invoice in stalled) awaitCancellation()
            failures[invoice]?.let { throw it }
            melted += mintUrl to invoice
            return MeltSettlement(preimage = "preimage-$invoice", paidAmount = 21, fees = 3)
        }
    }

    private class Harness(
        wallet: MeltWallet,
    ) {
        val settled = mutableListOf<Triple<Item, String?, Long>>()
        val reports = mutableListOf<Pair<Item?, CashuMeltNotice>>()
        var lastProgress = 0f

        val rail =
            CashuMeltRail<Item>(
                wallet = wallet,
                invoiceOf = { it.invoice },
                amountSatsOf = { it.sats },
                onSettled = { item, preimage, paidSats -> settled += Triple(item, preimage, paidSats) },
                onReport = { item, notice -> reports += item to notice },
            )

        suspend fun pay(items: List<Item>) = rail.pay(items) { lastProgress = it }
    }

    private fun item(
        invoice: String,
        sats: Long = 21,
    ) = Item(invoice, sats)

    private val threeItems = listOf(item("a"), item("b", 50), item("c", 100))
    private val twoMints = MeltFunding.Planned(mapOf("https://mint.a" to listOf(0, 2), "https://mint.b" to listOf(1)))

    @Test
    fun `every invoice melts at its planned mint and the rail reports each settlement`() =
        runBlocking {
            val wallet = FakeWallet(twoMints)
            val h = Harness(wallet)

            h.pay(threeItems)

            assertEquals(
                setOf("https://mint.a" to "a", "https://mint.b" to "b", "https://mint.a" to "c"),
                wallet.melted.toSet(),
            )
            assertEquals(setOf("a", "b", "c"), h.settled.map { it.first.invoice }.toSet())
            assertTrue(h.settled.all { it.second == "preimage-${it.first.invoice}" && it.third == 21L })
            assertEquals(1f, h.lastProgress)
            assertTrue(h.reports.isEmpty())
        }

    @Test
    fun `a melt that provably spent nothing is reported with the mint's reason, and the other lanes still settle`() =
        runBlocking {
            val refusal = CashuMeltNotice.Refused("Lightning payment failed")
            val h = Harness(FakeWallet(twoMints, failures = mapOf("b" to MeltNotPaidException(refusal))))

            h.pay(threeItems)

            assertEquals(setOf("a", "c"), h.settled.map { it.first.invoice }.toSet())
            // The lane's own reason, for the recipient it names; nothing is retried.
            assertEquals(listOf<Pair<Item?, CashuMeltNotice>>(item("b", 50) to refusal), h.reports)
            assertEquals(1f, h.lastProgress)
        }

    @Test
    fun `a melt that paid but could not be recorded counts as settled, with its own notice`() =
        runBlocking {
            val unrecorded = CashuMeltNotice.PaidUnrecorded(paidSats = 21)
            val h = Harness(FakeWallet(twoMints, failures = mapOf("b" to MeltRecordAbortedException(unrecorded, null))))

            h.pay(threeItems)

            // Paid without a receipt: the entry exists, so the zap shows and nothing pays twice.
            assertEquals(Triple(item("b", 50), null, 21L), h.settled.single { it.first.invoice == "b" })
            assertEquals(listOf<Pair<Item?, CashuMeltNotice>>(item("b", 50) to unrecorded), h.reports)
        }

    @Test
    fun `a melt the mint did not confirm is only reported`() =
        runBlocking {
            val unconfirmed = CashuMeltNotice.Unconfirmed("PENDING")
            val h = Harness(FakeWallet(twoMints, failures = mapOf("c" to MeltUnconfirmedException(unconfirmed, null))))

            h.pay(threeItems)

            assertEquals(setOf("a", "b"), h.settled.map { it.first.invoice }.toSet())
            assertEquals(listOf<Pair<Item?, CashuMeltNotice>>(item("c", 100) to unconfirmed), h.reports)
        }

    @Test
    fun `a denied swap is only reported, since the user said no`() =
        runBlocking {
            val aborted = CashuMeltNotice.Aborted(returnedSats = 64)
            val h = Harness(FakeWallet(twoMints, failures = mapOf("a" to MeltAbortedException(aborted, null))))

            h.pay(threeItems)

            assertEquals(setOf("b", "c"), h.settled.map { it.first.invoice }.toSet())
            assertEquals(listOf<Pair<Item?, CashuMeltNotice>>(item("a") to aborted), h.reports)
        }

    @Test
    fun `any other failure is reported with the notice it stands for`() =
        runBlocking {
            val h = Harness(FakeWallet(twoMints, failures = mapOf("a" to IllegalStateException("mint unreachable"))))

            h.pay(threeItems)

            assertEquals(1, h.reports.size)
            assertEquals(
                "a",
                h.reports
                    .single()
                    .first
                    ?.invoice,
            )
            assertTrue(
                h.reports
                    .single()
                    .second
                    .toString(),
                h.reports.single().second is CashuMeltNotice.Failed,
            )
            assertEquals(setOf("b", "c"), h.settled.map { it.first.invoice }.toSet())
        }

    @Test
    fun `a wallet that cannot fund every invoice melts nothing and says why`() =
        runBlocking {
            val wallet = FakeWallet(MeltFunding.TooShort(heldSats = 50))
            val h = Harness(wallet)

            h.pay(threeItems)

            assertTrue(wallet.melted.isEmpty())
            assertTrue(h.settled.isEmpty())
            // One report for the list, with what the mints hold against what the invoices ask.
            assertEquals(listOf<Pair<Item?, CashuMeltNotice>>(null to CashuMeltNotice.CannotFund(heldSats = 50, neededSats = 171)), h.reports)
            assertEquals(0f, h.lastProgress, 0f)
        }

    @Test
    fun `a wallet still starting reports the balance as unknown`() =
        runBlocking {
            val h = Harness(FakeWallet(MeltFunding.NotReady))

            h.pay(listOf(item("a")))

            assertEquals(listOf<Pair<Item?, CashuMeltNotice>>(null to CashuMeltNotice.CannotFund(heldSats = null, neededSats = 21)), h.reports)
        }

    @Test
    fun `cancelling the caller stops the rail without settling or reporting anything`() =
        runBlocking {
            val h = Harness(FakeWallet(twoMints, stalled = setOf("a", "b", "c")))

            val job = launch { h.pay(threeItems) }
            delay(100)
            job.cancelAndJoin()

            assertTrue(h.settled.isEmpty())
            assertTrue(h.reports.isEmpty())
        }

    @Test
    fun `nothing to pay asks the wallet nothing`() =
        runBlocking {
            val wallet = FakeWallet(twoMints)
            val h = Harness(wallet)

            h.pay(emptyList())

            assertTrue(wallet.melted.isEmpty())
            assertFalse(h.lastProgress != 0f)
        }
}
