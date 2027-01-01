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
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTestKit.T0
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTestKit.invoice
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTestKit.lightning
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTestKit.preimage
import com.vitorpamplona.amethyst.commons.notices.MarketNotice
import com.vitorpamplona.amethyst.commons.notices.NwcFailure
import com.vitorpamplona.amethyst.commons.notices.UserNoticeException
import com.vitorpamplona.amethyst.commons.service.InvoiceOutcome
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip17Dm.NIP17Factory
import com.vitorpamplona.quartz.nip17Dm.base.BaseDMGroupEvent
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.MakeInvoiceMethod
import com.vitorpamplona.quartz.nip59Giftwrap.rumors.RumorAssembler
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderKey
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderMessageEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderStatus
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentMedium
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** One move per order at a time, and nothing is said twice, whatever fails. */
@OptIn(ExperimentalCoroutinesApi::class)
class OrderDeskTest {
    /** Like the app's port: the message is in the book before it is sent. */
    private class Port(
        override val signer: NostrSigner,
        val book: OrderBook,
    ) : Nip17SendPort {
        val sent = ArrayList<NIP17Factory.Result>()
        var fails = false
        var takes = true
        var gate: CompletableDeferred<Unit>? = null
        val forgiven = ArrayList<String>()
        val late = MutableStateFlow(false)

        /** False while nobody knows where the other side reads: what is sent then reaches no one. */
        var knowsInbox = true

        override suspend fun findInboxes(people: Set<HexKey>) {
            assertEquals(2, people.size)
            knowsInbox = true
        }

        override fun forgiveDials(result: NIP17Factory.Result) {
            forgiven += result.msg.id
        }

        override fun acceptance(message: HexKey) = late

        override suspend fun isAccepted(result: NIP17Factory.Result) = takes && knowsInbox

        override fun showLocally(
            rumor: BaseDMGroupEvent,
            retry: suspend () -> Unit,
        ) {
            book.add(rumor as OrderMessageEvent)
        }

        override suspend fun deliver(result: NIP17Factory.Result) {
            gate?.await()
            if (fails) throw IllegalStateException("no relay")
            sent += result
        }
    }

    private class Invoices : InvoiceMaker {
        var made = 0
        var fails = false
        var onMaking: () -> Unit = {}

        override fun sources() = listOf(InvoiceSource.Wallet("w", "Wallet"))

        override suspend fun invoice(
            source: InvoiceSource,
            sats: Long,
            expirySeconds: Long,
        ): String {
            made++
            onMaking()
            if (fails) throw UserNoticeException(MarketNotice.NoInvoiceFromWallet(NwcFailure.TimedOut))
            return invoice(sats, seed = made)
        }
    }

    private class NoWallet : OrderWallet {
        override fun canPayInvoices() = false

        override suspend fun payInvoice(
            bolt11: String,
            payer: String?,
            onTry: suspend (payer: String) -> Unit,
        ): InvoiceOutcome = error("nothing may be paid here")

        override suspend fun checkInvoice(
            bolt11: String,
            payer: String,
            mayPay: () -> Boolean,
        ): InvoiceOutcome? = error("nothing may be paid here")

        override suspend fun invoiceFor(
            lightningAddress: String,
            sats: Long,
        ): String = error("nothing may be paid here")

        override suspend fun ecashMint(
            mints: List<String>,
            sats: Long,
        ): String = error("nothing may be paid here")

        override suspend fun takeEcash(
            mint: String,
            sats: Long,
            keep: suspend (String) -> Unit,
        ): String = error("nothing may be paid here")

        override suspend fun returnEcash(token: String) = error("nothing may be paid here")
    }

    private class Shop(
        scope: TestScope,
        asBuyer: Boolean = false,
    ) {
        val buyer = NostrSignerInternal(KeyPair())
        val merchant = NostrSignerInternal(KeyPair())
        val me = if (asBuyer) buyer else merchant
        val key = OrderKey(buyer.pubKey, merchant.pubKey, "o1")
        val book = OrderBook(me.pubKey)
        val port = Port(me, book)
        val invoices = Invoices()
        val store = MarketDeviceStore()
        val actions = OrderActions(me.pubKey, book, Nip17DmSender(port), keepUnconfirmed = store::keepUnconfirmed) { T0 + 20 }
        val payments = OrderPayments(book, actions, MarketDeviceStore(MutableStateFlow(MarketDeviceState())) {}, NoWallet()) { T0 + 20 }
        val desk = OrderDesk(book, actions, payments, invoices, scope.backgroundScope) { T0 + 20 }

        init {
            val draft = OrderTestKit.draft().let { OrderDraft(merchant.pubKey, it.items.map { item -> item.copy(address = item.address.copy(pubKeyHex = merchant.pubKey)) }, it.amountInSats, orderId = "o1") }
            book.add(RumorAssembler.assembleRumor(buyer.pubKey, OrderTemplates.order(draft, T0)))
        }

        fun order() = book[key]!!
    }

