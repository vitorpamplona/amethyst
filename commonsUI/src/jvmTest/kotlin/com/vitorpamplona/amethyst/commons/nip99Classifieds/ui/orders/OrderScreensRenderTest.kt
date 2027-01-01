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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.orders

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.MarketOrder
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.MyOrders
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderAction
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderDraft
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderMove
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderReducer
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTemplates
import com.vitorpamplona.amethyst.commons.notices.MarketNotice
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.theme.ThemeComparisonRow
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.amethyst.commons.viewmodels.mockAccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip59Giftwrap.rumors.RumorAssembler
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderKey
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderMessageEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderAddress
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderItemTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderStatus
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentMedium
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentOptionTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.PaymentProofTag
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.ShippingStatus
import com.vitorpamplona.quartz.utils.TimeUtils
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertTrue

/** The order screens, light and dark side by side at a phone's and a laptop's width, in `commonsUI/build/open-markets-orders/`. */
@OptIn(ExperimentalCoroutinesApi::class)
class OrderScreensRenderTest {
    private val outDir = File("build/open-markets-orders").apply { mkdirs() }
    private val seller = "2e9130621de48a1b544a2c2b2b4a2e5b9f08afe473f773a1594ead071df2bffa"

    /** Who [mockAccountViewModel] is. */
    private val me = "989c3734c46abac7ce3ce229971581a5a6ee39cdd6aa7261a55823fa7f8c4799"
    private val start = TimeUtils.now() - 7200
    private val token = "a token this app can't read"

    @BeforeTest
    fun mainDispatcher() = Dispatchers.setMain(Dispatchers.Unconfined)

    @AfterTest
    fun resetMainDispatcher() = Dispatchers.resetMain()

    private inner class Story(
        val buyer: String,
        val merchant: String,
        id: String,
    ) {
        val key = OrderKey(buyer, merchant, id)
        val messages = ArrayList<OrderMessageEvent>()
        private var at = start

        private fun <T : OrderMessageEvent> say(
            author: String,
            template: (Long) -> EventTemplate<T>,
        ) = apply {
            at += 60
            messages += RumorAssembler.assembleRumor(author, template(at))
        }

        fun order(sats: Long = 42_000) =
            say(buyer) {
                val mug = listing(merchant, "mug-$merchant", "Hand-thrown stoneware mug with a very long name that keeps going past the first line")
                val cup = listing(merchant, "cup-$merchant", "Cup")
                val address = OrderAddress("Ann Buyer", "1 Main St", "Apt 4", "Miami", "FL", "33101", "US", "Ring twice")
                OrderTemplates.order(OrderDraft(merchant, listOf(OrderItemTag(mug, 2), OrderItemTag(cup, 1)), sats, address = address, email = "ann@example.com", notes = "Blue, please", orderId = key.orderId), it)
            }

        /** Ecash can be paid; as a Lightning invoice the same text can't be read. */
        fun request(
            medium: PaymentMedium = PaymentMedium.ECASH,
            sats: Long = 45_000,
        ) = say(merchant) { OrderTemplates.paymentRequest(key, sats, listOf(PaymentOptionTag(medium, token)), TimeUtils.now() + 3600, "Shipping is 3,000 sats.", it) }

        fun receipt(sats: Long = 45_000) = say(buyer) { OrderTemplates.receipt(key, sats, listOf(PaymentProofTag(PaymentMedium.LIGHTNING, token, null)), "", it) }

        fun status(
            status: OrderStatus,
            by: String = merchant,
        ) = say(by) { OrderTemplates.status(key, by, status, "", it) }

        fun ship() = say(merchant) { OrderTemplates.shipping(key, ShippingStatus.SHIPPED, "https://example.com/track/1Z999AA10123456784", "Post", TimeUtils.now() + 3 * 86_400, "", it) }

        fun read(): MarketOrder = OrderReducer.reduce(key, messages, me)
    }

    private val held = ArrayList<Any>()

    private fun listing(
        merchant: String,
        dTag: String,
        title: String,
    ): Address {
        val address = Address(ClassifiedsEvent.KIND, merchant, dTag)
        val note = LocalCache.getOrCreateAddressableNote(address)
        held += note
        if (note.event == null) {
            val tags = arrayOf(arrayOf("d", dTag), arrayOf("title", title), arrayOf("price", "21000", "SATS"))
            LocalCache.justConsume(
                ClassifiedsEvent(
                    dTag
                        .hashCode()
                        .toUInt()
                        .toString(16)
                        .padStart(64, '0'),
                    merchant,
                    start,
                    tags,
                    "",
                    "22".repeat(64),
                ),
                null,
                true,
            )
        }
        return address
    }

    private fun bought(id: String) = Story(me, seller, id)

    private fun sold(id: String) = Story(seller, me, id)

