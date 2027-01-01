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

import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.feeds.FeedContentState
import com.vitorpamplona.amethyst.commons.feeds.FeedState
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.TopFilter
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.MarketFilters
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.MarketRelayChoice
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.MarketView
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.ListingFeedEmpty
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.browse.MarketFilterBar
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.browse.MarketFilterSheet
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.browse.MarketGrid
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.browse.MarketGridActions
import com.vitorpamplona.amethyst.commons.ui.components.CrossfadeIfEnabled
import com.vitorpamplona.amethyst.commons.ui.components.keyboardScrollable
import com.vitorpamplona.amethyst.commons.ui.feeds.FeedError
import com.vitorpamplona.amethyst.commons.ui.feeds.LoadingFeed
import com.vitorpamplona.amethyst.commons.ui.feeds.PrefetchFeedMedia
import com.vitorpamplona.amethyst.commons.ui.layouts.rememberFeedContentPadding
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.theme.FeedPadding
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.flow.drop

/** The marketplace's search, filters and saved list, under its top bar. */
@Composable
fun MarketplaceFilters(
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val marketplace = accountViewModel.feedStates.marketplace
    val filters by marketplace.filters.collectAsStateWithLifecycle()
    val view by marketplace.view.collectAsStateWithLifecycle()
    var isOpen by rememberSaveable { mutableStateOf(false) }

    MarketFilterBar(filters, view, marketplace::update, onOpenFilters = { isOpen = true }, onOpenSaved = { nav.nav(Route.SavedProducts) })

    if (isOpen) {
        val device by accountViewModel.account.marketStore.flow
            .collectAsStateWithLifecycle()
        MarketFilterSheet(
            filters = filters,
            view = view,
            usesMarketRelays = device.relays == MarketRelayChoice.ON,
            onChange = marketplace::update,
            onUseMarketRelays = accountViewModel::useMarketRelays,
            onDismiss = { isOpen = false },
        )
    }
}

private fun AccountViewModel.useMarketRelays(yes: Boolean) {
    launchSigner { account.marketStore.update { it.copy(relays = if (yes) MarketRelayChoice.ON else MarketRelayChoice.OFF) } }
}

@Composable
fun RenderProductsFeed(
    feedContentState: FeedContentState,
    gridState: LazyGridState,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val marketplace = accountViewModel.feedStates.marketplace
    LaunchedEffect(marketplace) { marketplace.keepFilled() }
    LaunchedEffect(marketplace) { marketplace.keepShippingKnown() }

    val feedState by feedContentState.feedContent.collectAsStateWithLifecycle()

    CrossfadeIfEnabled(
        targetState = feedState,
        animationSpec = tween(durationMillis = 100),
        label = "RenderProductsFeed",
    ) { state ->
        when (state) {
            is FeedState.Empty -> Marketplace(feedContentState, gridState, accountViewModel, nav)
            is FeedState.FeedError -> FeedError(state.errorMessage, feedContentState::invalidateData)
            is FeedState.Loaded -> Marketplace(feedContentState, gridState, accountViewModel, nav)
            is FeedState.Loading -> LoadingFeed()
        }
    }
}

@Composable
private fun Marketplace(
    feedContentState: FeedContentState,
    gridState: LazyGridState,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val account = accountViewModel.account
    val marketplace = accountViewModel.feedStates.marketplace
    val view by marketplace.view.collectAsStateWithLifecycle()
    val paging by marketplace.paging.collectAsStateWithLifecycle()
    val device by account.marketStore.flow.collectAsStateWithLifecycle()
    val isUnasked = device.relays == MarketRelayChoice.UNASKED
    PrefetchFeedMedia(gridState, remember(view.tiles) { view.tiles.map { it.note }.toImmutableList() }, accountViewModel)
    val actions =
        remember(marketplace, accountViewModel, isUnasked) {
            MarketGridActions(
                onChange = marketplace::update,
                onLookFurther = marketplace::lookFurther,
                onScrolledTo = marketplace::scrolledTo,
                onMarketRelays = if (isUnasked) accountViewModel::useMarketRelays else null,
            )
        }
    StartAtTop(marketplace.filters.collectAsStateWithLifecycle().value, view, gridState)
    MarketGrid(
        view = view,
        paging = paging,
        actions = actions,
        accountViewModel = accountViewModel,
        nav = nav,
        state = gridState,
        contentPadding = rememberFeedContentPadding(FeedPadding),
        modifier = Modifier.keyboardScrollable(gridState),
    ) {
        val filter by account.settings.defaultProductsFollowList.collectAsStateWithLifecycle()
        ListingFeedEmpty(
            filter = filter,
            onShowAll = { account.settings.changeDefaultProductsFollowList(TopFilter.Global) },
            onRefresh = feedContentState::invalidateData,
        )
    }
}

/**
 * A changed filter or search is read from its first result. Results load one relay at a time and the
 * grid holds on to the tile it shows, so better ones would land above the fold unseen: the top is
 * kept until the reader scrolls.
 */
@Composable
internal fun StartAtTop(
    filters: MarketFilters,
    view: MarketView,
    state: LazyGridState,
) {
    var shown by remember(state) { mutableStateOf(filters) }
    // Where the grid opens. Not canScrollBackward: until the grid is measured it says no, also of one
    // the reader left far down and has come back to.
    var staysAtTop by remember(state) { mutableStateOf(state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0) }
    LaunchedEffect(state) {
        snapshotFlow { state.isScrollInProgress }.drop(1).collect { isScrolling -> staysAtTop = !isScrolling && !state.canScrollBackward }
    }
    LaunchedEffect(filters, view, state) {
        if (shown != filters) {
            shown = filters
            staysAtTop = true
        }
        if (staysAtTop) state.requestScrollToItem(0)
    }
}
