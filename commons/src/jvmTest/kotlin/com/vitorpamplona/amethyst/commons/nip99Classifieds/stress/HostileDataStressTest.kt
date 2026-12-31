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

import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.amethyst.commons.nip99Classifieds.arrangeCatalog
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.MarketContext
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.MarketFilters
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.MarketSort
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.MarketView
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.PriceRange
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.CartLine
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.CheckoutQuote
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.Destination
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ListingVariants
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ShippingCatalog
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ShippingQuote
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.MyOrders
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderBook
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.OrderMessageSummary
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.PaymentRequestCheck
import com.vitorpamplona.amethyst.commons.nip99Classifieds.reviews.ReviewBoard
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.ListingForm
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.ListingPlanner
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.PublishedListing
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.ShopCatalog
import com.vitorpamplona.amethyst.commons.nip99Classifieds.stress.StressKit.put
import com.vitorpamplona.amethyst.commons.nip99Classifieds.stress.StressKit.report
import com.vitorpamplona.quartz.nip01Core.core.AddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.InactiveClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.collection.ProductCollectionEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderMessageEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.PaymentRequestEvent
import com.vitorpamplona.quartz.nip99Classifieds.review.ProductReviewEvent
import com.vitorpamplona.quartz.nip99Classifieds.review.ReviewSubject
import com.vitorpamplona.quartz.nip99Classifieds.shipping.ShippingOptionEvent
import com.vitorpamplona.quartz.utils.EventFactory
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Events written by a random hand: every reader of the marketplace's events, and everything made of
 * them, has to answer something. The readers are called by reflection, so a new one is covered too.
 */
class HostileDataStressTest {
    private val people = listOf("a1", "b2", "c3").map { it.repeat(32) }
    private val kinds = listOf(ClassifiedsEvent.KIND, ClassifiedsEvent.KIND, InactiveClassifiedsEvent.KIND, ProductCollectionEvent.KIND, ShippingOptionEvent.KIND, ProductReviewEvent.KIND, 16, 16, 17)
    private val ds = listOf("", "x", "y", "z", "p", "a:30402:${"a1".repeat(32)}:x", "\u202Eevil", "x:y:z")
    private val names =
        listOf(
            "d",
            "title",
            "summary",
            "price",
            "price",
            "location",
            "g",
            "status",
            "published_at",
            "t",
            "image",
            "imeta",
            "type",
            "type",
            "visibility",
            "stock",
            "spec",
            "weight",
            "dim",
            "a",
            "a",
            "shipping_option",
            "shipping_option",
            "condition",
            "supersedes",
            "client",
            "expiration",
            "content-warning",
            "zap",
            "e",
            "p",
            "q",
            "r",
            "emoji",
            "country",
            "region",
            "service",
            "carrier",
            "duration",
            "weight-min",
            "weight-max",
            "dim-min",
            "dim-max",
            "price-weight",
            "price-volume",
            "price-distance",
            "conduit_shipping_table",
            "rating",
            "order",
            "order",
            "amount",
            "item",
            "shipping",
            "address",
            "email",
            "phone",
            "payment",
            "payment",
            "tracking",
            "eta",
            "subject",
            "",
        )