    @Test
    fun aMoveThatIsOnlyQueuedStaysAndGoesOutAsItIs() =
        runTest {
            val shop = Shop(this).also { it.port.takes = false }
            shop.desk.cancel(shop.key, "sorry")
            runCurrent()
            val move = shop.desk.moveOf(shop.key)
            assertEquals(MarketNotice.NotConfirmedByRelay, move?.failure)
            assertNotNull(move?.unsent)
            shop.port.takes = true
            shop.desk.retry(shop.key)
            runCurrent()
            assertNull(shop.desk.moveOf(shop.key))
            assertEquals(
                1,
                shop.port.sent
                    .map { it.msg.id }
                    .distinct()
                    .size,
            )
        }

    /** An order of a buyer who left checkout after no relay answered. */
    private fun TestScope.queuedOrder() =
        Shop(this, asBuyer = true).also { shop ->
            shop.port.takes = false
            launch { shop.actions.resend(assertNotNull(shop.order().creation)) }
            runCurrent()
        }

    @Test
    fun anOrderNoRelayHasIsSentAgainAsItWas() =
        runTest {
            val shop = queuedOrder()
            val id = shop.order().creation?.id
            assertTrue(shop.order().isUnconfirmed)
            assertEquals(OrderStep.SEND_AGAIN, shop.order().nextStep())
            assertEquals(setOf(OrderAction.SEND_AGAIN, OrderAction.CANCEL), shop.order().actions())
            assertTrue(shop.order().needsMe())

            assertTrue(shop.desk.sendAgain(shop.key))
            runCurrent()
            assertEquals(MarketNotice.NotConfirmedByRelay, shop.desk.moveOf(shop.key)?.failure)
            shop.port.takes = true
            assertTrue(shop.desk.sendAgain(shop.key))
            runCurrent()
            assertNull(shop.desk.moveOf(shop.key))
            assertFalse(shop.order().isUnconfirmed)
            assertEquals(OrderStep.REQUEST_PAYMENT, shop.order().nextStep())
            assertEquals(setOf(id), shop.port.sent.mapTo(HashSet()) { it.msg.id })
            assertTrue(shop.store.unconfirmed().isEmpty())
        }

    @Test
    fun sendingAgainFirstFindsWhereTheSellerReads() =
        runTest {
            val shop = queuedOrder()
            // As after a restart with no connection.
            shop.port.takes = true
            shop.port.knowsInbox = false
            shop.desk.sendAgain(shop.key)
            runCurrent()
            assertNull(shop.desk.moveOf(shop.key))
            assertFalse(shop.order().isUnconfirmed)
        }

    @Test
    fun onlyWhatIsSentAgainIsDialedAtOnce() =
        runTest {
            val shop = Shop(this).also { it.port.takes = false }
            shop.desk.cancel(shop.key)
            runCurrent()
            assertTrue(shop.port.forgiven.isEmpty(), "a first send waits like everything else")
            shop.desk.retry(shop.key)
            runCurrent()
            assertEquals(1, shop.port.forgiven.size)
        }

    @Test
    fun aRelayThatTakesTheOrderLateConfirmsIt() =
        runTest {
            val shop = queuedOrder()
            backgroundScope.launch { shop.actions.watchUnconfirmed() }
            shop.desk.sendAgain(shop.key)
            runCurrent()
            assertTrue(shop.order().isUnconfirmed)
            assertNotNull(shop.desk.moveOf(shop.key))
            shop.port.late.value = true
            runCurrent()
            assertFalse(shop.order().isUnconfirmed)
            assertNull(shop.desk.moveOf(shop.key), "nothing failed after all")
            assertTrue(shop.store.unconfirmed().isEmpty())
        }

