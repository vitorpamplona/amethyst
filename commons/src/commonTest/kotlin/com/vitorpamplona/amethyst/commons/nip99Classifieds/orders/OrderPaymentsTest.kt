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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.orders

import com.vitorpamplona.amethyst.commons.chats.privateDM.send.Nip17DmSender
import com.vitorpamplona.amethyst.commons.chats.privateDM.send.Nip17SendPort
import com.vitorpamplona.amethyst.commons.model.payments.PayerFailure
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTestKit.T0
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTestKit.invoice
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTestKit.lightning
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTestKit.preimage
import com.vitorpamplona.amethyst.commons.notices.MarketNotice
import com.vitorpamplona.amethyst.commons.notices.UserNoticeException
import com.vitorpamplona.amethyst.commons.service.InvoiceOutcome
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip17Dm.NIP17Factory
import com.vitorpamplona.quartz.nip59Giftwrap.rumors.RumorAssembler
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderKey
import com.vitorpamplona.quartz.nip99Classifieds.orders.PaymentRequestEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderStatus
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentMedium
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentOptionTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.ShippingStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Money moves once, whatever fails around it. */
@OptIn(ExperimentalCoroutinesApi::class)
class OrderPaymentsTest {
    private class Port(
        override val signer: NostrSigner,
    ) : Nip17SendPort {
        val sent = ArrayList<NIP17Factory.Result>()
        var fails = false
        var on = true

        override fun nip17Enabled() = on

        override suspend fun deliver(result: NIP17Factory.Result) {
            if (fails) throw IllegalStateException("no relay")
            sent += result
        }
    }

    private class Wallet : OrderWallet {
        val paid = ArrayList<String>()
        val payers = ArrayList<String?>()
        var answer: suspend (String) -> InvoiceOutcome = { InvoiceOutcome.Paid(preimage().toHexKey()) }
        var connected = true
        var fetched: String = invoice()
        var ecash = 0

        override fun canPayInvoices() = connected

        override suspend fun payInvoice(
            bolt11: String,
            payer: String?,
        ): InvoiceOutcome {
            paid += bolt11
            payers += payer
            return answer(bolt11)
        }

        override suspend fun invoiceFor(
            lightningAddress: String,
            sats: Long,
        ) = fetched

        override suspend fun takeEcash(
            mints: List<String>,
            sats: Long,
        ): EcashSent {
            ecash++
            return EcashSent(mints.first(), "cashuBtoken")
        }
    }

    private class Shop {
        val buyer = NostrSignerInternal(KeyPair())
        val merchant = NostrSignerInternal(KeyPair())
        val key = OrderKey(buyer.pubKey, merchant.pubKey, "o1")
        val port = Port(buyer)
        val book = OrderBook(buyer.pubKey)
        val actions = OrderActions(buyer.pubKey, book, Nip17DmSender(port)) { T0 + 20 }
        var persist: suspend () -> Unit = {}
        val wallet = Wallet()
        val disk = MutableStateFlow(MarketDeviceState())
        val payments = OrderPayments(book, actions, MarketDeviceStore(disk) { persist() }, wallet) { T0 + 20 }

        /** The app starting again on what is on disk. */
        fun restart() = OrderPayments(book, actions, MarketDeviceStore(MutableStateFlow(MarketDeviceState.decode(disk.value.encode())!!)), wallet) { T0 + 20 }

        fun request(
            sats: Long = 21_000,
            option: PaymentOptionTag = lightning(invoice(sats)),
            at: Long = T0 + 10,
        ): PaymentRequestEvent = RumorAssembler.assembleRumor(merchant.pubKey, OrderTemplates.paymentRequest(key, sats, listOf(option), null, "", at)).also { book.add(it) }

        fun place() {
            val draft = OrderTestKit.draft().let { OrderDraft(merchant.pubKey, it.items.map { item -> item.copy(address = item.address.copy(pubKeyHex = merchant.pubKey)) }, it.amountInSats, orderId = "o1") }
            book.add(RumorAssembler.assembleRumor(buyer.pubKey, OrderTemplates.order(draft, T0)))
        }

