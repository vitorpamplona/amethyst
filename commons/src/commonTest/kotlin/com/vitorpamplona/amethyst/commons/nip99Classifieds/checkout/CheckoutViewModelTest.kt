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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout

import com.vitorpamplona.amethyst.commons.chats.privateDM.send.Nip17DmSender
import com.vitorpamplona.amethyst.commons.chats.privateDM.send.Nip17SendPort
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ShopTestKit.by
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ShopTestKit.catalog
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ShopTestKit.collection
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ShopTestKit.option
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ShopTestKit.product
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ShopTestKit.shipped
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ShopTestKit.tag
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.DeliveryDetails
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.MarketDeviceState
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.MarketDeviceStore
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderActions
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderBook
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderPaymentOutcome
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderPayments
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderStep
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTestKit
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderTestKit.T0
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderWallet
import com.vitorpamplona.amethyst.commons.notices.MarketNotice
import com.vitorpamplona.amethyst.commons.service.InvoiceOutcome
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.metadata.tags.PaymentPreference
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip17Dm.NIP17Factory
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.collection.ProductCollectionEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderCreationEvent
import com.vitorpamplona.quartz.nip99Classifieds.shipping.ShippingOptionEvent
import com.vitorpamplona.quartz.utils.BigDecimal
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class CheckoutViewModelTest {
    private val home = DeliveryDetails(name = "Ann", line1 = "1 Main St", city = "Miami", region = "FL", country = "US")

    private class Setup {
        val buyer = NostrSignerInternal(KeyPair())
        val sent = ArrayList<NIP17Factory.Result>()
        var fails = false
        var queued = false
        val port =
            object : Nip17SendPort {
                override val signer: NostrSigner = buyer

                override fun nip17Enabled() = true

                override suspend fun isAccepted(result: NIP17Factory.Result) = !queued

                override suspend fun deliver(result: NIP17Factory.Result) {
                    if (fails) throw IllegalStateException("offline")
                    sent += result
                }
            }
        val book = OrderBook(buyer.pubKey)
        val actions = OrderActions(buyer.pubKey, book, Nip17DmSender(port)) { T0 }
        val disk = MutableStateFlow(MarketDeviceState())
        val store = MarketDeviceStore(disk)
        val paid = ArrayList<String>()
        val wallet =
            object : OrderWallet {
                override fun canPayInvoices() = true

                override suspend fun payInvoice(
                    bolt11: String,
                    payer: String?,
                    onTry: suspend (payer: String) -> Unit,
                ): InvoiceOutcome {
                    paid += bolt11
                    return InvoiceOutcome.Paid(OrderTestKit.preimage().toHexKey())
                }

                override suspend fun checkInvoice(
                    bolt11: String,
                    payer: String,
                    mayPay: () -> Boolean,
                ): InvoiceOutcome? = null

                override suspend fun invoiceFor(
                    lightningAddress: String,
                    sats: Long,
                ) = OrderTestKit.invoice(sats)

                override suspend fun ecashMint(
                    mints: List<String>,
                    sats: Long,
                ) = error("no ecash here")

                override suspend fun takeEcash(
                    mint: String,
                    sats: Long,
                    keep: suspend (String) -> Unit,
                ) = error("no ecash here")

                override suspend fun returnEcash(token: String) = error("no ecash here")
            }
        val payments = OrderPayments(book, actions, store, wallet) { T0 }
        var seller = SellerInfo(ShopTestKit.SELLER, hasMessageRelays = true)
        var variations = emptyList<ClassifiedsEvent>()
        var shipping = ShippingCatalog()
        var onRate: () -> Unit = {}
        var rate: ExchangeRateLookup = ExchangeRateLookup.Found(ExchangeRate("USD", BigDecimal("100000"), "test", T0))

        fun open(
            scope: TestScope,
            listing: ClassifiedsEvent,
            quantity: Long = 1,
            sellsDigitalGoods: Boolean = true,
        ): CheckoutViewModel {
            val source =
                object : CheckoutSource {
                    override suspend fun seller(product: ClassifiedsEvent) = seller

                    override suspend fun variationsOf(product: ClassifiedsEvent) = variations

                    override suspend fun shippingFor(products: List<ClassifiedsEvent>) = shipping
                }
            return CheckoutViewModel(listing, buyer.pubKey, source, { rate.also { onRate() } }, book, actions, payments, store, UnconfinedTestDispatcher(scope.testScheduler), quantity, sellsDigitalGoods) { T0 }
        }

        fun orders() = book.orders.value.values

        fun creation() = assertNotNull(orders().single().creation)
    }

    private val ebook = product("ebook", tag("type", "simple", "digital"))

    @Test
    fun aDigitalProductNeedsNoAddress() =
        runTest {
            val setup = Setup()
            val model = setup.open(this, ebook)
            assertFalse(model.state.value.showsAddress)
            assertEquals(10_000, model.state.value.quote.totalInSats)
            model.setDelivery(home)
            model.submit()
            assertEquals(CheckoutStep.PLACED, model.state.value.step)
            assertEquals(10_000, setup.creation().amountInSats())
            assertNull(setup.creation().address(), "the form held one, and it stays here")
            assertNull(setup.disk.value.delivery, "kept only when asked")
        }

    @Test
    fun aShippedOneNeedsAnAddressAndAWay() =
        runTest {
            val setup = Setup()
            setup.shipping = catalog(option("post"), option("fast", price = tag("price", "9", "USD")), option("ca", tag("country", "CA")))
            val model = setup.open(this, shipped("mug", by("post"), by("fast"), by("ca")))
            assertTrue(CheckoutMissing.ADDRESS in model.state.value.missing)
            assertFalse(model.state.value.canSubmit)
            model.submit()
            assertTrue(setup.orders().isEmpty())

            model.setDelivery(home)
            assertEquals(setOf(CheckoutMissing.SHIPPING_OPTION), model.state.value.missing)
            assertEquals(2, model.state.value.shipping.choices.size)
            model.selectShipping(option("fast").address())
            model.setQuantity(2)
            assertEquals(29_000, model.state.value.quote.totalInSats)
            model.setRememberDelivery(true)
            model.submit()
            assertEquals("fast", setup.creation().shippingOption()?.dTag)
            assertEquals("Ann", setup.creation().address()?.name)
            assertEquals(home, setup.disk.value.delivery)
        }

    @Test
    fun aCountryItDoesNotShipTo() =
        runTest {
            val setup = Setup()
            setup.shipping = catalog(option("ca", tag("country", "CA")))
            val model = setup.open(this, shipped("mug", by("ca")))
            model.setDelivery(home)
            assertEquals(setOf(CheckoutMissing.DOES_NOT_SHIP_THERE), model.state.value.missing)
        }

    @Test
    fun aVariationIsChosenFirst() =
        runTest {
            val setup = Setup()
            val red = product("red", tag("type", "variation", "digital"), price = tag("price", "7", "USD"))
            setup.variations = listOf(red)
            val model = setup.open(this, product("shirt", tag("type", "variable", "digital"), price = null))
            assertEquals(listOf(red), model.state.value.variations)
            assertTrue(CheckoutMissing.VARIATION in model.state.value.missing)
            model.selectVariation(red)
            assertEquals(emptySet(), model.state.value.missing)
            model.submit()
            assertEquals(
                "red",
                setup
                    .creation()
                    .items()
                    .single()
                    .address.dTag,
            )
        }

    @Test
    fun submittingTwiceOrdersOnce() =
        runTest {
            val setup = Setup()
            val model = setup.open(this, ebook)
            repeat(3) { model.submit() }
            assertEquals(1, setup.sent.size)
            assertEquals(1, setup.orders().size)
        }

    @Test
    fun buyingAgainOpensANewCheckoutOnlyOnceTheLastOneIsPlaced() =
        runTest {
            val setup = Setup()
            val product = product("again", tag("type", "simple", "digital"))
            val before = PlacedCheckouts.of(product.address())
            val model = setup.open(this, product)
            setup.queued = true
            model.submit()
            assertEquals(before, PlacedCheckouts.of(product.address()), "a form that still has to go out is the one to come back to")
            setup.queued = false
            model.submit()
            assertEquals(CheckoutStep.PLACED, model.state.value.step)
            assertEquals(before + 1, PlacedCheckouts.of(product.address()))
        }

    @Test
    fun aFailedOrderGoesAgainUnderTheSameId() =
        runTest {
            val setup = Setup()
            setup.fails = true
            val model = setup.open(this, ebook)
            model.submit()
            assertEquals(CheckoutStep.FILLING, model.state.value.step)
            assertEquals(MarketNotice.OrderNotSent, model.state.value.notice)
            setup.fails = false
            model.submit()
            assertEquals(CheckoutStep.PLACED, model.state.value.step)
            assertEquals(1, setup.sent.size)
        }

    @Test
    fun anOrderThatIsOnlyQueuedIsNotPlacedOrPaidAndStaysTheSame() =
        runTest {
            val setup = Setup()
            setup.queued = true
            val model = setup.open(this, ebook)
            model.submit(payNow = true)
            assertEquals(CheckoutStep.FILLING, model.state.value.step)
            assertEquals(MarketNotice.NotConfirmedByRelay, model.state.value.notice)
            assertEquals(0, setup.paid.size)
            assertEquals(OrderStep.SEND_AGAIN, setup.orders().single().nextStep(), "it stays reachable once checkout is left")
            model.setQuantity(3)
            setup.queued = false
            model.submit()
            assertEquals(CheckoutStep.PLACED, model.state.value.step)
            assertEquals(
                1,
                setup.sent
                    .map { it.msg.id }
                    .distinct()
                    .size,
                "the queued one may still arrive: never a second order",
            )
            assertEquals(OrderStep.REQUEST_PAYMENT, setup.orders().single().nextStep())
        }

    @Test
    fun aFormChangedAfterAFailureIsSentAsItReads() =
        runTest {
            val setup = Setup()
            setup.fails = true
            val model = setup.open(this, ebook)
            model.submit()
            model.setQuantity(3)
            setup.fails = false
            model.submit()
            val sent = assertIs<OrderCreationEvent>(setup.sent.single().msg)
            assertEquals(3, sent.items().single().quantity)
            assertNotEquals<Any?>(null, model.state.value.order)
        }

    @Test
    fun withoutARateTheOrderWaits() =
        runTest {
            val setup = Setup()
            setup.rate = ExchangeRateLookup.Unavailable
            val model = setup.open(this, ebook)
            assertEquals(setOf(CheckoutMissing.RATE), model.state.value.missing)
            setup.rate = ExchangeRateLookup.Found(ExchangeRate("USD", BigDecimal("50000"), "test", T0))
            model.reload()
            assertEquals(20_000, model.state.value.quote.totalInSats)
            assertTrue(model.state.value.canSubmit)
        }

    @Test
    fun aSellerWhoTakesLightningIsPaidWithTheOrder() =
        runTest {
            val setup = Setup()
            setup.seller = SellerInfo(ShopTestKit.SELLER, PaymentPreference.LUD16, true, "shop@example.com")
            val model = setup.open(this, ebook)
            assertNotNull(model.state.value.directPayment)
            model.submit(payNow = true)
            assertEquals(CheckoutStep.PAID_OR_NOT, model.state.value.step)
            assertTrue(assertIs<OrderPaymentOutcome.Paid>(model.state.value.payment).receiptSent)
            assertEquals(1, setup.paid.size)
            assertEquals(2, setup.sent.size, "the order, then its receipt")
            assertTrue(setup.orders().single().hasPaymentClaim)
        }

    @Test
    fun noDirectPaymentWhileTheSellerStillSetsTheShipping() =
        runTest {
            val setup = Setup()
            setup.seller = SellerInfo(ShopTestKit.SELLER, PaymentPreference.LUD16, true, "shop@example.com")
            setup.shipping = catalog(option("ask", price = null))
            val model = setup.open(this, shipped("mug", by("ask")))
            model.setDelivery(home)
            assertTrue(model.state.value.canSubmit)
            assertNull(model.state.value.directPayment)
            model.submit(payNow = true)
            assertEquals(CheckoutStep.PLACED, model.state.value.step)
            assertEquals(0, setup.paid.size)
        }

    @Test
    fun noDirectPaymentWhileTheSellerHasToConfirmTheShipping() =
        runTest {
            val setup = Setup()
            setup.seller = SellerInfo(ShopTestKit.SELLER, PaymentPreference.LUD16, true, "shop@example.com")
            // A name where a code belongs: nobody here can tell whether it is the buyer's country.
            setup.shipping = catalog(option("post", tag("country", "United Kingdom")))
            val model = setup.open(this, shipped("mug", by("post")))
            model.setDelivery(home)
            assertEquals(15_000, model.state.value.quote.totalInSats)
            assertTrue(model.state.value.canSubmit)
            assertNull(model.state.value.directPayment)
            model.submit(payNow = true)
            assertEquals(CheckoutStep.PLACED, model.state.value.step)
            assertEquals(0, setup.paid.size)
        }

    /** What a checkout restored at startup meets: the option isn't there at first, then it is. */
    private fun TestScope.loadsLate(
        listing: ClassifiedsEvent,
        late: ShippingCatalog,
        sats: Long,
        shippingOption: String,
        delivery: DeliveryDetails = home,
    ): Setup {
        val setup = Setup()
        val model = setup.open(this, listing)
        model.setDelivery(delivery)
        assertFalse(model.state.value.quote.isShippingSetBySeller, "nobody knows yet who sets it")
        assertFalse(model.state.value.canSubmit)
        model.submit()
        assertTrue(setup.orders().isEmpty(), "it would have left the shipping out")

        setup.shipping = late
        advanceTimeBy(10_000)
        assertEquals(sats, model.state.value.quote.totalInSats)
        model.submit()
        assertEquals(sats, setup.creation().amountInSats())
        assertEquals(shippingOption, setup.creation().shippingOption()?.dTag)
        return setup
    }

    @Test
    fun aShippingOptionThatLoadsLateIsInTheTotal() =
        runTest {
            loadsLate(shipped("mug", by("post")), catalog(option("post")), 15_000, "post")
        }

    @Test
    fun soIsOneInAnotherCurrencyThanTheProduct() =
        runTest {
            loadsLate(shipped("mug", by("post"), price = tag("price", "21000", "SATS")), catalog(option("post")), 26_000, "post")
        }

    @Test
    fun soIsOneOfARestoredVariation() =
        runTest {
            val red = product("red", tag("type", "variation", "physical"), tag("a", "30402:${ShopTestKit.SELLER}:shirt"), by("post"))
            loadsLate(red, catalog(option("post")), 15_000, "post")
        }

    @Test
    fun aPickupThatLoadsLateNeedsNoAddress() =
        runTest {
            val setup = loadsLate(shipped("mug", by("shop")), catalog(option("shop", tag("service", "pickup"), price = tag("price", "1", "USD"))), 11_000, "shop", DeliveryDetails())
            assertNull(setup.creation().address())
        }

    @Test
    fun soIsOneFromACollectionThatLoadsLate() =
        runTest {
            loadsLate(shipped("mug", by("all", kind = ProductCollectionEvent.KIND)), catalog(option("post"), collections = listOf(collection("all", by("post")))), 15_000, "post")
        }

    @Test
    fun shippingThatNeverLoadsIsSaidAndDoesNotBlockForever() =
        runTest {
            val setup = Setup()
            setup.seller = SellerInfo(ShopTestKit.SELLER, PaymentPreference.LUD16, true, "shop@example.com")
            val model = setup.open(this, shipped("mug", by("post")))
            model.setDelivery(home)
            advanceTimeBy(CheckoutViewModel.PATIENCE_MS - 1_000)
            assertTrue(model.state.value.isShippingPending)
            assertFalse(model.state.value.canSubmit)
            advanceTimeBy(2_000)
            assertTrue(model.state.value.quote.isShippingNotLoaded)
            assertFalse(model.state.value.quote.isShippingSetBySeller)
            assertTrue(model.state.value.quote.isBeforeShipping)
            assertNull(model.state.value.directPayment, "never pay a total known to be short")
            assertTrue(model.state.value.canSubmit)

            setup.shipping = catalog(option("post"))
            advanceTimeBy(60_000)
            assertEquals(15_000, model.state.value.quote.totalInSats, "it still counts when it comes late")
            assertNotNull(model.state.value.directPayment)
        }

    @Test
    fun aWayThatLoadedIsNotPickedForTheBuyerWhileAnotherHasNot() =
        runTest {
            val setup = Setup()
            setup.shipping = catalog(option("shop", tag("service", "pickup"), price = tag("price", "0", "USD")))
            val model = setup.open(this, shipped("mug", by("shop"), by("post")))
            model.setDelivery(home)
            assertEquals(setOf(CheckoutMissing.SHIPPING_OPTION), model.state.value.missing)
            model.selectShipping(option("shop").address())
            assertTrue(model.state.value.canSubmit, "a way they picked needs no other")
        }

    @Test
    fun shippingThatLoadsAfterAnUnconfirmedOrderLeavesItAsItWasSent() =
        runTest {
            val setup = Setup()
            setup.queued = true
            val model = setup.open(this, shipped("mug", by("post")))
            model.setDelivery(home)
            advanceTimeBy(CheckoutViewModel.PATIENCE_MS + 1)
            model.submit()
            setup.shipping = catalog(option("post"))
            advanceTimeBy(120_000)
            model.reload()
            assertEquals(setup.creation().amountInSats(), model.state.value.quote.totalInSats)
        }

    /** The same event, published again later with [change] made to its tags. */
    private fun ClassifiedsEvent.again(
        vararg change: Array<String>,
        at: Long = createdAt + 1,
    ) = ClassifiedsEvent("1".repeat(64), pubKey, at, (tags.filterNot { old -> change.any { it[0] == old[0] } } + change).toTypedArray(), content, sig)

    private fun ShippingOptionEvent.again(vararg change: Array<String>) = ShippingOptionEvent("1".repeat(64), pubKey, createdAt + 1, (tags.filterNot { old -> change.any { it[0] == old[0] } } + change).toTypedArray(), content, sig)

    @Test
    fun aNewPriceIsShownAndNeedsAnotherPress() =
        runTest {
            val setup = Setup()
            val model = setup.open(this, ebook)
            val seen = model.state.value.quote
            model.follow(ebook.again(tag("price", "20", "USD")))
            assertEquals(20_000, model.state.value.quote.totalInSats)
            assertEquals(MarketNotice.ListingChanged, model.state.value.notice)

            model.submit(seen = seen)
            assertTrue(setup.orders().isEmpty(), "that press was on the old total")
            model.submit(seen = model.state.value.quote)
            assertEquals(20_000, setup.creation().amountInSats())
        }

    @Test
    fun aPriceThatChangesAfterThePressStopsTheOrder() =
        runTest {
            val setup = Setup()
            setup.rate = ExchangeRateLookup.Found(ExchangeRate("USD", BigDecimal("100000"), "test", T0 - 3_600))
            val model = setup.open(this, ebook)
            // The rate is old, so it is asked for again: the new version arrives meanwhile.
            setup.onRate = { model.follow(ebook.again(tag("price", "20", "USD"))) }
            model.submit()
            assertTrue(setup.orders().isEmpty())
            assertEquals(CheckoutStep.FILLING, model.state.value.step)
            assertEquals(MarketNotice.ListingChanged, model.state.value.notice)
            assertEquals(20_000, model.state.value.quote.totalInSats)
        }

    @Test
    fun whatIsSoldOrOffSaleCanNoLongerBeOrdered() =
        runTest {
            listOf(tag("status", "sold"), tag("status", "inactive"), tag("stock", "0")).forEach { change ->
                val setup = Setup()
                val model = setup.open(this, ebook)
                assertTrue(model.state.value.canSubmit)
                model.follow(ebook.again(change))
                assertFalse(model.state.value.canSubmit, change.joinToString())
                model.submit()
                assertTrue(setup.orders().isEmpty())
            }
        }

    @Test
    fun lessStockThanTheBuyerWantsIsSaid() =
        runTest {
            val model = Setup().open(this, ebook, quantity = 3)
            model.follow(ebook.again(tag("stock", "2")))
            assertTrue(CheckoutMissing.LINE in model.state.value.missing)
            model.setQuantity(2)
            assertTrue(model.state.value.canSubmit)
        }

    @Test
    fun anotherShippingOptionIsLookedUpAndANewCostCounts() =
        runTest {
            val setup = Setup()
            setup.shipping = catalog(option("post"))
            val mug = shipped("mug", by("post"))
            val model = setup.open(this, mug)
            model.setDelivery(home)
            assertEquals(15_000, model.state.value.quote.totalInSats)
            model.follow(option("post").again(tag("price", "6", "USD")))
            assertEquals(16_000, model.state.value.quote.totalInSats)
            assertEquals(MarketNotice.ListingChanged, model.state.value.notice)

            setup.shipping = ShippingCatalog()
            model.follow(mug.again(by("fast")))
            assertFalse(model.state.value.canSubmit, "what the new option costs isn't known yet")
            setup.shipping = catalog(option("fast", price = tag("price", "9", "USD")))
            advanceTimeBy(10_000)
            assertEquals(19_000, model.state.value.quote.totalInSats)
            assertTrue(model.state.value.canSubmit)
        }

    @Test
    fun aVariationThatChangesIsFollowedInItsFamily() =
        runTest {
            val setup = Setup()
            val red = product("red", tag("type", "variation", "digital"), price = tag("price", "7", "USD"))
            setup.variations = listOf(red)
            val family = product("shirt", tag("type", "variable", "digital"), price = null)
            val model = setup.open(this, family)
            model.selectVariation(red)
            assertEquals(7_000, model.state.value.quote.totalInSats)
            model.follow(red.again(tag("price", "8", "USD")))
            assertEquals(8_000, model.state.value.quote.totalInSats)
            assertEquals(
                "8",
                model.state.value.variations
                    .single()
                    .price()
                    ?.amount,
            )
            model.follow(family.again(tag("status", "sold")))
            assertFalse(model.state.value.canSubmit)
        }

    @Test
    fun anOlderVersionOrTheSameTotalChangesNothing() =
        runTest {
            val model = Setup().open(this, ebook)
            model.follow(ebook.again(tag("price", "20", "USD"), at = 0))
            model.follow(ebook.again(tag("summary", "Now with pictures")))
            assertEquals(10_000, model.state.value.quote.totalInSats)
            assertNull(model.state.value.notice)
        }

    @Test
    fun anOrderThatWentOutKeepsWhatWasOrdered() =
        runTest {
            val setup = Setup()
            setup.queued = true
            val model = setup.open(this, ebook)
            model.submit()
            model.follow(ebook.again(tag("price", "20", "USD"), tag("status", "sold")))
            assertEquals(10_000, model.state.value.quote.totalInSats)
            setup.queued = false
            model.submit()
            assertEquals(CheckoutStep.PLACED, model.state.value.step)
            model.follow(ebook.again(tag("price", "30", "USD"), at = 9))
            assertEquals(10_000, model.state.value.quote.totalInSats)
            assertEquals(10_000, setup.creation().amountInSats())
        }

    @Test
    fun anOldRateDoesNotStopTheSameOrderFromGoingAgain() =
        runTest {
            val setup = Setup()
            setup.queued = true
            setup.rate = ExchangeRateLookup.Found(ExchangeRate("USD", BigDecimal("100000"), "test", T0 - 3_600))
            val model = setup.open(this, ebook)
            model.submit()
            setup.queued = false
            setup.rate = ExchangeRateLookup.Found(ExchangeRate("USD", BigDecimal("50000"), "test", T0))
            model.submit()
            assertEquals(CheckoutStep.PLACED, model.state.value.step)
            assertEquals(10_000, setup.creation().amountInSats())
        }

    /** The shop's collection, published again at [at] with other [options]. */
    private fun shop(
        at: Long,
        vararg options: Array<String>,
    ) = collection("all", *options).let { ProductCollectionEvent("$at".repeat(64), it.pubKey, at, it.tags, it.content, it.sig) }

    private val inTheShop = shipped("mug", by("all", kind = ProductCollectionEvent.KIND))

    private fun Setup.openInTheShop(
        scope: TestScope,
        options: List<ShippingOptionEvent>,
        vararg named: Array<String>,
    ): CheckoutViewModel {
        shipping = catalog(*options.toTypedArray(), collections = listOf(shop(1, *named)))
        return open(scope, inTheShop).also { it.setDelivery(home) }
    }

    @Test
    fun anOptionACollectionAddsIsLookedForAndOffered() =
        runTest {
            val setup = Setup()
            val model = setup.openInTheShop(this, listOf(option("post")), by("post"))
            assertEquals(15_000, model.state.value.quote.totalInSats)
            assertEquals(listOf(shop(1).address(), option("post").address()), model.state.value.dependsOn)

            model.follow(shop(2, by("post"), by("fast")))
            assertFalse(model.state.value.canSubmit)
            assertTrue(option("fast").address() in model.state.value.dependsOn, "its price can change too")
            setup.shipping = catalog(option("post"), option("fast", price = tag("price", "9", "USD")), collections = listOf(shop(2, by("post"), by("fast"))))
            advanceTimeBy(10_000)
            assertEquals(
                listOf("post", "fast"),
                model.state.value.shipping.choices
                    .map { it.address.dTag },
            )
            assertEquals(setOf(CheckoutMissing.SHIPPING_OPTION), model.state.value.missing, "there is a choice to make now")
            model.selectShipping(option("fast").address())
            model.submit()
            assertEquals(19_000, setup.creation().amountInSats())
        }

    @Test
    fun aPickedOptionStaysWhenACollectionAddsAnother() =
        runTest {
            val setup = Setup()
            val model = setup.openInTheShop(this, listOf(option("post")), by("post"))
            model.selectShipping(option("post").address())
            model.follow(shop(2, by("post"), by("gone")))
            advanceTimeBy(10_000)
            assertEquals(15_000, model.state.value.quote.totalInSats)
            assertNull(model.state.value.notice)
            assertTrue(model.state.value.canSubmit, "the new one never loads, and isn't needed")
        }

    @Test
    fun aPickedOptionACollectionRemovesIsNotSwappedForAnother() =
        runTest {
            val setup = Setup()
            // Both cost the same: the total alone wouldn't show it.
            val model = setup.openInTheShop(this, listOf(option("post"), option("fast")), by("post"), by("fast"))
            model.selectShipping(option("fast").address())
            assertTrue(model.state.value.canSubmit)
            model.follow(shop(2, by("post")))
            assertEquals(setOf(CheckoutMissing.SHIPPING_OPTION), model.state.value.missing)
            assertEquals(MarketNotice.ListingChanged, model.state.value.notice)
            model.submit()
            assertTrue(setup.orders().isEmpty())
            model.selectShipping(option("post").address())
            model.submit()
            assertEquals("post", setup.creation().shippingOption()?.dTag)
        }

    @Test
    fun theOnlyOptionACollectionReplacesNeedsAnotherPress() =
        runTest {
            val setup = Setup()
            val both = listOf(option("post"), option("shop", tag("service", "pickup")))
            val model = setup.openInTheShop(this, both, by("post"))
            // Known already, so nothing has to load, and it costs the same.
            model.follow(option("shop", tag("service", "pickup")))
            val seen = model.state.value.quote
            model.follow(shop(2, by("shop")))
            assertEquals(MarketNotice.ListingChanged, model.state.value.notice)
            model.submit(seen = seen)
            assertTrue(setup.orders().isEmpty(), "that press was for the mail")
            model.submit(seen = model.state.value.quote)
            assertEquals("shop", setup.creation().shippingOption()?.dTag)
        }

    @Test
    fun aCollectionThatStopsShippingLeavesTheCostToTheSeller() =
        runTest {
            val setup = Setup()
            val model = setup.openInTheShop(this, listOf(option("post")), by("post"))
            model.follow(shop(2))
            assertTrue(model.state.value.quote.isShippingSetBySeller)
            assertEquals(10_000, model.state.value.quote.totalInSats)
            assertEquals(MarketNotice.ListingChanged, model.state.value.notice)
        }

    @Test
    fun theExtraCostACollectionPutsOnAnOptionCounts() =
        runTest {
            val model = Setup().openInTheShop(this, listOf(option("post")), by("post"))
            model.follow(shop(2, by("post", "2")))
            assertEquals(17_000, model.state.value.quote.totalInSats)
            assertEquals(MarketNotice.ListingChanged, model.state.value.notice)
        }

    @Test
    fun theChosenVariationSellingOutStopsTheOrder() =
        runTest {
            val setup = Setup()
            val red = product("red", tag("type", "variation", "digital"), tag("stock", "3"))
            val blue = product("blue", tag("type", "variation", "digital"))
            setup.variations = listOf(blue, red)
            val model = setup.open(this, product("shirt", tag("type", "variable", "digital"), price = null))
            model.selectVariation(red)
            model.follow(red.again(tag("stock", "0")))
            assertFalse(model.state.value.canSubmit)
            model.selectVariation(blue)
            assertTrue(model.state.value.canSubmit, "the other one is still there")
        }

    @Test
    fun aVariationThatNamesAnotherShippingOptionWaitsForItsCost() =
        runTest {
            val setup = Setup()
            val red = product("red", tag("type", "variation", "physical"), by("post"))
            setup.variations = listOf(red)
            setup.shipping = catalog(option("post"))
            val model = setup.open(this, product("shirt", tag("type", "variable", "physical"), price = null))
            model.setDelivery(home)
            model.selectVariation(red)
            assertEquals(15_000, model.state.value.quote.totalInSats)
            val changed = red.again(by("fast"))
            model.follow(changed)
            assertFalse(model.state.value.canSubmit)
            setup.variations = listOf(changed)
            setup.shipping = catalog(option("fast", price = tag("price", "9", "USD")))
            advanceTimeBy(10_000)
            assertEquals(19_000, model.state.value.quote.totalInSats)
            assertTrue(model.state.value.canSubmit)
        }

    @Test
    fun stockThatRunsOutAfterThePressStopsTheOrder() =
        runTest {
            val setup = Setup()
            setup.rate = ExchangeRateLookup.Found(ExchangeRate("USD", BigDecimal("100000"), "test", T0 - 3_600))
            val model = setup.open(this, ebook, quantity = 3)
            setup.onRate = { model.follow(ebook.again(tag("stock", "2"))) }
            model.submit()
            assertTrue(setup.orders().isEmpty())
            assertEquals(CheckoutStep.FILLING, model.state.value.step)
            assertTrue(CheckoutMissing.LINE in model.state.value.missing)
        }

    @Test
    fun aPressOnATotalFromAnOlderRateSendsNothing() =
        runTest {
            val setup = Setup()
            val model = setup.open(this, ebook)
            val seen = model.state.value.quote
            setup.rate = ExchangeRateLookup.Found(ExchangeRate("USD", BigDecimal("50000"), "test", T0))
            model.refreshRates()
            assertEquals(20_000, model.state.value.quote.totalInSats)
            model.submit(seen = seen)
            assertTrue(setup.orders().isEmpty())
            assertEquals(MarketNotice.TotalChanged, model.state.value.notice)
            model.submit(seen = model.state.value.quote)
            assertEquals(20_000, setup.creation().amountInSats())
        }
}
