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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.sell

import com.vitorpamplona.amethyst.commons.nip99Classifieds.MarketCategory
import com.vitorpamplona.amethyst.commons.nip99Classifieds.actions.ClassifiedTemplates
import com.vitorpamplona.amethyst.commons.nip99Classifieds.actions.CollectionTemplates
import com.vitorpamplona.amethyst.commons.notices.MarketNotice
import com.vitorpamplona.amethyst.commons.notices.UserNoticeException
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.InactiveClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.ProductImageMeta
import com.vitorpamplona.quartz.nip99Classifieds.collection.ProductCollectionEvent
import com.vitorpamplona.quartz.nip99Classifieds.tags.ConditionTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.PriceTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.ProductFormat
import com.vitorpamplona.quartz.nip99Classifieds.tags.ProductType
import com.vitorpamplona.quartz.nip99Classifieds.tags.ProductTypeTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.SpecTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.StatusTag
import com.vitorpamplona.quartz.nip99Classifieds.tags.VisibilityTag
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ListingPlannerTest {
    private val seller = "1".repeat(64)
    private val size = VariantOption("Size", listOf("S", "M"))
    private val color = VariantOption("Color", listOf("Red", "Blue"))
    private var ids = 0

    private fun signed(template: EventTemplate<ClassifiedsEvent>) = event(template.tags, template.content, template.createdAt)

    private fun event(
        tags: Array<Array<String>>,
        content: String = "",
        createdAt: Long = 100,
    ) = ClassifiedsEvent((++ids).toString().padStart(64, '0'), seller, createdAt, tags, content, "0".repeat(128))

    private fun collection(vararg tags: Array<String>) = ProductCollectionEvent("c".repeat(64), seller, 100, arrayOf(*tags), "", "0".repeat(128))

    private fun Event.names() = tags.map { it.toList() }.toSet()

    private val shirt =
        ListingForm(
            title = "Shirt",
            price = "20",
            currency = "USD",
            description = "Soft #cotton",
            category = MarketCategory.CLOTHING,
            pictures = listOf(ProductImageMeta("https://x/all.png")),
            specs = listOf(SpecRow("Material", "Cotton")),
            weight = "200",
            shipping = listOf(ShippingChoice(Address(30406, seller, "post"), "1.50")),
        )

    private fun withRows(vararg options: VariantOption) = shirt.copy(options = options.toList(), variants = VariantMatrix.rows(options.toList()))

    /** What the relays hold after [plan] went out. */
    private fun published(plan: ListingPlan) = PublishedListing(signed(plan.listing!!), plan.variations.map { signed(it.template) })

    @Test
    fun aSimpleProductSaysWhatItIs() {
        val listing = signed(ListingPlanner.plan(shirt, seller).listing!!)
        assertEquals(ProductTypeTag(ProductType.SIMPLE, ProductFormat.PHYSICAL), listing.productType())
        assertEquals(PriceTag("20", "USD", null), listing.price())
        assertEquals(listOf("clothing", "cotton"), listing.categories())
        assertNotNull(listing.publishedAt())
        assertNull(listing.conditionValid())
        assertNull(listing.visibility())
        assertEquals(listOf("weight", "200", "g"), listing.tags.first { it[0] == "weight" }.toList())
        assertEquals(listOf("image", "https://x/all.png", "", "0"), listing.tags.first { it[0] == "image" }.toList())
        assertEquals("1.50", listing.shippingOptions().single().extraCost)
    }

    @Test
    fun readingAListingBackGivesTheSameForm() {
        val full =
            shirt.copy(
                frequency = "month",
                summary = "soft",
                stock = "4",
                format = ProductFormat.DIGITAL,
                condition = ConditionTag.CONDITION.NEW,
                topics = "summer, linen",
                location = "Lisbon",
                length = "10",
                width = "20.5",
                height = "3",
                visibility = VisibilityTag.VISIBILITY.PRE_ORDER,
                shipping = emptyList(),
                collections = listOf(Address(30405, seller, "summer")),
            )
        val back = ListingForm.of(signed(ClassifiedTemplates.listing(full.toListing())))
        assertEquals(full.copy(pictures = back.pictures), back)
        assertEquals(full.pictures.map { it.url }, back.pictures.map { it.url })
    }

    @Test
    fun savingWithoutChangesPublishesNothing() {
        val before = published(ListingPlanner.plan(withRows(size), seller))
        assertTrue(ListingPlanner.plan(before.form, seller, before).isEmpty())
    }

    @Test
    fun anEditKeepsWhatOtherAppsWrote() {
        val foreign =
            arrayOf(
                arrayOf("d", "x"),
                arrayOf("title", "Mug"),
                arrayOf("price", "5.00", "EUR", ""),
                arrayOf("t", "Roupas"),
                arrayOf("t", "handmade"),
                arrayOf("type", "simple", "physical"),
                arrayOf("shipping_option", "30406:$seller:post", "1", "conduit-extra"),
                arrayOf("shipping_option", "not an address"),
                arrayOf("a", "31990:$seller:app"),
                arrayOf("a", "30405:$seller:old", "wss://r/"),
                arrayOf("client", "Conduit"),
                arrayOf("conduit_shipping_cost", "3"),
                arrayOf("image", "https://x/1.png", "800x600", "0"),
                arrayOf("weight", "1", "kg"),
            )
        val before = PublishedListing(event(foreign, "A mug"))
        val form = before.form
        assertEquals(MarketCategory.CLOTHING, form.category)
        assertEquals("handmade", form.topics)

        val edited = signed(ListingPlanner.plan(form.copy(title = "Big mug", stock = "3"), seller, before).listing!!)
        val expected =
            foreign.map { it.toList() }.toSet() - setOf(listOf("title", "Mug"), listOf("t", "Roupas")) +
                setOf(listOf("title", "Big mug"), listOf("t", "clothing"), listOf("stock", "3"))
        assertEquals(expected, edited.names())

        val moved = signed(ListingPlanner.plan(form.copy(collections = listOf(Address(30405, seller, "new")), shipping = emptyList()), seller, before).listing!!)
        assertEquals(
            setOf("31990:$seller:app", "30405:$seller:new"),
            moved.tags
                .filter { it[0] == "a" }
                .map { it[1] }
                .toSet(),
        )
        assertEquals(listOf("not an address"), moved.tags.filter { it[0] == "shipping_option" }.map { it[1] })
        assertTrue(moved.names().contains(listOf("price", "5.00", "EUR", "")))
    }

    @Test
    fun clearedFieldsGoAway() {
        val before = published(ListingPlanner.plan(shirt.copy(stock = "3", condition = ConditionTag.CONDITION.NEW), seller))
        val edited = signed(ListingPlanner.plan(before.form.copy(stock = "", condition = null, weight = ""), seller, before).listing!!)
        assertNull(edited.stock())
        assertNull(edited.condition())
        assertFalse(edited.tags.any { it[0] == "weight" })
    }

    @Test
    fun optionsMakeOneListingPerCombination() {
        val plan = ListingPlanner.plan(withRows(size, color), seller)
        assertEquals(listOf("S / Red", "S / Blue", "M / Red", "M / Blue"), plan.variations.map { it.label })
        val parent = signed(plan.listing!!)
        assertEquals(ProductType.VARIABLE, parent.productType()?.type)
        val child = signed(plan.variations.first().template)
        assertEquals(ProductTypeTag(ProductType.VARIATION, ProductFormat.PHYSICAL), child.productType())
        assertEquals(parent.address(), child.parentProduct())
        assertEquals("Shirt - S / Red", child.title())
        assertEquals(PriceTag("20", "USD", null), child.price())
        assertEquals(listOf(SpecTag("Material", "Cotton"), SpecTag("Size", "S"), SpecTag("Color", "Red")), child.specs())
        assertEquals(parent.shippingOptions(), child.shippingOptions())
        assertEquals(parent.images(), child.images())
    }

    @Test
    fun editingOneRowSignsOneEvent() {
        val before = published(ListingPlanner.plan(withRows(size), seller))
        assertEquals(listOf(size), before.form.options)
        val rows = before.form.variants
        val plan = ListingPlanner.plan(before.form.copy(variants = listOf(rows[0].copy(stock = "7", price = "25"), rows[1])), seller, before)
        assertNull(plan.listing)
        val child = signed(plan.variations.single().template)
        assertEquals(rows[0].dTag, child.dTag())
        assertEquals(7, child.stock())
        assertEquals(PriceTag("25", "USD", null), child.price())
        assertTrue(plan.removed.isEmpty())
    }

    @Test
    fun aNewValueAddsAListingAndADroppedOneRemovesIts() {
        val before = published(ListingPlanner.plan(withRows(size), seller))
        val options = listOf(VariantOption("Size", listOf("M", "L")))
        val changed = VariantMatrix.change(before.form.options, options, before.form.variants)!!
        val rows = changed.rows
        assertEquals(before.form.variants[1].dTag, rows[0].dTag)
        val plan = ListingPlanner.plan(before.form.copy(options = options, variants = rows), seller, before)
        assertEquals(listOf("L"), plan.variations.map { it.label })
        assertEquals(listOf("S"), plan.removed.map { it.specs().last().value })

        // Typed again, it is the same listing.
        val again = VariantMatrix.change(options, listOf(size), rows, changed.dropped)!!.rows
        assertEquals(before.form.variants.map { it.dTag }, again.map { it.dTag })
    }

    @Test
    fun anAddedOptionMovesThePublishedRowsInsteadOfReplacingThem() {
        val before = published(ListingPlanner.plan(withRows(size), seller))
        val rows = VariantMatrix.change(listOf(size), listOf(size, color), before.form.variants)!!.rows
        assertEquals(4, rows.size)
        assertEquals(before.form.variants.map { it.dTag }, listOf(rows[0].dTag, rows[2].dTag))
        assertEquals(4, rows.map { it.dTag }.toSet().size)
    }

    @Test
    fun turningOptionsOffLeavesASimpleProduct() {
        val before = published(ListingPlanner.plan(withRows(size), seller))
        val plan = ListingPlanner.plan(before.form.copy(options = emptyList(), variants = emptyList()), seller, before)
        assertEquals(ProductType.SIMPLE, signed(plan.listing!!).productType()?.type)
        assertEquals(2, plan.removed.size)
    }

    @Test
    fun aProductChangeReachesItsVariationsButNotWhatTheySayThemselves() {
        val first = published(ListingPlanner.plan(withRows(size), seller))
        val named = first.variations[1].let { event(it.tags.map { tag -> if (tag[0] == "title") arrayOf("title", "The medium one") else tag }.toTypedArray() + arrayOf(arrayOf("x-app", "1")), it.content, it.createdAt) }
        val before = PublishedListing(first.event, listOf(first.variations[0], named))
        val plan = ListingPlanner.plan(before.form.copy(title = "Tee", price = "22", description = "Softer"), seller, before)
        val children = plan.variations.map { signed(it.template) }
        assertEquals(listOf("Tee - S", "The medium one"), children.map { it.title() })
        assertEquals(listOf("22", "22"), children.map { it.price()?.amount })
        assertEquals(listOf("Softer", "Softer"), children.map { it.content })
        assertTrue(children[1].names().contains(listOf("x-app", "1")))
    }

    @Test
    fun anUntouchedStockIsNotWrittenOverANewerOne() {
        val first = published(ListingPlanner.plan(withRows(size).let { form -> form.copy(variants = form.variants.map { it.copy(stock = "5") }) }, seller))
        val sold = first.variations[0].let { event(it.tags.map { tag -> if (tag[0] == "stock") arrayOf("stock", "4") else tag }.toTypedArray(), it.content, it.createdAt + 10) }
        val before = PublishedListing(first.event, first.variations) { if (it.dTag() == sold.dTag()) sold else null }
        val child = signed(ListingPlanner.plan(before.form.copy(title = "Tee"), seller, before).variations[0].template)
        assertEquals(4, child.stock())
        assertTrue(child.createdAt > sold.createdAt)
    }

    @Test
    fun draftsBringEveryFieldBack() {
        val form = withRows(size, color).copy(price = "", currency = "EUR", options = listOf(size, color, VariantOption("Fit", emptyList())))
        val template = ClassifiedTemplates.listing(form.toListing())
        val back = ListingForm.of(event(template.tags + VariantMatrix.draftTags(form), template.content))
        assertEquals(form.options, back.options)
        assertEquals(form.variants, back.variants)
        assertEquals("EUR", back.currency)
        assertEquals(form.dTag, back.dTag)
    }

    @Test
    fun problemsNameTheFieldToFix() {
        assertTrue(shirt.isPublishable())
        assertTrue(shirt.copy(description = "", pictures = emptyList(), category = null).isPublishable())
        assertEquals(setOf(ListingProblem.NO_TITLE, ListingProblem.PRICE_NEGATIVE), shirt.copy(title = " ", price = "-3").problems())
        assertEquals(setOf(ListingProblem.PRICE_NOT_A_NUMBER), shirt.copy(price = "cheap").problems())
        assertEquals(setOf(ListingProblem.BAD_STOCK), shirt.copy(stock = "-1").problems())
        assertEquals(setOf(ListingProblem.BAD_DIMENSIONS), shirt.copy(length = "3").problems())
        assertEquals(setOf(ListingProblem.INCOMPLETE_SPEC), shirt.copy(specs = listOf(SpecRow("Size", ""))).problems())
        assertEquals(setOf(ListingProblem.NO_VARIANTS), shirt.copy(options = listOf(VariantOption("Size"))).problems())
        val rows = withRows(size)
        assertEquals(setOf(ListingProblem.BAD_VARIANT_PRICE), rows.copy(variants = rows.variants.map { it.copy(price = "x") }).problems())
        assertTrue(rows.copy(price = "", variants = rows.variants.map { it.copy(price = "3") }).isPublishable())
        assertEquals(setOf(ListingProblem.PRICE_MISSING), rows.copy(price = "").problems())
    }

    @Test
    fun joiningACollectionUpdatesItToo() {
        val before = published(ListingPlanner.plan(shirt, seller))
        val summer = collection(arrayOf("d", "summer"), arrayOf("title", "Summer"), arrayOf("x", "1"))
        val old = collection(arrayOf("d", "old"), arrayOf("title", "Old"), arrayOf("a", before.event.address().toValue()))
        val filed = PublishedListing(signed(ListingPlanner.plan(before.form.copy(collections = listOf(old.address())), seller, before).listing!!))
        val plan = ListingPlanner.plan(filed.form.copy(collections = listOf(summer.address())), seller, filed, myCollections = listOf(summer, old))
        assertEquals(listOf("summer", "old"), plan.collections.map { it.tags.first { tag -> tag[0] == "d" }[1] })
        assertTrue(plan.collections[0].tags.any { it[0] == "a" && it[1] == before.event.address().toValue() })
        assertFalse(plan.collections[1].tags.any { it[0] == "a" })
        assertNull(CollectionTemplates.withProduct(old, before.event.address()))
    }

    @Test
    fun whatIsPublishedFollowsTheSpecAndCanBeBought() {
        val simple = signed(ListingPlanner.plan(shirt, seller).listing!!)
        assertEquals(emptyList(), simple.problems())
        assertTrue(simple.isPurchasable())
        val plan = ListingPlanner.plan(withRows(size, color), seller)
        assertEquals(emptyList(), signed(plan.listing!!).problems())
        plan.variations.map { signed(it.template) }.forEach {
            assertEquals(emptyList(), it.problems())
            assertTrue(it.isPurchasable())
        }
    }

    @Test
    fun aPriceNobodyCanReadStaysOnScreenUntilItIsFixed() {
        fun listing(vararg prices: Array<String>) = PublishedListing(event(arrayOf(arrayOf("d", "x"), arrayOf("title", "Mug"), *prices)))

        val comma = listing(arrayOf("price", "1000,00", "EUR"))
        assertEquals("1000,00", comma.form.price)
        assertEquals(setOf(ListingProblem.PRICE_NOT_A_NUMBER), comma.form.copy(title = "Big mug").problems())
        val fixed = comma.form.copy(price = "1000.00")
        assertTrue(fixed.isPublishable())
        assertEquals(PriceTag("1000.00", "EUR", null), signed(ListingPlanner.plan(fixed, seller, comma).listing!!).price())

        val free = listing(arrayOf("price", "Free"))
        assertEquals("Free", free.form.price)
        assertEquals(setOf(ListingProblem.PRICE_NOT_A_NUMBER, ListingProblem.BAD_CURRENCY), free.form.problems())

        val two = listing(arrayOf("price", "10", "USD"), arrayOf("price", "9", "EUR"))
        assertEquals("10 USD / 9 EUR", two.form.price)
        assertFalse(two.form.isPublishable())
        val chosen = signed(ListingPlanner.plan(two.form.copy(price = "9", currency = "EUR"), seller, two).listing!!)
        assertEquals(listOf(listOf("price", "9", "EUR")), chosen.tags.filter { it[0] == "price" }.map { it.toList() })

        // A lower-case code is understood, and the next save writes it as the spec asks.
        val lower = listing(arrayOf("price", "10", "usd"))
        assertEquals("USD", lower.form.currency)
        assertTrue(lower.form.isPublishable())
        assertEquals("USD", signed(ListingPlanner.plan(lower.form.copy(title = "Big mug"), seller, lower).listing!!).price()?.currency)
        assertFalse(lower.form.copy(currency = "DOLLARS").isPublishable())

        // The same price twice is one price, and the next save says it once.
        val twice = listing(arrayOf("price", "10", "USD"), arrayOf("price", "10", "USD"))
        assertTrue(twice.form.isPublishable())
        assertEquals(1, signed(ListingPlanner.plan(twice.form.copy(title = "Big mug"), seller, twice).listing!!).tags.count { it[0] == "price" })
    }

    /** Keeps the newest event of each address, as a relay does. */
    private inner class FakeRelay(
        vararg start: Event,
    ) : ShopPublisher {
        val held = start.associateByTo(HashMap()) { it.kind to it.tags.first { tag -> tag[0] == "d" }[1] }
        var refuse: (Int, String) -> Boolean = { _, _ -> false }
        var refuseDeletes = false

        @Suppress("UNCHECKED_CAST")
        override suspend fun <T : Event> send(template: EventTemplate<T>): T {
            val dTag = template.tags.first { it[0] == "d" }[1]
            check(!refuse(template.kind, dTag)) { "refused" }
            val sent =
                if (template.kind == InactiveClassifiedsEvent.KIND) {
                    InactiveClassifiedsEvent((++ids).toString().padStart(64, '0'), seller, template.createdAt, template.tags, template.content, "0".repeat(128))
                } else {
                    event(template.tags, template.content, template.createdAt)
                }
            held[template.kind to dTag]?.let { assertTrue(sent.createdAt > it.createdAt) }
            held[template.kind to dTag] = sent
            return sent as T
        }

        override suspend fun delete(events: List<Event>) {
            check(!refuseDeletes) { "refused" }
            events.forEach { gone -> held.values.removeAll { it.id == gone.id } }
        }

        fun listings() = held.values.filterIsInstance<ClassifiedsEvent>()

        fun copies() = held.values.filterIsInstance<InactiveClassifiedsEvent>()
    }

    private fun shop(): Pair<ClassifiedsEvent, FakeRelay> {
        val out = published(ListingPlanner.plan(withRows(size).copy(visibility = VisibilityTag.VISIBILITY.PRE_ORDER), seller))
        // One of them sold out by hand before.
        val soldOne = signed(ClassifiedTemplates.edit(out.variations[1], ClassifiedTemplates.Changes(status = StatusTag.STATUS.SOLD)))
        return out.event to FakeRelay(out.event, out.variations[0], soldOne)
    }

    @Test
    fun deactivatingTakesTheListingItselfOffSaleAndActivatingRestoresIt() =
        runTest {
            val (product, relay) = shop()
            val before = relay.listings().associate { it.dTag() to (it.status() to it.visibility()) }
            val seller = SellerActions(relay)

            assertTrue(seller.deactivate(relay.listings(), relay.copies()).isComplete)
            assertEquals(3, relay.listings().size)
            assertTrue(relay.listings().all { it.isOffSale() && !it.isPurchasable() })
            assertEquals(3, relay.copies().size)
            val shown = ShopCatalog.products(relay.listings(), relay.copies()).single()
            assertTrue(shown.isInactive)
            assertEquals(product.dTag(), shown.listing.dTag())

            // A second press neither signs again nor overwrites what the copies kept.
            val copies = relay.copies().map { it.id }.toSet()
            assertTrue(seller.deactivate(relay.listings(), relay.copies()).isComplete)
            assertEquals(copies, relay.copies().map { it.id }.toSet())

            assertTrue(seller.activate(relay.listings(), relay.copies()).isComplete)
            assertEquals(emptyList(), relay.copies())
            assertEquals(before.mapValues { (_, says) -> (says.first ?: "active") to says.second }, relay.listings().associate { it.dTag() to (it.status() to it.visibility()) })
            assertFalse(ShopCatalog.products(relay.listings(), relay.copies()).single().isInactive)
        }

    @Test
    fun aHalfDoneDeactivationSaysWhatIsStillOnSaleAndCanBeFinished() =
        runTest {
            val (product, relay) = shop()
            val seller = SellerActions(relay)
            relay.refuse = { kind, dTag -> kind == ClassifiedsEvent.KIND && dTag == product.dTag() }
            val half = seller.deactivate(relay.listings(), relay.copies())
            assertEquals(listOf("Shirt"), half.failed)
            assertFalse(relay.listings().single { it.dTag() == product.dTag() }.isOffSale())
            assertFalse(ShopCatalog.products(relay.listings(), relay.copies()).single().isInactive)

            relay.refuse = { _, _ -> false }
            assertTrue(seller.deactivate(relay.listings(), relay.copies()).isComplete)
            assertTrue(relay.listings().all { it.isOffSale() })

            relay.refuse = { kind, dTag -> kind == ClassifiedsEvent.KIND && dTag == product.dTag() }
            assertEquals(listOf("Shirt"), seller.activate(relay.listings(), relay.copies()).failed)
            // Its copy is still there to finish from.
            assertEquals(listOf(product.dTag()), relay.copies().map { it.dTag() })
            relay.refuse = { _, _ -> false }
            relay.refuseDeletes = true
            assertEquals(1, seller.activate(relay.listings(), relay.copies()).copiesLeft)
            assertEquals(VisibilityTag.VISIBILITY.PRE_ORDER, relay.listings().single { it.dTag() == product.dTag() }.visibility())
        }

    @Test
    fun anInactiveListingOfAnotherAppGoesOnSale() =
        runTest {
            val template = ClassifiedTemplates.listing(shirt.toListing())
            val copy = InactiveClassifiedsEvent("e".repeat(64), seller, 100, template.tags, template.content, "0".repeat(128))
            val relay = FakeRelay(copy)
            val shown = ShopCatalog.products(emptyList(), listOf(copy)).single()
            assertTrue(shown.isInactive)
            assertFalse(shown.isPublished)
            assertTrue(SellerActions(relay).activate(emptyList(), listOf(copy), fromCopies = true).isComplete)
            assertTrue(relay.listings().single().isPurchasable())
            assertEquals(emptyList(), relay.copies())
        }

    private inner class FakePublisher(
        val refuse: (Array<Array<String>>) -> Boolean,
    ) : ShopPublisher {
        val deleted = ArrayList<Event>()

        @Suppress("UNCHECKED_CAST")
        override suspend fun <T : Event> send(template: EventTemplate<T>): T {
            if (refuse(template.tags)) throw IllegalStateException("refused")
            return event(template.tags, template.content, template.createdAt) as T
        }

        override suspend fun delete(events: List<Event>) {
            deleted.addAll(events)
        }
    }

    /** Presses Publish. Null once everything is out. */
    private suspend fun press(
        relay: ShopRelay,
        form: ListingForm,
        before: PublishedListing?,
        now: Long,
    ): PublishedListing? {
        val plan = ListingPlanner.plan(form, seller, before, myCollections = relay.held.values.filterIsInstance<ProductCollectionEvent>(), now = now)
        val result = SellerActions(relay).publish(plan, before?.event)
        if (result.isComplete) return null
        return (before ?: PublishedListing(assertNotNull(result.listing))).after(plan, form, result)
    }

    /** Keeps the last of each address. */
    private inner class ShopRelay(
        start: List<Event> = emptyList(),
    ) : ShopPublisher {
        val held = start.associateByTo(LinkedHashMap()) { it.kind to it.tags.first { tag -> tag[0] == "d" }[1] }
        var refused = emptySet<String>()

        @Suppress("UNCHECKED_CAST")
        override suspend fun <T : Event> send(template: EventTemplate<T>): T {
            val dTag = template.tags.first { it[0] == "d" }[1]
            check(dTag !in refused) { "refused" }
            val event = if (template.kind == ProductCollectionEvent.KIND) ProductCollectionEvent((++ids).toString().padStart(64, '0'), seller, template.createdAt, template.tags, template.content, "0".repeat(128)) else event(template.tags, template.content, template.createdAt)
            held[template.kind to dTag] = event
            return event as T
        }

        override suspend fun delete(events: List<Event>) {
            held.values.removeAll(events.toSet())
        }

        fun listing(form: ListingForm): PublishedListing {
            val listings = held.values.filterIsInstance<ClassifiedsEvent>()
            return PublishedListing(listings.first { it.dTag() == form.dTag }, listings.filter { it.dTag() != form.dTag })
        }

        fun says() = held.mapValues { (_, event) -> event.names().filter { it[0] != "published_at" }.toSet() to event.content }
    }

    @Test
    fun aPressAfterAFailedOneBringsEveryVariationToTheNewForm() =
        runTest {
            val first = withRows(VariantOption("Size", listOf("S", "M", "L"))).copy(collections = listOf(Address(30405, seller, "old")))

            fun shop() = ShopRelay(listOf(collection(arrayOf("d", "old")), collection(arrayOf("d", "new"))))

            fun renamed(form: ListingForm) = form.copy(options = form.options.map { it.copy(name = "Fit") }, variants = form.variants.map { row -> row.copy(choices = row.choices.map { SpecTag("Fit", it.value) }) })

            // Changed again after the failure, some of it back to what it was.
            val steps =
                listOf<(ListingForm) -> ListingForm>(
                    { renamed(it).copy(title = "Linen shirt", weight = "150", description = "Linen", collections = listOf(Address(30405, seller, "new"))) },
                    { renamed(it).copy(title = "Hemp shirt", price = "30", description = "Hemp") },
                )
            first.variants.map { it.dTag }.plus(first.dTag).forEach { refused ->
                val clean = shop().also { assertNull(press(it, first, null, 1_000)) }
                val opened = clean.listing(first)
                assertNull(press(clean, steps[1](opened.form), opened, 3_000))

                val relay = shop().also { assertNull(press(it, first, null, 1_000)) }
                val before = relay.listing(first)
                relay.refused = setOf(refused)
                val left = assertNotNull(press(relay, steps[0](before.form), before, 2_000))
                relay.refused = emptySet()
                assertNull(press(relay, steps[1](before.form), left, 3_000))
                assertEquals(clean.says(), relay.says())
            }
        }

    @Test
    fun theProductIsEditedOnlyOnceItsVariationsAre() =
        runTest {
            val form = withRows(size)
            val relay = ShopRelay().also { press(it, form, null, 1_000) }
            val before = relay.listing(form)
            relay.refused = setOf(form.variants.last().dTag)
            press(relay, before.form.copy(title = "Linen shirt"), before, 2_000)
            // Read again from the relays, as another device would: the edit can still be told.
            val again = relay.listing(form)
            assertEquals("Shirt", again.event.title())
            assertEquals(listOf("M"), ListingPlanner.plan(again.form.copy(title = "Linen shirt"), seller, again, now = 3_000).variations.map { it.label })

            relay.refused = setOf(form.dTag)
            val simple = PublishedListing(again.event)
            assertNull(SellerActions(relay).publish(ListingPlanner.plan(simple.form.copy(price = "9"), seller, simple), simple.event).listing, "nothing went out")
        }

    @Test
    fun aFactHalfChangedIsNotAnOption() =
        runTest {
            val form = withRows(VariantOption("Size", listOf("S", "M", "L")))
            val relay = ShopRelay().also { press(it, form, null, 1_000) }
            val before = relay.listing(form)
            relay.refused = setOf(form.variants[1].dTag)
            press(relay, before.form.copy(specs = listOf(SpecRow("Material", "Linen"))), before, 2_000)
            relay.refused = emptySet()

            // Opened again without the draft.
            val again = relay.listing(form)
            assertEquals(form.options, again.form.options)
            assertEquals(listOf("S", "M", "L"), again.form.variants.map { it.label() })
            assertEquals(listOf(VariantOption("Material", listOf("Cotton", "Linen"))), again.form.unevenSpecs())
            assertTrue(ListingPlanner.plan(again.form, seller, again).isEmpty())

            val finished = again.form.copy(specs = listOf(SpecRow("Material", "Linen")))
            assertEquals(emptyList(), finished.unevenSpecs())
            assertNull(press(relay, finished, again, 3_000))
            val now = relay.listing(form)
            assertEquals(form.options, now.form.options)
            assertEquals(emptyList(), now.form.unevenSpecs())
            assertTrue((now.variations + now.event).all { listing -> listing.specs().filter { it.key == "Material" }.map { it.value } == listOf("Linen") })
        }

    @Test
    fun anOptionTheProductNamesTooStaysAnOption() {
        val product = event(arrayOf(arrayOf("d", "x"), arrayOf("title", "Shirt"), arrayOf("spec", "Size", "S")))

        fun child(size: String) = event(arrayOf(arrayOf("d", size), arrayOf("title", size), arrayOf("spec", "Size", size), arrayOf("a", "30402:$seller:x")))
        val form = ListingForm.of(product, listOf(child("S"), child("M")))
        assertEquals(listOf("Size"), form.options.map { it.name })
        assertEquals(emptyList(), form.unevenSpecs())
    }

    @Test
    fun aVariationSentLaterTakesItsPlace() =
        runTest {
            val form = withRows(VariantOption("Size", listOf("S", "M", "L")))
            form.variants.forEach { row ->
                val relay = ShopRelay()
                relay.refused = setOf(row.dTag)
                val left = press(relay, form, null, 1_000)
                relay.refused = emptySet()
                assertNull(press(relay, form, left, 2_000))
                assertEquals(form.options, relay.listing(form).form.options)
            }
            // No room between two that are out: it comes last, and they stay as they were.
            val relay = ShopRelay().also { press(it, form, null, 1_000) }
            val before = relay.listing(form)
            val rows = before.form.variants
            val extra = VariantRow(listOf(SpecTag("Size", "XS")))
            assertNull(press(relay, before.form.copy(variants = rows.take(1) + extra + rows.drop(1)), before, 2_000))
            assertEquals(
                listOf("S", "M", "L", "XS"),
                relay
                    .listing(form)
                    .form.variants
                    .map { it.label() },
            )
        }

    @Test
    fun aRefusedVariationIsNamedAndTheRestGoesOut() =
        runTest {
            val plan = ListingPlanner.plan(withRows(size), seller)
            val result = SellerActions(FakePublisher { tags -> tags.any { it[0] == "spec" && it[2] == "S" } }).publish(plan)
            assertNotNull(result.listing)
            assertFalse(result.isComplete)
            assertEquals(listOf("S"), result.failed)
            assertEquals(listOf("M"), result.published)
        }

    @Test
    fun withoutTheProductNothingElseIsSent() =
        runTest {
            val publisher = FakePublisher { tags -> tags.any { it[0] == "type" && it[1] == "variable" } }
            val result = SellerActions(publisher).publish(ListingPlanner.plan(withRows(size), seller))
            assertNull(result.listing)
            assertEquals(listOf("S", "M"), result.failed)
            assertTrue(result.events.isEmpty())
        }

    @Test
    fun soldAndDeletedCoverTheVariations() =
        runTest {
            val shop = published(ListingPlanner.plan(withRows(size), seller))
            val publisher = FakePublisher { false }
            val sold = SellerActions(publisher).setStatus(shop.event, shop.variations, StatusTag.STATUS.SOLD)
            assertEquals(List(3) { "sold" }, sold.events.map { (it as ClassifiedsEvent).status() })
            SellerActions(publisher).delete(shop.event, shop.variations, emptyList())
            assertEquals(3, publisher.deleted.size)
        }

    @Test
    fun aDuplicateIsANewProduct() {
        val form = published(ListingPlanner.plan(withRows(size), seller)).form
        val copy = SellerActions.duplicate(form)
        assertFalse(copy.dTag == form.dTag)
        assertTrue(copy.variants.none { row -> form.variants.any { it.dTag == row.dTag } })
        assertEquals(form.title, copy.title)
    }

    @Test
    fun aDuplicateOfAProductOffSaleIsOnSale() =
        runTest {
            val (product, relay) = shop()

            fun read(visibility: VisibilityTag.VISIBILITY?) = SellerActions.duplicate(PublishedListing(relay.listings().single { it.dTag() == product.dTag() })).let { assertEquals(visibility, it.visibility) }
            read(VisibilityTag.VISIBILITY.PRE_ORDER)
            SellerActions(relay).deactivate(relay.listings(), relay.copies())
            read(VisibilityTag.VISIBILITY.ON_SALE)
            // Hidden by hand is the seller's choice.
            val hidden = signed(ListingPlanner.plan(shirt.copy(visibility = VisibilityTag.VISIBILITY.HIDDEN), seller).listing!!)
            assertEquals(VisibilityTag.VISIBILITY.HIDDEN, SellerActions.duplicate(PublishedListing(hidden)).visibility)
        }

    @Test
    fun aVariationAddedWhileOffSaleGoesOnSaleWithTheRest() =
        runTest {
            val (product, relay) = shop()
            val actions = SellerActions(relay)
            actions.deactivate(relay.listings(), relay.copies())

            val parent = relay.listings().single { it.dTag() == product.dTag() }
            val before = PublishedListing(parent, relay.listings().filter { it.dTag() != product.dTag() })
            val more = before.form.withOptions(size.copy(values = listOf("S", "M", "XL")))
            assertTrue(actions.publish(ListingPlanner.plan(more, seller, before), parent).isComplete)
            assertEquals(4, relay.listings().size)
            assertTrue(relay.listings().all { it.isOffSale() })

            assertTrue(actions.activate(relay.listings(), relay.copies()).isComplete)
            val added = relay.listings().single { listing -> listing.specs().any { it.value == "XL" } }
            assertFalse(added.isHidden())
            assertEquals("active", added.status())
        }

    @Test
    fun aProductWithoutItsOptionsStopsBeingVariable() {
        // Another app's, which names no format.
        val product = event(arrayOf(arrayOf("d", "x"), arrayOf("title", "Shirt"), arrayOf("price", "20", "USD"), arrayOf("type", "variable")))

        fun child(size: String) = event(arrayOf(arrayOf("d", size), arrayOf("title", size), arrayOf("price", "20", "USD"), arrayOf("type", "variation"), arrayOf("spec", "Size", size), arrayOf("a", "30402:$seller:x")))
        val before = PublishedListing(product, listOf(child("S"), child("M")))
        val plan = ListingPlanner.plan(before.form.copy(options = emptyList(), variants = emptyList()), seller, before)
        assertEquals(2, plan.removed.size)
        val now = signed(assertNotNull(plan.listing))
        assertEquals(ProductType.SIMPLE, now.productType()?.type)
        assertTrue(now.isPurchasable())
    }

    @Test
    fun aDeletionNamesTheCollectionsThatStillListTheProduct() =
        runTest {
            val product = signed(ListingPlanner.plan(shirt, seller).listing!!)
            val lists = listOf("one", "two").map { ProductCollectionEvent(it.padEnd(64, '0'), seller, 100, arrayOf(arrayOf("d", it), arrayOf("a", product.address().toValue())), "", "0".repeat(128)) }
            val relay = ShopRelay(lists + product).also { it.refused = setOf("two") }
            assertEquals(listOf("two"), SellerActions(relay).delete(product, emptyList(), lists).map { it.dTag() })
        }

    @Test
    fun theShopGroupsVariationsUnderTheirProduct() {
        val shop = published(ListingPlanner.plan(withRows(size).let { form -> form.copy(variants = form.variants.map { it.copy(stock = "2") }) }, seller))
        val single = signed(ListingPlanner.plan(ListingForm(title = "Mug", price = "1"), seller).listing!!)
        val products = ShopCatalog.products(shop.variations + single + shop.event)
        assertEquals(setOf("Shirt", "Mug"), products.map { it.listing.title() }.toSet())
        assertEquals(4, products.first { it.listing.title() == "Shirt" }.stock())
        assertNull(products.first { it.listing.title() == "Mug" }.stock())
        assertEquals(2, ShopCatalog.products(shop.variations).size)
    }

    @Test
    fun aPictureListedTwiceIsOnePicture() {
        val one = arrayOf("image", "https://x/1.png")
        val form = ListingForm.of(event(arrayOf(arrayOf("d", "x"), arrayOf("title", "Mug"), arrayOf("price", "5", "EUR"), one, arrayOf("image", "https://x/2.png"), one)))
        assertEquals(listOf("https://x/1.png", "https://x/2.png"), form.pictures.map { it.url })
    }

    @Test
    fun anOldCopyIsNotPublishedOverAListingThatWasNotFound() =
        runTest {
            val template = ClassifiedTemplates.listing(shirt.toListing())
            val copy = InactiveClassifiedsEvent("e".repeat(64), seller, 100, template.tags, template.content, "0".repeat(128))
            val relay = FakeRelay(copy)
            val result = SellerActions(relay).activate(emptyList(), listOf(copy))
            assertFalse(result.isComplete)
            assertEquals(listOf("Shirt"), result.notFound)
            assertEquals(emptyList(), relay.listings())
            assertEquals(listOf(copy), relay.copies())
        }

    /** Every size in every color, but the medium blue one. */
    private fun sparse() = withRows(size, color).let { it.copy(variants = it.variants.dropLast(1)) }

    private fun ListingForm.labels() = variants.map { it.label() }

    private fun ListingForm.withOptions(vararg options: VariantOption) = copy(options = options.toList(), variants = VariantMatrix.change(this.options, options.toList(), variants)!!.rows)

    @Test
    fun aRenameKeepsEveryRowAndAddsNone() {
        val before = published(ListingPlanner.plan(sparse(), seller))
        val form = before.form.copy(variants = before.form.variants.map { it.copy(stock = "2", price = "9") })
        listOf(
            form.withOptions(size.copy(name = "Sizes"), color),
            form.withOptions(size.copy(name = ""), color).withOptions(size.copy(name = "Sizes"), color),
            form.withOptions(size, color.copy(values = listOf("Crimson", "Blue"))),
        ).forEach { renamed ->
            assertEquals(form.variants.map { listOf(it.dTag, it.stock, it.price) }, renamed.variants.map { listOf(it.dTag, it.stock, it.price) })
        }
        val renamed = before.form.withOptions(size.copy(name = "Sizes"), color)
        val plan = ListingPlanner.plan(renamed, seller, before)
        assertEquals(emptyList(), plan.removed)
        assertEquals(before.variations.map { it.dTag() }.toSet(), plan.variations.map { it.dTag }.toSet())
        assertTrue(plan.variations.all { child -> signed(child.template).specs().let { specs -> specs.any { it.key == "Sizes" } && specs.none { it.key == "Size" } } })
    }

    @Test
    fun aNewValueMakesOnlyItsOwnCombinations() {
        val form = sparse()
        assertEquals(listOf("S / Red", "S / Blue", "M / Red", "L / Red", "L / Blue"), form.withOptions(size.copy(values = listOf("S", "M", "L")), color).labels())
        assertEquals(listOf("S / Red", "S / Blue", "M / Red"), form.withOptions(size, color, VariantOption("Fit")).labels())
        assertEquals(listOf("S / Red / Slim", "S / Blue / Slim", "M / Red / Slim"), form.withOptions(size, color, VariantOption("Fit", listOf("Slim"))).labels())
        // The order of the options is no change of name.
        assertEquals(
            form.variants.map { it.dTag }.toSet(),
            form
                .withOptions(color, size)
                .variants
                .map { it.dTag }
                .toSet(),
        )
        // Another option altogether is not a rename.
        assertTrue(withRows(size).let { it.withOptions(color).variants.none { row -> it.variants.any { old -> old.dTag == row.dTag && old.label() == "M" } } })
    }

    @Test
    fun optionsNeedNamesOfTheirOwn() {
        assertTrue(ListingProblem.BAD_OPTION_NAME in withRows(size.copy(name = "")).problems())
        assertTrue(ListingProblem.BAD_OPTION_NAME in withRows(size, color.copy(name = "size ")).problems())
        assertTrue(withRows(size, color).isPublishable())
        assertNull(VariantMatrix.change(emptyList(), List(6) { index -> VariantOption("$index", List(9) { "$it" }) }, emptyList()))
    }

    @Test
    fun aDraftOfAnEditKnowsWhatItWasStartedFrom() {
        val before = published(ListingPlanner.plan(withRows(size), seller))
        val template = ClassifiedTemplates.listing(before.form.toListing())
        val base = assertNotNull(EditBase.of(event(template.tags + VariantMatrix.draftTags(before.form, EditBase.of(before)), template.content)))
        assertFalse(base.isOutdated(before))
        assertNull(EditBase.of(event(template.tags + VariantMatrix.draftTags(before.form), template.content)))

        // Meanwhile another device added a size: the draft neither hides that nor deletes it.
        val more = ListingPlanner.plan(before.form.withOptions(size.copy(values = listOf("S", "M", "L"))), seller, before)
        val now = PublishedListing(before.event, before.variations + signed(more.variations.single().template))
        assertTrue(base.isOutdated(now))
        val merged = base.withAdded(before.form.copy(title = "Tee"), now)
        assertEquals(listOf("S", "M", "L"), merged.labels())
        assertEquals(listOf("S", "M", "L"), merged.options.single().values)
        assertEquals(emptyList(), ListingPlanner.plan(merged, seller, now).removed)
    }

    private fun FakeRelay.products(answers: Boolean = true) = OwnProducts(SellerActions(this)) { if (answers) ShopSnapshot(listings(), copies()) else null }

    @Test
    fun aProductOpenedByLinkIsChangedWithItsVariations() =
        runTest {
            val (product, relay) = shop()
            // What the screen shows is older than what the relay has.
            val newer = signed(ClassifiedTemplates.edit(product, ClassifiedTemplates.Changes(title = "Linen shirt"), product.createdAt + 50))
            relay.held[ClassifiedsEvent.KIND to product.dTag()] = newer

            assertTrue(relay.products().setStatus(product, StatusTag.STATUS.SOLD).isComplete)
            assertEquals(List(3) { "sold" }, relay.listings().map { it.status() })
            assertEquals("Linen shirt", relay.listings().single { it.dTag() == product.dTag() }.title())

            val small = relay.listings().first { it.dTag() != product.dTag() }
            relay.products().setStock(product, mapOf(small.dTag() to 7))
            assertEquals(7, relay.listings().single { it.dTag() == small.dTag() }.stock())

            assertTrue(relay.products().takeOffSale(product).isComplete)
            assertEquals(3, relay.copies().size)
            assertTrue(relay.products().putOnSale(product.address()).isComplete)
            assertEquals(3, relay.products().delete(product).size)
            assertEquals(emptyList(), relay.listings())
        }

    @Test
    fun nothingChangesWhileNoRelayAnswers() =
        runTest {
            val (product, relay) = shop()
            val before =
                relay.held.values
                    .map { it.id }
                    .toSet()
            val offline = relay.products(answers = false)
            listOf<suspend () -> Any>(
                { offline.setStatus(product, StatusTag.STATUS.SOLD) },
                { offline.takeOffSale(product) },
                { offline.putOnSale(product.address()) },
                { offline.setStock(product, mapOf(product.dTag() to 1)) },
            ).forEach { change -> assertEquals(MarketNotice.ShopUnreachable, assertFailsWith<UserNoticeException> { change() }.notice) }
            assertEquals(
                before,
                relay.held.values
                    .map { it.id }
                    .toSet(),
            )
        }

    @Test
    fun aProductCanBeDeletedWhileNoRelayAnswers() =
        runTest {
            val (product, relay) = shop()
            val small = relay.listings().first { it.dTag() != product.dTag() }
            // The cache holds one of its two variations.
            val offline = OwnProducts(SellerActions(relay), cachedVariations = { listOf(small) }) { null }
            assertEquals(listOf(product, small), offline.delete(product))
            assertEquals(1, relay.listings().size)
        }
}
