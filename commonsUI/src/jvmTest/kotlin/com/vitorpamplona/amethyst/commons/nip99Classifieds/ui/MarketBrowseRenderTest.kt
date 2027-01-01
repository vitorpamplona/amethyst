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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.nip99Classifieds.MarketCategory
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.ItemCondition
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.MarketContext
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.MarketFilters
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.MarketPager
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.MarketSort
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.MarketView
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.PriceRange
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.ProfileShop
import com.vitorpamplona.amethyst.commons.nip99Classifieds.checkout.ShippingCatalog
import com.vitorpamplona.amethyst.commons.nip99Classifieds.reviews.ReviewBoard
import com.vitorpamplona.amethyst.commons.nip99Classifieds.reviews.ReviewDraft
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.browse.MarketFilterBar
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.browse.MarketFilterForm
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.browse.MarketGrid
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.browse.MarketGridActions
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.browse.SavedProducts
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.browse.TabShop
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.reviews.ReviewForm
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.reviews.ReviewSection
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.theme.ThemeComparisonRow
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.amethyst.commons.viewmodels.mockAccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.review.ProductReviewEvent
import com.vitorpamplona.quartz.nip99Classifieds.review.ReviewSubject
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Draws the marketplace's shopper screens in both themes, at a phone's and a wide window's width,
 * into `build/previews/market-browse/`. Look at the pictures: the test only checks that each drew.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MarketBrowseRenderTest {
    private val outDir = File("build/previews/market-browse").apply { mkdirs() }

    private val held = mutableListOf<Note>()

    @BeforeTest
    fun mainDispatcher() = Dispatchers.setMain(Dispatchers.Unconfined)

    @AfterTest
    fun resetMainDispatcher() = Dispatchers.resetMain()

    private fun listing(
        seller: Int,
        title: String,
        vararg tags: Array<String>,
        price: Array<String> = arrayOf("price", "25", "EUR"),
    ): Note {
        val pubKey = seller.toString(16).padStart(2, '0').repeat(32)
        val d = "browse-${held.size}"
        val event = ClassifiedsEvent(held.size.toString(16).padStart(64, 'b'), pubKey, 1_792_000_000L + held.size, arrayOf(arrayOf("d", d), arrayOf("title", title), price, *tags), "About $title", "22".repeat(64))
        LocalCache.justConsume(event, null, true)
        return LocalCache.getOrCreateAddressableNote(event.address()).also { held.add(it) }
    }

    private val shelf by lazy {
        listOf(
            listing(1, "Hand thrown mug", arrayOf("t", "home"), arrayOf("t", "crafts"), arrayOf("condition", "new")),
            listing(2, "Neo-brutalist vintage chair with a name that runs well past its second line", arrayOf("t", "furniture"), arrayOf("shipping_option", "30406:${"02".repeat(32)}:unknown")),
            listing(3, "Journey widget"),
            listing(4, "Journey widget"),
            listing(5, "Journey widget"),
            listing(6, "Text to speech API", arrayOf("t", "ai"), arrayOf("type", "simple", "digital"), price = arrayOf("price", "21", "SATS", "request")),
        ).onEach { LocalCache.justConsume(it.event as Event, null, true) }
    }

    private fun view(filters: MarketFilters) = MarketView.of(shelf, filters, MarketContext(LocalCache::getAddressableNoteIfExists, { null }, { false }, ShippingCatalog()), emptyList())

    private val narrow = MarketFilters(query = "mug", categories = setOf(MarketCategory.HOME), price = PriceRange.of("EUR", "5", "50"), condition = ItemCondition.NEW, shipsTo = "PT", includeUnknownShipping = false, sort = MarketSort.CHEAPEST)

    private fun actions(asks: Boolean) = MarketGridActions({}, {}, {}, if (asks) ({ _: Boolean -> }) else null)

    @Test
    fun grid() {
        renderBoth("grid", 900) { avm, nav ->
            Column {
                MarketFilterBar(MarketFilters(), view(MarketFilters()), {}, {}, {})
                MarketGrid(view(MarketFilters()), MarketPager.State(), actions(true), avm, nav, rememberLazyGridState(), PaddingValues(5.dp)) {}
            }
        }
    }

    @Test
    fun nothingFits() {
        renderBoth("no-match", 700) { avm, nav ->
            Column {
                MarketFilterBar(narrow, view(narrow), {}, {}, {})
                MarketGrid(view(narrow), MarketPager.State(isExhausted = true), actions(false), avm, nav, rememberLazyGridState(), PaddingValues(5.dp)) {}
            }
        }
    }

    @Test
    fun filterForm() = renderBoth("filters", 1500) { _, _ -> MarketFilterForm(narrow, view(narrow), false, {}, {}) }

    @Test
    fun shopTabAndSaved() {
        renderBoth("shop", 800) { avm, nav -> TabShop(ProfileShop(forSale = shelf.take(2), sold = shelf.takeLast(1)), avm, nav) }
        renderBoth("saved-empty", 500) { avm, nav -> SavedProducts(emptyList(), avm, nav) }
    }

    @Test
    fun reviews() {
        val product = Address(ClassifiedsEvent.KIND, "01".repeat(32), "browse-0")
        val earlier = Address(ClassifiedsEvent.KIND, "01".repeat(32), "older")

        fun review(
            author: Int,
            about: Address,
            thumb: String,
            text: String,
        ) = ProductReviewEvent(
            author.toString().padStart(64, 'c'),
            author.toString(16).padStart(64, 'a'),
            1_792_000_000L + author,
            arrayOf(arrayOf("d", ReviewSubject.Product(about).toDTag()), arrayOf("rating", thumb, "thumb"), arrayOf("rating", "0.8", "quality"), arrayOf("rating", "0.6", "delivery")),
            text,
            "22".repeat(64),
        )
        val events = listOf(review(1, product, "1", "Holds a lot of coffee. The glaze is even and it came well packed."), review(2, product, "0", "Arrived chipped."), review(3, earlier, "1", "Good, but this was the older one."))
        val board = ReviewBoard.of(events, ReviewSubject.Product(product), listOf(earlier), isTrusted = { it.endsWith("1") })
        assertTrue(board.reviews.size == 3)
        renderBoth("reviews", 900) { avm, nav -> ReviewSection("Product reviews", "Review this product", board, false, {}, avm, nav) }
        renderBoth("review-form", 900) { _, _ -> Column { ReviewForm(ReviewDraft(isPositive = true, stars = mapOf("quality" to 4)), {}) } }
    }

    private fun renderBoth(
        name: String,
        heightDp: Int,
        content: @Composable (AccountViewModel, INav) -> Unit,
    ) {
        render("$name-phone", 420, heightDp, content)
        render("$name-wide", 1100, heightDp, content)
    }

    private fun render(
        name: String,
        widthDp: Int,
        heightDp: Int,
        content: @Composable (AccountViewModel, INav) -> Unit,
    ) {
        val nav = mockk<INav>(relaxed = true)
        val density = 1.5f
        val scene =
            ImageComposeScene(width = (widthDp * 2 * density).toInt(), height = (heightDp * density).toInt(), density = Density(density)) {
                ThemeComparisonRow {
                    Column(Modifier.padding(8.dp).fillMaxWidth()) { content(mockAccountViewModel(), nav) }
                }
            }
        try {
            var image = scene.render(0)
            repeat(SETTLE_FRAMES) { frame ->
                Thread.sleep(FRAME_MILLIS)
                image = scene.render((frame + 1) * FRAME_MILLIS * 1_000_000L)
            }
            File(outDir, "$name.png").writeBytes((image.encodeToData(EncodedImageFormat.PNG) ?: error("could not encode")).bytes)
            val pixels = image.peekPixels() ?: error("no pixels")
            val distinct = HashSet<Int>()
            for (y in 0 until image.height step 7) for (x in 0 until image.width step 7) distinct += pixels.getColor(x, y)
            assertTrue(distinct.size > 20, "$name rendered almost nothing (${distinct.size} colours)")
        } finally {
            scene.close()
        }
    }

    private companion object {
        const val SETTLE_FRAMES = 20
        const val FRAME_MILLIS = 80L
    }
}
