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

import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ShopTestKit.product
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ShopTestKit.tag
import com.vitorpamplona.amethyst.commons.nip99Classifieds.listingLinkIn
import com.vitorpamplona.amethyst.commons.nip99Classifieds.withoutListingLink
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ProductViewModelTest {
    private val parent = product("shirt", tag("type", "variable", "physical"))

    private fun variation(
        d: String,
        vararg specs: Pair<String, String>,
        stock: Long = 5,
        type: Array<String> = tag("type", "variation", "physical"),
    ) = product(d, type, tag("a", parent.address().toValue()), tag("stock", stock.toString()), *specs.map { tag("spec", it.first, it.second) }.toTypedArray())

    private val smallRed = variation("sr", "Size" to "S", "Color" to "Red")
    private val smallBlue = variation("sb", "Size" to "S", "Color" to "Blue", stock = 0)
    private val largeRed = variation("lr", "Size" to "L", "Color" to "Red", stock = 2)
    private val family = listOf(smallRed, smallBlue, largeRed)

    private fun TestScope.page(
        listing: ClassifiedsEvent,
        variations: List<ClassifiedsEvent> = family,
        seller: SellerInfo = SellerInfo(ShopTestKit.SELLER, statesPreference = true, hasMessageRelays = true),
        me: String = "a".repeat(64),
        sellsDigitalGoods: Boolean = true,
        head: ClassifiedsEvent = parent,
        later: SellerInfo = seller,
    ): ProductViewModel {
        var asked = 0
        val source =
            object : CheckoutSource {
                override suspend fun seller(product: ClassifiedsEvent) = if (asked++ == 0) seller else later

                override suspend fun variationsOf(product: ClassifiedsEvent) = if (product.address() == head.address()) variations else emptyList()

                override suspend fun parentOf(product: ClassifiedsEvent) = head.takeIf { product.parentProduct() == it.address() }

                override suspend fun shippingFor(products: List<ClassifiedsEvent>) = ShopTestKit.catalog(ShopTestKit.option("mail", tag("country", "US"), tag("location", "Miami")))
            }
        return ProductViewModel(listing, me, source, sellsDigitalGoods, UnconfinedTestDispatcher(testScheduler))
    }

    private fun ProductViewModel.values(name: String) =
        state.value.choices
            .first { it.name == name }
            .values
            .associate { it.value to it.unavailable }

    @Test
    fun aFamilyIsNotBoughtUntilEveryOptionIsChosen() =
        runTest {
            val page = page(parent)
            assertEquals(setOf<String?>("Size", "Color"), assertIs<ProductAction.ChooseVariant>(page.state.value.action).missing.toSet())
            page.pick("Size", "S")
            assertEquals(listOf<String?>("Color"), assertIs<ProductAction.ChooseVariant>(page.state.value.action).missing)
            page.pick("Color", "Red")
            assertEquals("sr", assertIs<ProductAction.Buy>(page.state.value.action).product.dTag())
            assertEquals(
                "sr",
                page.state.value.shown
                    .dTag(),
            )
        }

    @Test
    fun aSellerThatDidNotLoadIsAskedForAgain() =
        runTest {
            val ad = ShopTestKit.product("ad")
            val page = page(ad, seller = SellerInfo(ShopTestKit.SELLER, isLoaded = false), later = SellerInfo(ShopTestKit.SELLER, statesPreference = true))
            assertEquals(ProductAction.Ask(AskReason.SELLER_NOT_LOADED), page.state.value.action)
            page.retrySeller()
            assertIs<ProductAction.Buy>(page.state.value.action)
        }

    @Test
    fun whatCannotBePickedSaysWhy() =
        runTest {
            val page = page(parent)
            page.pick("Color", "Blue")
            assertEquals(mapOf("S" to VariantUnavailable.SOLD_OUT, "L" to VariantUnavailable.NOT_OFFERED), page.values("Size"))
            // Tapped again, the choice is open and every size is back.
            page.pick("Color", "Blue")
            assertEquals(mapOf<String, VariantUnavailable?>("S" to null, "L" to null), page.values("Size"))
        }

    @Test
    fun theQuantityStaysWithinTheStockOfWhatIsPicked() =
        runTest {
            val page = page(parent)
            page.pick("Size", "S")
            page.pick("Color", "Red")
            page.setQuantity(9)
            assertEquals(5, page.state.value.quantity)
            page.pick("Size", "L")
            assertEquals(2, page.state.value.quantity)
        }

    @Test
    fun aVariationsOwnPageHasItsSiblings() =
        runTest {
            val page = page(largeRed)
            assertEquals("lr", assertIs<ProductAction.Buy>(page.state.value.action).product.dTag())
            assertEquals(
                "L",
                page.state.value.choices
                    .first { it.name == "Size" }
                    .picked,
            )
            page.pick("Size", "S")
            assertEquals(
                "sr",
                page.state.value.shown
                    .dTag(),
            )
        }

    @Test
    fun variationsNoOptionTellsApartGoByTheirTitles() =
        runTest {
            val page = page(parent, listOf(variation("one"), variation("two")))
            assertEquals(
                listOf("one", "two"),
                page.state.value.choices
                    .single()
                    .values
                    .map { it.value },
            )
            page.pick(null, "two")
            assertEquals("two", assertIs<ProductAction.Buy>(page.state.value.action).product.dTag())
        }

    @Test
    fun nothingToBuyWhenItIsGone() =
        runTest {
            val gone = ProductAction.Ask(AskReason.NOT_FOR_SALE)
            assertEquals(gone, page(product("a", tag("status", "sold"))).state.value.action)
            assertEquals(gone, page(product("a", tag("stock", "0"))).state.value.action)
            assertEquals(gone, page(parent, listOf(smallBlue)).state.value.action)
            val ended = product("shirt", tag("type", "variable", "physical"), tag("status", "sold"))
            assertEquals(gone, page(ended, head = ended).state.value.action)
        }

    @Test
    fun theOwnListingHasNoBuyButton() = runTest { assertEquals(ProductAction.Own, page(parent, me = ShopTestKit.SELLER).state.value.action) }

    @Test
    fun aDigitalProductIsAskedAboutWhereTheStoreForbidsIt() =
        runTest {
            val file = product("file", tag("type", "simple", "digital"))
            assertIs<ProductAction.Buy>(page(file).state.value.action)
            assertEquals(ProductAction.Ask(AskReason.NO_DIGITAL_SALES_HERE), page(file, sellsDigitalGoods = false).state.value.action)
            // Nor through the seller's own app.
            val shop = SellerInfo(ShopTestKit.SELLER, app = SellerApp("Shop", "https://shop.example/x"))
            assertIs<ProductAction.OpenApp>(page(file, seller = shop).state.value.action)
            assertEquals(ProductAction.Ask(AskReason.NO_DIGITAL_SALES_HERE), page(file, seller = shop, sellsDigitalGoods = false).state.value.action)
            assertIs<ProductAction.Buy>(page(product("mug", tag("type", "simple", "physical")), sellsDigitalGoods = false).state.value.action)
        }

    @Test
    fun anEditOfTheSellerReachesTheOpenPage() =
        runTest {
            val page = page(product("mug", tag("type", "simple", "physical")))
            assertIs<ProductAction.Buy>(page.state.value.action)
            val sold = product("mug", tag("type", "simple", "physical"), tag("status", "sold"))
            page.show(ClassifiedsEvent("1".repeat(64), sold.pubKey, 2, sold.tags, "", ""))
            assertEquals(ProductAction.Ask(AskReason.NOT_FOR_SALE), page.state.value.action)
        }

    @Test
    fun whereItShipsIsSummedUp() =
        runTest {
            val summary = page(parent).state.value.shipping
            assertEquals(listOf("US"), summary?.countries)
            assertEquals("Miami", summary?.from)
            val anywhere = ShippingSummary.of(parent, listOf(ShopTestKit.option("a", tag("country", "US")), ShopTestKit.option("b")))
            assertTrue(anywhere!!.countries.isEmpty(), "one option names no country, so the list would be too short")
            assertTrue(ShippingSummary.of(parent, listOf(ShopTestKit.option("p", tag("service", "pickup"))))!!.isPickupOnly)
        }

    @Test
    fun theHostIsWhereTheLinkGoes() {
        assertEquals("evil.example", SellerApp("Shop", "https://shop.example@evil.example/listing?x=1").host)
        assertEquals("shop.example", SellerApp(null, "https://Shop.example?listing=1").host)
    }

    @Test
    fun theProductOfADraftIsFoundAndTakenOut() {
        val address = parent.address()
        val link = "nostr:" + NAddress.create(address.kind, address.pubKeyHex, address.dTag, emptyList())
        val found = listingLinkIn("$link\n\nIs it blue?")!!
        assertEquals(address, found.address)
        assertEquals("Is it blue?", withoutListingLink("$link\n\nIs it blue?", found))
        assertEquals("About\n\nis it blue?", withoutListingLink("About $link is it blue?", found))
        assertNull(listingLinkIn("nostr:" + NAddress.create(30023, address.pubKeyHex, "article", emptyList())))
        assertNull(listingLinkIn("no link"))
    }
}
