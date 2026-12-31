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

import com.vitorpamplona.amethyst.commons.nip99Classifieds.MarketCategory
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.ListingForm
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.ListingPlan
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.ListingPlanner
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.PublishResult
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.PublishedListing
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.SellerActions
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.ShippingChoice
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.ShopPublisher
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.SpecRow
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.VariantMatrix
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.VariantOption
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.VariantRow
import com.vitorpamplona.amethyst.commons.nip99Classifieds.stress.StressKit.report
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.AddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.ProductImageMeta
import com.vitorpamplona.quartz.nip99Classifieds.collection.ProductCollectionEvent
import com.vitorpamplona.quartz.utils.EventFactory
import kotlinx.coroutines.test.runTest
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A product with hundreds of variations, published while every step fails in turn, and tried again. */
class SellingStressTest {
    private val seller = "aa".repeat(32)
    private var ids = 0
    private var clock = 1_700_000_000L

    /** Keeps the newest of each address, as a relay does. The [failsAt]th thing it is told fails. */
    private inner class Shop(
        start: Collection<Event> = emptyList(),
    ) : ShopPublisher {
        val held = LinkedHashMap<String, Event>().also { map -> start.forEach { event -> map[(event as AddressableEvent).address().toValue()] = event } }
        var told = 0
        var failsAt: (Int) -> Boolean = { false }

        @Suppress("UNCHECKED_CAST")
        override suspend fun <T : Event> send(template: EventTemplate<T>): T {
            check(!failsAt(told++)) { "refused" }
            val event = EventFactory.create<Event>(StressKit.id(++ids), seller, template.createdAt, template.kind, template.tags, template.content, "22".repeat(64))
            val address = (event as AddressableEvent).address().toValue()
            val before = held[address]
            assertTrue(before == null || before.createdAt < event.createdAt, "a relay would refuse this as older")
            held[address] = event
            return event as T
        }

        override suspend fun delete(events: List<Event>) {
            check(!failsAt(told++)) { "refused" }
            val gone = events.mapTo(HashSet()) { it.id }
            held.values.removeAll { it.id in gone }
        }

        fun listings() = held.values.filterIsInstance<ClassifiedsEvent>()

        fun collections() = held.values.filterIsInstance<ProductCollectionEvent>()

        fun listing(address: Address) = listings().firstOrNull { it.address() == address }

        fun published(address: Address): PublishedListing? = listing(address)?.let(::published)

        /** As the listing composer holds what is out. */
        fun published(
            listing: ClassifiedsEvent,
            collectionsBefore: List<Address>? = null,
        ) = PublishedListing(listing, listings().filter { VariantMatrix.isVariationOf(it, listing) }, collectionsBefore) { listing(it.address()) }

        /** What every address says, without ids and dates. */
        fun says(): Map<String, Set<List<String>>> =
            held.values.associate { event ->
                (event as AddressableEvent).address().toValue() to (event.tags.map { it.toList() }.filter { it.first() != "published_at" } + listOf(listOf("", event.content))).toSet()
            }
    }

    private suspend fun press(
        shop: Shop,
        form: ListingForm,
        original: PublishedListing?,
    ): Pair<ListingPlan, PublishResult> {
        clock += 60
        val plan = ListingPlanner.plan(form, seller, original, myCollections = shop.collections(), now = clock)
        return plan to SellerActions(shop).publish(plan, original?.event)
    }

    /** Presses Publish until it is done, the way the composer goes on after an incomplete result. Returns the presses. */
    private suspend fun publish(
        shop: Shop,
        form: ListingForm,
        opened: PublishedListing?,
        failures: (press: Int, step: Int) -> Boolean,
    ): Int {
        var original = opened
        repeat(12) { press ->
            shop.told = 0
            shop.failsAt = { step -> failures(press, step) }
            val (_, result) = press(shop, form, original)
            if (result.isComplete) return press + 1
            result.listing?.let { original = shop.published(it, original?.form?.collections.orEmpty()) }
        }
        error("never complete")
    }

    private val sizes = VariantOption("Size", (1..20).map { "S$it" })
    private val colors = VariantOption("Color", (1..10).map { "C$it" })

