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

import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.amethyst.commons.nip99Classifieds.MarketCategory
import com.vitorpamplona.amethyst.commons.nip99Classifieds.arrangeCatalog
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.ItemCondition
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.ListingKind
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.MarketBrowser
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.MarketContext
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.MarketFilters
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.MarketPager
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.MarketSort
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.MarketSource
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.MarketTrust
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.MarketView
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.PriceRange
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ShippingCatalog
import com.vitorpamplona.amethyst.commons.nip99Classifieds.stress.StressKit.listing
import com.vitorpamplona.amethyst.commons.nip99Classifieds.stress.StressKit.put
import com.vitorpamplona.amethyst.commons.nip99Classifieds.stress.StressKit.report
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.RelayBasedFilter
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.collection.ProductCollectionEvent
import com.vitorpamplona.quartz.nip99Classifieds.shipping.ShippingOptionEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The marketplace grid under load, under random use, and while its listings change. */
@OptIn(ExperimentalCoroutinesApi::class)
class MarketStressTest {
    private val big = NormalizedRelayUrl("wss://big.test/")
    private val slow = NormalizedRelayUrl("wss://slow.test/")
    private val shut = NormalizedRelayUrl("wss://shut.test/")
    private val dead = NormalizedRelayUrl("wss://dead.test/")

    /** Counts how often it is read from the start, which [MarketView.of] does once. */
    private class Counted(
        private val list: List<Note>,
        private val reads: AtomicInteger,
    ) : List<Note> by list {
        override fun iterator(): Iterator<Note> {
            reads.incrementAndGet()
            return list.iterator()
        }
    }

    private class Source(
        val cache: EventCache,
        val questions: (MarketFilters) -> List<RelayBasedFilter>,
    ) : MarketSource {
        override val listings = MutableStateFlow<List<Note>>(emptyList())
        override val trust: Flow<MarketTrust> = flowOf(MarketTrust({ null }, { it.startsWith("a") }))
        override val relays: Flow<Any?> = flowOf(null)

        override fun parentNote(address: Address): Note? = cache.getAddressableNoteIfExists(address)

        override fun history(filters: MarketFilters) = questions(filters)

        override suspend fun shipping(
            products: List<ClassifiedsEvent>,
            known: ShippingCatalog,
        ) = known

        fun add(event: Event) {
            val note = cache.put(event)
            listings.update { if (note in it) it else it + note }
        }
    }

    private fun context(
        cache: EventCache,
        shipping: ShippingCatalog = ShippingCatalog(),
        isTrusted: (String) -> Boolean = { it.startsWith("a") },
    ) = MarketContext(cache::getAddressableNoteIfExists, { null }, isTrusted, shipping)

    // Scale

    @Test
    fun everyArrangementOfTheWholeCorpus() {
        if (StressKit.corpusFolder == null) return
        val empty = StressKit.usedMb()
        val events = StressKit.listings()
        val others = StressKit.corpus("30405.jsonl", "30406.jsonl", "31555.jsonl")
        val parsed = StressKit.usedMb()
        val cache = EventCache()
        val started = System.nanoTime()
        val notes = events.mapTo(LinkedHashSet()) { cache.put(it) }.toList()
        val otherNotes = others.map { cache.put(it) }
        val ingest = (System.nanoTime() - started) / 1e6
        val loaded = StressKit.usedMb()
        report("corpus: ${events.size} listings, ${notes.size} addresses, ingest %.0f ms, events %.1f MB, cache on top %.1f MB".format(ingest, parsed - empty, loaded - parsed))

        val shipping =
            ShippingCatalog(
                otherNotes.mapNotNull { it.event as? ShippingOptionEvent }.associateBy { it.address() },
                otherNotes.mapNotNull { it.event as? ProductCollectionEvent }.associateBy { it.address() },
            )
        val newest = notes.sortedByDescending { it.createdAt() }
        val held = ArrayList<MarketView>()
        listOf(1_000, 3_000, newest.size).forEach { size ->
            val items = newest.take(size)
            val usd = PriceRange.of("USD", "1", "500")
            val arrangements =
                mapOf(
                    "recommended" to MarketFilters(),
                    "newest" to MarketFilters(sort = MarketSort.NEWEST),
                    "cheapest USD" to MarketFilters(sort = MarketSort.CHEAPEST, price = usd),
                    "search 2 words" to MarketFilters(query = "bitcoin shirt"),
                    "clothing used" to MarketFilters(categories = setOf(MarketCategory.CLOTHING), condition = ItemCondition.USED),
                    "digital, sold too" to MarketFilters(kind = ListingKind.DIGITAL, showSold = true),
                    "ships to US" to MarketFilters(shipsTo = "US", includeUnknownShipping = true),
                )
            arrangements.forEach { (name, filters) ->
                var view = MarketView.EMPTY
                val took = StressKit.time { view = MarketView.of(items, filters, context(cache, shipping)) }
                assertUnique(view)
                report("view $size $name: $took, ${view.tiles.size} tiles")
            }
            report("card $size arrangeCatalog: ${StressKit.time { arrangeCatalog(items, cache::getAddressableNoteIfExists) { it.startsWith("a") } }}")
            val before = StressKit.usedMb()
            held.add(MarketView.of(items, MarketFilters(), context(cache, shipping)))
            report("heap of one view of $size: %.2f MB".format(StressKit.usedMb() - before))
        }
        assertEquals(3, held.size)
    }

