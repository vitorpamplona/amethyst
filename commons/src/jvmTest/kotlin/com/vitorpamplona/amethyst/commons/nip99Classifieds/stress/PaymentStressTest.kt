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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.stress

import com.vitorpamplona.amethyst.commons.chats.privateDM.send.Nip17DmSender
import com.vitorpamplona.amethyst.commons.chats.privateDM.send.Nip17SendPort
import com.vitorpamplona.amethyst.commons.model.payments.PayerFailure
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.MarketDeviceState
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.MarketDeviceStore
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderActions
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderBook
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderDraft
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderPaymentOutcome
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderPaymentState
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderPayments
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTemplates
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTestKit
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTestKit.T0
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderWallet
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.RequestWarning
import com.vitorpamplona.amethyst.commons.nip99Classifieds.stress.StressKit.report
import com.vitorpamplona.amethyst.commons.notices.InvoicePaymentNotice
import com.vitorpamplona.amethyst.commons.notices.MarketNotice
import com.vitorpamplona.amethyst.commons.notices.UserNoticeException
import com.vitorpamplona.amethyst.commons.service.InvoiceOutcome
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip17Dm.NIP17Factory
import com.vitorpamplona.quartz.nip17Dm.base.BaseDMGroupEvent
import com.vitorpamplona.quartz.nip59Giftwrap.rumors.RumorAssembler
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderKey
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderMessageEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.PaymentReceiptEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.PaymentRequestEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderItemTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentMedium
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentOptionTag
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

/** The app is gone: nothing after it runs. */
private class AppKilled : Throwable()

