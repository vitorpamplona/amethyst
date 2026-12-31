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

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextReplacement
import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.TopFilter
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.amethyst.commons.viewmodels.mockAccountViewModel
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.tags.PriceTag
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.Rule
import org.junit.rules.ExternalResource
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class ListingPageUiTest {
    /**
     * The seller's profile collects on `Dispatchers.Main`, which this module's tests do not have. A
     * rule around [compose], whose scene still needs it while it closes.
     */
    @get:Rule(order = 0)
    val mainDispatcher =
        object : ExternalResource() {
            override fun before() = Dispatchers.setMain(Dispatchers.Unconfined)

            override fun after() = Dispatchers.resetMain()
        }

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private val seller = "c1".repeat(32)
    private val routes = mutableListOf<suspend () -> Route?>()
    private val nav = mockk<INav>(relaxed = true) { every { nav(capture(routes)) } returns Unit }

    private fun listing(): AddressableNote {
        val event = ClassifiedsEvent("c2".repeat(32), seller, 1_700_000_000L, arrayOf(arrayOf("d", "mug"), arrayOf("title", "Mug"), arrayOf("price", "10", "USD")), "", "22".repeat(64))
        LocalCache.justConsume(event, null, true)
        return LocalCache.getOrCreateAddressableNote(event.address())
    }

    private fun show(content: @Composable (AccountViewModel) -> Unit) {
        compose.setContent { AmethystPreviewTheme(dark = false) { content(mockAccountViewModel()) } }
        compose.waitForIdle()
    }

    @Test
    fun theChatGetsWhatTheShopperTyped() {
        val note = listing()
        show { WriteToSeller(note, it, nav) }
        compose.onNodeWithText("Hi there", substring = true).assertIsDisplayed()
        compose.onNode(hasSetTextAction()).performTextReplacement("Do you ship to Lisbon? ")
        compose.onNodeWithText("Continue in chat").performClick()
        val room = runBlocking { routes.single()() } as Route.Room
        assertEquals(note.toNostrUri() + "\n\nDo you ship to Lisbon?", room.message)
    }

    @Test
    fun anEmptyMessageGoesNowhere() {
        val note = listing()
        show { WriteToSeller(note, it, nav) }
        compose.onNode(hasSetTextAction()).performTextClearance()
        compose.onNodeWithText("Continue in chat").assertIsNotEnabled()
    }

    @Test
    fun aPriceIsExactAndSaysWhatItIsFor() {
        show { ListingPrice(PriceTag("149999", "SAT", "monthly")) }
        compose.onNodeWithText("149,999 sats / month").assertIsDisplayed()
    }

    @Test
    fun anEmptyFilterOffersEverything() {
        var shownAll = 0
        show { ListingFeedEmpty(TopFilter.AroundMe, onShowAll = { shownAll++ }, onRefresh = {}) }
        compose.onNodeWithText("Show all products").performClick()
        assertEquals(1, shownAll)
    }

    @Test
    fun withEverythingChosenItOnlyLooksAgain() {
        var refreshed = 0
        show { ListingFeedEmpty(TopFilter.Global, onShowAll = {}, onRefresh = { refreshed++ }) }
        compose.onNodeWithText("Show all products").assertDoesNotExist()
        compose.onNodeWithText("Refresh").performClick()
        assertEquals(1, refreshed)
    }
}