    @Test
    fun aBurstOfArrivingListingsIsNotOneRecomputationEach() {
        if (StressKit.corpusFolder == null) return
        val events = StressKit.listings()
        listOf(0, 3_000, 20_000).forEach { already ->
            listOf(1, 250).forEach { bundleMs ->
                runBlocking {
                    val cache = EventCache()
                    val reads = AtomicInteger()
                    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
                    val source = Source(cache) { emptyList() }
                    val notes = LinkedHashSet<Note>()
                    events.take(already).forEach { notes.add(cache.put(it)) }
                    source.listings.value = Counted(notes.toList(), reads)
                    val browser = MarketBrowser(source, MarketPager(StressRelays(scope, emptyMap())) { _, _ -> }, scope)
                    var shown = 0
                    scope.launch { browser.view.collect { shown++ } }
                    delay(1_000)
                    reads.set(0)
                    shown = 0
                    val started = System.nanoTime()
                    events.drop(already).take(5_000).chunked(bundleMs).forEach { bundle ->
                        val new = bundle.mapTo(HashSet<Note>()) { cache.put(it) }
                        notes.addAll(new)
                        // One at a time copies the list as the feed does; a bundle is one copy.
                        source.listings.value = Counted(notes.toList(), reads)
                        browser.onNewNotes(new)
                        if (bundle.size > 1) delay(250)
                    }
                    val sent = (System.nanoTime() - started) / 1e6
                    delay(3_000)
                    report("burst of 5000 onto $already in bundles of $bundleMs: ${reads.get()} recomputations, $shown emitted, sent in %.0f ms".format(sent))
                    assertUnique(browser.view.value)
                    scope.cancel()
                }
            }
        }
    }

    @Test
    fun howMuchOfTheCorpusPagingReaches() {
        if (StressKit.corpusFolder == null) return
        val events = StressKit.listings().distinctBy { it.id }
        runTest(timeout = kotlin.time.Duration.parse("5m")) {
            val seen = HashSet<String>()
            val relays = StressRelays(backgroundScope, mapOf(big to events), cap = 500)
            val pager = MarketPager(relays) { event, _ -> seen.add(event.id) }
            val question = listOf(RelayBasedFilter(big, Filter(kinds = listOf(ClassifiedsEvent.KIND))))
            var rounds = 0
            while (pager.loadMore(question) && rounds < 2_000) rounds++
            report("paging the corpus from one relay: ${seen.size} of ${events.size} listings reached in $rounds pages, exhausted=${pager.state.value.isExhausted}")
            assertTrue(pager.state.value.isExhausted)
        }
    }

    // Random use

    private fun assertUnique(view: MarketView) = assertEquals(view.tiles.size, view.tiles.mapTo(HashSet()) { it.note.idHex }.size, "a grid key twice")

    private fun Random.filters(): MarketFilters {
        val words = listOf("", "", "", "thing", "1", "#art", "nothing at all", "  ", "[(*", "\u202E", "a b c d e")
        return MarketFilters(
            query = words.random(this),
            categories = MarketCategory.entries.filter { nextInt(12) == 0 }.toSet(),
            price = if (nextInt(3) == 0) PriceRange.of(listOf("USD", "sats", "BTC", "").random(this), listOf("", "5", "x", "1e9", "-3").random(this), listOf("", "50", "0").random(this)) else null,
            kind = listOf(null, null, ListingKind.DIGITAL, ListingKind.PHYSICAL).random(this),
            condition = listOf(null, null, null, ItemCondition.USED).random(this),
            shipsTo = listOf(null, null, null, "US").random(this),
            includeUnknownShipping = nextBoolean(),
            showSold = nextBoolean(),
        ).sortedBy(MarketSort.entries.random(this), listOf("USD", null, "SATS").random(this))
    }

