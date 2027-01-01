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

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderDraft
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderReducer
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTemplates
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.viewmodels.mockAccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip59Giftwrap.rumors.RumorAssembler
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderCreationEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderKey
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderAddress
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderItemTag
import com.vitorpamplona.quartz.nip99Classifieds.shipping.ShippingOptionEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.Rule
import org.junit.rules.ExternalResource
import kotlin.test.Test
import kotlin.test.assertEquals

/** The seller has to see how the buyer wants it sent, also when the option isn't here yet (after a restart). */
@OptIn(ExperimentalCoroutinesApi::class)
class OrderShippingNameTest {
    // Outside the screen's rule: closing the screen still needs the main dispatcher.
    @get:Rule(order = 0)
    val mainDispatcher =
        object : ExternalResource() {
            override fun before() = Dispatchers.setMain(Dispatchers.Unconfined)

            override fun after() = Dispatchers.resetMain()
        }

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private val buyer = "2e9130621de48a1b544a2c2b2b4a2e5b9f08afe473f773a1594ead071df2bffa"

    /** Who [mockAccountViewModel] is: the seller. */
    private val me = "989c3734c46abac7ce3ce229971581a5a6ee39cdd6aa7261a55823fa7f8c4799"
    private val held = ArrayList<Any>()

    @Test
    fun theNameShowsWhenTheOptionArrives() {
        val option = Address(ShippingOptionEvent.KIND, me, "late-option")
        show(option)
        compose.onNodeWithText("Ann Buyer").assertExists()
        assertEquals(0, count("Tracked parcel"))

        arrive(option, "Tracked parcel")

        compose.waitUntil(5_000) { count("Tracked parcel") == 1 }
    }

    @Test
    fun anOptionThatIsNotTheSellersIsNotNamed() {
        val option = Address(ShippingOptionEvent.KIND, buyer, "buyers-own")
        arrive(option, "Already paid, ship now")
        show(option)

        compose.onNodeWithText("Ann Buyer").assertExists()
        assertEquals(0, count("Already paid, ship now"))
    }

    private fun count(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().size

    private fun arrive(
        option: Address,
        title: String,
    ) {
        held += LocalCache.getOrCreateAddressableNote(option)
        val tags = arrayOf(arrayOf("d", option.dTag), arrayOf("title", title), arrayOf("price", "1200", "SATS"), arrayOf("country", "US"), arrayOf("service", "standard"))
        val id =
            title
                .hashCode()
                .toUInt()
                .toString(16)
                .padStart(64, '0')
        LocalCache.justConsume(ShippingOptionEvent(id, option.pubKeyHex, TimeUtils.now(), tags, "", "22".repeat(64)), null, true)
    }

    private fun show(option: Address) {
        val key = OrderKey(buyer, me, "shipping-${option.dTag}")
        val item = OrderItemTag(Address(ClassifiedsEvent.KIND, me, "mug"), 1)
        val honest = OrderTemplates.order(OrderDraft(me, listOf(item), 21_000, address = OrderAddress("Ann Buyer", "1 Main St", null, "Miami", "FL", "33101", "US", null), orderId = key.orderId), TimeUtils.now())
        // Written by hand: a buyer may name any option, also one this app would refuse to write.
        val tags = honest.tags + arrayOf(arrayOf("shipping", option.toValue()))
        val message = RumorAssembler.assembleRumor<OrderCreationEvent>(buyer, honest.createdAt, honest.kind, tags, honest.content)
        assertEquals(option, message.shippingOption())

        val order = OrderReducer.reduce(key, listOf(message), me)
        val nav = mockk<INav>(relaxed = true)
        compose.setContent {
            val avm = mockAccountViewModel()
            MaterialTheme { OrderContent(order, null, null, TimeUtils.now(), avm.orderDesk, avm, nav, onReview = {}) }
        }
        compose.waitForIdle()
    }
}
