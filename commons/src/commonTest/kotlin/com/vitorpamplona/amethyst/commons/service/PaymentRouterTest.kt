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

import com.vitorpamplona.amethyst.commons.model.payments.PayerFailure
import com.vitorpamplona.amethyst.commons.model.payments.PaymentAttempt
import com.vitorpamplona.amethyst.commons.notices.NwcFailure
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PaymentRouterTest {
    private val low = PayerFailure.Nwc(NwcFailure.Refused("insufficient balance"))
    private val timeout = PayerFailure.Nwc(NwcFailure.TimedOut)

    /** A payer that answers from [answers] and records what it was asked to pay. */
    private class FakePayer(
        val answers: (String) -> PaymentAttempt,
    ) : InvoicePayer<String> {
        val asked = mutableListOf<String>()

        override suspend fun pay(items: List<String>): List<PaymentAttempt> {
            asked += items
            return items.map(answers)
        }
    }

    @Test
    fun theFirstPayerPaysAndTheRestAreNotAsked() =
        runTest {
            val first = FakePayer { PaymentAttempt.Paid() }
            val second = FakePayer { PaymentAttempt.Paid() }
            val routing = PaymentRouter.route(listOf("a", "b"), listOf(first, second))
            assertEquals(listOf("a", "b"), routing.paid)
            assertTrue(second.asked.isEmpty())
        }

    @Test
    fun aRefusedInvoiceGoesToTheNextPayerAlone() =
        runTest {
            val first = FakePayer { if (it == "b") PaymentAttempt.Refused(low) else PaymentAttempt.Paid() }
            val second = FakePayer { PaymentAttempt.Paid() }
            val routing = PaymentRouter.route(listOf("a", "b", "c"), listOf(first, second))
            assertEquals(listOf("b"), second.asked)
            assertEquals(setOf("a", "b", "c"), routing.paid.toSet())
            assertTrue(routing.refused.isEmpty())
        }

    @Test
    fun anUnclearAnswerIsNeverRetried() =
        runTest {
            val first = FakePayer { PaymentAttempt.Unclear(timeout) }
            val second = FakePayer { PaymentAttempt.Paid() }
            val routing = PaymentRouter.route(listOf("a"), listOf(first, second))
            assertTrue(second.asked.isEmpty())
            assertEquals(listOf("a" to timeout), routing.unclear)
            assertTrue(routing.paid.isEmpty())
        }

    @Test
    fun paidWithANoticeIsNeverRetried() =
        runTest {
            val first = FakePayer { PaymentAttempt.PaidWithNotice(low) }
            val second = FakePayer { PaymentAttempt.Paid() }
            val routing = PaymentRouter.route(listOf("a"), listOf(first, second))
            assertTrue(second.asked.isEmpty())
            assertEquals(listOf("a" to low), routing.paidWithNotice)
        }

    @Test
    fun whatEveryPayerRefusedComesBackWithTheLastReason() =
        runTest {
            val last = PayerFailure.ClinkDebit("denied")
            val routing =
                PaymentRouter.route(
                    listOf("a"),
                    listOf(FakePayer { PaymentAttempt.Refused(low) }, FakePayer { PaymentAttempt.Refused(last) }),
                )
            assertEquals(listOf<Pair<String, PayerFailure?>>("a" to last), routing.refused)
        }

    @Test
    fun withNoPayerEverythingIsLeftForTheWalletApp() =
        runTest {
            val routing = PaymentRouter.route(listOf("a", "b"), emptyList())
            assertEquals(listOf<Pair<String, PayerFailure?>>("a" to null, "b" to null), routing.refused)
        }

    @Test
    fun aPayerThatThrowsLeavesItsInvoicesUnclear() =
        runTest {
            val second = FakePayer { PaymentAttempt.Paid() }
            val routing = PaymentRouter.route(listOf("a"), listOf(InvoicePayer { error("boom") }, second))
            assertTrue(second.asked.isEmpty())
            assertEquals(1, routing.unclear.size)
        }

    @Test
    fun progressReachesTheEnd() =
        runTest {
            val steps = mutableListOf<Float>()
            PaymentRouter.route(
                listOf("a", "b"),
                listOf(FakePayer { if (it == "a") PaymentAttempt.Paid() else PaymentAttempt.Refused(low) }, FakePayer { PaymentAttempt.Paid() }),
            ) { steps += it }
            assertEquals(listOf(0.5f, 1f), steps)
        }

    /** A payer that cannot take an item (a nutzap to someone who takes no ecash) passes it on, and the earlier reason stands. */
    @Test
    fun aPayerThatDoesNotApplyPassesTheItemOnKeepingTheEarlierReason() =
        runTest {
            val nutzap = FakePayer { if (it == "a") PaymentAttempt.Refused(low) else PaymentAttempt.NotApplicable }
            val notApplicable = FakePayer { PaymentAttempt.NotApplicable }
            val routing = PaymentRouter.route(listOf("a", "b"), listOf(nutzap, notApplicable))
            assertEquals(listOf<Pair<String, PayerFailure?>>("a" to low, "b" to null), routing.refused)
            assertEquals(listOf("a", "b"), notApplicable.asked)
        }

    @Test
    fun aPassedItemIsPaidByTheNextPayer() =
        runTest {
            val routing = PaymentRouter.route(listOf("a"), listOf(FakePayer { PaymentAttempt.NotApplicable }, FakePayer { PaymentAttempt.Paid("ff") }))
            assertEquals(listOf("a"), routing.paid)
            assertEquals(InvoiceOutcome.Paid("ff"), routing.outcomeOf("a"))
        }

    @Test
    fun eachOutcomeOfOneInvoice() =
        runTest {
            assertEquals(InvoiceOutcome.Unclear(timeout), PaymentRouter.route(listOf("a"), listOf(FakePayer { PaymentAttempt.Unclear(timeout) })).outcomeOf("a"))
            assertEquals(InvoiceOutcome.Refused(low), PaymentRouter.route(listOf("a"), listOf(FakePayer { PaymentAttempt.Refused(low) })).outcomeOf("a"))
            assertEquals(InvoiceOutcome.Refused(null), PaymentRouter.route(listOf("a"), emptyList()).outcomeOf("a"))
            assertEquals(InvoiceOutcome.Paid(null, low), PaymentRouter.route(listOf("a"), listOf(FakePayer { PaymentAttempt.PaidWithNotice(low) })).outcomeOf("a"))
        }
}
