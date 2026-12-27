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
package com.vitorpamplona.amethyst.commons.service.webln

import com.vitorpamplona.amethyst.commons.service.webln.WebLnOutcome.Declined
import com.vitorpamplona.amethyst.commons.service.webln.WebLnOutcome.Elsewhere
import com.vitorpamplona.amethyst.commons.service.webln.WebLnOutcome.Paid
import com.vitorpamplona.amethyst.commons.service.webln.WebLnOutcome.Unconfirmed
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class WebLnPaymentsTest {
    private class FakeWallet : WebLnBridge {
        var installed = true
        val enabling = CompletableDeferred<Unit>()
        val answers = mutableMapOf<String, CompletableDeferred<String>>()
        val sent = mutableListOf<String>()

        fun answer(invoice: String) = answers.getOrPut(invoice) { CompletableDeferred() }

        override fun isAvailable() = installed

        override suspend fun enable() = enabling.await()

        override suspend fun sendPayment(invoice: String): String {
            sent += invoice
            return answer(invoice).await()
        }
    }

    private val wallet = FakeWallet()
    private val outcomes = mutableListOf<WebLnOutcome>()

    private fun TestScope.payments() = WebLnPayments(wallet, backgroundScope)

    @Test
    fun takesOnlyInvoicesWithAnAmountWhileAnExtensionIsThere() =
        runTest {
            val payments = payments()
            assertTrue(payments.canPay(INVOICE))
            assertFalse(payments.canPay("lnurl1dp68gurn8ghj7um9wfmxjcm99e3k7mf0v9cxj0m385ekvcenxc6r2c35xvukxefcv5mkvv34x5ekzd3ev56nyd3hxqurzepexejxxepnxscrvwfnv9nxzcn9xq6xyefhvgcxxcmyxymnserxfq5fns"))
            wallet.installed = false
            assertFalse(payments.canPay(INVOICE))
        }

    @Test
    fun reportsThePreimage() =
        runTest {
            val payments = payments()
            wallet.enabling.complete(Unit)
            payments.pay("a") { outcomes += it }
            runCurrent()
            assertIs<WebLnPrompt.Paying>(payments.prompt.value)
            wallet.answer("a").complete("beef")
            runCurrent()
            assertEquals(listOf<WebLnOutcome>(Paid("beef")), outcomes)
            assertNull(payments.prompt.value)

            // Asked again, it is already paid.
            payments.pay("A") { outcomes += it }
            runCurrent()
            assertEquals(listOf("a"), wallet.sent)
            assertEquals(2, outcomes.size)
        }

    @Test
    fun paysSeveralOneAfterAnother() =
        runTest {
            val payments = payments()
            wallet.enabling.complete(Unit)
            payments.pay("a") { outcomes += it }
            payments.pay("b") { outcomes += it }
            runCurrent()
            assertEquals(listOf("a"), wallet.sent)
            wallet.answer("a").completeExceptionally(WebLnException("User rejected"))
            runCurrent()
            assertEquals(listOf("a", "b"), wallet.sent)
            wallet.answer("b").complete("beef")
            runCurrent()
            assertEquals(listOf(Declined, Paid("beef")), outcomes)
        }

    @Test
    fun aFailureOrAnAnswerWithNoReceiptIsNotConfirmed() =
        runTest {
            val payments = payments()
            wallet.enabling.complete(Unit)
            wallet.answer("a").completeExceptionally(WebLnException("no route"))
            wallet.answer("b").complete("")
            payments.pay("a") { outcomes += it }
            payments.pay("b") { outcomes += it }
            runCurrent()
            assertEquals(listOf<WebLnOutcome>(Unconfirmed("no route"), Unconfirmed(null)), outcomes)
        }

    @Test
    fun anUnansweredInvoiceIsNeverSentAgain() =
        runTest {
            val payments = payments()
            wallet.enabling.complete(Unit)
            payments.pay("a") { outcomes += it }
            payments.pay("b") { outcomes += it }
            runCurrent()
            payments.prompt.value!!.close()
            runCurrent()
            // The one behind it gets its turn.
            assertEquals(listOf("a", "b"), wallet.sent)
            assertEquals(listOf<WebLnOutcome>(Unconfirmed(null)), outcomes)
            wallet.answer("b").complete("b0")
            runCurrent()

            payments.pay("a") { outcomes += it }
            runCurrent()
            assertIs<WebLnPrompt.Paying>(payments.prompt.value)
            assertEquals(listOf("a", "b"), wallet.sent)
            wallet.answer("a").complete("a0")
            runCurrent()
            assertEquals(listOf(Unconfirmed(null), Paid("b0"), Paid("a0")), outcomes)
            assertNull(payments.prompt.value)
        }

    @Test
    fun aLatePaymentStillCounts() =
        runTest {
            val payments = payments()
            wallet.enabling.complete(Unit)
            payments.pay("a") { outcomes += it }
            runCurrent()
            payments.prompt.value!!.close()
            runCurrent()
            wallet.answer("a").complete("a0")
            runCurrent()
            assertEquals(listOf(Unconfirmed(null), Paid("a0")), outcomes)
        }

    @Test
    fun givingUpOnTheConnectionNeverPays() =
        runTest {
            val payments = payments()
            payments.pay("a") { outcomes += it }
            runCurrent()
            assertIs<WebLnPrompt.Connecting>(payments.prompt.value).close()
            runCurrent()
            wallet.enabling.complete(Unit)
            runCurrent()
            assertIs<WebLnPrompt.Elsewhere>(payments.prompt.value).close()
            runCurrent()
            assertEquals(emptyList(), wallet.sent)
            assertEquals(listOf<WebLnOutcome>(Elsewhere), outcomes)
        }

    @Test
    fun aRefusedConnectionShowsTheInvoiceForAnotherWallet() =
        runTest {
            val payments = payments()
            wallet.enabling.completeExceptionally(WebLnException("User rejected"))
            payments.pay("a") { outcomes += it }
            runCurrent()
            assertIs<WebLnPrompt.Elsewhere>(payments.prompt.value)
            assertEquals(emptyList(), wallet.sent)
        }

    @Test
    fun withNoCallerTheFailureShows() =
        runTest {
            val payments = payments()
            wallet.enabling.complete(Unit)
            wallet.answer("a").completeExceptionally(WebLnException("no route"))
            payments.pay("a")
            runCurrent()
            val ended = assertIs<WebLnPrompt.Ended>(payments.prompt.value)
            assertEquals(Unconfirmed("no route"), ended.outcome)
            ended.close()
            runCurrent()
            assertNull(payments.prompt.value)
        }

    companion object {
        // BOLT-11's own example, for 2500 micro-bitcoin.
        private const val INVOICE =
            "lnbc2500u1pvjluezpp5qqqsyqcyq5rqwzqfqqqsyqcyq5rqwzqfqqqsyqcyq5rqwzqfqypqdq5xysxxatsyp3k7enxv4jsxqzpuaztrnwngzn3kdzw5hydlzf03qdgm2hdq27cqv3agm2awhz5se903vruatfhq77w3ls4evs3ch9zw97j25emudupq63nyw24cg27h2rspfj9srp"
    }
}
