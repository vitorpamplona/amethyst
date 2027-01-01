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

import com.vitorpamplona.amethyst.commons.model.topNavFeeds.IFeedTopNavPerRelayFilterSet
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.aroundMe.LocationTopNavPerRelayFilter
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.aroundMe.LocationTopNavPerRelayFilterSet
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.global.GlobalTopNavPerRelayFilter
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.global.GlobalTopNavPerRelayFilterSet
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.hashtag.HashtagTopNavPerRelayFilter
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.hashtag.HashtagTopNavPerRelayFilterSet
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.relay.RelayTopNavPerRelayFilterSet
import com.vitorpamplona.amethyst.commons.nip99Classifieds.MarketCategory
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.MarketDeviceState
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MarketRelaysTest {
    private val mine = NormalizedRelayUrl("wss://mine.test/")
    private val search = NormalizedRelayUrl("wss://search.test/")
    private val global = GlobalTopNavPerRelayFilterSet(mapOf(mine to GlobalTopNavPerRelayFilter))

    private fun asked(
        selection: IFeedTopNavPerRelayFilterSet,
        choice: MarketRelayChoice,
        filters: MarketFilters = MarketFilters(),
    ) = makeMarketHistoryFilters(selection, filters, choice.relays(), setOf(search)).map { it.relay }.toSet() + makeMarketFilters(selection, null, null, choice.relays()).map { it.relay }

    @Test
    fun nothingIsAskedOfTheMarketRelaysBeforeTheReaderSaysYes() {
        assertEquals(MarketRelayChoice.UNASKED, MarketDeviceState().relays)
        assertEquals(MarketRelayChoice.UNASKED, MarketDeviceState.decode("""{"payments":[]}""")?.relays, "a state saved before there was a choice")
        listOf(MarketRelayChoice.UNASKED, MarketRelayChoice.OFF).forEach { choice ->
            assertEquals(setOf(mine, search), asked(global, choice, MarketFilters(query = "mug", categories = setOf(MarketCategory.HOME))))
        }
        assertEquals(setOf(mine) + MARKET_RELAYS, asked(global, MarketRelayChoice.ON))
        assertEquals(MarketRelayChoice.ON, MarketDeviceState.decode(MarketDeviceState(relays = MarketRelayChoice.ON).encode())?.relays)
    }

    @Test
    fun aListAboutARelayStaysOnIt() {
        assertEquals(setOf(mine), asked(RelayTopNavPerRelayFilterSet(mine), MarketRelayChoice.ON))
    }

    @Test
    fun theMarketRelaysGetTheSameQuestion() {
        val tagged = HashtagTopNavPerRelayFilterSet(mapOf(mine to HashtagTopNavPerRelayFilter(setOf("art"))))
        val added = makeMarketFilters(tagged, null, null, MARKET_RELAYS).filter { it.relay in MARKET_RELAYS }
        assertEquals(2, added.size)
        assertTrue(added.all { it.filter.tags == mapOf("t" to listOf("art")) && it.filter.kinds == listOf(30402) })
    }

    @Test
    fun categoriesAndWordsAreAskedOfTheRelaysToo() {
        val filters = makeMarketHistoryFilters(global, MarketFilters(query = " mug ", categories = setOf(MarketCategory.HOME)), emptySet(), setOf(search))
        val history = filters.single { it.relay == mine }.filter
        assertTrue(history.tags!!["t"]!!.containsAll(listOf("home", "Home", "koti")))
        assertNull(history.since, "listings sell for months")
        assertEquals("mug", filters.single { it.relay == search }.filter.search)
    }

    @Test
    fun everyCategoryIsAskedForWhenThereIsNoRoomForAllTheirWords() {
        val topics =
            makeMarketHistoryFilters(global, MarketFilters(categories = MarketCategory.entries.toSet()), emptySet(), emptySet())
                .single()
                .filter.tags!!
                .getValue("t")
        assertEquals(100, topics.size)
        assertTrue(topics.containsAll(MarketCategory.entries.map { it.tag }))
    }

    @Test
    fun whereTheReaderIsOnlyGoesToTheirOwnRelays() {
        val around = LocationTopNavPerRelayFilterSet(mapOf(mine to LocationTopNavPerRelayFilter(setOf("u33db"))))
        assertEquals(setOf(mine), asked(around, MarketRelayChoice.ON, MarketFilters(query = "mug")))
    }
}