    private fun rows(vararg options: VariantOption) = VariantMatrix.combinations(options.toList()).mapIndexed { n, choices -> VariantRow(choices, stock = "${n + 1}", dTag = "v$n") }

    private fun shirt(vararg options: VariantOption) =
        ListingForm(
            dTag = "shirt",
            title = "Shirt",
            price = "20",
            currency = "USD",
            description = "Soft #cotton",
            category = MarketCategory.CLOTHING,
            pictures = listOf(ProductImageMeta("https://x/all.png")),
            specs = listOf(SpecRow("Material", "Cotton")),
            weight = "200",
            shipping = listOf(ShippingChoice(Address(30406, seller, "post"), "1.50")),
            options = options.toList(),
            variants = rows(*options),
        )

    private fun collection(d: String) = EventFactory.create<Event>(StressKit.id(++ids), seller, 1_600_000_000, ProductCollectionEvent.KIND, arrayOf(arrayOf("d", d), arrayOf("title", d), arrayOf("x-other", "kept")), "", "22".repeat(64))

    /** The published shirt with a tag of another app on everything. */
    private suspend fun stocked(vararg options: VariantOption): Shop {
        val shop = Shop(listOf(collection("summer"), collection("winter")))
        publish(shop, shirt(*options).copy(collections = listOf(Address(30405, seller, "winter"))), null) { _, _ -> false }
        val marked =
            shop.held.values.map { event ->
                EventFactory.create<Event>(StressKit.id(++ids), seller, event.createdAt, event.kind, event.tags + arrayOf(arrayOf("x-app", "kept", (event as AddressableEvent).dTag())), event.content, "22".repeat(64))
            }
        return Shop(marked)
    }

    private fun edited(form: ListingForm) =
        form.copy(
            title = "Linen shirt",
            price = "25",
            description = "Softer #linen",
            pictures = listOf(ProductImageMeta("https://x/new.png")),
            specs = listOf(SpecRow("Material", "Linen")),
            weight = "150",
            shipping = listOf(ShippingChoice(Address(30406, seller, "courier"), "")),
            collections = listOf(Address(30405, seller, "summer")),
            // Two of them are no longer made.
            variants = form.variants.drop(2),
        )

    private fun assertSays(
        clean: Shop,
        shop: Shop,
        how: String,
    ) {
        val expected = clean.says()
        val got = shop.says()
        assertEquals(expected.keys, got.keys, "$how: other listings on the relay")
        val differs = expected.keys.filter { expected[it] != got[it] }
        assertEquals(emptyList(), differs.take(3).map { "$it lacks ${expected.getValue(it) - got.getValue(it)} has ${got.getValue(it) - expected.getValue(it)}" }, "$how: ${differs.size} differ")
    }

    private fun newProduct(vararg options: VariantOption) =
        runTest {
            val clean = Shop(listOf(collection("summer")))
            val form = shirt(*options).copy(collections = listOf(Address(30405, seller, "summer")))
            assertEquals(1, publish(clean, form, null) { _, _ -> false })
            val steps = clean.told
            repeat(steps) { step ->
                val shop = Shop(listOf(collection("summer")))
                val presses = publish(shop, form, null) { press, at -> press == 0 && at == step }
                assertEquals(2, presses, "step $step")
                assertSays(clean, shop, "a new product, step $step failed")
            }
            report("selling: new product of ${form.variants.size} variations, each of $steps steps failed once")
        }

    private fun edit(vararg options: VariantOption) =
        runTest {
            val clean = stocked(*options)
            val address = Address(ClassifiedsEvent.KIND, seller, "shirt")
            val opened = clean.published(address)!!
            val form = edited(opened.form)
            publish(clean, form, opened) { _, _ -> false }
            val steps = clean.told
            val wrong = ArrayList<String>()
            repeat(steps) { step ->
                val shop = stocked(*options)
                publish(shop, form, shop.published(address)!!) { press, at -> press == 0 && at == step }
                runCatching { assertSays(clean, shop, "an edit, step $step failed") }.exceptionOrNull()?.let { wrong.add(it.message.orEmpty()) }
            }
            report("selling: edit of a product of ${options.fold(1) { n, option -> n * option.values.size }} variations, each of $steps steps failed once: ${wrong.size} end up different. ${wrong.firstOrNull()?.take(900)}")
            assertEquals(emptyList(), wrong.map { it.take(400) }.take(2), "${wrong.size} of $steps")
        }