    private fun Random.value(): String =
        when (nextInt(34)) {
            0 -> ""
            1 -> " "
            2 -> "NaN"
            3 -> "-1"
            4 -> "Infinity"
            5 -> "1e999999999"
            6 -> "0.000000000000000000000000000000001"
            7 -> "99999999999999999999999999999999999999"
            8 -> "${Long.MAX_VALUE}"
            9 -> "${Long.MIN_VALUE}"
            10 -> "1,000.50"
            11 -> "\u202Egnp.exe\u0000\u0007"
            12 -> "\u0661\u0662\u0663"
            13 -> "\uD83D"
            14 -> "x".repeat(nextInt(1, 20_000))
            15 -> "30402:${people.random(this)}:${ds.random(this)}"
            16 -> "30405:${people.random(this).uppercase()}:${ds.random(this)}"
            17 -> "30406:${people.random(this)}:${ds.random(this)}"
            18 -> people.random(this)
            19 -> listOf("USD", "sats", "BTC", "msat", "\u20AC", "usd ").random(this)
            20 -> listOf("simple", "variable", "variation", "physical", "digital").random(this)
            21 -> listOf("pending", "confirmed", "processing", "completed", "cancelled", "shipped", "delivered", "exception", "sold", "active", "hidden", "on-sale").random(this)
            22 -> listOf("1", "2", "3", "4").random(this)
            23 -> listOf("kg", "g", "lb", "cm", "m", "in", "furlong").random(this)
            24 -> listOf("1x2x3", "0x0x0", "-1x-1x-1", "1x2", "NaNxNaNxNaN", "1e308x1e308x1e308", "xxx").random(this)
            25 -> listOf("US", "us", "US-FL", "Germany", "\uD83C\uDDFA\uD83C\uDDF8").random(this)
            26 -> listOf("lightning", "bitcoin", "ecash", "lnbc1", "lnbc10n1pjunk", "shop@example.com", "creqA", "cashuB", "bc1q").random(this)
            27 -> "{\"version\":1,\"currency\":\"USD\",\"zones\":[{\"countries\":[\"US\"],\"bands\":[{\"max\":-5,\"price\":${nextLong()}}]}]}"
            28 -> "[".repeat(5_000)
            29 -> "https://example.com/" + "a".repeat(nextInt(40))
            30 -> "javascript:alert(1)"
            31 -> "order-${nextInt(3)}"
            32 -> "1-${nextInt(9)}"
            else -> nextInt(-5, 100).toString()
        }

    /** Tags the event's own readers look for come more often than not, each one well or badly filled. */
    private fun Random.event(n: Int): Event {
        val kind = kinds.random(this)
        val tags = ArrayList<Array<String>>()
        if (nextInt(10) != 0) tags.add(arrayOf("d", ds.random(this)))
        if (nextInt(4) != 0) tags.add(arrayOf("title", value()))
        if (nextInt(4) != 0) tags.add(arrayOf("price", value(), listOf("USD", "sats", "BTC", value()).random(this)))
        if (kind < 100) {
            tags.add(arrayOf("p", people.random(this)))
            tags.add(arrayOf("order", "order-${nextInt(3)}"))
            tags.add(arrayOf("type", nextInt(6).toString()))
            tags.add(arrayOf("amount", listOf("21000", value()).random(this)))
            tags.add(arrayOf("status", value()))
            tags.add(arrayOf("payment", "lightning", value(), value()))
        }
        repeat(nextInt(14)) {
            tags.add(if (nextInt(25) == 0) emptyArray() else Array(nextInt(1, 7)) { at -> if (at == 0) names.random(this) else value() })
        }
        if (nextInt(6) == 0) tags.addAll(tags.toList())
        val content =
            if (nextInt(400) == 0) {
                "\u05D0b ".repeat(350_000)
            } else if (nextBoolean()) {
                value()
            } else {
                "https://example.com #tag nostr:npub1junk ${value()}"
            }
        val sig = if (kind < 100) "" else "22".repeat(64)
        return EventFactory.create(StressKit.id(n), people.random(this), listOf(0L, 1L, 1_786_953_600L + nextInt(50), Long.MAX_VALUE, -5L).random(this), kind, tags.shuffled(this).toTypedArray(), content, sig)
    }

    /** The first of each kind of failure tells enough. */
    private inline fun MutableMap<String, String>.keep(
        what: String,
        how: () -> String,
    ) {
        if (what !in this) put(what, how())
    }

    // Readers, by reflection

    /** toTagArray writes. */
    private val ignored = setOf("wait", "notify", "notifyAll", "getClass", "hashCode", "clone", "finalize", "toTagArray")

    private fun Class<*>.readers(): List<Method> = methods.filter { it.parameterCount == 0 && !Modifier.isStatic(it.modifiers) && it.name !in ignored && it.returnType != Void.TYPE && !it.isSynthetic && !it.name.startsWith("component") }