        suspend fun pay(
            request: PaymentRequestEvent,
            accepted: Set<RequestWarning> = emptySet(),
            with: OrderPayments = payments,
        ) = with.pay(key, request, request.paymentOptions().first(), accepted)

        fun state() = payments.paymentOf(key)?.state
    }

    private fun shop() = Shop().also { it.place() }

    @Test
    fun payingSendsTheReceiptWithTheProof() =
        runTest {
            val shop = shop()
            val outcome = assertIs<OrderPaymentOutcome.Paid>(shop.pay(shop.request()))
            assertTrue(outcome.receiptSent)
            val receipt = shop.book[shop.key]!!.receipts.single()
            assertEquals(preimage().toHexKey(), receipt.paymentProofs().single().proof)
            assertEquals(21_000, receipt.amountInSats())
            assertEquals(
                2,
                shop.port.sent
                    .single()
                    .wraps.size,
                "one to the merchant, one to myself",
            )
            assertEquals("", receipt.sig)
        }

    @Test
    fun theSameRequestIsNeverPaidTwiceEvenWithoutItsReceiptInTheBook() =
        runTest {
            val shop = shop()
            val request = shop.request()
            shop.pay(request)
            assertIs<OrderPaymentOutcome.Paid>(shop.pay(request))

            // Restarted with only the first messages loaded.
            val fresh = OrderBook(shop.buyer.pubKey)
            fresh.addAll(listOf(shop.book[shop.key]!!.creation!!, request))
            val later = OrderPayments(fresh, shop.actions, MarketDeviceStore(MutableStateFlow(shop.disk.value)), shop.wallet) { T0 + 30 }
            assertIs<OrderPaymentOutcome.Paid>(later.pay(shop.key, request, request.paymentOptions().first()))
            val another = RumorAssembler.assembleRumor(shop.merchant.pubKey, OrderTemplates.paymentRequest(shop.key, 21_000, listOf(lightning(invoice(seed = 4))), null, "", T0 + 25))
            fresh.add(another)
            assertTrue(RequestWarning.PAID_BEFORE in assertIs<OrderPaymentOutcome.NeedsConfirmation>(later.pay(shop.key, another, another.paymentOptions().first(), setOf(RequestWarning.REQUESTS_DIFFER))).check.warnings)
            assertEquals(1, shop.wallet.paid.size)
        }

    @Test
    fun aReceiptThatFailedIsSentAgainWithoutPaying() =
        runTest {
            val shop = shop()
            shop.port.fails = true
            val request = shop.request()
            val first = assertIs<OrderPaymentOutcome.Paid>(shop.pay(request))
            assertEquals(false, first.receiptSent)
            assertEquals(MarketNotice.ReceiptNotSent, first.notice)
            assertEquals(OrderPaymentState.PAID, shop.state())

            shop.port.fails = false
            val second = assertIs<OrderPaymentOutcome.Paid>(shop.payments.sendReceipt(shop.key))
            assertTrue(second.receiptSent)
            assertEquals(1, shop.wallet.paid.size)
            assertEquals(1, shop.port.sent.size)
            assertEquals(OrderPaymentState.RECEIPT_SENT, shop.state())
            assertNull(shop.payments.sendReceipt(shop.key))
        }

    @Test
    fun anUnclearPaymentBlocksEveryOtherOne() =
        runTest {
            val shop = shop()
            shop.wallet.answer = { InvoiceOutcome.Unclear(PayerFailure.Unexpected("timeout")) }
            val request = shop.request()
            assertIs<OrderPaymentOutcome.Unclear>(shop.pay(request))
            assertIs<OrderPaymentOutcome.Unclear>(shop.pay(request))
            val other = shop.request(option = lightning(invoice(seed = 4)), at = T0 + 12)
            assertIs<OrderPaymentOutcome.Unclear>(shop.pay(other, RequestWarning.entries.toSet()))
            assertIs<OrderPaymentOutcome.Unclear>(shop.payments.payDirectly(shop.key, "shop@example.com"))
            assertEquals(1, shop.wallet.paid.size)

            // A refusal of the same invoice may mean it was paid the first time.
            shop.wallet.answer = { InvoiceOutcome.Refused(PayerFailure.Unexpected("already paid")) }
            assertIs<OrderPaymentOutcome.Unclear>(shop.payments.checkAgain(shop.key))
            shop.wallet.answer = { InvoiceOutcome.Paid(preimage().toHexKey()) }
            assertIs<OrderPaymentOutcome.Paid>(shop.payments.checkAgain(shop.key))
            assertEquals(setOf(invoice()), shop.wallet.paid.toSet(), "only ever the same invoice")
        }

