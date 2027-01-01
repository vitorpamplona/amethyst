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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.browse

import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.amethyst.commons.nip99Classifieds.MarketCategory
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ShippingCatalog
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.shipping.ShippingOptionEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MarketViewTest {
    private val seller = "aa".repeat(32)
    private val friend = "bb".repeat(32)
    private val stranger = "cc".repeat(32)
    private val cache = EventCache()
    private var ids = 0

    // The cache holds its notes weakly.
    private val held = mutableListOf<Note>()

    private fun put(event: Event): AddressableNote {
        cache.justConsume(event, null, true)
        val note = cache.getOrCreateAddressableNote((event as? ClassifiedsEvent)?.address() ?: (event as ShippingOptionEvent).address())
        held.add(note)
        return note
    }

    private fun nextId() = (++ids).toString(16).padStart(64, '0')

    private fun listing(
        d: String,
        vararg tags: Array<String>,
        by: String = seller,
        at: Long = 1_700_000_000L,
        price: Array<String> = arrayOf("price", "10", "USD"),
        photo: Boolean = true,
    ): Note {
        val picture = if (photo) arrayOf(arrayOf("image", "https://example.com/$d.jpg")) else emptyArray()
        return put(ClassifiedsEvent(nextId(), by, at, arrayOf(arrayOf("d", d), arrayOf("title", d), price, *picture, *tags), "", "22".repeat(64)))
    }

    private fun ships(
        d: String,
        vararg countries: String,
    ) = put(ShippingOptionEvent(nextId(), seller, 1, arrayOf(arrayOf("d", d), arrayOf("title", d), arrayOf("price", "5", "USD"), arrayOf("country", *countries), arrayOf("service", "standard")), "", "22".repeat(64))).event as ShippingOptionEvent

    private fun context(
        ranks: Map<HexKey, Int> = emptyMap(),
        trusted: Set<HexKey> = emptySet(),
        shipping: ShippingCatalog = ShippingCatalog(),
    ) = MarketContext(cache::getAddressableNoteIfExists, { ranks[it] }, { it in trusted }, shipping)

    private fun view(
        filters: MarketFilters = MarketFilters(),
        context: MarketContext = context(),
        keepFirst: List<Note> = emptyList(),
        items: List<Note> = held.filter { it.event is ClassifiedsEvent },
    ) = MarketView.of(items, filters, context, keepFirst)

    private fun MarketView.ds() = tiles.map { (it.note.event as ClassifiedsEvent).dTag() }

    private fun prices(
        currency: String,
        min: String = "",
        max: String = "",
    ) = MarketFilters(price = PriceRange.of(currency, min, max), sort = MarketSort.CHEAPEST)

    @Test
    fun categoriesMatchTheTagInAnyLanguageAnAppWroteIt() {
        listing("shirt", arrayOf("t", " Vêtements "))
        listing("lamp", arrayOf("t", "home"))
        listing("bare")
        val clothes = view(MarketFilters(categories = setOf(MarketCategory.CLOTHING)))
        assertEquals(listOf("shirt"), clothes.ds())
        assertEquals(3, clothes.loaded)
        assertEquals(setOf(MarketCategory.CLOTHING, MarketCategory.HOME), clothes.categories.toSet())
    }

    @Test
    fun aPriceRangeOnlyTakesItsOwnCurrency() {
        listing("cheap", price = arrayOf("price", "5", "usd"))
        listing("dear", price = arrayOf("price", "50.00", "USD"))
        listing("euro", price = arrayOf("price", "5", "EUR"))
        listing("words", price = arrayOf("price", "ask me", "USD"))
        assertEquals(listOf("cheap"), view(prices("USD", max = "50")).ds() - "dear")
        assertEquals(listOf("cheap", "dear"), view(prices("USD", max = "50")).ds(), "the limits are inside")
        assertEquals(listOf("dear"), view(prices("USD", min = "5.01")).ds())
        assertEquals(listOf("cheap", "dear"), view(prices("usd", min = "50", max = "1")).ds(), "typed the wrong way round")
        assertEquals(listOf("euro"), view(prices("EUR")).ds())
        assertEquals(listOf("USD", "EUR"), view().currencies)
    }

    @Test
    fun bitcoinIsOneCurrencyInAnyUnit() {
        listing("coin", price = arrayOf("price", "0.001", "BTC"))
        listing("sats", price = arrayOf("price", "2100", "sat"))
        listing("dollars", price = arrayOf("price", "1", "USD"))
        assertEquals(listOf("sats", "coin"), view(prices("SATS")).ds())
        assertEquals(listOf("coin"), view(prices("sats", min = "100000")).ds())
        assertEquals(listOf("coin", "sats"), view(prices("btc").copy(sort = MarketSort.PRICIEST)).ds())
    }

    @Test
    fun orderingByPriceNeedsACurrency() {
        assertEquals(MarketSort.RECOMMENDED, MarketFilters().sortedBy(MarketSort.CHEAPEST, null).sort)
        val sorted = MarketFilters().sortedBy(MarketSort.CHEAPEST, "eur")
        assertEquals("EUR", sorted.price?.currency)
        assertEquals(MarketSort.RECOMMENDED, sorted.withPrice(null).sort, "no currency left to order in")
        assertEquals(MarketSort.RECOMMENDED, sorted.cleared().sort)
        assertFalse(sorted.cleared().isActive)
    }

    @Test
    fun aProductWithChoicesMatchesWhenOneOfThemDoes() {
        val parent = listing("shirt", arrayOf("type", "variable", "physical"), price = arrayOf("price", "20", "USD"))
        val large = listing("large", arrayOf("type", "variation", "physical"), arrayOf("a", "30402:$seller:shirt"), price = arrayOf("price", "35", "USD"))
        assertEquals(listOf(parent), view(prices("USD", min = "30")).tiles.map { it.note })
        assertEquals(emptyList(), view(prices("USD", min = "40")).ds())
        assertEquals(1, view().tiles.size)
        assertTrue(large.event is ClassifiedsEvent)
    }

    @Test
    fun aProductFoundByAChoiceIsOrderedByWhatThatChoiceCosts() {
        fun choice(
            d: String,
            of: String,
            vararg price: String,
        ) = listing(d, arrayOf("type", "variation", "physical"), arrayOf("a", "30402:$seller:$of"), price = arrayOf("price", *price))

        val variable = arrayOf("type", "variable", "physical")
        listing("dollars", variable, price = arrayOf("price", "100", "USD"))
        choice("dollars-1", "dollars", "50000", "SATS")
        choice("dollars-2", "dollars", "70000", "SATS")
        listing("low", price = arrayOf("price", "2000", "SATS"))
        listing("mid", price = arrayOf("price", "60000", "SATS"))
        assertEquals(listOf("low", "dollars", "mid"), view(prices("SATS")).ds())
        assertEquals(listOf("dollars", "mid", "low"), view(prices("SATS").copy(sort = MarketSort.PRICIEST)).ds())
    }

    @Test
    fun aSoldOutChoiceDoesNotHideTheOthersWhenTheirProductIsNotLoaded() {
        fun size(
            d: String,
            at: Long,
            stock: String,
        ) = listing(d, arrayOf("type", "variation", "physical"), arrayOf("a", "30402:$seller:shirt"), arrayOf("stock", stock), at = at)

        size("small", 1_700_000_000L, "3")
        size("large", 1_700_000_900L, "0")
        assertEquals(listOf("small"), view().ds())
        size("small", 1_700_000_950L, "0")
        assertEquals(emptyList(), view().ds())
    }

    @Test
    fun soldIsHiddenUntilAskedFor() {
        listing("mug")
        listing("lamp", arrayOf("status", "sold"))
        assertEquals(listOf("mug"), view().ds())
        assertEquals(1, view().loaded)
        assertEquals(setOf("mug", "lamp"), view(MarketFilters(showSold = true)).ds().toSet())
    }

    @Test
    fun conditionAndKind() {
        listing("new", arrayOf("condition", "New"))
        listing("old", arrayOf("condition", "good"))
        listing("odd", arrayOf("condition", "well loved"))
        listing("file", arrayOf("type", "simple", "digital"))
        listing("api", price = arrayOf("price", "3", "sats", "request"))
        listing("sent", arrayOf("type", "simple", "physical"), price = arrayOf("price", "3", "sats", "request"))
        assertEquals(listOf("new"), view(MarketFilters(condition = ItemCondition.NEW)).ds())
        assertEquals(listOf("old"), view(MarketFilters(condition = ItemCondition.USED)).ds())
        assertEquals(setOf("file", "api"), view(MarketFilters(kind = ListingKind.DIGITAL)).ds().toSet())
        assertEquals(setOf("new", "old", "odd", "sent"), view(MarketFilters(kind = ListingKind.PHYSICAL)).ds().toSet())
    }

    @Test
    fun everyWordHasToBeSaid() {
        listing("red mug", arrayOf("summary", "Glazed by hand"), arrayOf("location", "Lisbon"))
        listing("blue mug", arrayOf("t", "Kitchen"))
        assertEquals(listOf("red mug"), view(MarketFilters(query = "HAND mug")).ds())
        assertEquals(listOf("red mug"), view(MarketFilters(query = "lisbon")).ds())
        assertEquals(listOf("blue mug"), view(MarketFilters(query = " #kitchen ")).ds())
        assertEquals(emptyList(), view(MarketFilters(query = "red blue")).ds())
    }

    @Test
    fun shipsToAsksWhenTheSellerDidNotSay() {
        val home = ships("home", "US", "CA")
        val far = ships("far", "DE")
        val catalog = ShippingCatalog(listOf(home, far).associateBy { it.address() })

        fun to(d: String) = arrayOf("shipping_option", "30406:$seller:$d")
        listing("both", arrayOf("type", "simple", "physical"), to("home"), to("far"))
        listing("german", arrayOf("type", "simple", "physical"), to("far"))
        listing("lost", arrayOf("type", "simple", "physical"), to("nowhere"))
        listing("silent")
        listing("file", arrayOf("type", "simple", "digital"))

        val strict = view(MarketFilters(shipsTo = "US"), context(shipping = catalog))
        assertEquals(setOf("both", "file"), strict.ds().toSet())
        assertEquals(2, strict.withoutShippingAnswer)

        val asked = view(MarketFilters(shipsTo = "US", includeUnknownShipping = true), context(shipping = catalog))
        assertEquals(
            mapOf("both" to ShippingAnswer.YES, "file" to ShippingAnswer.YES, "lost" to ShippingAnswer.ASK, "silent" to ShippingAnswer.ASK),
            asked.tiles.associate { (it.note.event as ClassifiedsEvent).dTag() to it.shipping },
        )
        assertNull(view().tiles.first().shipping)
    }

    @Test
    fun recommendedPutsPhotosThenTrustThenThingsFirst() {
        listing("api-new", by = stranger, at = 900, photo = false, price = arrayOf("price", "1", "sats", "request"))
        listing("friend-bare", by = friend, at = 800, photo = false)
        listing("stranger-photo", by = stranger, at = 700)
        listing("stranger-file", arrayOf("type", "simple", "digital"), by = stranger, at = 750)
        listing("friend-photo", by = friend, at = 100)
        val ranked = context(trusted = setOf(friend))
        assertEquals(listOf("friend-photo", "stranger-photo", "stranger-file", "friend-bare", "api-new"), view(context = ranked).ds())
        assertEquals(listOf("api-new", "friend-bare", "stranger-file", "stranger-photo", "friend-photo"), view(MarketFilters(sort = MarketSort.NEWEST), ranked).ds())
    }

    @Test
    fun aSellerOfThousandsLeavesRoomForTheRest() {
        repeat(20) { listing("photo-$it", by = stranger, at = 1_000L + it) }
        listing("mug", by = seller, at = 1)
        listing("lamp", by = friend, at = 2)
        assertEquals(listOf("photo-19", "photo-18", "photo-17", "lamp", "mug", "photo-16"), view().ds().take(6))
        assertEquals(22, view().tiles.size)
    }

    private fun widget(
        d: String,
        by: String,
        at: Long = 1,
        picture: String = "https://example.com/w.jpg",
        text: String = "",
    ) = put(ClassifiedsEvent(nextId(), by, at, arrayOf(arrayOf("d", d), arrayOf("title", "Journey Widget"), arrayOf("price", "1", "USD"), arrayOf("image", picture).takeIf { picture.isNotEmpty() } ?: arrayOf("alt", "")), text, "22".repeat(64)))

    @Test
    fun strangersCopiesAllShowAndSayHowManyOthersThereAre() {
        repeat(5) { n -> widget("w$n", by = n.toString().repeat(64), at = n.toLong()) }
        // One of them being ranked is not being trusted, and neither is being the newest.
        val tiles = view(context = context(ranks = mapOf("1".repeat(64) to 3))).tiles
        assertEquals(5, tiles.size)
        assertEquals(listOf(4, 4, 4, 4, 4), tiles.map { it.otherSellers })
    }

    @Test
    fun copiesFoldBehindASellerTheReaderTrusts() {
        // The copycat posts later, and with a higher rank that nobody asked about.
        val real = widget("real", by = friend, at = 1)
        widget("copy", by = stranger, at = 9)
        val tile = view(context = context(ranks = mapOf(stranger to 90), trusted = setOf(friend))).tiles.single()
        assertEquals(real, tile.note)
        assertEquals(1, tile.otherSellers)
    }

    @Test
    fun aTrustedSellersOwnTileIsNeverFolded() {
        val mine = widget("mine", by = seller, at = 1)
        val theirs = widget("theirs", by = friend, at = 5)
        widget("copy", by = stranger, at = 9)
        val tiles = view(context = context(ranks = mapOf(seller to 40, friend to 80), trusted = setOf(seller, friend))).tiles
        assertEquals(setOf<Note>(mine, theirs), tiles.mapTo(HashSet()) { it.note })
        assertEquals(listOf(2, 2), tiles.map { it.otherSellers })
    }

    @Test
    fun theSameTitleAndPriceIsNotEnoughToFold() {
        widget("real", by = friend)
        widget("other-photo", by = stranger, picture = "https://example.com/other.jpg")
        widget("no-photo", by = seller, picture = "", text = "Hand made")
        assertEquals(listOf(0, 0, 0), view(context = context(trusted = setOf(friend))).tiles.map { it.otherSellers })
    }

    @Test
    fun oneSellersRepeatsAreOneTile() {
        widget("w1", by = stranger, at = 1)
        widget("w2", by = stranger, at = 2)
        widget("w3", by = stranger, at = 3, picture = "https://example.com/other.jpg")
        widget("f1", by = friend, picture = "https://example.com/f.jpg")
        widget("f2", by = friend, picture = "https://example.com/f.jpg")
        val tiles = view(context = context(trusted = setOf(friend))).tiles
        assertEquals(3, tiles.size)
        assertEquals(listOf(0, 0, 0), tiles.map { it.otherSellers })
    }

    @Test
    fun aListingDeletedOrReplacedMeanwhileIsShownAsItWas() {
        val first = listing("first", at = 1)
        val second = listing("second", at = 2)
        val meanwhile: (Address) -> Note? = {
            // Asked in the middle of the arrangement.
            cache.removeLocally(first)
            put(ClassifiedsEvent(nextId(), seller, 9, arrayOf(arrayOf("d", "second")), "", "22".repeat(64)))
            null
        }
        val third = listing("third", arrayOf("type", "variation"), arrayOf("a", "30402:$seller:gone"), at = 3)
        val tiles = MarketView.of(listOf(first, second, third), MarketFilters(sort = MarketSort.NEWEST), MarketContext(meanwhile, { null }, { false })).tiles
        assertEquals(listOf(third, second, first), tiles.map { it.note })
    }

    @Test
    fun whatWasScrolledPastStays() {
        val old = listing("old", by = stranger, at = 1)
        val shown = view().tiles.map { it.note }
        listing("new", by = seller, at = 9)
        assertEquals(listOf("new", "old"), view().ds())
        assertEquals(listOf("old", "new"), view(keepFirst = shown).ds())
        assertEquals(old, shown.single())
    }
}