    private val readersOf = HashMap<Class<*>, List<Method>>()

    private val isOurs = { type: Class<*> -> type.name.startsWith("com.vitorpamplona") && !type.isEnum && "BigDecimal" !in type.name }

    private fun readAll(
        value: Any?,
        depth: Int,
        path: String,
        failures: MutableMap<String, String>,
        seed: String,
    ) {
        when (value) {
            null -> {
                return
            }

            is Collection<*> -> {
                value.take(6).forEach { readAll(it, depth, path, failures, seed) }
            }

            is Array<*> -> {
                return
            }

            else -> {
                if (depth == 0 || !isOurs(value.javaClass)) return
                readersOf.getOrPut(value.javaClass) { value.javaClass.readers() }.forEach { reader ->
                    val got = call(reader, value, emptyArray(), "$path.${reader.name}", failures, seed)
                    readAll(got, depth - 1, "$path.${reader.name}", failures, seed)
                }
            }
        }
    }

    private fun call(
        reader: Method,
        on: Any?,
        with: Array<Any?>,
        path: String,
        failures: MutableMap<String, String>,
        seed: String,
    ): Any? {
        val start = System.nanoTime()
        val got =
            try {
                reader.invoke(on, *with)
            } catch (e: InvocationTargetException) {
                val cause = e.targetException
                failures.keep("$path ${cause.javaClass.simpleName}") { "$seed: $cause at ${cause.stackTrace.firstOrNull { "vitorpamplona" in it.className }}" }
                null
            } catch (_: IllegalAccessException) {
                null
            }
        val took = (System.nanoTime() - start) / 1e6
        if (took > 1_500) failures.keep("$path slow") { "$seed: %.0f ms".format(took) }
        return got
    }

    /** The marketplace's own functions of one event. */
    private val functions: List<Method> =
        listOf("ListingStatusKt", "ListingFactsKt", "ShippingFactsKt", "MarketCategoryKt", "ListingCatalogKt", "browse.MarketFiltersKt", "browse.ListingKindKt", "browse.ShipsToKt", "checkout.ShippingQuoteKt", "checkout.ShippingSummaryKt", "checkout.SellerCheckoutOptionsKt", "sell.ListingFormKt", "sell.SellerActionsKt", "sell.PriceInputKt", "orders.OrderReducerKt")
            .mapNotNull { runCatching { Class.forName("com.vitorpamplona.amethyst.commons.nip99Classifieds.$it") }.getOrNull() }
            .flatMap { it.declaredMethods.toList() }
            .filter { Modifier.isStatic(it.modifiers) && Modifier.isPublic(it.modifiers) && it.parameterCount == 1 && Event::class.java.isAssignableFrom(it.parameterTypes[0]) }

    private inline fun <T> attempt(
        what: String,
        failures: MutableMap<String, String>,
        seed: String,
        action: () -> T,
    ): T? {
        val start = System.nanoTime()
        return try {
            action()
        } catch (e: Throwable) {
            failures.keep("$what ${e.javaClass.simpleName}") { "$seed: $e at ${e.stackTrace.firstOrNull { "nip99Classifieds" in it.className && "stress" !in it.className }}" }
            null
        }.also {
            val took = (System.nanoTime() - start) / 1e6
            if (took > 3_000) failures.keep("$what slow") { "$seed: %.0f ms".format(took) }
        }
    }