    @Test
    fun aCrashWhilePayingIsUnclearAfterwards() =
        runTest {
            val shop = shop()
            val request = shop.request()
            val answer = CompletableDeferred<InvoiceOutcome>()
            shop.wallet.answer = { answer.await() }
            val paying = backgroundScope.async { shop.pay(request) }
            runCurrent()
            assertEquals(
                OrderPaymentState.PAYING,
                shop.disk.value.payments
                    .single()
                    .state,
                "written before the money moves",
            )
            val restarted = shop.restart()
            assertIs<OrderPaymentOutcome.Unclear>(shop.pay(request, with = restarted))
            assertEquals(1, shop.wallet.paid.size)
            answer.complete(InvoiceOutcome.Unclear(PayerFailure.Unexpected("closed")))
            paying.await()
        }

    @Test
    fun nothingIsPaidThatCannotBeWrittenDown() =
        runTest {
            val shop = shop()
            shop.persist = { throw IllegalStateException("disk full") }
            assertFailsWith<IllegalStateException> { shop.pay(shop.request()) }
            assertEquals(0, shop.wallet.paid.size)
        }

    @Test
    fun givingUpAnUnclearPaymentClearsTheWay() =
        runTest {
            val shop = shop()
            shop.wallet.answer = { InvoiceOutcome.Unclear(PayerFailure.Unexpected("timeout")) }
            val request = shop.request()
            shop.pay(request)
            shop.payments.giveUp(shop.key)
            shop.wallet.answer = { InvoiceOutcome.Paid(null) }
            val paid = assertIs<OrderPaymentOutcome.Paid>(shop.pay(request))
            assertNull(paid.record.proof, "paid, without a proof")
        }

    @Test
    fun aRefusedPaymentLeavesNothingBehind() =
        runTest {
            val shop = shop()
            shop.wallet.answer = { InvoiceOutcome.Refused(PayerFailure.Unexpected("no balance")) }
            val outcome = assertIs<OrderPaymentOutcome.NotPaid>(shop.pay(shop.request()))
            assertEquals("lightning:${invoice()}", outcome.elsewhere?.uri)
            assertNull(shop.state())
            assertTrue(shop.port.sent.isEmpty())
        }

    @Test
    fun aRequestThatDoesNotFitIsNotPaid() =
        runTest {
            val shop = shop()
            assertIs<OrderPaymentOutcome.Blocked>(shop.pay(shop.request(option = lightning(invoice(22_000)))))
            val more = shop.request(sats = 25_000, at = T0 + 12)
            val asked = assertIs<OrderPaymentOutcome.NeedsConfirmation>(shop.pay(more))
            assertTrue(RequestWarning.TOTAL_CHANGED in asked.check.warnings)
            assertEquals(0, shop.wallet.paid.size)
            assertIs<OrderPaymentOutcome.Paid>(shop.pay(more, asked.check.warnings))
        }

    @Test
    fun aLightningAddressMustAnswerWithTheRightAmount() =
        runTest {
            val shop = shop()
            shop.wallet.fetched = invoice(30_000)
            val refused = assertIs<OrderPaymentOutcome.NotPaid>(shop.payments.payDirectly(shop.key, "shop@example.com"))
            assertIs<MarketNotice.InvoiceDoesNotFit>(refused.notice)
            assertEquals(0, shop.wallet.paid.size)

            shop.wallet.fetched = invoice()
            assertIs<OrderPaymentOutcome.Paid>(shop.payments.payDirectly(shop.key, "shop@example.com"))
            assertIs<OrderPaymentOutcome.Paid>(shop.payments.payDirectly(shop.key, "shop@example.com"))
            assertEquals(1, shop.wallet.paid.size)
        }