    private fun Random.event(
        n: Int,
        events: Int,
    ): ClassifiedsEvent {
        val which = nextInt(events)
        val tags = ArrayList<Array<String>>()
        if (nextInt(3) == 0) tags.add(arrayOf("a", "30402:${"ab".repeat(32)}:${nextInt(events)}"))
        if (nextInt(8) == 0) tags.add(arrayOf("status", "sold"))
        if (nextInt(4) == 0) {
            tags.add(
                arrayOf(
                    "t",
                    MarketCategory.entries
                        .random(this)
                        .name
                        .lowercase(),
                ),
            )
        }
        if (nextInt(3) == 0) tags.add(arrayOf("image", "https://example.com/${nextInt(5)}.jpg"))
        if (nextInt(3) == 0) tags.add(arrayOf("type", listOf("variation", "variable", "simple").random(this), "physical"))
        return listing(n, *tags.toTypedArray(), by = listOf("ab", "cd", "ef").random(this).repeat(32), d = "$which", at = nextLong(1, 5_000))
    }

    /** One shopper doing anything at any time. Returns how many requests went out. */
    private fun wander(
        seed: Int,
        steps: Int,
        stock: Int,
    ) = runTest(timeout = kotlin.time.Duration.parse("20m")) {
        val random = Random(seed)
        var made = 0
        val stored = List(stock) { random.event(++made, stock) }
        val behaviours = StressRelays.Answer.entries
        val relays =
            StressRelays(backgroundScope, mapOf(big to stored, slow to stored.take(stock / 2), shut to stored, dead to stored), cap = 60) { relay ->
                when (relay) {
                    big -> StressRelays.Answer.SERVES
                    slow -> StressRelays.Answer.SLOW
                    shut -> behaviours.random(random)
                    else -> StressRelays.Answer.SILENT
                }
            }
        val cache = EventCache()
        val source =
            Source(cache) { filters ->
                val topics = filters.categories.flatMap { it.relayTags }.distinct()
                val filter = Filter(kinds = listOf(ClassifiedsEvent.KIND), tags = if (topics.isEmpty()) null else mapOf("t" to topics))
                listOf(big, slow, shut, dead).map { RelayBasedFilter(it, filter) }
            }
        val browser = MarketBrowser(source, MarketPager(relays) { event, _ -> source.add(event) }, backgroundScope, StandardTestDispatcher(testScheduler))
        var seen = 0
        var twice: String? = null
        backgroundScope.launch {
            browser.view.collect { view ->
                seen++
                if (view.tiles.distinctBy { it.note.idHex }.size != view.tiles.size) twice = "view $seen"
            }
        }
        backgroundScope.launch { browser.keepFilled() }
        backgroundScope.launch { browser.keepShippingKnown() }

        var asks = 0
        repeat(steps) { step ->
            when (random.nextInt(10)) {
                0, 1 -> {
                    val next = random.filters()
                    browser.update { next }
                }

                2 -> {
                    browser.clear()
                }

                3, 4, 5 -> {
                    asks++
                    browser.lookFurther()
                }

                6 -> {
                    browser.scrolledTo(random.nextInt(400))
                }

                7 -> {
                    repeat(random.nextInt(1, 6)) { source.add(random.event(++made, stock)) }
                    browser.onNewNotes(source.listings.value.toSet())
                }

                8 -> {
                    if (random.nextInt(20) == 0) browser.forgetPages()
                    if (random.nextInt(20) == 0) source.listings.value = source.listings.value.drop(random.nextInt(50))
                }

                else -> {
                    advanceTimeBy(random.nextLong(1, 9_000))
                }
            }
            if (random.nextBoolean()) advanceTimeBy(random.nextLong(1, 300))
            assertNull(twice, "seed $seed step $step")
        }
        // Left alone, the grid catches up with the filters and the paging can go on to its end.
        browser.clear()
        advanceTimeBy(60_000)
        assertEquals(browser.filters.value, browser.view.value.filters, "seed $seed")
        assertTrue(!browser.paging.value.isLoading, "seed $seed still loading")
        val before = relays.asked.size
        var tries = 0
        while (!browser.paging.value.isExhausted && tries++ < 400) {
            val asked = relays.asked.size
            browser.lookFurther()
            advanceTimeBy(60_000)
            assertTrue(relays.asked.size > asked || browser.paging.value.isExhausted, "seed $seed: paging is stuck after $tries more")
        }
        assertTrue(browser.paging.value.isExhausted, "seed $seed never reached the end")
        // Six pages of four relays for every tap and every filter is the most the browser allows itself.
        assertTrue(before <= (asks + steps) * 6 * 4, "seed $seed asked $before times")
        report("wander seed $seed: $steps steps, $seen views, $before requests, then ${relays.asked.size - before} to the end, ${browser.view.value.tiles.size} tiles")
    }

    @Test
    fun aRestlessShopperNeverGetsStuck() = listOf(1, 2, 3).forEach { wander(it, steps = 150, stock = 400) }