    @Test
    fun aSellerWhoAnswersHasTheOrder() =
        runTest {
            val shop = queuedOrder()
            backgroundScope.launch { shop.actions.watchUnconfirmed() }
            shop.book.add(RumorAssembler.assembleRumor(shop.merchant.pubKey, OrderTemplates.paymentRequest(shop.key, 21_000, listOf(lightning(invoice())), null, "", T0 + 10)))
            runCurrent()
            assertTrue(OrderAction.PAY in shop.order().actions(T0 + 20))
            assertTrue(shop.store.unconfirmed().isEmpty())
        }

    @Test
    fun anUnconfirmedOrderOutlivesARestart() =
        runTest {
            val shop = queuedOrder()
            val saved =
                MarketDeviceState.restore(
                    shop.store.flow.value
                        .encode(),
                )
            assertFalse("Main St" in saved.toString())
            val order = MarketDeviceStore(MutableStateFlow(saved)).unconfirmed().single()
            val book = OrderBook(shop.me.pubKey)
            book.add(order)
            book.setConfirmed(order, false)
            assertEquals(OrderStep.SEND_AGAIN, book[shop.key]?.nextStep())
            assertEquals(shop.order().creation?.id, book[shop.key]?.creation?.id)
        }

    @Test
    fun aSecondTapSendsNothing() =
        runTest {
            val shop = Shop(this)
            shop.port.gate = CompletableDeferred()
            assertTrue(shop.desk.requestPayment(shop.key, 21_000, InvoiceSource.Wallet("w", "Wallet"), 600))
            assertFalse(shop.desk.requestPayment(shop.key, 21_000, InvoiceSource.Wallet("w", "Wallet"), 600))
            runCurrent()
            assertTrue(shop.desk.moveOf(shop.key)!!.isSending)
            assertFalse(shop.desk.cancel(shop.key))
            shop.port.gate!!.complete(Unit)
            runCurrent()
            assertNull(shop.desk.moveOf(shop.key))
            assertEquals(1, shop.port.sent.size)
            assertEquals(1, shop.invoices.made)
            assertEquals(21_000, shop.order().requestedSats)
        }

    @Test
    fun aMessageThatDidNotGoOutIsSentAgainAsItWas() =
        runTest {
            val shop = Shop(this)
            shop.port.fails = true
            shop.desk.requestPayment(shop.key, 21_000, InvoiceSource.Wallet("w", "Wallet"), 600)
            runCurrent()
            val failed = assertNotNull(shop.desk.moveOf(shop.key))
            assertEquals(MarketNotice.OrderUpdateNotSent, failed.failure)
            assertNotNull(failed.unsent)
            // The order shows it already, so nothing else may be said before it is out.
            assertFalse(shop.desk.setStatus(shop.key, OrderStatus.CONFIRMED))
            shop.desk.dismiss(shop.key)
            assertNotNull(shop.desk.moveOf(shop.key))

            shop.desk.retry(shop.key)
            runCurrent()
            assertEquals(
                failed.unsent.id,
                shop.desk
                    .moveOf(shop.key)
                    ?.unsent
                    ?.id,
                "still the same one after a second failure",
            )

            shop.port.fails = false
            shop.desk.retry(shop.key)
            runCurrent()
            assertNull(shop.desk.moveOf(shop.key))
            assertEquals(
                failed.unsent.id,
                shop.port.sent
                    .single()
                    .msg.id,
            )
            assertEquals(1, shop.order().requests.size)
            assertEquals(1, shop.invoices.made)
        }

    @Test
    fun aWalletThatMakesNoInvoiceLeavesTheOrderAsItWas() =
        runTest {
            val shop = Shop(this)
            shop.invoices.fails = true
            shop.desk.requestPayment(shop.key, 21_000, InvoiceSource.Wallet("w", "Wallet"), 600)
            runCurrent()
            val failed = assertNotNull(shop.desk.moveOf(shop.key))
            assertEquals(MarketNotice.NoInvoiceFromWallet(NwcFailure.TimedOut), failed.failure)
            assertNull(failed.unsent)
            assertTrue(shop.order().requests.isEmpty())

            // Another way to be paid may be tried right away.
            shop.invoices.fails = false
            assertTrue(shop.desk.requestPayment(shop.key, 21_000, InvoiceSource.Written("x"), 600))
            runCurrent()
            assertNull(shop.desk.moveOf(shop.key))
            assertEquals(1, shop.order().requests.size)
        }