    @Test
    fun ecashGoesInTheReceipt() =
        runTest {
            val shop = shop()
            shop.port.fails = true
            val paid = assertIs<OrderPaymentOutcome.Paid>(shop.payments.payDirectlyWithEcash(shop.key, listOf("https://mint.example")))
            assertEquals("cashuBtoken", paid.record.proof)
            shop.port.fails = false
            shop.payments.payDirectlyWithEcash(shop.key, listOf("https://mint.example"))
            assertEquals(1, shop.wallet.ecash)
            val proof =
                shop.book[shop.key]!!
                    .receipts
                    .single()
                    .paymentProofs()
                    .single()
            assertEquals(PaymentMedium.ECASH, proof.medium)
            assertEquals("cashuBtoken", proof.proof)
        }

    @Test
    fun withoutAWalletTheInvoiceGoesToAnotherOne() =
        runTest {
            val shop = shop()
            shop.wallet.connected = false
            val payment = assertIs<OrderPaymentOutcome.PayElsewhere>(shop.pay(shop.request())).payment
            shop.payments.startedElsewhere(payment)
            assertEquals(payment, shop.payments.waitingElsewhere(shop.key))
            assertFailsWith<UserNoticeException> { shop.payments.markAsPaid(payment, "ab".repeat(32)) }
            val done = assertIs<OrderPaymentOutcome.Paid>(shop.payments.markAsPaid(payment))
            assertTrue(done.receiptSent)
            assertNull(
                shop.book[shop.key]!!
                    .receipts
                    .single()
                    .paymentProofs()
                    .single()
                    .proof,
            )
            assertNull(shop.payments.waitingElsewhere(shop.key))
        }

    @Test
    fun bitcoinIsPaidElsewhereWithTheAmount() =
        runTest {
            val shop = shop()
            val address = "bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t4"
            val payment = assertIs<OrderPaymentOutcome.PayElsewhere>(shop.pay(shop.request(option = PaymentOptionTag(PaymentMedium.BITCOIN, address)))).payment
            assertEquals("bitcoin:$address?amount=0.00021000", payment.uri)
        }

    @Test
    fun actionsRefuseWhatTheOrderDoesNotAllow() =
        runTest {
            val shop = shop()
            assertEquals(MarketNotice.NotPossibleNow, assertFailsWith<UserNoticeException> { shop.actions.setStatus(shop.key, OrderStatus.CONFIRMED) }.notice)
            assertFailsWith<UserNoticeException> { shop.actions.updateShipping(shop.key, ShippingStatus.SHIPPED) }
            assertFailsWith<UserNoticeException> { shop.actions.cancel(OrderKey(shop.buyer.pubKey, shop.merchant.pubKey, "none")) }
            assertEquals(MarketNotice.OwnListing, assertFailsWith<UserNoticeException> { shop.actions.place(OrderDraft(shop.buyer.pubKey, emptyList(), 1)) }.notice)
            assertTrue(shop.port.sent.isEmpty())
            shop.port.on = false
            assertEquals(MarketNotice.MessagesOff, assertFailsWith<UserNoticeException> { shop.actions.cancel(shop.key) }.notice)
            assertNull(shop.book[shop.key]!!.cancellation)
        }

    @Test
    fun theMerchantsInvoiceMustBeForTheAmount() =
        runTest {
            val shop = shop()
            val port = Port(shop.merchant)
            val book = OrderBook(shop.merchant.pubKey).also { it.add(shop.book[shop.key]!!.creation!!) }
            val actions = OrderActions(shop.merchant.pubKey, book, Nip17DmSender(port)) { T0 }
            val refused = assertFailsWith<UserNoticeException> { actions.requestPayment(shop.key, 21_000, listOf(lightning(invoice(20_000)))) }
            assertIs<MarketNotice.InvoiceDoesNotFit>(refused.notice)
            val sent = actions.requestPayment(shop.key, 21_000, listOf(lightning(invoice())))
            assertTrue(sent.message.createdAt > T0, "after the order it answers, even in the same second")
            assertEquals(setOf(shop.buyer.pubKey, shop.merchant.pubKey), sent.wraps.mapNotNull { it.recipientPubKey() }.toSet())
        }
}
