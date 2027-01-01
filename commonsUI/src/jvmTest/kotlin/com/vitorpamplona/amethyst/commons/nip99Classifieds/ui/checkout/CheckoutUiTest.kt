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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.checkout

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.model.payments.PayerFailure
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.DeliveryDetails
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.MarketDeviceState
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.MyOrders
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderPaymentState
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.PayOrderViewModel
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.DraftListingCard
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.WriteToSeller
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.orders.MyOrdersContent
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.orders.OlderOrders
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.orders.OrderContent
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.orders.pay.PayOrderContent
import com.vitorpamplona.amethyst.commons.service.InvoiceOutcome
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.amethyst.commons.viewmodels.mockAccountViewModel
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.Rule
import org.junit.rules.ExternalResource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class CheckoutUiTest {
    @get:Rule(order = 0)
    val mainDispatcher =
        object : ExternalResource() {
            override fun before() = Dispatchers.setMain(Dispatchers.Unconfined)

            override fun after() = Dispatchers.resetMain()
        }

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private val kit = CheckoutUiKit()
    private val routes = mutableListOf<Route>()
    private val nav = mockk<INav>(relaxed = true) { every { nav(capture(routes)) } returns Unit }

    private fun show(content: @Composable (AccountViewModel) -> Unit) {
        compose.setContent { AmethystPreviewTheme(dark = false) { content(mockAccountViewModel()) } }
        compose.waitForIdle()
    }

    private fun noteOf(listing: ClassifiedsEvent): AddressableNote {
        LocalCache.justConsume(listing, null, true)
        return LocalCache.getOrCreateAddressableNote(listing.address())
    }

    @Test
    fun aVariationIsChosenFromTheBarAndOrdered() {
        val note = noteOf(kit.shirt)
        val page = kit.page(kit.shirt)
        show { ProductBottomBar(page, note, it, nav) }
        compose.onNodeWithText("Choose options").performClick()
        compose.onNodeWithText("Buy").assertDoesNotExist()
        compose.onNodeWithText("Black").performClick()
        compose.onNodeWithText("Sold out: M").assertIsDisplayed()
        compose.onNodeWithText("L").performClick()
        compose.onNodeWithContentDescription("One more").performClick()
        compose.onNodeWithContentDescription("One more").assertIsNotEnabled()
        // One in the dialog, one in the bar behind it.
        compose.onAllNodesWithText("Buy")[1].performClick()
        assertEquals(listOf<Route>(Route.Checkout(kit.shirts[2].address().toValue(), 2)), routes)
    }

    /** An order whose total silently left a known cost out went out from a checkout restored at startup. */
    @Test
    fun shippingThatHasNotLoadedIsNeverCalledTheSellersToSet() {
        kit.hasShipping = false
        val checkout = kit.checkout(kit.mug)
        show { CheckoutScreen(checkout, it, nav) }
        checkout.setDelivery(DeliveryDetails(name = "Ann", line1 = "Rua 1", city = "Lisboa", country = "PT"))
        compose.waitForIdle()
        compose.onNodeWithText("Looking for shipping options…").assertIsDisplayed()
        compose.onNodeWithText("Place order").assertIsNotEnabled()
        assertEquals(0, compose.onAllNodesWithText("seller sets", substring = true).fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("Cost set by the seller").fetchSemanticsNodes().size)

        kit.hasShipping = true
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Tracked mail").fetchSemanticsNodes().isNotEmpty() }
        checkout.selectShipping(kit.mailOption)
        compose.waitForIdle()
        compose.onNodeWithText("Place order").assertIsEnabled()
    }

    @Test
    fun aListingThatChangesWhileTheFormIsOpenIsSaid() {
        val checkout = kit.checkout(kit.mug)
        show { CheckoutScreen(checkout, it, nav) }
        checkout.follow(kit.mug.let { ClassifiedsEvent("1".repeat(64), it.pubKey, it.createdAt + 1, it.tags.map { tag -> if (tag[0] == "price") arrayOf("price", "25", "USD") else tag }.toTypedArray(), "", it.sig) })
        compose.waitForIdle()
        compose.onNodeWithText("The seller changed the product or its shipping.", substring = true).assertIsDisplayed()
    }

    @Test
    fun theFormSaysWhatIsMissingOnlyAfterTheFirstTry() {
        val checkout = kit.checkout(kit.mug)
        show { CheckoutScreen(checkout, it, nav) }
        checkout.setDelivery(
            checkout.state.value.delivery
                .copy(country = "PT"),
        )
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodesWithText("Needed to send your order").fetchSemanticsNodes().size)
        compose.onNodeWithText("Place order").performClick()
        assertEquals(3, compose.onAllNodesWithText("Needed to send your order").fetchSemanticsNodes().size)
        compose.onNodeWithText("Fill in what is marked above.").assertIsDisplayed()
        assertTrue(kit.sent.isEmpty())

        checkout.selectShipping(kit.mailOption)
        checkout.setDelivery(
            checkout.state.value.delivery
                .copy(name = "Ann", line1 = "Rua 1", city = "Lisboa"),
        )
        compose.waitForIdle()
        compose.onNodeWithText("Place order").performClick()
        compose.waitForIdle()
        assertEquals(1, kit.sent.size)
        compose.onNodeWithText("Order sent").assertIsDisplayed()
        compose.onNodeWithText("See the order").performClick()
        assertEquals(
            Route.MarketOrder(
                checkout.state.value.order!!
                    .toValue(),
            ),
            routes.single(),
        )
    }

    @Test
    fun anotherTotalIsReadBeforeItIsPaid() {
        kit.askForPayment(ordered = 42_000, asked = 45_000)
        val payment = kit.payment()
        show {
            val state by payment.state.collectAsState()
            Column { PayOrderContent(state, payment, it, nav, {}) }
        }
        compose.onNodeWithText("You ordered for 42,000 sats. The seller now asks for 45,000 sats.").assertExists()
        compose.onNodeWithText("Pay 45,000 sats").assertIsNotEnabled()
        payment.acceptChanges(true)
        compose.waitForIdle()
        compose.onNodeWithText("Pay 45,000 sats").assertIsEnabled()
        assertTrue(kit.paid.isEmpty())
    }

    @Test
    fun aPaymentAnotherScreenBeganIsPayingUntilItEnds() {
        kit.askForPayment()
        val gate = CompletableDeferred<Unit>().also { kit.gate = it }
        kit.payment().pay()
        showPayment(kit.payment())
        compose.onNodeWithText("Paying…").assertExists()
        compose.onNodeWithText("I checked: it was not paid").assertDoesNotExist()
        compose.onNodeWithText("Pay 42,000 sats").assertDoesNotExist()
        gate.complete(Unit)
        compose.waitForIdle()
        compose.onNodeWithText("Paying…").assertDoesNotExist()
        compose.onNodeWithText("Send the receipt again").assertExists()
        assertEquals(1, kit.paid.size)
    }

    @Test
    fun sayingItWasNotPaidWhileItRunsClearsNothing() {
        kit.askForPayment()
        val gate = CompletableDeferred<Unit>().also { kit.gate = it }
        kit.payment().pay()
        val payment = kit.payment()
        showPayment(payment)
        // A tap that lands just after another screen began to pay.
        payment.iDidNotPay()
        compose.waitForIdle()
        compose.onNodeWithText("This payment is still going through", substring = true).assertExists()
        assertEquals(
            OrderPaymentState.PAYING,
            kit.disk.value.payments
                .single()
                .state,
        )
        gate.complete(Unit)
        compose.waitForIdle()
        compose.onNodeWithText("This payment is still going through", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Send the receipt again").assertExists()
    }

    @Test
    fun anUnclearPaymentShowsNoWayToPayAgain() {
        kit.askForPayment()
        kit.answer = InvoiceOutcome.Unclear(PayerFailure.Unexpected("timeout"))
        val payment = kit.payment()
        payment.pay()
        show {
            val state by payment.state.collectAsState()
            Column { PayOrderContent(state, payment, it, nav, {}) }
        }
        compose.onNodeWithText("We don't know if it was paid").assertExists()
        compose.onNodeWithText("Pay 42,000 sats").assertDoesNotExist()
        compose.onNodeWithText("Check again").assertExists()
        // No other wallet is asked, so the buyer has to know which one may have paid.
        compose.onNodeWithText("Savings", substring = true).assertExists()
    }

    @Test
    fun anOrderNoRelayHasIsSentAgainAndNotPaid() {
        kit.takes = false
        val checkout = kit.checkout(kit.mug)
        show { CheckoutScreen(checkout, it, nav) }
        checkout.setDelivery(DeliveryDetails(name = "Ann", line1 = "1 Main St", city = "Miami", country = "US"))
        checkout.selectShipping(kit.mailOption)
        checkout.submit()
        compose.waitForIdle()
        compose.onNodeWithText("No relay has confirmed this message", substring = true).assertExists()
        compose.onNodeWithText("Order sent").assertDoesNotExist()
        compose.onNodeWithText("Pay now").assertDoesNotExist()
        compose.onNodeWithText("Place order").assertDoesNotExist()
        compose.onNodeWithText("United States").assertIsNotEnabled()
        kit.takes = true
        compose.onNodeWithText("Send again").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Order sent").assertExists()
        assertEquals(
            1,
            kit.sent
                .map { it.msg.id }
                .distinct()
                .size,
        )
    }

    @Test
    fun anOrderNoRelayHasSaysSoInTheListAndOnItsScreen() {
        kit.takes = false
        val checkout = kit.checkout(kit.mug)
        checkout.setDelivery(DeliveryDetails(name = "Ann", line1 = "1 Main St", city = "Miami", country = "US"))
        checkout.selectShipping(kit.mailOption)
        checkout.submit()
        val order =
            kit.book.orders.value.values
                .single()
        val now = TimeUtils.now()
        show {
            Column {
                Box(Modifier.height(300.dp)) { MyOrdersContent(MyOrders.of(listOf(order), now), false, false, OlderOrders(false, true) {}, it, nav) }
                Box(Modifier.height(900.dp)) { OrderContent(order, null, null, now, it.orderDesk, it, nav, null) }
            }
        }
        compose.onAllNodesWithText("Not confirmed yet").assertCountEquals(2)
        compose.onNodeWithText("Send again").assertIsEnabled()
        compose.onNodeWithText("Order sent").assertDoesNotExist()
        compose.onNodeWithText("Pay", substring = false).assertDoesNotExist()
    }

    @Test
    fun ecashOnItsWayBackIsNotSentToTheSeller() {
        kit.askForPayment()
        kit.leaveEcash("cashuBtoken", isReturning = true)
        showPayment(kit.payment())
        compose.onNodeWithText("Send the receipt").assertDoesNotExist()
        compose.onNodeWithText("Pay 42,000 sats").assertDoesNotExist()
        compose.onNodeWithText("Put it back in my wallet").performClick()
        compose.waitForIdle()
        assertTrue(
            kit.disk.value.payments
                .isEmpty(),
        )
    }

    @Test
    fun aReceiptTheSellerDidNotGetGoesAgain() {
        kit.askForPayment()
        val payment = kit.payment()
        payment.pay()
        showPayment(payment)
        assertEquals(1, kit.sent.size)
        compose.onNodeWithText("Send the receipt again").performClick()
        compose.waitForIdle()
        assertEquals(2, kit.sent.size)
        assertEquals(1, kit.paid.size)
    }

    private fun showPayment(payment: PayOrderViewModel) =
        show {
            val state by payment.state.collectAsState()
            Column { PayOrderContent(state, payment, it, nav, {}) }
        }

    @Test
    fun theWalletIsCheckedApartFromTheNewTotal() {
        kit.askForPayment(ordered = 42_000, asked = 45_000)
        kit.disk.value = MarketDeviceState(paymentsLostAt = TimeUtils.now())
        showPayment(kit.payment())
        compose.onNodeWithText("I read this and want to pay").performClick()
        compose.onNodeWithText("Pay 45,000 sats").assertIsNotEnabled()
        compose.onNodeWithText("I checked my wallet, pay anyway").performClick()
        compose.onNodeWithText("Pay 45,000 sats").assertIsEnabled()
    }

    @Test
    fun ecashLostInACrashPointsToTheSeed() {
        kit.askForPayment()
        kit.leaveEcash(token = null)
        showPayment(kit.payment())
        compose.onNodeWithText("Recover from seed", substring = true).assertExists()
        compose.onNodeWithText("Pay 42,000 sats").assertDoesNotExist()
        compose.onNodeWithText("Check again").assertDoesNotExist()
        compose.onNodeWithText("Cashu Wallet Settings").performClick()
        assertEquals(listOf<Route>(Route.CashuWalletSettings), routes)
    }

    @Test
    fun ecashKeptInACrashIsSentOrTakenBack() {
        kit.askForPayment()
        kit.leaveEcash("cashuBtoken")
        showPayment(kit.payment())
        compose.onNodeWithText("Pay 42,000 sats").assertDoesNotExist()
        compose.onNodeWithText("Send the receipt").assertExists()
        compose.onNodeWithText("Put it back in my wallet").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Pay 42,000 sats").assertExists()
        assertTrue(
            kit.disk.value.payments
                .isEmpty(),
        )
    }

    @Test
    fun aSoldListingIsNotAskedAfter() {
        val note = noteOf(kit.listing("gone", "Old chair", arrayOf("price", "10", "USD"), arrayOf("status", "sold")))
        show { WriteToSeller(note, it, nav) }
        compose.onNodeWithText("I have a question about this product.", substring = true).assertExists()
        compose.onNodeWithText("still available", substring = true).assertDoesNotExist()
    }

    @Test
    fun theOwnListingHasNoBar() {
        val note = noteOf(kit.mug)
        show { ProductBottomBar(kit.page(kit.mug, me = kit.merchant.pubKey), note, it, nav) }
        compose.onNodeWithText("Buy").assertDoesNotExist()
        verify(exactly = 0) { nav.nav(any<Route>()) }
    }

    @Test
    fun theDraftShowsItsProductUntilItIsTakenOut() {
        val address = noteOf(kit.mug).address
        var draft by mutableStateOf("nostr:" + NAddress.create(address.kind, address.pubKeyHex, address.dTag, emptyList()) + "\n\nIs it blue?")
        show { DraftListingCard({ draft }, it, { text -> draft = text }) }
        compose.onNodeWithText("Stoneware mug, hand thrown").assertIsDisplayed()
        compose.onNodeWithContentDescription("Remove the product from the message").performClick()
        compose.onNodeWithText("Stoneware mug, hand thrown").assertDoesNotExist()
        assertEquals("Is it blue?", draft)
    }
}
