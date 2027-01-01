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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.products

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.MarketFilters
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.MarketSort
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.MarketView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.Rule
import org.junit.rules.ExternalResource
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class StartAtTopTest {
    // Outside the compose rule, which still needs Main while it closes.
    @get:Rule(order = 0)
    val main =
        object : ExternalResource() {
            override fun before() = Dispatchers.setMain(Dispatchers.Unconfined)

            override fun after() = Dispatchers.resetMain()
        }

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private var filters by mutableStateOf(MarketFilters())
    private var view by mutableStateOf(MarketView(MarketFilters(), emptyList()))
    private var tiles by mutableStateOf(List(100) { it })

    /** The grid as it is drawn when the shopper comes to it: [state] is where they left it. */
    private fun open(state: LazyGridState) =
        compose.setContent {
            StartAtTop(filters, view, state)
            LazyVerticalGrid(GridCells.Fixed(2), Modifier.size(200.dp), state) {
                items(tiles.size, key = { tiles[it] }) { Box(Modifier.height(100.dp)) }
            }
        }

    private fun assertShows(
        tile: Int,
        state: LazyGridState,
    ) {
        compose.waitForIdle()
        assertEquals(tile, tiles[state.firstVisibleItemIndex])
    }

    @Test
    fun comingBackKeepsThePlace() {
        val state = LazyGridState(20, 30)
        open(state)
        assertShows(20, state)
        assertEquals(30, state.firstVisibleItemScrollOffset)
        view = MarketView(filters.copy(query = "more came in"), emptyList())
        assertShows(20, state)
    }

    @Test
    fun aChangedFilterSortOrSearchStartsAtTheTop() {
        val state = LazyGridState(20)
        open(state)
        for (change in listOf<MarketFilters.() -> MarketFilters>({ copy(query = "mug") }, { copy(sort = MarketSort.CHEAPEST) }, { copy(shipsTo = "PT") })) {
            compose.runOnIdle { state.requestScrollToItem(20) }
            assertShows(20, state)
            filters = filters.change()
            assertShows(0, state)
        }
    }

    @Test
    fun betterResultsLandInSightUntilTheReaderScrolls() {
        val state = LazyGridState()
        open(state)
        compose.waitForIdle()
        tiles = List(10) { 1_000 + it } + tiles
        view = MarketView(filters.copy(query = "arrived"), emptyList())
        assertShows(1_000, state)
    }
}
