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
import com.vitorpamplona.amethyst.commons.feeds.FeedContentState
import com.vitorpamplona.amethyst.commons.model.navigation.NavBarItem
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.nip99Classifieds.MarketplaceFeature
import com.vitorpamplona.amethyst.commons.nip99Classifieds.MarketplaceFeeds
import com.vitorpamplona.amethyst.commons.ui.features.AmethystUiFeature
import com.vitorpamplona.amethyst.commons.ui.features.FeatureKindSlots
import com.vitorpamplona.amethyst.commons.ui.features.NoteKindRenderers
import com.vitorpamplona.amethyst.commons.ui.features.discoverCard
import com.vitorpamplona.amethyst.commons.ui.features.noteCard
import com.vitorpamplona.amethyst.commons.ui.features.threadHeader
import com.vitorpamplona.amethyst.commons.ui.features.threadPage
import com.vitorpamplona.amethyst.commons.ui.navigation.host.ComposerSize
import com.vitorpamplona.amethyst.commons.ui.navigation.host.NavDestinations
import com.vitorpamplona.amethyst.commons.ui.navigation.host.composableFromEnd
import com.vitorpamplona.amethyst.commons.ui.navigation.host.composerArgs
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderClassifieds
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.discover.nip99Classifieds.NewProductScreen
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.discover.nip99Classifieds.RenderClassifiedsThumb
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.products.ProductsScreen
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.products.datasource.ProductsFilterAssemblerSubscription
import com.vitorpamplona.amethyst.commons.viewmodels.AccountFeedContentStates
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.collection.ProductCollectionEvent
import com.vitorpamplona.quartz.nip99Classifieds.review.ProductReviewEvent
import com.vitorpamplona.quartz.nip99Classifieds.shipping.ShippingOptionEvent

/**
 * The marketplace in the shared shell: the Marketplace screen and the new-listing form, the
 * classifieds and Open Markets feed cards, a listing's thread header and a collection's page, the
 * Discover grid's listing thumbnail and new-listing button, and the Marketplace tab's preload.
 */
object MarketplaceUiFeature : AmethystUiFeature {
    override val headless = MarketplaceFeature

    override fun NavDestinations.destinations(accountViewModel: AccountViewModel) {
        composableFromEnd<Route.Products> { ProductsScreen(accountViewModel, nav) }
        composerArgs<Route.NewProduct>(ComposerSize.FORM) {
            NewProductScreen(
                message = it.message,
                attachment = it.attachment,
                quoteId = it.quote,
                draftId = it.draft,
                accountViewModel,
                nav,
            )
        }
    }

    override fun NoteKindRenderers.noteCards() {
        noteCard<ClassifiedsEvent> { args ->
            (args.baseNote.event as? ClassifiedsEvent)?.let { RenderClassifieds(it, args.baseNote, args.accountViewModel, args.nav) }
        }
        // Open Markets, around the NIP-99 listings.
        noteCard<ProductCollectionEvent> { RenderProductCollection(it.baseNote, it.makeItShort, it.accountViewModel, it.nav) }
        noteCard<ShippingOptionEvent> { RenderShippingOption(it.baseNote, it.makeItShort, it.accountViewModel, it.nav) }
        noteCard<ProductReviewEvent> {
            RenderProductReview(it.baseNote, it.makeItShort, it.canPreview, it.quotesLeft, it.backgroundColor, it.accountViewModel, it.nav)
        }
    }

    override fun FeatureKindSlots.kindSlots() {
        threadHeader<ClassifiedsEvent> { note, accountViewModel, nav ->
            (note.event as? ClassifiedsEvent)?.let { RenderClassifiedsReaderForThread(it, note, accountViewModel, nav) }
        }
        // The collection's page: more of its products and shipping than a feed card.
        threadPage<ProductCollectionEvent> { note, accountViewModel, nav -> RenderProductCollection(note, false, accountViewModel, nav, isPage = true) }
        discoverCard<ClassifiedsEvent> { note, accountViewModel, nav -> RenderClassifiedsThumb(note, accountViewModel, nav) }
    }

    @Composable
    override fun DiscoverTabButton(
        kind: Int,
        nav: INav,
    ) {
        if (kind == ClassifiedsEvent.KIND) NewProductButton(nav)
    }

    override fun ownsNavBarItem(item: NavBarItem) = item == NavBarItem.PRODUCTS

    @Composable
    override fun Preload(
        item: NavBarItem,
        accountViewModel: AccountViewModel,
    ) {
        ProductsFilterAssemblerSubscription(accountViewModel)
    }

    override fun feedsShownBy(
        item: NavBarItem,
        states: AccountFeedContentStates,
    ): List<FeedContentState> = listOf(states.feature<MarketplaceFeeds>().products)
}