    private fun wholeMarket(
        events: List<Event>,
        failures: MutableMap<String, String>,
        seed: String,
    ) {
        val cache = EventCache()
        val notes = events.filterIsInstance<AddressableEvent>().mapNotNull { event -> attempt("cache", failures, seed) { cache.put(event as Event) } }.distinct()
        val live = notes.mapNotNull { it.event }
        val options = live.filterIsInstance<ShippingOptionEvent>().associateBy { it.address() }
        val collections = live.filterIsInstance<ProductCollectionEvent>().associateBy { it.address() }
        val shipping = ShippingCatalog(options, collections)
        val listings = live.filterIsInstance<ClassifiedsEvent>()
        val context = MarketContext(cache::getAddressableNoteIfExists, { null }, { it.startsWith("a") }, shipping)

        listOf(MarketFilters(), MarketFilters(showSold = true, shipsTo = "US", includeUnknownShipping = true)).forEach { filters ->
            MarketSort.entries.forEach { sort ->
                val asked = if (sort == MarketSort.CHEAPEST || sort == MarketSort.PRICIEST) filters.copy(sort = sort, price = PriceRange("SATS")) else filters.copy(sort = sort)
                val view = attempt("MarketView $sort", failures, seed) { MarketView.of(notes, asked, context) } ?: return@forEach
                assertEquals(view.tiles.size, view.tiles.distinctBy { it.note.idHex }.size, seed)
            }
        }
        attempt("arrangeCatalog", failures, seed) { arrangeCatalog(notes, cache::getAddressableNoteIfExists) { false } }
        attempt("ShopCatalog", failures, seed) { ShopCatalog.products(listings, live.filterIsInstance<InactiveClassifiedsEvent>()).forEach { readAll(it, 1, "ShopProduct", failures, seed) } }
        listings.forEach { listing ->
            attempt("ShippingQuote", failures, seed) {
                val cart = listOf(CartLine(listing, 1), CartLine(listings.first(), 1_000_000))
                val quote = ShippingQuote.of(cart, Destination("US", "FL"), shipping)
                val asked = CheckoutQuote.of(listing.pubKey, cart, quote, quote.choices.firstOrNull(), emptyMap())
                readAll(asked, 2, "CheckoutQuote", failures, seed)
            }
            val children = listings.filter { it.parentProduct() == listing.address() }
            attempt("ListingVariants", failures, seed) {
                val variants = ListingVariants(listing, children)
                variants.choices(variants.initialPicks()).forEach { choice -> choice.values.forEach { variants.find(variants.pick(emptyMap(), choice.name, it.value)) } }
            }
            attempt("edit", failures, seed) {
                val before = PublishedListing(listing, children)
                before.form.problems()
                // Saving what was not touched must not touch it: no tag of another app may go.
                val plan = ListingPlanner.plan(before.form, listing.pubKey, before, myCollections = collections.values.toList(), now = 1_786_953_700L)
                assertTrue(plan.removed.isEmpty(), "$seed removes ${plan.removed.size}")
                val renamed = ListingPlanner.plan(before.form.copy(title = "Renamed"), listing.pubKey, before, now = 1_786_953_700L)
                renamed.listing?.let { ListingForm.of(ClassifiedsEvent(StressKit.id(1), listing.pubKey, it.createdAt, it.tags, it.content, "")) }
            }
        }
        val reviews = live.filterIsInstance<ProductReviewEvent>()
        (reviews.mapNotNull { it.subject() } + listings.map { ReviewSubject.Product(it.address()) }).distinct().take(12).forEach { subject ->
            attempt("ReviewBoard", failures, seed) {
                val earlier = (subject as? ReviewSubject.Product)?.let { about -> listings.firstOrNull { it.address() == about.address } }?.let { product -> ReviewBoard.earlierVersions(product) { at -> listings.firstOrNull { it.address() == at } } }
                val board = ReviewBoard.of(reviews, subject, earlier.orEmpty(), { it.startsWith("a") })
                listOfNotNull(board.everyone, board.trusted).forEach { assertTrue(it.stars in 0.0..5.0, "$seed: ${it.stars} stars") }
            }
        }
        val messages = events.filterIsInstance<OrderMessageEvent>()
        people.forEach { me ->
            attempt("OrderBook", failures, seed) {
                val book = OrderBook(me)
                messages.forEach { book.add(it) }
                MyOrders.of(book.orders.value.values, 1_786_953_700L)
                book.orders.value.values.forEach { order ->
                    readAll(order, 1, "MarketOrder", failures, seed)
                    order.actions(1_786_953_700L)
                    order.nextStep(1_786_953_700L)
                }
                messages.filterIsInstance<PaymentRequestEvent>().forEach { PaymentRequestCheck.of(it, book.orderOf(it), 1_786_953_700L) }
                messages.forEach { OrderMessageSummary.of(it) }
            }
        }
    }