    @Test
    fun aNewProductTriedAgainIsTheSameProduct() = newProduct(VariantOption("Size", listOf("S", "M", "L")), VariantOption("Color", listOf("Red", "Blue")))

    @Test
    fun anEditTriedAgainIsTheSameEdit() = edit(VariantOption("Size", listOf("S", "M", "L")), VariantOption("Color", listOf("Red", "Blue")))

    @Test
    fun twoHundredVariationsTriedAgainAreTheSame() {
        if (StressKit.corpusFolder == null) return
        newProduct(sizes, colors)
    }

    @Test
    fun anEditOfTwoHundredVariationsTriedAgainIsTheSame() {
        if (StressKit.corpusFolder == null) return
        edit(sizes, colors)
    }

    /** Many steps fail over many presses, and the seller changes nothing in between. */
    @Test
    fun aRelayThatKeepsRefusingEndsInTheSameProduct() =
        runTest {
            val options = arrayOf(VariantOption("Size", listOf("S", "M", "L")), VariantOption("Color", listOf("Red", "Blue")))
            val clean = Shop(listOf(collection("summer")))
            val form = shirt(*options).copy(collections = listOf(Address(30405, seller, "summer")))
            publish(clean, form, null) { _, _ -> false }
            repeat(200) { seed ->
                val random = Random(seed)
                val shop = Shop(listOf(collection("summer")))
                publish(shop, form, null) { press, _ -> press < 8 && random.nextInt(3) == 0 }
                assertSays(clean, shop, "seed $seed")
            }
        }

    /** What the seller takes out between two presses does not stay for sale. */
    @Test
    fun aVariationTakenOutAfterAFailedPressIsNotLeftBehind() =
        runTest {
            val size = VariantOption("Size", listOf("S", "M", "L"))
            val form = shirt(size)
            val shop = Shop()
            // The product, S and M are out; L failed.
            shop.failsAt = { it == 3 }
            val (_, first) = press(shop, form, null)
            assertEquals(listOf("L"), first.failed)
            publish(shop, form.copy(options = listOf(VariantOption("Size", listOf("M", "L"))), variants = form.variants.drop(1)), shop.published(first.listing!!)) { _, _ -> false }
            assertEquals(setOf("shirt", "v1", "v2"), shop.listings().map { it.dTag() }.toSet())
        }

    /** Buyers see the sizes in the order the seller wrote them. */
    @Test
    fun theSizesKeepTheirOrderAfterOneWasTriedAgain() =
        runTest {
            val form = shirt(VariantOption("Size", listOf("S", "M", "L")))
            val address = Address(ClassifiedsEvent.KIND, seller, "shirt")
            val shop = Shop()
            // S fails, and goes out a minute later.
            publish(shop, form, null) { press, step -> press == 0 && step == 1 }
            assertEquals(
                listOf("S", "M", "L"),
                shop
                    .published(address)!!
                    .form.options
                    .single()
                    .values,
            )
        }

    @Test
    fun twoHundredVariationsOpenAndSaveInTime() {
        if (StressKit.corpusFolder == null) return
        runTest {
            val shop = stocked(sizes, colors)
            val address = Address(ClassifiedsEvent.KIND, seller, "shirt")
            report("selling: open 200 variations ${StressKit.time { shop.published(address)!! }}")
            val opened = shop.published(address)!!
            assertEquals(200, opened.form.variants.size)
            assertTrue(ListingPlanner.plan(opened.form, seller, opened).isEmpty())
            report("selling: plan an edit of 200 ${StressKit.time { ListingPlanner.plan(edited(opened.form), seller, opened) }}")
            report("selling: one more value on 200 rows gives ${VariantMatrix.change(opened.form.options, listOf(sizes.copy(values = sizes.values + "S21"), colors), opened.form.variants)?.rows?.size} rows")
        }
    }
}