    @Test
    fun anOlderMessageOfMineThatLoadsMeanwhileIsNotTheUnsentOne() =
        runTest {
            val shop = Shop(this)
            val older = RumorAssembler.assembleRumor(shop.merchant.pubKey, OrderTemplates.paymentRequest(shop.key, 21_000, listOf(lightning(invoice(seed = 9))), null, "", T0 + 5))
            shop.invoices.fails = true
            shop.invoices.onMaking = { shop.book.add(older) }
            shop.desk.requestPayment(shop.key, 21_000, InvoiceSource.Wallet("w", "Wallet"), 600)
            runCurrent()
            assertEquals(1, shop.order().requests.size, "it came in")
            val failed = assertNotNull(shop.desk.moveOf(shop.key))
            assertNull(failed.unsent)

            shop.invoices.fails = false
            shop.desk.retry(shop.key)
            runCurrent()
            assertNull(shop.desk.moveOf(shop.key))
            assertEquals(2, shop.invoices.made, "trying again asks the wallet again")
            assertFalse(shop.port.sent.any { it.msg.id == older.id })
            assertEquals(2, shop.order().requests.size)
        }

    @Test
    fun aRelayThatTakesAMessageLateEndsItsMove() =
        runTest {
            val shop = Shop(this).also { it.port.takes = false }
            shop.desk.setStatus(shop.key, OrderStatus.PENDING)
            runCurrent()
            assertNotNull(shop.desk.moveOf(shop.key)?.unsent)
            assertFalse(shop.desk.requestPayment(shop.key, 21_000, InvoiceSource.Wallet("w", "Wallet"), 600))

            shop.port.late.value = true
            runCurrent()
            assertNull(shop.desk.moveOf(shop.key), "it went out after all")
            shop.port.takes = true
            assertTrue(shop.desk.requestPayment(shop.key, 21_000, InvoiceSource.Wallet("w", "Wallet"), 600))
            runCurrent()
            assertEquals(1, shop.order().requests.size)
            assertEquals(2, shop.port.sent.size, "the first was not sent twice")
        }

    @Test
    fun whatTheOrderNoLongerAllowsIsRefused() =
        runTest {
            val shop = Shop(this)
            shop.desk.setStatus(shop.key, OrderStatus.COMPLETED)
            runCurrent()
            assertEquals(MarketNotice.NotPossibleNow, shop.desk.moveOf(shop.key)?.failure)
            shop.desk.dismiss(shop.key)
            assertNull(shop.desk.moveOf(shop.key))
            assertTrue(shop.port.sent.isEmpty())
        }

    @Test
    fun aReceiptThatDidNotGoOutIsSentOnce() =
        runTest {
            val shop = Shop(this, asBuyer = true)
            val request = RumorAssembler.assembleRumor(shop.merchant.pubKey, OrderTemplates.paymentRequest(shop.key, 21_000, listOf(lightning(invoice())), null, "", T0 + 10))
            shop.book.add(request)
            val payment = PaymentElsewhere(shop.key, request.id, PaymentMedium.LIGHTNING.code, invoice(), 21_000)
            shop.port.fails = true
            shop.desk.markAsPaid(payment, preimage().toHexKey())
            runCurrent()
            assertEquals(MarketNotice.ReceiptNotSent, shop.desk.moveOf(shop.key)?.failure)
            shop.port.fails = false
            shop.desk.retry(shop.key)
            runCurrent()
            assertNull(shop.desk.moveOf(shop.key))
            assertEquals(1, shop.port.sent.size)
            assertEquals(1, shop.order().receipts.size)
        }

    @Test
    fun theWalletIsNotToldWhatTheInvoiceIsFor() =
        runTest {
            var asked: MakeInvoiceMethod? = null
            val failure =
                assertFailsWith<UserNoticeException> {
                    walletInvoice(21_000, 600) { request, onTimeout, _ ->
                        asked = request as MakeInvoiceMethod
                        onTimeout()
                    }
                }
            assertEquals(MarketNotice.NoInvoiceFromWallet(NwcFailure.TimedOut), failure.notice)
            assertEquals(21_000_000, asked?.params?.amount)
            assertEquals(600, asked?.params?.expiry)
            assertNull(asked?.params?.description)
        }
}
