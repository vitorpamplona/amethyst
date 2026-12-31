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

import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.amethyst.commons.nip99Classifieds.MarketCategory
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ShippingCatalog
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.RelayBasedFilter
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.shipping.ShippingOptionEvent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The marketplace while the shopper scrolls, filters and waits for relays, on a virtual clock. */
@OptIn(ExperimentalCoroutinesApi::class)
class MarketBrowserTest {
    private val relay = NormalizedRelayUrl("wss://market.test/")
    private val seller = "aa".repeat(32)
    private val cache = EventCache()

    private inner class Source : MarketSource {
        override val listings = MutableStateFlow<List<Note>>(emptyList())
        override val trust: Flow<MarketTrust> = flowOf(MarketTrust({ null }, { false }))
        override val relays: Flow<Any?> = flowOf(null)
        var shippingAnswered = 0
        var hasLetGo = false

        override fun tookOldOnesAway() = hasLetGo.also { hasLetGo = false }

        override fun parentNote(address: Address): Note? = cache.getAddressableNoteIfExists(address)

        /** Categories are asked of the relay; the price is only looked at here. */
        override fun history(filters: MarketFilters) = listOf(RelayBasedFilter(relay, Filter(kinds = listOf(ClassifiedsEvent.KIND), tags = if (filters.categories.isEmpty()) null else mapOf("t" to listOf("art")))))

        override suspend fun shipping(
            products: List<ClassifiedsEvent>,
            known: ShippingCatalog,
        ): ShippingCatalog {
            delay(3_000)
            shippingAnswered++
            val option = ShippingOptionEvent("f".repeat(64), seller, 1, arrayOf(arrayOf("d", "post"), arrayOf("title", "Post"), arrayOf("price", "5", "USD"), arrayOf("country", "PT"), arrayOf("service", "standard")), "", "22".repeat(64))
            return ShippingCatalog(mapOf(option.address() to option), emptyMap())
        }

        fun add(event: Event) {
            cache.justConsume(event, null, true)
            val note = cache.getOrCreateAddressableNote((event as ClassifiedsEvent).address())
            listings.update { if (note in it) it else it + note }
        }
    }

    private fun listing(
        n: Int,
        vararg tags: Array<String>,
    ) = ClassifiedsEvent(n.toString(16).padStart(64, '0'), seller, n.toLong(), arrayOf(arrayOf("d", "$n"), arrayOf("title", "Thing $n"), arrayOf("price", "$n", "USD"), *tags), "", "22".repeat(64))

    private fun TestScope.browser(
        source: Source,
        stored: Int,
    ): Pair<MarketBrowser, MarketPagerTest.Relays> {
        val relays = MarketPagerTest.Relays(backgroundScope, mapOf(relay to (1..stored).map { listing(it) }))
        val pager = MarketPager(relays) { event, _ -> source.add(event) }
        val browser = MarketBrowser(source, pager, backgroundScope, StandardTestDispatcher(testScheduler))
        // The screen.
        backgroundScope.launch { browser.view.collect {} }
        return browser to relays
    }

    private val cheap = MarketFilters(price = PriceRange.of("USD", "", "50"))

    @Test
    fun aFilterChangedWhileLookingFurtherDoesNotEndThePaging() =
        runTest {
            val (browser, relays) = browser(Source(), stored = 1_000)
            advanceTimeBy(100)
            browser.lookFurther()
            advanceTimeBy(100)
            browser.update { cheap }
            advanceTimeBy(5_000)
            val before = relays.asked.size

            browser.lookFurther()
            advanceTimeBy(5_000)
            assertTrue(relays.asked.size > before, "nothing was asked after the filter changed")
        }

    @Test
    fun theEndOfOneFilterIsNotTheEndOfTheNext() =
        runTest {
            val (browser, _) = browser(Source(), stored = 90)
            backgroundScope.launch { browser.keepFilled() }
            advanceTimeBy(5_000)
            repeat(3) {
                browser.lookFurther()
                advanceTimeBy(5_000)
            }
            assertTrue(browser.paging.value.isExhausted)

            browser.update { it.copy(categories = setOf(MarketCategory.ART)) }
            advanceTimeBy(1)
            assertFalse(browser.paging.value.isExhausted)

            // The price is not asked of relays, so they are still at their end.
            browser.update { cheap }
            advanceTimeBy(5_000)
            assertTrue(browser.paging.value.isExhausted)
        }

    @Test
    fun aGridWithNothingOnScreenYetStillFollowsTheFilters() =
        runTest {
            val source = Source()
            val (browser, _) = browser(source, stored = 0)
            source.add(listing(1))
            advanceTimeBy(100)
            browser.scrolledTo(-1)
            source.add(listing(2))
            advanceTimeBy(100)
            browser.update { cheap }
            advanceTimeBy(100)
            assertEquals(cheap, browser.view.value.filters)
            assertEquals(2, browser.view.value.tiles.size)
        }

    @Test
    fun whatNobodyAnsweredIsAskedAgain() =
        runTest {
            val asked = AskedOnce()
            val post = Address(ShippingOptionEvent.KIND, seller, "post")
            val cutOff =
                launch {
                    asked.ask(listOf(post)) {
                        delay(3_000)
                        true
                    }
                }
            advanceTimeBy(1_000)
            cutOff.cancel()
            assertEquals(listOf(post), asked.remaining(listOf(post)))
            asked.ask(listOf(post)) { false }
            assertEquals(listOf(post), asked.remaining(listOf(post)))
            asked.ask(listOf(post)) { true }
            assertEquals(emptyList(), asked.remaining(listOf(post)))
        }

    @Test
    fun aNewFilterReadsAgainWhatWasLetGo() =
        runTest {
            val source = Source()
            val (browser, relays) = browser(source, stored = 10)
            backgroundScope.launch { browser.keepFilled() }
            advanceTimeBy(5_000)
            val read = relays.asked.size
            browser.update { cheap }
            advanceTimeBy(5_000)
            assertEquals(read, relays.asked.size, "read to the end, and still held")

            source.hasLetGo = true
            browser.update { it.copy(query = "Thing") }
            advanceTimeBy(5_000)
            assertTrue(relays.asked.size > read)
        }

    @Test
    fun onlyWhatFitsTheFilterIsWanted() =
        runTest {
            val (browser, _) = browser(Source(), stored = 0)
            assertFalse(browser.isWanted(listing(1)), "nothing is looked for")
            browser.update { cheap }
            assertTrue(browser.isWanted(listing(50)))
            assertFalse(browser.isWanted(listing(51)))
            // Its options have not been looked up yet, and a listing without any never will be.
            browser.update { it.copy(shipsTo = "PT") }
            assertTrue(browser.isWanted(listing(5, arrayOf("shipping_option", "30406:$seller:post"))))
            assertFalse(browser.isWanted(listing(5)))
        }

    @Test
    fun listingsThatKeepArrivingDoNotCutOffTheSearchForShipping() =
        runTest {
            val source = Source()
            val (browser, _) = browser(source, stored = 0)
            backgroundScope.launch { browser.keepShippingKnown() }
            browser.update { it.copy(shipsTo = "PT") }
            // One more every second, while an answer takes three.
            repeat(12) { n ->
                source.add(listing(n + 1, arrayOf("shipping_option", "30406:$seller:post")))
                advanceTimeBy(1_000)
            }
            assertTrue(source.shippingAnswered > 0, "every search was cut off")
            assertEquals(
                ShippingAnswer.YES,
                browser.view.value.tiles
                    .first()
                    .shipping,
            )
        }
}
