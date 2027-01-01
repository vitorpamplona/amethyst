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
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip17Dm.NIP17Factory
import com.vitorpamplona.quartz.nip17Dm.base.BaseDMGroupEvent
import com.vitorpamplona.quartz.nip59Giftwrap.rumors.RumorAssembler
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderKey
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderMessageEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.PaymentReceiptEvent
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
        private val key: NostrSigner,
    ) : Nip17SendPort {
        val sent = ArrayList<NIP17Factory.Result>()

        /** The user says no to the signer's prompt. */
        var refuses = false
        override val signer: NostrSigner get() = if (refuses) NostrSignerInternal(KeyPair(pubKey = key.pubKey.hexToByteArray())) else key

        /** With it, like the app's port: a message is in the book before it is signed. */
        var book: OrderBook? = null
        var retry: (suspend () -> Unit)? = null

        override fun showLocally(
            rumor: BaseDMGroupEvent,
            retry: suspend () -> Unit,
        ) {
            this.retry = retry
            book?.add(rumor as OrderMessageEvent)
        }

        var fails = false
        var on = true

        /** Whether a relay answers OK; without it the message is only queued. */
        var takes = true

        override fun nip17Enabled() = on

        override suspend fun isAccepted(result: NIP17Factory.Result) = takes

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
        var wallets = listOf("first")
        var byWallet: (suspend (String) -> InvoiceOutcome)? = null
        val tried = ArrayList<String>()
        val asked = ArrayList<String>()
        var known: () -> InvoiceOutcome? = { null }

        /** A wallet without a lookup: it is asked by paying the same invoice again. */
        var paysWhenAsked = false

        override fun canPayInvoices() = connected

        override suspend fun payInvoice(
            bolt11: String,
            payer: String?,
            onTry: suspend (payer: String) -> Unit,
        ): InvoiceOutcome {
            var last: InvoiceOutcome = InvoiceOutcome.Refused(null)
            for (wallet in wallets) {
                onTry(wallet)
                tried += wallet
                paid += bolt11
                payers += payer
                last = byWallet?.invoke(wallet) ?: answer(bolt11)
                if (last !is InvoiceOutcome.Refused) break
            }
            return last
        }

        override suspend fun checkInvoice(
            bolt11: String,
            payer: String,
            mayPay: () -> Boolean,
        ): InvoiceOutcome? {
            asked += payer
            if (paysWhenAsked && mayPay()) return InvoiceOutcome.Paid(preimage().toHexKey()).also { paid += bolt11 }
            return known()
        }

        override suspend fun invoiceFor(
            lightningAddress: String,
            sats: Long,
        ) = fetched

        var beforeKeep: () -> Unit = {}
        var afterKeep: () -> Unit = {}
        var whenKeepFails: () -> Unit = {}
        val returned = ArrayList<String>()
        var whenReturned: () -> Unit = {}

        override suspend fun ecashMint(
            mints: List<String>,
            sats: Long,
        ) = mints.first()

        override suspend fun takeEcash(
            mint: String,
            sats: Long,
            keep: suspend (String) -> Unit,
        ): String {
            ecash++
            beforeKeep()
            try {
                keep("cashuBtoken")
            } catch (e: IllegalStateException) {
                whenKeepFails()
                throw e
            }
            afterKeep()
            return "cashuBtoken"
        }

        override suspend fun returnEcash(token: String) {
            whenReturned()
            returned += token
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

        fun cancel() = book.add(RumorAssembler.assembleRumor(merchant.pubKey, OrderTemplates.status(key, merchant.pubKey, OrderStatus.CANCELLED, "", T0 + 15)))

        fun state() = payments.paymentOf(key)?.state
    }

    private fun shop() = Shop().also { it.place() }

    /** The app dies: nothing after it runs. */
    private class Killed : Throwable()

    private val mints = listOf("https://mint.example")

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
            assertIs<OrderPaymentOutcome.Paid>(shop.payments.sendReceipt(shop.key), "the seller says it never came: the same one again")
            assertEquals(1, shop.book[shop.key]!!.receipts.size)
            assertEquals(1, shop.disk.value.payments.size)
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

            shop.wallet.known = { null }
            assertIs<OrderPaymentOutcome.Unclear>(shop.payments.checkAgain(shop.key))
            shop.wallet.known = { InvoiceOutcome.Paid(preimage().toHexKey()) }
            assertIs<OrderPaymentOutcome.Paid>(shop.payments.checkAgain(shop.key))
            assertEquals(1, shop.wallet.paid.size, "asking pays nothing")
        }

    @Test
    fun onlyTheWalletThatMayHavePaidIsAskedAgain() =
        runTest {
            val shop = shop()
            shop.wallet.wallets = listOf("poor", "slow", "rich")
            shop.wallet.byWallet = { if (it == "poor") InvoiceOutcome.Refused(PayerFailure.Unexpected("no balance")) else InvoiceOutcome.Unclear(PayerFailure.Unexpected("timeout")) }
            shop.pay(shop.request())
            assertEquals("slow", shop.payments.paymentOf(shop.key)?.payer)
            assertEquals(listOf("poor", "slow"), shop.wallet.tried)

            val restarted = shop.restart()
            shop.wallet.known = { null }
            assertIs<OrderPaymentOutcome.Unclear>(restarted.checkAgain(shop.key))
            assertEquals(listOf("slow"), shop.wallet.asked)
            assertEquals(listOf("poor", "slow"), shop.wallet.tried, "no other wallet pays")

            shop.wallet.known = { InvoiceOutcome.Refused(null) }
            assertIs<OrderPaymentOutcome.NotPaid>(restarted.checkAgain(shop.key))
            assertNull(restarted.paymentOf(shop.key))
        }

    @Test
    fun aWalletThatCannotBeWrittenDownIsNotAsked() =
        runTest {
            val shop = shop()
            var writes = 0
            shop.persist = { if (++writes == 2) throw IllegalStateException("disk full") }
            assertFailsWith<IllegalStateException> { shop.pay(shop.request()) }
            assertEquals(0, shop.wallet.paid.size)
            assertNull(shop.state())
        }

    @Test
    fun aReceiptThatIsOnlyQueuedIsNotSent() =
        runTest {
            val shop = shop()
            shop.port.takes = false
            val first = assertIs<OrderPaymentOutcome.Paid>(shop.payments.pay(shop.key, shop.request(), lightning(invoice())))
            assertEquals(false, first.receiptSent)
            assertEquals(OrderPaymentState.PAID, shop.state())
            // The app dies offline: what was queued is gone, the record isn't.
            shop.port.takes = true
            assertTrue(assertIs<OrderPaymentOutcome.Paid>(shop.restart().sendReceipt(shop.key)).receiptSent)
            assertEquals(1, shop.wallet.paid.size)
        }

    @Test
    fun anOrderNoRelayTookIsNotPaid() =
        runTest {
            val shop = Shop()
            shop.port.takes = false
            val draft = OrderTestKit.draft().let { OrderDraft(shop.merchant.pubKey, it.items.map { item -> item.copy(address = item.address.copy(pubKeyHex = shop.merchant.pubKey)) }, it.amountInSats, orderId = "o1") }
            assertEquals(false, shop.actions.place(draft).isAccepted)
            assertEquals(MarketNotice.NotConfirmedByRelay, assertIs<OrderPaymentOutcome.NotPaid>(shop.payments.payDirectly(shop.key, "shop@example.com")).notice)
            assertEquals(MarketNotice.NotConfirmedByRelay, assertIs<OrderPaymentOutcome.NotPaid>(shop.payments.payDirectlyWithEcash(shop.key, mints)).notice)
            assertEquals(0, shop.wallet.paid.size + shop.wallet.ecash)
            shop.port.takes = true
            assertIs<OrderPaymentOutcome.Paid>(shop.payments.payDirectlyWithEcash(shop.key, mints))
        }

    @Test
    fun anAccountThatIsNotSavedSaysSoBeforePaying() =
        runTest {
            val shop = shop()
            val request = shop.request()
            val payments = OrderPayments(shop.book, shop.actions, MarketDeviceStore(shop.disk, outlivesSession = false), shop.wallet) { T0 + 20 }
            assertEquals(MarketNotice.PaymentNotKept, assertIs<OrderPaymentOutcome.NotPaid>(shop.pay(request, with = payments)).notice)
            assertEquals(MarketNotice.PaymentNotKept, assertIs<OrderPaymentOutcome.NotPaid>(payments.payDirectly(shop.key, "shop@example.com")).notice)
            assertEquals(MarketNotice.PaymentNotKept, assertIs<OrderPaymentOutcome.NotPaid>(payments.payDirectlyWithEcash(shop.key, mints)).notice)
            assertEquals(0, shop.wallet.paid.size + shop.wallet.ecash)
            assertIs<OrderPaymentOutcome.Paid>(payments.pay(shop.key, request, request.paymentOptions().first(), withoutRecord = true))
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
            assertTrue(shop.actions.isPlaced(shop.key))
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
    fun ecashTakenRightBeforeACrashIsSentAfterwards() =
        runTest {
            val shop = shop()
            shop.wallet.afterKeep = { throw Killed() }
            assertFailsWith<Killed> { shop.payments.payDirectlyWithEcash(shop.key, mints) }

            shop.wallet.afterKeep = {}
            val restarted = shop.restart()
            assertEquals("cashuBtoken", restarted.paymentOf(shop.key)?.proof)
            assertEquals(false, restarted.paymentOf(shop.key)?.isSettled)
            assertTrue(assertIs<OrderPaymentOutcome.Paid>(restarted.sendReceipt(shop.key)).receiptSent)
            assertIs<OrderPaymentOutcome.Paid>(restarted.payDirectlyWithEcash(shop.key, mints))
            assertEquals(1, shop.wallet.ecash)
            assertEquals(
                "cashuBtoken",
                shop.book[shop.key]!!
                    .receipts
                    .single()
                    .paymentProofs()
                    .single()
                    .proof,
            )
        }

    @Test
    fun ecashTakenRightBeforeACrashCanGoBack() =
        runTest {
            val shop = shop()
            shop.wallet.afterKeep = { throw Killed() }
            assertFailsWith<Killed> { shop.payments.payDirectlyWithEcash(shop.key, mints) }
            val restarted = shop.restart()
            assertTrue(restarted.takeBack(shop.key))
            assertEquals(listOf("cashuBtoken"), shop.wallet.returned)
            assertNull(restarted.paymentOf(shop.key))
            assertEquals(false, restarted.takeBack(shop.key))
        }

    @Test
    fun ecashTheSellerMayHaveDoesNotGoBack() =
        runTest {
            val shop = shop()
            assertTrue(shop.actions.isPlaced(shop.key))
            shop.port.fails = true
            assertIs<OrderPaymentOutcome.Paid>(shop.payments.payDirectlyWithEcash(shop.key, mints))
            assertFailsWith<UserNoticeException> { shop.restart().takeBack(shop.key) }
            assertTrue(shop.wallet.returned.isEmpty())
        }

    @Test
    fun aReceiptTheSignerRefusedLeavesTheEcashFree() =
        runTest {
            val shop = shop()
            val payments = OrderPayments(shop.book, shop.actions, MarketDeviceStore(shop.disk), shop.wallet) { T0 + 20 }
            assertTrue(shop.actions.isPlaced(shop.key))
            shop.port.book = shop.book
            shop.port.refuses = true
            assertEquals(false, assertIs<OrderPaymentOutcome.Paid>(payments.payDirectlyWithEcash(shop.key, mints)).receiptSent)
            assertEquals(1, shop.book[shop.key]!!.receipts.size, "written, like the app's port does before signing")
            assertTrue(payments.takeBack(shop.key))
            assertTrue(shop.book[shop.key]!!.receipts.isEmpty(), "nothing says it is paid any more")

            // The failed chat bubble still holds the receipt: its token is spent.
            shop.port.refuses = false
            val before = shop.port.sent.size
            assertFailsWith<UserNoticeException> { shop.port.retry!!() }
            assertEquals(before, shop.port.sent.size)
        }

    @Test
    fun ecashGoingBackIsNeverSentToTheSeller() =
        runTest {
            val shop = shop()
            shop.wallet.afterKeep = { throw Killed() }
            assertFailsWith<Killed> { shop.payments.payDirectlyWithEcash(shop.key, mints) }
            shop.wallet.afterKeep = {}
            shop.wallet.whenReturned = { throw Killed() }
            assertFailsWith<Killed> { shop.payments.takeBack(shop.key) }

            val restarted = shop.restart()
            val receipts = shop.port.sent.count { it.msg is PaymentReceiptEvent }
            assertEquals(MarketNotice.EcashGoingBack, assertIs<OrderPaymentOutcome.Unclear>(restarted.sendReceipt(shop.key)).notice)
            assertIs<OrderPaymentOutcome.Unclear>(restarted.payDirectlyWithEcash(shop.key, mints))
            assertEquals(receipts, shop.port.sent.count { it.msg is PaymentReceiptEvent })
            assertEquals(1, shop.wallet.ecash)
            shop.wallet.whenReturned = {}
            assertTrue(restarted.takeBack(shop.key))
            assertNull(restarted.paymentOf(shop.key))
        }

    @Test
    fun aCrashBeforeTheEcashIsKeptIsNeverUnpaid() =
        runTest {
            val shop = shop()
            shop.wallet.beforeKeep = { throw Killed() }
            assertFailsWith<Killed> { shop.payments.payDirectlyWithEcash(shop.key, mints) }
            shop.wallet.beforeKeep = {}
            val restarted = shop.restart()
            assertEquals(OrderPaymentState.PAYING, restarted.paymentOf(shop.key)?.state)
            assertEquals(MarketNotice.EcashUnclear, assertIs<OrderPaymentOutcome.Unclear>(restarted.payDirectlyWithEcash(shop.key, mints)).notice)
            assertEquals(1, shop.wallet.ecash)
            restarted.giveUp(shop.key)
            assertIs<OrderPaymentOutcome.Paid>(restarted.payDirectlyWithEcash(shop.key, mints))
        }

    @Test
    fun aWalletThatFailsTellsWhetherEcashLeftIt() =
        runTest {
            val shop = shop()
            shop.wallet.beforeKeep = { throw UserNoticeException(MarketNotice.NotPossibleNow) }
            assertIs<OrderPaymentOutcome.NotPaid>(shop.payments.payDirectlyWithEcash(shop.key, mints))
            assertNull(shop.state(), "nothing left the wallet")

            shop.wallet.beforeKeep = {}
            shop.wallet.afterKeep = { throw IllegalStateException("could not sign the change") }
            assertIs<OrderPaymentOutcome.Paid>(shop.payments.payDirectlyWithEcash(shop.key, mints))

            val other = shop()
            other.wallet.beforeKeep = { throw IllegalStateException("no answer") }
            assertIs<OrderPaymentOutcome.Unclear>(other.payments.payDirectlyWithEcash(other.key, mints))
            assertEquals(OrderPaymentState.UNCLEAR, other.state())
        }

    /** The disk is full while the token is written down: the wallet has to hear it, and the buyer too. */
    @Test
    fun theWalletKeepsEcashThatCannotBeWrittenDown() =
        runTest {
            val shop = shop()
            var isFull = false
            shop.persist = { if (isFull) throw IllegalStateException("disk full") }
            shop.wallet.beforeKeep = { isFull = true }
            assertIs<OrderPaymentOutcome.Unclear>(shop.payments.payDirectlyWithEcash(shop.key, mints), "a wallet that can't tell")
            assertNull(shop.payments.paymentOf(shop.key)?.proof)
            assertEquals(0, shop.port.sent.count { it.msg is PaymentReceiptEvent })

            val other = shop()
            isFull = false
            other.persist = { if (isFull) throw IllegalStateException("disk full") }
            other.wallet.beforeKeep = { isFull = true }
            other.wallet.whenKeepFails = { throw UserNoticeException(MarketNotice.NotPossibleNow) }
            val outcome = assertIs<OrderPaymentOutcome.NotPaid>(other.payments.payDirectlyWithEcash(other.key, mints), "one that put it back")
            assertEquals(MarketNotice.EcashNotSaved, outcome.notice)
            assertNull(other.state())
            assertEquals(0, other.port.sent.count { it.msg is PaymentReceiptEvent })
        }

    /** Without that on disk a restart could take ecash back that the seller has. */
    @Test
    fun theReceiptOfEcashWaitsForTheDisk() =
        runTest {
            val shop = shop()
            var isFull = false
            shop.persist = { if (isFull) throw IllegalStateException("disk full") }
            shop.wallet.afterKeep = { isFull = true }
            assertEquals(MarketNotice.ReceiptNotSent, assertIs<OrderPaymentOutcome.Paid>(shop.payments.payDirectlyWithEcash(shop.key, mints)).notice)
            assertEquals(0, shop.port.sent.count { it.msg is PaymentReceiptEvent })
            isFull = false
            assertTrue(assertIs<OrderPaymentOutcome.Paid>(shop.payments.sendReceipt(shop.key)).receiptSent)
            assertEquals(1, shop.wallet.ecash)
        }

    /** A Lightning payment can't be undone: it is told, remembered while the app runs, and written with the next change. */
    @Test
    fun aPaidInvoiceSurvivesAFullDisk() =
        runTest {
            val shop = shop()
            var isFull = false
            var saved = MarketDeviceState()
            shop.persist = {
                if (isFull) throw IllegalStateException("disk full")
                saved = shop.disk.value
            }
            shop.wallet.answer = {
                isFull = true
                InvoiceOutcome.Paid(preimage().toHexKey())
            }
            val request = shop.request()
            assertTrue(assertIs<OrderPaymentOutcome.Paid>(shop.pay(request)).receiptSent)
            assertEquals(OrderPaymentState.RECEIPT_SENT, shop.state())
            assertEquals(OrderPaymentState.PAYING, saved.payments.single().state, "after a crash it blocks another payment")
            isFull = false
            assertIs<OrderPaymentOutcome.Paid>(shop.pay(request))
            assertIs<OrderPaymentOutcome.Paid>(shop.payments.sendReceipt(shop.key))
            assertEquals(OrderPaymentState.RECEIPT_SENT, saved.payments.single().state)
            assertEquals(1, shop.wallet.paid.size)
        }

    @Test
    fun whatTheBuyerPaidElsewhereIsNotForgottenByAFullDisk() =
        runTest {
            val shop = shop()
            val payment = PaymentElsewhere(shop.key, null, PaymentMedium.LIGHTNING.code, invoice(), 21_000)
            shop.payments.startedElsewhere(payment)
            shop.port.fails = true
            shop.persist = { throw IllegalStateException("disk full") }
            assertIs<OrderPaymentOutcome.Paid>(shop.payments.markAsPaid(payment))
            assertEquals(OrderPaymentState.PAID, shop.state())
        }

    @Test
    fun aPaymentThatStillRunsCannotBeGivenUp() =
        runTest {
            val shop = shop()
            val answer = CompletableDeferred<InvoiceOutcome>()
            shop.wallet.answer = { answer.await() }
            val request = shop.request()
            val paying = async { shop.pay(request) }
            runCurrent()
            assertEquals(shop.key, shop.payments.running.value)
            assertEquals(false, shop.payments.giveUp(shop.key), "refused at once")
            answer.complete(InvoiceOutcome.Unclear(PayerFailure.Unexpected("timeout")))
            assertIs<OrderPaymentOutcome.Unclear>(paying.await())
            assertEquals(OrderPaymentState.UNCLEAR, shop.state())
            assertNull(shop.payments.running.value)
            assertTrue(shop.payments.giveUp(shop.key))
            assertNull(shop.state())
        }

    /** Logged out in the middle of a payment and in again: another store, with settings of its own. */
    @Test
    fun twoStoresOfOneAccountPayOnce() =
        runTest {
            val shop = shop()

            fun login() = OrderPayments(shop.book, shop.actions, MarketDeviceStore(MutableStateFlow(MarketDeviceState()), account = shop.buyer.pubKey), shop.wallet) { T0 + 20 }
            val answer = CompletableDeferred<InvoiceOutcome>()
            shop.wallet.answer = { answer.await() }
            val request = shop.request()
            val before = login()
            val first = async { shop.pay(request, with = before) }
            runCurrent()
            val after = login()
            val second = async { shop.pay(request, with = after) }
            runCurrent()
            answer.complete(InvoiceOutcome.Unclear(PayerFailure.Unexpected("timeout")))
            assertIs<OrderPaymentOutcome.Unclear>(first.await())
            assertIs<OrderPaymentOutcome.Unclear>(second.await())
            assertEquals(1, shop.wallet.paid.size)

            assertTrue(after.giveUp(shop.key))
            shop.wallet.answer = { InvoiceOutcome.Paid(preimage().toHexKey()) }
            assertIs<OrderPaymentOutcome.Paid>(shop.pay(request, with = before), "given up in the other one")
            assertIs<OrderPaymentOutcome.Paid>(shop.pay(request, with = after))
            assertEquals(2, shop.wallet.paid.size)
        }

    @Test
    fun noEcashIsTakenThatCannotBeWrittenDown() =
        runTest {
            val shop = shop()
            shop.persist = { throw IllegalStateException("disk full") }
            assertFailsWith<IllegalStateException> { shop.payments.payDirectlyWithEcash(shop.key, mints) }
            assertEquals(0, shop.wallet.ecash)
        }

    /** The app starting on [saved], as it reads it from disk at [at]. */
    private fun Shop.startOn(
        saved: String?,
        at: Long,
    ) = OrderPayments(book, actions, MarketDeviceStore(MutableStateFlow(MarketDeviceState.restore(saved, at))), wallet) { T0 + 20 }

    @Test
    fun damagedPaymentsStopAnOlderOrderUntilTheWalletWasChecked() =
        runTest {
            val shop = shop()
            val request = shop.request()
            val payments = shop.startOn("\u0000{\"payments\":[{\"or", T0 + 15)
            val asked = assertIs<OrderPaymentOutcome.NeedsConfirmation>(shop.pay(request, with = payments))
            assertEquals(setOf(RequestWarning.SAVED_PAYMENTS_LOST), asked.check.warnings)
            assertEquals(MarketNotice.SavedPaymentsLost, assertIs<OrderPaymentOutcome.NotPaid>(payments.payDirectly(shop.key, "shop@example.com")).notice)
            assertEquals(MarketNotice.SavedPaymentsLost, assertIs<OrderPaymentOutcome.NotPaid>(payments.payDirectlyWithEcash(shop.key, mints)).notice)
            assertEquals(0, shop.wallet.paid.size + shop.wallet.ecash)
            assertIs<OrderPaymentOutcome.Paid>(shop.pay(request, setOf(RequestWarning.SAVED_PAYMENTS_LOST), payments))
            assertEquals(1, shop.wallet.paid.size)
        }

    @Test
    fun aNewInstallAndANewerOrderAskNothing() =
        runTest {
            val fresh = shop()
            assertIs<OrderPaymentOutcome.Paid>(fresh.pay(fresh.request(), with = fresh.startOn(null, T0 + 15)))
            val later = shop()
            assertIs<OrderPaymentOutcome.Paid>(later.pay(later.request(), with = later.startOn("garbage", T0 - 1)))
        }

    @Test
    fun theLossIsToldOnceAndRemembered() =
        runTest {
            val disk = MutableStateFlow(MarketDeviceState.restore("garbage", T0))
            val store = MarketDeviceStore(disk)
            assertTrue(store.lossIsUntold)
            store.toldOfLoss()
            assertEquals(false, store.lossIsUntold)
            assertEquals(T0, MarketDeviceState.restore(disk.value.encode(), T0 + 9).paymentsLostAt)
            assertEquals(false, MarketDeviceStore(MutableStateFlow(MarketDeviceState.restore(null))).lossIsUntold)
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
            assertEquals("bitcoin:$address?amount=0.00021", payment.uri)
        }

    @Test
    fun aDestinationWrittenAsAUriIsNotWrappedInAnother() =
        runTest {
            val address = "bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t4"
            for (written in listOf("bitcoin:$address", "BITCOIN:$address?amount=0.00021", "bitcoin:$address?lightning=lnbc1other")) {
                val shop = shop()
                val payment = assertIs<OrderPaymentOutcome.PayElsewhere>(shop.pay(shop.request(option = PaymentOptionTag(PaymentMedium.BITCOIN, written)))).payment
                assertEquals("bitcoin:$address?amount=0.00021", payment.uri)
            }
            val shop = shop()
            assertEquals("lightning:lnurl1abc", PaymentElsewhere(shop.key, null, PaymentMedium.LIGHTNING.code, "lightning:lnurl1abc", 21_000).uri)
            assertEquals("lightning:lnurl1abc", PaymentElsewhere(shop.key, null, PaymentMedium.LIGHTNING.code, "lnurl1abc", 21_000).uri)
        }

    @Test
    fun askingAWalletAgainPaysNothingForACancelledOrder() =
        runTest {
            val shop = shop()
            shop.wallet.answer = { InvoiceOutcome.Unclear(PayerFailure.Unexpected("timeout")) }
            shop.wallet.paysWhenAsked = true
            shop.pay(shop.request())
            shop.cancel()
            assertIs<OrderPaymentOutcome.Unclear>(shop.payments.checkAgain(shop.key))
            assertEquals(listOf("first"), shop.wallet.asked, "it is still looked up")
            assertEquals(1, shop.wallet.paid.size)
            assertEquals(OrderPaymentState.UNCLEAR, shop.state(), "nothing else pays it either")
        }

    @Test
    fun askingAWalletAgainPaysNothingForARequestThatEnded() =
        runTest {
            val shop = shop()
            shop.wallet.answer = { InvoiceOutcome.Unclear(PayerFailure.Unexpected("timeout")) }
            shop.wallet.paysWhenAsked = true
            shop.pay(shop.request())
            val later = OrderPayments(shop.book, shop.actions, MarketDeviceStore(shop.disk), shop.wallet) { T0 + 601 }
            assertIs<OrderPaymentOutcome.Unclear>(later.checkAgain(shop.key))
            assertEquals(1, shop.wallet.paid.size)
        }

    @Test
    fun askingAWalletAgainMayPayWhatTheSellerStillWaitsFor() =
        runTest {
            val shop = shop()
            shop.wallet.answer = { InvoiceOutcome.Unclear(PayerFailure.Unexpected("timeout")) }
            shop.wallet.paysWhenAsked = true
            shop.pay(shop.request())
            assertIs<OrderPaymentOutcome.Unclear>(shop.payments.checkAgain(shop.key) { it.amountInSats != 21_000L })
            assertEquals(1, shop.wallet.paid.size)
            assertIs<OrderPaymentOutcome.Paid>(shop.payments.checkAgain(shop.key))
            assertEquals(
                1,
                shop.wallet.paid
                    .distinct()
                    .size,
                "the same invoice",
            )
        }

    @Test
    fun aDirectPaymentIsWantedUntilTheOrderCloses() =
        runTest {
            val shop = shop()
            val record = OrderPaymentRecord(shop.key.toValue(), null, PaymentMedium.LIGHTNING.code, invoice(), 21_000, OrderPaymentState.UNCLEAR, startedAt = T0)
            assertTrue(shop.payments.checkBegun(record).isWanted)
            shop.cancel()
            assertEquals(setOf(RequestBlocker.CANCELLED), shop.payments.checkBegun(record).blockers)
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
    fun anAnsweredOrderIsNotReplacedAfterARestart() =
        runTest {
            val shop = shop()
            val real = shop.book[shop.key]!!.creation!!
            val store = MarketDeviceStore(shop.disk)
            val book = OrderBook(shop.merchant.pubKey).also { it.add(real) }
            OrderActions(shop.merchant.pubKey, book, Nip17DmSender(Port(shop.merchant)), store::keepVersion) { T0 }.setStatus(shop.key, OrderStatus.PENDING)

            val swap = RumorAssembler.assembleRumor(shop.buyer.pubKey, OrderTemplates.order(OrderDraft(shop.merchant.pubKey, shop.book[shop.key]!!.items.map { it.copy(quantity = 9) }, 21_000, orderId = "o1"), T0 - 500))
            val restarted = OrderBook(shop.merchant.pubKey)
            restarted.settle(MarketDeviceStore(MutableStateFlow(MarketDeviceState.decode(shop.disk.value.encode())!!)).versions())
            restarted.addAll(listOf(swap, real))
            assertEquals(real.id, restarted[shop.key]?.creation?.id)

            // On a device that never answered it, the seller chooses.
            val fresh = OrderBook(shop.merchant.pubKey).also { it.addAll(listOf(swap, real)) }
            val actions = OrderActions(shop.merchant.pubKey, fresh, Nip17DmSender(Port(shop.merchant))) { T0 }
            assertFailsWith<UserNoticeException> { actions.setStatus(shop.key, OrderStatus.CONFIRMED) }
            assertFailsWith<UserNoticeException> { actions.chooseVersion(shop.key, "00") }
            actions.chooseVersion(shop.key, real.id)
            assertEquals(false, fresh[shop.key]?.hasConflict)
            actions.setStatus(shop.key, OrderStatus.CONFIRMED)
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