/**
 * Money, relays and a disk that fail in every way they can, under a buyer who presses everything. What
 * the wallet, the mint and the seller really hold is counted beside what the app believes.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PaymentStressTest {
    private val sats = 21_000L

    /** What outlives the app. */
    private inner class World(
        val random: Random,
        val diskFails: Boolean,
        val trouble: Boolean = true,
    ) {
        val buyer = NostrSignerInternal(KeyPair())
        val merchant = NostrSignerInternal(KeyPair())
        val key = OrderKey(buyer.pubKey, merchant.pubKey, "o1")
        var disk = MarketDeviceState().encode()

        /** Invoices that settled, those that still may, and those the network gave up. */
        val settled = LinkedHashSet<String>()
        val pending = LinkedHashSet<String>()

        /** Ecash the mint made for an order. The wallet still has a note of it until the app says it wrote it down. */
        val minted = LinkedHashSet<String>()

        /** Ecash that left the wallet, what came back, and what the seller got. */
        private val letGo = LinkedHashSet<String>()
        val taken: Set<String> get() = letGo + minted.filter { token -> MarketDeviceState.decode(disk)!!.payments.any { it.proof == token } || receiptsAtSeller().any { receipt -> receipt.paymentProofs().any { it.proof == token } } }

        fun letGo(token: String) = letGo.add(token)

        val returned = LinkedHashSet<String>()
        val atSeller = LinkedHashMap<String, OrderMessageEvent>()
        val invoices = HashMap<String, Int>()
        var made = 1
        val log = ArrayList<String>()

        val order: OrderMessageEvent =
            RumorAssembler.assembleRumor(
                buyer.pubKey,
                OrderTemplates.order(OrderDraft(merchant.pubKey, listOf(OrderItemTag(Address(ClassifiedsEvent.KIND, merchant.pubKey, "mug"), 1)), sats, orderId = "o1"), T0),
            )
        val requests: List<PaymentRequestEvent> =
            listOf(
                listOf(OrderTestKit.lightning(newInvoice()), PaymentOptionTag(PaymentMedium.LIGHTNING, "shop@example.com")),
                listOf(OrderTestKit.lightning(newInvoice())),
            ).mapIndexed { n, options -> RumorAssembler.assembleRumor(merchant.pubKey, OrderTemplates.paymentRequest(key, sats, options, null, "$n", T0 + 10 + n)) }

        fun newInvoice(): String = OrderTestKit.invoice(sats, seed = made).also { invoices[it] = made++ }

        fun receiptsAtSeller() = atSeller.values.filterIsInstance<PaymentReceiptEvent>()

        fun payments() = settled.size + (taken - returned).size
    }

    /** One start of the app on what [world] kept. [killAt]: the moment it dies, counted in things it did. */
    private inner class App(
        val world: World,
        val killAt: Int,
    ) {
        private val random = world.random
        var moments = 0
        var isDead = false

        /** Every place the app hands over to something else: it can wait here, and die here. */
        suspend fun moment() {
            if (random.nextInt(3) == 0) delay(random.nextLong(1, 50))
            if (isDead || moments++ == killAt) {
                isDead = true
                throw AppKilled()
            }
        }

        private fun trouble(oneIn: Int) = world.trouble && random.nextInt(oneIn) == 0

        val state = MutableStateFlow(MarketDeviceState.decode(world.disk)!!)

        fun store() =
            MarketDeviceStore(state) {
                moment()
                if (world.diskFails && trouble(5)) error("disk full")
                world.disk = state.value.encode()
                moment()
            }

        val book =
            OrderBook(world.buyer.pubKey) { T0 + 20 }.also { book ->
                book.add(world.order)
                world.requests.forEach { book.add(it) }
                // My own copies come back from my relays, or not yet.
                world.receiptsAtSeller().forEach { if (random.nextBoolean()) book.add(it) }
            }

        private val port =
            object : Nip17SendPort {
                override val signer: NostrSigner = world.buyer

                override fun showLocally(
                    rumor: BaseDMGroupEvent,
                    retry: suspend () -> Unit,
                ) {
                    if (!isDead) book.add(rumor as OrderMessageEvent)
                }

                override suspend fun deliver(result: NIP17Factory.Result) {
                    moment()
                    if (trouble(5)) error("no relay")
                    // Only queued, or sent and the relay's answer lost: the seller's relay may have it either way.
                    val message = result.msg as OrderMessageEvent
                    when {
                        !trouble(4) -> {
                            world.atSeller[message.id] = message
                            answered += message.id
                        }

                        trouble(2) -> {
                            world.atSeller[message.id] = message
                        }
                    }
                    moment()
                }

                override suspend fun isAccepted(result: NIP17Factory.Result): Boolean {
                    moment()
                    return result.msg.id in answered
                }
            }
        private val answered = HashSet<String>()

        var whenAsked: (suspend () -> InvoiceOutcome)? = null

        private val wallet =
            object : OrderWallet {
                override fun canPayInvoices() = true

                override suspend fun payInvoice(
                    bolt11: String,
                    payer: String?,
                    onTry: suspend (payer: String) -> Unit,
                ): InvoiceOutcome {
                    for (one in listOf("first", "second")) {
                        moment()
                        onTry(one)
                        moment()
                        whenAsked?.let { return it() }
                        if (trouble(5)) continue
                        val moves = !trouble(3)
                        if (moves) {
                            if (trouble(4)) world.pending += bolt11 else world.settled += bolt11
                        }
                        moment()
                        if (trouble(5)) error("socket closed")
                        if (!moves || bolt11 in world.pending || trouble(4)) return InvoiceOutcome.Unclear(PayerFailure.Unexpected("no answer"))
                        return InvoiceOutcome.Paid(if (trouble(3)) null else OrderTestKit.preimage(world.invoices.getValue(bolt11)).toHexKey())
                    }
                    return InvoiceOutcome.Refused(null)
                }

                override suspend fun checkInvoice(
                    bolt11: String,
                    payer: String,
                    mayPay: () -> Boolean,
                ): InvoiceOutcome? {
                    moment()
                    return when {
                        trouble(3) -> null
                        bolt11 in world.settled -> InvoiceOutcome.Paid(OrderTestKit.preimage(world.invoices.getValue(bolt11)).toHexKey())
                        bolt11 in world.pending -> InvoiceOutcome.Unclear(PayerFailure.Unexpected("pending"))
                        else -> InvoiceOutcome.Refused(null)
                    }
                }

                override suspend fun invoiceFor(
                    lightningAddress: String,
                    sats: Long,
                ): String {
                    moment()
                    return world.newInvoice()
                }

                override suspend fun ecashMint(
                    mints: List<String>,
                    sats: Long,
                ): String {
                    moment()
                    return mints.first()
                }

                /** As the wallet does it: the old ecash is let go only once [keep] said it wrote the token down. */
                override suspend fun takeEcash(
                    mint: String,
                    sats: Long,
                    keep: suspend (String) -> Unit,
                ): String {
                    moment()
                    if (trouble(4)) throw UserNoticeException(InvoicePaymentNotice.NotPaid(null))
                    if (trouble(5)) error("the mint is silent")
                    val token = "cashuBtoken${world.made++}"
                    world.minted += token
                    keep(token)
                    world.letGo(token)
                    moment()
                    if (trouble(4)) error("the wallet could not be saved")
                    return token
                }

                override suspend fun returnEcash(token: String) {
                    moment()
                    if (trouble(3)) throw UserNoticeException(MarketNotice.NotPossibleNow)
                    world.returned += token
                    moment()
                }
            }

        private val actions = OrderActions(world.buyer.pubKey, book, Nip17DmSender(port)) { T0 + 20 }

        fun payments(store: MarketDeviceStore) = OrderPayments(book, actions, store, wallet) { T0 + 20 }
    }

    /** What a truthful buyer can press. They never say yes to paying a second time. */
    private suspend fun press(
        world: World,
        payments: OrderPayments,
        what: Int,
        isBusy: Boolean = false,
    ): OrderPaymentOutcome? {
        val key = world.key
        val yes = RequestWarning.entries.toSet() - RequestWarning.PAID_BEFORE
        val request = world.requests[what % world.requests.size]
        return when (what) {
            0, 1, 2 -> {
                payments.pay(key, request, request.paymentOptions().last(), yes)
            }

            3 -> {
                payments.pay(key, request, request.paymentOptions().first(), yes)
            }

            4 -> {
                payments.payDirectly(key, "shop@example.com")
            }

            5, 6 -> {
                payments.payDirectlyWithEcash(key, listOf("https://mint.example"))
            }

            7 -> {
                payments.checkAgain(key)
            }

            8 -> {
                payments.sendReceipt(key)
            }

            9 -> {
                payments.takeBack(key)
                null
            }

            else -> {
                // They looked in the wallet: it says no, and nothing is on its way.
                val record = payments.paymentOf(key)
                val isUnpaid = record != null && (record.state == OrderPaymentState.PAYING || record.state == OrderPaymentState.UNCLEAR)
                val really = if (record?.isLightning == true) record.reference !in world.settled && record.reference !in world.pending else payments.isEcashLost(record ?: return null) && world.taken.isEmpty()
                if (isUnpaid && really && !isBusy) payments.giveUp(key)
                null
            }
        }
    }

    private fun World.check(
        what: String,
        app: App?,
    ) {
        val told = "$what\n${log.takeLast(12).joinToString("\n")}"
        val delivered = receiptsAtSeller().flatMap { it.paymentProofs() }
        val state = MarketDeviceState.decode(disk)!!
        assertEquals(true, payments() <= 1, "paid ${payments()} times: $settled, ecash ${taken - returned}. $told")
        val both = returned.filter { token -> delivered.any { it.proof == token } }
        assertEquals(emptyList(), both, "ecash taken back that the seller has: $told")
        // A token is with the seller, back in the wallet, or written down here.
        val lost = taken.filter { token -> token !in returned && delivered.none { it.proof == token } && state.payments.none { it.proof == token } }
        val inMemory =
            lost.filter { token ->
                app != null && !app.isDead &&
                    app.state.value.payments
                        .any { it.proof == token }
            }
        assertEquals(emptyList(), lost - inMemory.toSet(), "ecash that is nowhere: $told")
        delivered.forEach { proof -> assertEquals(true, proof.reference in settled || proof.proof in taken, "the seller was told of a payment that was not made: $proof. $told") }
        state.payments.filter { it.state == OrderPaymentState.RECEIPT_SENT }.forEach { record ->
            assertEquals(true, delivered.any { it.reference == record.reference && (record.proof == null || it.proof == record.proof) }, "called sent, and the seller has no receipt of $record: $told")
        }
    }

    private fun World.isTrue(outcome: OrderPaymentOutcome?): Boolean = outcome !is OrderPaymentOutcome.Paid || outcome.record.reference in settled || outcome.record.proof in taken

    private fun run(
        seed: Int,
        diskFails: Boolean,
        stores: Int = 1,
    ): World {
        val random = Random(seed)
        val world = World(random, diskFails)
        runTest {
            repeat(8) { start ->
                val app = App(world, killAt = if (random.nextInt(4) == 0) Int.MAX_VALUE else random.nextInt(40))
                val opened = List(stores) { app.store() }
                val payments = opened.map(app::payments)
                world.log += "start $start"
                repeat(5) { round ->
                    if (app.isDead) return@repeat
                    supervisorScope {
                        List(random.nextInt(1, 4)) { n ->
                            val what = random.nextInt(11)
                            val by = payments[(n + round) % stores]
                            launch {
                                try {
                                    val outcome = press(world, by, what, isBusy = opened.any { it.paying.isLocked })
                                    world.log += "press $what: ${outcome?.let { it::class.simpleName }} ${(outcome as? OrderPaymentOutcome.Paid)?.receiptSent ?: ""}"
                                    assertEquals(true, world.isTrue(outcome), "seed $seed shown as paid and is not: $outcome\n${world.log.takeLast(12)}")
                                } catch (_: AppKilled) {
                                    world.log += "press $what: killed"
                                } catch (e: UserNoticeException) {
                                    world.log += "press $what: ${e.notice}"
                                } catch (e: IllegalStateException) {
                                    world.log += "press $what: $e"
                                }
                            }
                        }.joinAll()
                    }
                    // What was on its way arrives, or is given up.
                    if (random.nextBoolean()) {
                        world.pending.toList().forEach { if (random.nextBoolean()) world.settled += it }
                        world.pending.clear()
                    }
                    world.check("seed $seed start $start round $round", app)
                }
                world.check("seed $seed start $start over", null)
            }
        }
        return world
    }

    private fun runs(
        seeds: IntRange,
        diskFails: Boolean,
        stores: Int = 1,
    ) {
        val broken = LinkedHashMap<Int, String>()
        var paid = 0
        var told = 0
        seeds.forEach { seed ->
            try {
                val world = run(seed, diskFails, stores)
                paid += world.payments()
                if (world.receiptsAtSeller().isNotEmpty()) told++
            } catch (e: Throwable) {
                broken[seed] = e.message.orEmpty()
            }
        }
        report("payments: ${seeds.count()} runs of 8 starts, $stores stores, disk fails $diskFails: $paid paid, $told told the seller, ${broken.size} broke a rule")
        broken.values
            .groupingBy { it.substringBefore(':').replace(Regex("\\d+ times"), "n times") }
            .eachCount()
            .forEach { (rule, count) -> report("payments broken: $rule: $count runs") }
        assertEquals(emptyMap(), broken.entries.take(2).associate { it.key to it.value.take(1_200) }, "${broken.size} of ${seeds.count()} runs, seeds ${broken.keys.take(10)}")
    }

    @Test
    fun noPaymentIsMadeTwiceOrLostWhateverFails() = runs(1..150, diskFails = false)

    @Test
    fun noPaymentIsMadeTwiceOrLostWhateverFailsForLong() {
        if (StressKit.corpusFolder != null) runs(1_000..9_000, diskFails = false)
    }

    /** The same with a disk that is full now and then. */
    @Test
    fun aDiskThatFailsLosesNoPayment() = runs(1..150, diskFails = true)

    /** Two payers of one account with a lock each, on one saved state: two starts of the app's account. */
    @Test
    fun twoStoresOfOneAccountPayOnce() = runs(1..150, diskFails = false, stores = 2)

    /**
     * The pay dialog was closed on a slow wallet and opened again: the payment still runs, and the buyer, who
     * sees nothing in the wallet yet, says it did not go through. Then the wallet doesn't know either.
     */
    @Test
    fun givingUpDuringAPaymentDoesNotForgetWhatItFinds() {
        val world = World(Random(1), diskFails = false, trouble = false)
        runTest {
            val app = App(world, Int.MAX_VALUE)
            app.whenAsked = {
                delay(1_000)
                InvoiceOutcome.Unclear(PayerFailure.Unexpected("no answer"))
            }
            val payments = app.payments(app.store())
            val paying = launch { press(world, payments, 2) }
            advanceTimeBy(500)
            assertEquals(OrderPaymentState.PAYING, payments.paymentOf(world.key)?.state)
            payments.giveUp(world.key)
            paying.join()
            assertEquals(OrderPaymentState.UNCLEAR, payments.paymentOf(world.key)?.state)
        }
    }

    /** Dies at each moment of one plain payment in turn, then the buyer presses the same button again. */
    @Test
    fun aKillAtAnyMomentAndAnotherPressPayOnce() {
        var moments = 0
        listOf(2, 1, 4, 5).forEach { what ->
            var killAt = 0
            while (true) {
                val world = World(Random(7), diskFails = false, trouble = false)
                var finished = false
                runTest {
                    val app = App(world, killAt)
                    try {
                        press(world, app.payments(app.store()), what)
                        finished = true
                    } catch (_: AppKilled) {
                        world.log += "killed at $killAt"
                    }
                    val again = App(world, Int.MAX_VALUE)
                    val payments = again.payments(again.store())
                    repeat(2) {
                        world.log += "again: ${press(world, payments, what)}"
                        press(world, payments, 7)
                    }
                }
                world.check("press $what killed at moment $killAt", null)
                moments++
                if (finished) break
                killAt++
            }
        }
        report("payments: killed at each of $moments moments of 4 ways to pay")
    }
}
