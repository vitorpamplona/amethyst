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
import com.vitorpamplona.amethyst.commons.model.nip47WalletConnect.NwcWalletEntryNorm
import com.vitorpamplona.amethyst.commons.model.payments.PayerFailure
import com.vitorpamplona.amethyst.commons.model.payments.PaymentSource
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.DirectPayment
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTestKit.T0
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTestKit.invoice
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTestKit.lightning
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTestKit.preimage
import com.vitorpamplona.amethyst.commons.notices.MarketNotice
import com.vitorpamplona.amethyst.commons.service.InvoiceOutcome
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip17Dm.NIP17Factory
import com.vitorpamplona.quartz.nip47WalletConnect.Nip47WalletConnect
import com.vitorpamplona.quartz.nip59Giftwrap.rumors.RumorAssembler
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderKey
import com.vitorpamplona.quartz.nip99Classifieds.orders.PaymentRequestEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class PayOrderViewModelTest {
    private class Shop(
        isSaved: Boolean = true,
    ) {
        val buyer = NostrSignerInternal(KeyPair())
        val merchant = NostrSignerInternal(KeyPair())
        val key = OrderKey(buyer.pubKey, merchant.pubKey, "o1")
        var isOffline = false

        /** Whether a relay says it has what it is sent. */
        var takes = true
        val port =
            object : Nip17SendPort {
                override val signer: NostrSigner = buyer

                override fun nip17Enabled() = true

                override suspend fun isAccepted(result: NIP17Factory.Result) = takes

                override suspend fun deliver(result: NIP17Factory.Result) {
                    if (isOffline) throw IllegalStateException("offline")
                }
            }
        val paid = ArrayList<Pair<String, String?>>()
        var answer: suspend () -> InvoiceOutcome = { InvoiceOutcome.Paid(preimage().toHexKey()) }
        var taken = 0
        var beforeKeep: () -> Unit = {}
        var afterKeep: () -> Unit = {}
        val returned = ArrayList<String>()
        val wallet =
            object : OrderWallet {
                override fun canPayInvoices() = true

                override suspend fun payInvoice(
                    bolt11: String,
                    payer: String?,
                    onTry: suspend (payer: String) -> Unit,
                ): InvoiceOutcome {
                    onTry(payer ?: FIRST.id)
                    paid += bolt11 to payer
                    return answer()
                }

                override suspend fun checkInvoice(
                    bolt11: String,
                    payer: String,
                    mayPay: () -> Boolean,
                ): InvoiceOutcome? = answer().also { paid += bolt11 to payer }

                override suspend fun invoiceFor(
                    lightningAddress: String,
                    sats: Long,
                ) = invoice(sats)

                override suspend fun ecashMint(
                    mints: List<String>,
                    sats: Long,
                ) = mints.first()

                override suspend fun takeEcash(
                    mint: String,
                    sats: Long,
                    keep: suspend (String) -> Unit,
                ): String {
                    taken++
                    beforeKeep()
                    keep("cashuBtoken")
                    afterKeep()
                    return "cashuBtoken"
                }

                override suspend fun returnEcash(token: String) {
                    returned += token
                }
            }
        val book = OrderBook(buyer.pubKey)
        var time = T0 + 20
        val disk = MutableStateFlow(MarketDeviceState())
        val actions = OrderActions(buyer.pubKey, book, Nip17DmSender(port)) { time }
        val payments = OrderPayments(book, actions, MarketDeviceStore(disk, isSaved), wallet) { time }

        init {
            val draft = OrderTestKit.draft().let { OrderDraft(merchant.pubKey, it.items.map { item -> item.copy(address = item.address.copy(pubKeyHex = merchant.pubKey)) }, 21_000, orderId = "o1") }
            book.add(RumorAssembler.assembleRumor(buyer.pubKey, OrderTemplates.order(draft, T0)))
        }

        fun request(
            sats: Long = 21_000,
            at: Long = T0 + 10,
            seed: Int = 1,
        ): PaymentRequestEvent = RumorAssembler.assembleRumor(merchant.pubKey, OrderTemplates.paymentRequest(key, sats, listOf(lightning(invoice(sats, seed))), null, "", at)).also { book.add(it) }

        fun cancel() = book.add(RumorAssembler.assembleRumor(merchant.pubKey, OrderTemplates.status(key, merchant.pubKey, OrderStatus.CANCELLED, "", T0 + 15)))

        fun open(
            scope: TestScope,
            requestId: String? = null,
            direct: DirectPayment? = null,
        ) = PayOrderViewModel(key, requestId, direct, book, payments, actions, { listOf(FIRST, SECOND) }, UnconfinedTestDispatcher(scope.testScheduler)) { time }
    }

    private fun PayOrderViewModel.stage() = state.value.stage

    @Test
    fun payingEndsWithTheReceipt() =
        runTest {
            val shop = Shop()
            val request = shop.request()
            val pay = shop.open(this)
            assertEquals(request.id, assertIs<PayOrderStage.Choose>(pay.stage()).check.request.id)
            pay.pay()
            assertEquals(21_000, assertIs<PayOrderStage.Paid>(pay.stage()).amountInSats)
            assertEquals(listOf<String?>(null), shop.paid.map { it.second })
            pay.pay()
            assertEquals(1, shop.paid.size)
        }

    @Test
    fun nothingIsPaidBeforeTheBuyerAcceptsAnotherTotal() =
        runTest {
            val shop = Shop()
            shop.request(25_000)
            val pay = shop.open(this)
            assertFalse(pay.state.value.canPay)
            pay.pay()
            assertTrue(shop.paid.isEmpty())
            pay.acceptChanges(true)
            pay.pay()
            assertEquals(25_000, assertIs<PayOrderStage.Paid>(pay.stage()).amountInSats)
        }

    @Test
    fun aNewWarningIsAskedAboutAgain() =
        runTest {
            val shop = Shop()
            val request = shop.request(25_000)
            val pay = shop.open(this, request.id)
            pay.acceptChanges(true)
            shop.request(30_000, at = T0 + 15, seed = 2)
            assertFalse(pay.state.value.acceptsChanges)
            assertFalse(pay.state.value.canPay)
        }

    @Test
    fun onlyTheWalletPickedPays() =
        runTest {
            val shop = Shop()
            shop.request()
            shop.answer = { InvoiceOutcome.Unclear(PayerFailure.Unexpected("timeout")) }
            val pay = shop.open(this)
            pay.selectWallet(PayWith.Wallet(SECOND.id))
            pay.pay()
            assertIs<PayOrderStage.Unclear>(pay.stage())
            // Asked again, it is the same wallet and the same invoice.
            shop.answer = { InvoiceOutcome.Paid(preimage().toHexKey()) }
            pay.checkAgain()
            assertIs<PayOrderStage.Paid>(pay.stage())
            assertEquals(listOf<String?>(SECOND.id, SECOND.id), shop.paid.map { it.second })
            assertEquals(
                1,
                shop.paid
                    .map { it.first }
                    .distinct()
                    .size,
            )
        }

    @Test
    fun anUnclearPaymentIsNeverOfferedAgain() =
        runTest {
            val shop = Shop()
            shop.request()
            shop.answer = { InvoiceOutcome.Unclear(PayerFailure.Unexpected("timeout")) }
            val pay = shop.open(this)
            pay.pay()
            pay.pay()
            assertEquals(1, shop.paid.size)
            assertFalse(pay.state.value.canPay)
            // The dialog opened anew knows too.
            assertIs<PayOrderStage.Unclear>(shop.open(this).stage())
            pay.iDidNotPay()
            assertIs<PayOrderStage.Choose>(pay.stage())
        }

    @Test
    fun anotherWalletGetsTheInvoiceAndNothingIsPaidHere() =
        runTest {
            val shop = Shop()
            shop.request()
            val pay = shop.open(this)
            pay.selectWallet(PayWith.AnotherWallet)
            assertTrue(pay.state.value.goesElsewhere)
            pay.pay()
            val waiting = assertIs<PayOrderStage.Elsewhere>(pay.stage()).payment
            assertTrue(waiting.uri.startsWith("lightning:lnbc"))
            assertTrue(shop.paid.isEmpty())
            pay.iPaid("ff".repeat(32))
            assertIs<PayOrderStage.Elsewhere>(pay.stage(), "a proof of something else sends no receipt")
            assertNotNull(pay.state.value.notice)
            pay.iPaid(preimage().toHexKey())
            assertIs<PayOrderStage.Paid>(pay.stage())
        }

    @Test
    fun aPaymentOpenInAnotherWalletIsNotWantedOnceTheOrderIsCancelled() =
        runTest {
            val shop = Shop()
            shop.request()
            val pay = shop.open(this)
            pay.selectWallet(PayWith.AnotherWallet)
            pay.pay()
            assertTrue(assertIs<PayOrderStage.Elsewhere>(pay.stage()).check.isWanted)
            shop.request(25_000, at = T0 + 12, seed = 2)
            assertTrue(RequestWarning.REQUESTS_DIFFER in assertIs<PayOrderStage.Elsewhere>(pay.stage()).check.warnings)

            shop.cancel()
            assertEquals(setOf(RequestBlocker.CANCELLED), assertIs<PayOrderStage.Elsewhere>(pay.stage()).check.blockers)
            assertFalse(assertIs<PayOrderStage.Elsewhere>(shop.open(this).stage()).check.isWanted, "opened anew")
            // It may have been paid just before.
            pay.iPaid(preimage().toHexKey())
            assertIs<PayOrderStage.Paid>(pay.stage())
        }

    @Test
    fun aPaymentOpenInAnotherWalletIsNotWantedOnceItsInvoiceEnded() =
        runTest {
            val shop = Shop()
            shop.request()
            val pay = shop.open(this)
            pay.selectWallet(PayWith.AnotherWallet)
            pay.pay()
            shop.time = T0 + 601
            pay.refresh()
            assertTrue(RequestBlocker.EXPIRED in assertIs<PayOrderStage.Elsewhere>(pay.stage()).check.blockers)
            pay.iDidNotPay()
            assertIs<PayOrderStage.Blocked>(pay.stage())
        }

    @Test
    fun checkingAgainSaysWhetherItMayPay() =
        runTest {
            val shop = Shop()
            shop.request()
            shop.answer = { InvoiceOutcome.Unclear(PayerFailure.Unexpected("timeout")) }
            val pay = shop.open(this)
            pay.selectWallet(PayWith.Wallet(SECOND.id))
            pay.pay()
            assertTrue(assertIs<PayOrderStage.Unclear>(pay.stage()).mayPayNow)
            shop.cancel()
            assertFalse(assertIs<PayOrderStage.Unclear>(pay.stage()).mayPayNow)
        }

    @Test
    fun aReceiptThatDidNotGoOutIsSentAgainWithoutPaying() =
        runTest {
            val shop = Shop()
            shop.request()
            shop.isOffline = true
            val pay = shop.open(this)
            pay.pay()
            assertIs<PayOrderStage.ReceiptNotSent>(pay.stage())
            shop.isOffline = false
            pay.sendReceipt()
            assertIs<PayOrderStage.Paid>(pay.stage())
            assertEquals(1, shop.paid.size)
        }

    @Test
    fun twoTapsPayOnce() =
        runTest {
            val shop = Shop()
            shop.request()
            val gate = CompletableDeferred<InvoiceOutcome>()
            shop.answer = { gate.await() }
            val pay = shop.open(this)
            pay.pay()
            assertEquals(PayOrderStage.Paying, pay.stage())
            pay.pay()
            gate.complete(InvoiceOutcome.Paid(preimage().toHexKey()))
            assertIs<PayOrderStage.Paid>(pay.stage())
            assertEquals(1, shop.paid.size)
        }

    @Test
    fun aRequestEndsWhileTheDialogIsOpen() =
        runTest {
            val shop = Shop()
            shop.request()
            val pay = shop.open(this)
            assertIs<PayOrderStage.Choose>(pay.stage())
            shop.time = T0 + 700
            pay.refresh()
            assertTrue(RequestBlocker.EXPIRED in assertIs<PayOrderStage.Blocked>(pay.stage()).check.blockers)
        }

    @Test
    fun withoutARequestOnlyTheCheckoutPays() =
        runTest {
            val shop = Shop()
            assertEquals(PayOrderStage.NothingToPay, shop.open(this).stage())
            val pay = shop.open(this, direct = DirectPayment.ToLightningAddress("shop@example.com"))
            assertEquals(21_000, assertIs<PayOrderStage.ChooseDirect>(pay.stage()).amountInSats)
            pay.pay()
            assertIs<PayOrderStage.Paid>(pay.stage())
        }

    @Test
    fun anAcceptedTotalIsNotSwappedForAnother() =
        runTest {
            val shop = Shop()
            val first = shop.request(22_000)
            val pay = shop.open(this)
            pay.acceptChanges(true)
            assertTrue(pay.state.value.canPay)
            val seen = pay.state.value.offer

            val second = shop.request(100_000, at = T0 + 15, seed = 2)
            assertEquals(first.id, assertIs<PayOrderStage.Choose>(pay.stage()).check.request.id, "the request on screen stays")
            assertEquals(
                second.id,
                pay.state.value.newer
                    ?.request
                    ?.id,
            )
            assertFalse(pay.state.value.canPay, "that there are two now is new")

            pay.openNewer()
            assertEquals(100_000, pay.state.value.amountInSats)
            assertFalse(pay.state.value.acceptsChanges)
            pay.acceptChanges(true)
            // Drawn before the new one was opened, tapped after.
            pay.pay(seen)
            assertTrue(shop.paid.isEmpty())
            assertEquals(MarketNotice.PaymentChanged, pay.state.value.notice)
            pay.pay()
            assertEquals(100_000, assertIs<PayOrderStage.Paid>(pay.stage()).amountInSats)
        }

    @Test
    fun theFirstRequestIsShownWhenItComesAndTheNextIsAnnounced() =
        runTest {
            val shop = Shop()
            val pay = shop.open(this)
            assertEquals(PayOrderStage.NothingToPay, pay.stage())
            val first = shop.request()
            assertEquals(first.id, assertIs<PayOrderStage.Choose>(pay.stage()).check.request.id)
            pay.pay()
            assertIs<PayOrderStage.Paid>(pay.stage())
            shop.time = T0 + 30
            val next = shop.request(5_000, at = T0 + 25, seed = 2)
            assertIs<PayOrderStage.Paid>(pay.stage())
            assertEquals(
                next.id,
                pay.state.value.newer
                    ?.request
                    ?.id,
            )
        }

    @Test
    fun aRequestDoesNotTakeThePlaceOfTheOrdersOwnTotal() =
        runTest {
            val shop = Shop()
            val pay = shop.open(this, direct = DirectPayment.ToLightningAddress("shop@example.com"))
            shop.request(100_000)
            assertEquals(21_000, assertIs<PayOrderStage.ChooseDirect>(pay.stage()).amountInSats)
            pay.openNewer()
            assertEquals(100_000, assertIs<PayOrderStage.Choose>(pay.stage()).check.amountInSats)
        }

    @Test
    fun anAccountThatIsNotSavedAsksBeforeItPays() =
        runTest {
            for (direct in listOf(null, DirectPayment.ToLightningAddress("shop@example.com"), DirectPayment.WithEcash(MINTS))) {
                val shop = Shop(isSaved = false)
                if (direct == null) shop.request()
                val pay = shop.open(this, direct = direct)
                assertFalse(pay.state.value.canPay)
                pay.pay()
                assertEquals(0, shop.paid.size + shop.taken)
                pay.acceptForgetting(true)
                pay.pay()
                assertIs<PayOrderStage.Paid>(pay.stage())
                assertEquals(1, shop.paid.size + shop.taken)
            }
        }

    @Test
    fun anOrderNoRelayHasIsNotPaid() =
        runTest {
            val shop = Shop()
            shop.takes = false
            val pay = shop.open(this, direct = DirectPayment.ToLightningAddress("shop@example.com"))
            pay.pay()
            assertFalse(pay.state.value.canPay)
            assertNull(pay.state.value.offer)
            assertEquals(PayOrderStage.NotPlaced, pay.stage())
            pay.sendOrderAgain()
            assertEquals(PayOrderStage.NotPlaced, pay.stage())
            assertEquals(MarketNotice.NotConfirmedByRelay, pay.state.value.notice)
            shop.takes = true
            pay.sendOrderAgain()
            assertIs<PayOrderStage.ChooseDirect>(pay.stage())
            assertTrue(shop.paid.isEmpty())
            pay.pay()
            assertIs<PayOrderStage.Paid>(pay.stage())
        }

    @Test
    fun lostPaymentsAreAskedAboutApartFromTheOtherChanges() =
        runTest {
            val shop = Shop()
            shop.disk.value = MarketDeviceState(paymentsLostAt = T0 + 15)
            shop.request(25_000)
            val pay = shop.open(this)
            assertEquals(setOf(RequestWarning.TOTAL_CHANGED, RequestWarning.SAVED_PAYMENTS_LOST), assertIs<PayOrderStage.Choose>(pay.stage()).check.warnings)
            pay.acceptChanges(true)
            assertFalse(pay.state.value.canPay, "the tick for the other total says nothing about the wallet")
            pay.pay()
            pay.acceptChanges(false)
            pay.checkedWallet(true)
            assertFalse(pay.state.value.canPay, "and the other way round")
            pay.pay()
            assertTrue(shop.paid.isEmpty())
            pay.acceptChanges(true)
            pay.pay()
            assertIs<PayOrderStage.Paid>(pay.stage())
            assertEquals(1, shop.paid.size)
        }

    @Test
    fun aDirectPaymentAfterTheLossIsNotOfferedRightAway() =
        runTest {
            for (direct in listOf(DirectPayment.ToLightningAddress("shop@example.com"), DirectPayment.WithEcash(MINTS))) {
                val shop = Shop()
                shop.disk.value = MarketDeviceState(paymentsLostAt = T0 + 15)
                val pay = shop.open(this, direct = direct)
                assertIs<PayOrderStage.ChooseDirect>(pay.stage())
                assertFalse(pay.state.value.canPay)
                pay.pay()
                assertEquals(0, shop.paid.size + shop.taken)
                pay.checkedWallet(true)
                pay.opened()
                assertFalse(pay.state.value.canPay, "opened again, it is asked again")
                pay.checkedWallet(true)
                pay.pay()
                assertIs<PayOrderStage.Paid>(pay.stage())
                assertEquals(1, shop.paid.size + shop.taken)
            }
        }

    /** The app dies in the middle of an ecash payment and starts again. */
    private suspend fun Shop.crash(isTokenKept: Boolean) {
        val killed: () -> Unit = { throw Killed() }
        if (isTokenKept) afterKeep = killed else beforeKeep = killed
        assertFailsWith<Killed> { payments.payDirectlyWithEcash(key, MINTS) }
        afterKeep = {}
        beforeKeep = {}
    }

    private class Killed : Throwable()

    @Test
    fun ecashThatNeverWentOutGoesBackOrOut() =
        runTest {
            val back = Shop()
            back.crash(isTokenKept = true)
            val pay = back.open(this, direct = DirectPayment.WithEcash(MINTS))
            assertTrue(assertIs<PayOrderStage.ReceiptNotSent>(pay.stage()).record.canGoBack)
            pay.takeBack()
            assertEquals(listOf("cashuBtoken"), back.returned)
            assertIs<PayOrderStage.ChooseDirect>(pay.stage())

            val out = Shop()
            out.crash(isTokenKept = true)
            out.isOffline = true
            val send = out.open(this, direct = DirectPayment.WithEcash(MINTS))
            send.sendReceipt()
            // The seller may have it now.
            assertFalse(assertIs<PayOrderStage.ReceiptNotSent>(send.stage()).record.canGoBack)
            send.takeBack()
            assertTrue(out.returned.isEmpty())
            assertNotNull(send.state.value.notice)
            assertEquals(1, out.taken)
        }

    @Test
    fun ecashLostInACrashIsNotPaidAgainByItself() =
        runTest {
            val shop = Shop()
            shop.crash(isTokenKept = false)
            val pay = shop.open(this, direct = DirectPayment.WithEcash(MINTS))
            assertTrue(assertIs<PayOrderStage.Unclear>(pay.stage()).isEcashLost)
            assertFalse(pay.state.value.canPay)
            pay.pay()
            assertEquals(1, shop.taken)
        }

    private companion object {
        val MINTS = listOf("https://mint.example")
        val FIRST = PaymentSource.Cashu
        val SECOND = PaymentSource.Nwc(NwcWalletEntryNorm("second", "Savings", Nip47WalletConnect.Nip47URINorm("b".repeat(64), NormalizedRelayUrl("wss://nwc.example/"), secret = "c".repeat(64))))
    }
}