    @Test
    fun aRestlessShopperNeverGetsStuckForThousandsOfSteps() {
        if (StressKit.corpusFolder == null) return
        (100..111).forEach { wander(it, steps = 3_000, stock = 1_500) }
    }

    // Listings that change while the grid is made

    /** The grid is worked out on another thread than the one that takes a deletion in. */
    @Test
    fun aListingDeletedWhileTheGridIsMadeDoesNotStopIt() {
        val cache = EventCache()
        val notes = (1..20).map { cache.put(listing(it)) }
        var deleted = false
        val trust: (String) -> Boolean = {
            // Asked in the middle of the arrangement; what comes next in it is gone by then.
            if (!deleted) {
                deleted = true
                notes.forEach { note -> cache.removeLocally(note) }
            }
            false
        }
        val made = runCatching { MarketView.of(notes, MarketFilters(), context(cache, isTrusted = trust)) }
        assertNull(made.exceptionOrNull(), "the marketplace's flow ends here")
    }

    /** Sellers that sign again and again while the grid is sorted: its dates must not move under the sort. */
    @Test
    fun aListingSignedAgainWhileTheGridIsSortedDoesNotStopIt() {
        val cache = EventCache()
        val size = 3_000
        val notes = (1..size).map { cache.put(listing(it, at = 1_000_000L + it)) }
        val stop = AtomicInteger()
        val writer =
            thread {
                val random = Random(7)
                var n = size
                while (stop.get() == 0) {
                    val which = random.nextInt(1, size + 1)
                    cache.put(listing(++n, d = "$which", at = 1_000_000L + n + random.nextInt(size * 4)))
                }
            }
        var failure: Throwable? = null
        val until = System.nanoTime() + 4_000_000_000L
        var made = 0
        while (failure == null && System.nanoTime() < until) {
            failure = runCatching { MarketView.of(notes, MarketFilters(sort = MarketSort.NEWEST), context(cache)) }.exceptionOrNull()
            made++
        }
        stop.set(1)
        writer.join()
        report("grids made while listings were signed again: $made, failure $failure")
        assertNull(failure, "after $made grids")
    }

    @Test
    fun aProductThatIsNoListingAnyMoreHasNoTile() {
        val cache = EventCache()
        val seller = "aa".repeat(32)
        val bare = cache.put(ClassifiedsEvent(StressKit.id(9_001), seller, 5, arrayOf(arrayOf("d", "family")), "", "22".repeat(64)))
        val blue = cache.put(listing(9_002, arrayOf("a", "30402:$seller:family"), arrayOf("type", "variation"), by = seller, d = "blue"))
        val shown = MarketView.of(listOf(blue), MarketFilters(), context(cache)).tiles.map { it.note }
        assertTrue(bare !in shown, "a tile without a title or a price stands for a listing that has both")
    }

    // Paging

    @Test
    fun everyListingOfABusySecondIsReached() =
        runTest {
            // 767 listings of the corpus share one second.
            val stored = (1..250).map { listing(it, at = 1_000) } + (251..300).map { listing(it, at = 500) }
            val seen = HashSet<String>()
            val pager = MarketPager(StressRelays(backgroundScope, mapOf(big to stored), cap = 500)) { event, _ -> seen.add(event.id) }
            val question = listOf(RelayBasedFilter(big, Filter(kinds = listOf(ClassifiedsEvent.KIND))))
            var isMore = true
            while (isMore) isMore = pager.loadMore(question)
            assertEquals(stored.size, seen.size)
        }

    /** A list of people and hashtags asks one relay two things, and an answer to one can fit the other. */
    @Test
    fun oneQuestionsAnswerDoesNotMoveAnother() =
        runTest {
            val friend = "bb".repeat(32)
            // The friend's few listings go far back; the hashtag has many newer ones by others.
            val old = (1..90).map { listing(it, arrayOf("t", "art"), by = friend, at = it.toLong()) }
            val art = (1_001..1_300).map { listing(it, arrayOf("t", "art"), at = it.toLong()) }
            val seen = HashSet<String>()
            val pager = MarketPager(StressRelays(backgroundScope, mapOf(big to old + art))) { event, _ -> seen.add(event.id) }
            val questions =
                listOf(
                    RelayBasedFilter(big, Filter(kinds = listOf(ClassifiedsEvent.KIND), authors = listOf(friend))),
                    RelayBasedFilter(big, Filter(kinds = listOf(ClassifiedsEvent.KIND), tags = mapOf("t" to listOf("art")))),
                )
            var isMore = true
            while (isMore) isMore = pager.loadMore(questions)
            assertEquals(390, seen.size)
        }
}