    @Test
    fun buyerScreens() {
        detail("buyer-pay", bought("b1").order().request())
        detail(
            "buyer-shipped",
            bought("b2")
                .order()
                .request()
                .receipt()
                .status(OrderStatus.CONFIRMED)
                .ship(),
        )
        detail(
            "buyer-completed",
            bought("b3")
                .order()
                .request()
                .receipt()
                .status(OrderStatus.CONFIRMED)
                .ship()
                .status(OrderStatus.COMPLETED),
        )
        detail("buyer-cancelled", bought("b4").order().status(OrderStatus.CANCELLED, me))
    }

    @Test
    fun sellerScreens() {
        detail("seller-new", sold("s1").order())
        detail("seller-check-payment", sold("s2").order().request().receipt())
        detail(
            "seller-ship",
            sold("s3")
                .order()
                .request()
                .receipt()
                .status(OrderStatus.CONFIRMED),
        )
        detail("seller-not-sent", sold("s4").order(), OrderMove(OrderAction.REQUEST_PAYMENT, MarketNotice.OrderUpdateNotSent, null))
        // A buyer can't confirm: the line stays, with the reason it does not count.
        detail("seller-wrong-role", sold("s5").order().status(OrderStatus.CONFIRMED, by = seller))
    }

    @Test
    fun lists() {
        val orders =
            MyOrders.of(
                listOf(
                    bought("b1").order().request(),
                    bought("b2").order(),
                    bought("b3").order().status(OrderStatus.CANCELLED, me),
                    sold("s1").order(),
                    sold("s2").order().request(),
                ).map { it.read() },
                TimeUtils.now(),
                emptySet(),
            )
        val older = OlderOrders(isLoading = false, isExhausted = false) {}
        both("list-buying", 900) { avm, nav -> MyOrdersContent(orders, true, false, older, avm, nav) }
        both("list-selling", 900) { avm, nav -> MyOrdersContent(orders, true, true, older, avm, nav) }
        both("list-empty", 900) { avm, nav -> MyOrdersContent(MyOrders(), false, false, older, avm, nav) }
    }

    @Test
    fun cards() {
        both("cards", 1500) { avm, nav ->
            val story =
                bought("c1")
                    .order()
                    .request()
                    .receipt()
                    .status(OrderStatus.CONFIRMED)
                    .ship()
                    .status(OrderStatus.COMPLETED, by = me)
            avm.account.orderBook.addAll(story.messages)
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                story.messages.forEach { OrderMessageCard(it, false, avm, nav) }
            }
        }
    }

    @Test
    fun dialogs() {
        val order =
            sold("s2")
                .order()
                .request()
                .receipt()
                .read()
        both("dialog-request", 900) { avm, _ -> RequestPaymentDialog(sold("s1").order().read(), avm.orderDesk) {} }
        both("dialog-check", 900) { avm, _ -> CheckPaymentDialog(order, avm, avm.orderDesk) {} }
        both("dialog-ship", 900) { avm, _ -> ShippingDialog(order.key, ShippingStatus.SHIPPED, avm.orderDesk) {} }
        both("dialog-cancel", 900) { avm, _ -> CancelOrderDialog(order, avm.orderDesk) {} }
        both("dialog-paid", 900) { avm, _ -> MarkAsPaidDialog(bought("b1").order().request().read(), null, avm.orderDesk) {} }
    }

    private fun detail(
        name: String,
        story: Story,
        move: OrderMove? = null,
    ) = both(name, 1700) { avm, nav -> OrderContent(story.read(), move, null, TimeUtils.now(), avm.orderDesk, avm, nav, onReview = {}) }

    private fun both(
        name: String,
        heightDp: Int,
        content: @Composable (AccountViewModel, INav) -> Unit,
    ) {
        render("$name-phone", 390, heightDp, content)
        render("$name-wide", 1100, heightDp, content)
    }

    /** [widthDp] is each theme's. */
    private fun render(
        name: String,
        widthDp: Int,
        heightDp: Int,
        content: @Composable (AccountViewModel, INav) -> Unit,
    ) {
        val nav = mockk<INav>(relaxed = true)
        val scene =
            ImageComposeScene(width = widthDp * 2, height = heightDp, density = Density(1f)) {
                ThemeComparisonRow { content(mockAccountViewModel(), nav) }
            }
        try {
            var image = scene.render(0)
            repeat(SETTLE_FRAMES) { frame ->
                Thread.sleep(FRAME_MILLIS)
                image = scene.render((frame + 1) * FRAME_MILLIS * 1_000_000L)
            }
            val png = image.encodeToData(EncodedImageFormat.PNG) ?: error("could not encode")
            File(outDir, "$name.png").writeBytes(png.bytes)
            val pixels = image.peekPixels() ?: error("no pixels")
            val distinct = HashSet<Int>()
            for (y in 0 until image.height step 3) for (x in 0 until image.width step 3) distinct += pixels.getColor(x, y)
            assertTrue(distinct.size > 20, "$name rendered almost nothing (${distinct.size} colours)")
        } finally {
            scene.close()
        }
    }

    private companion object {
        const val SETTLE_FRAMES = 10
        const val FRAME_MILLIS = 60L
    }
}