    private fun fuzz(
        seeds: IntRange,
        each: Int,
    ) {
        val failures = LinkedHashMap<String, String>()
        var made = 0
        assertTrue(functions.size > 8, "only ${functions.size} functions found")
        seeds.forEach { seed ->
            val random = Random(seed)
            val events =
                List(each) { n ->
                    made++
                    random.event(n + 1)
                }
            events.forEachIndexed { n, event ->
                val name = "seed $seed event ${n + 1} (kind ${event.kind})"
                readAll(event, 3, event.javaClass.simpleName, failures, name)
                functions.filter { it.parameterTypes[0].isInstance(event) }.forEach { readAll(call(it, null, arrayOf(event), it.name, failures, name), 2, it.name, failures, name) }
            }
            wholeMarket(events, failures, "seed $seed")
        }
        report("fuzz: $made events, ${functions.size} functions, ${readersOf.values.sumOf { it.size }} readers of ${readersOf.size} types, ${failures.size} kinds of failure")
        failures.forEach { (what, how) -> report("fuzz failure $what: ${how.take(600)}") }
        assertEquals(emptyMap(), failures.mapValues { it.value.take(300) })
    }

    @Test
    fun nothingAStrangerWritesStopsTheReaders() = fuzz(1..6, each = 120)

    @Test
    fun nothingAStrangerWritesStopsTheReadersForLong() {
        if (StressKit.corpusFolder == null) return
        fuzz(1_000..1_300, each = 150)
    }

    @Test
    fun everyRecordedEventCanBeRead() {
        if (StressKit.corpusFolder == null) return
        val failures = LinkedHashMap<String, String>()
        val events = StressKit.corpus("30402.jsonl", "30405.jsonl", "30406.jsonl", "31555.jsonl")
        events.forEach { event ->
            val name = "event ${event.id}"
            readAll(event, 2, event.javaClass.simpleName, failures, name)
            functions.filter { it.parameterTypes[0].isInstance(event) }.forEach { call(it, null, arrayOf(event), it.name, failures, name) }
        }
        val listings =
            events
                .filterIsInstance<ClassifiedsEvent>()
                .groupBy { it.address() }
                .values
                .map { all -> all.maxBy { it.createdAt } }
        val byParent = listings.groupBy { it.parentProduct() }
        var lost = 0
        listings.forEach { listing ->
            attempt("edit", failures, "event ${listing.id}") {
                val before = PublishedListing(listing, byParent[listing.address()].orEmpty())
                val same = ListingPlanner.plan(before.form, listing.pubKey, before)
                if (!same.isEmpty() && !before.form.isPriceUnreadable && before.form.oldCategoryTag == null) {
                    failures.keep("an untouched save changes something") { "event ${listing.id}: ${same.listing != null}, ${same.variations.size} variations, ${same.removed.size} removed" }
                    lost++
                }
                // Another title keeps every tag but the title, whatever wrote it.
                val renamed = ListingPlanner.plan(before.form.copy(title = "Renamed by the seller"), listing.pubKey, before).listing!!
                val had = listing.tags.map { it.toList() }.filter { it.isNotEmpty() && it[0] !in setOf("title", "price", "t") }
                val has = renamed.tags.map { it.toList() }
                val gone = had.filter { it !in has }
                if (gone.isNotEmpty()) failures.keep("a new title loses a tag") { "event ${listing.id}: ${gone.take(3)}" }
            }
        }
        report("recorded events read: ${events.size}, untouched saves that change something: $lost, ${failures.size} kinds of failure")
        failures.forEach { (what, how) -> report("corpus failure $what: ${how.take(600)}") }
        assertEquals(emptyMap(), failures.mapValues { it.value.take(300) })
    }
}
