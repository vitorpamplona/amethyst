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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.bounties

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.catallax.dal.BountiesOpenFeedFilter
import com.vitorpamplona.amethyst.commons.catallax.dal.BountiesSort
import com.vitorpamplona.amethyst.commons.feeds.FeedContentState
import com.vitorpamplona.amethyst.commons.model.navigation.BountiesTab
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.bounties_empty_arbiters
import com.vitorpamplona.amethyst.commons.resources.bounties_empty_mine
import com.vitorpamplona.amethyst.commons.resources.bounties_empty_open
import com.vitorpamplona.amethyst.commons.resources.bounties_tab_arbiters
import com.vitorpamplona.amethyst.commons.resources.bounties_tab_mine
import com.vitorpamplona.amethyst.commons.resources.bounties_tab_open
import com.vitorpamplona.amethyst.commons.resources.catallax_sort_deadline
import com.vitorpamplona.amethyst.commons.resources.catallax_sort_newest
import com.vitorpamplona.amethyst.commons.resources.catallax_sort_reward
import com.vitorpamplona.amethyst.commons.ui.components.keyboardTabs
import com.vitorpamplona.amethyst.commons.ui.feeds.PagerStateKeys
import com.vitorpamplona.amethyst.commons.ui.feeds.RefresheableBox
import com.vitorpamplona.amethyst.commons.ui.feeds.RenderFeedContentState
import com.vitorpamplona.amethyst.commons.ui.feeds.SaveableFeedContentState
import com.vitorpamplona.amethyst.commons.ui.feeds.ScrollStateKeys
import com.vitorpamplona.amethyst.commons.ui.feeds.WatchLifecycleAndUpdateModel
import com.vitorpamplona.amethyst.commons.ui.feeds.rememberForeverPagerState
import com.vitorpamplona.amethyst.commons.ui.layouts.DisappearingScaffold
import com.vitorpamplona.amethyst.commons.ui.navigation.bottombars.FabBottomBarPadded
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.platform.AppBottomBar
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.bounties.datasource.BountiesFilterAssemblerSubscription
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.TabRowHeight
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource

/**
 * The Catallax bounties hub: open task proposals, the user's own contract work and the arbiter
 * services, as three tabs over one subscription. Each card renders through `NoteCompose`.
 */
@Composable
fun BountiesScreen(
    initialTab: BountiesTab?,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val open = accountViewModel.feedStates.bountiesOpenFeed
    val mine = accountViewModel.feedStates.bountiesMineFeed
    val arbiters = accountViewModel.feedStates.bountiesArbitersFeed

    WatchAccountForBountiesScreen(open, arbiters, accountViewModel)
    // One subscription fills all three tabs, and the cache keeps a note only while a feed holds
    // it: wake every tab's feed now, or the arbiter services that land before the Arbiters tab
    // is first shown are dropped and the tab stays empty.
    LaunchedEffect(open, mine, arbiters) {
        open.activate()
        mine.activate()
        arbiters.activate()
    }
    BountiesFilterAssemblerSubscription(accountViewModel)

    val tabs = BountiesTab.entries
    val pagerState = rememberForeverPagerState(key = PagerStateKeys.BOUNTIES_SCREEN) { tabs.size }

    LaunchedEffect(initialTab) {
        initialTab?.let { pagerState.scrollToPage(tabs.indexOf(it)) }
    }

    DisappearingScaffold(
        isInvertedLayout = false,
        topBar = {
            Column {
                BountiesTopBar(accountViewModel, nav)
                BountiesTabRow(tabs, pagerState)
                if (tabs[pagerState.currentPage] == BountiesTab.OPEN) BountiesSortRow(open)
            }
        },
        bottomBar = {
            val selfRoute = Route.Bounties(initialTab)
            AppBottomBar(selfRoute, nav, accountViewModel) { route ->
                if (route == selfRoute) {
                    when (tabs[pagerState.currentPage]) {
                        BountiesTab.OPEN -> open.sendToTop()
                        BountiesTab.MINE -> mine.sendToTop()
                        BountiesTab.ARBITERS -> arbiters.sendToTop()
                    }
                } else {
                    nav.navBottomBar(route)
                }
            }
        },
        floatingButton = {
            FabBottomBarPadded(nav) {
                if (tabs[pagerState.currentPage] == BountiesTab.ARBITERS) {
                    NewArbiterServiceButton(nav)
                } else {
                    NewBountyButton(nav)
                }
            }
        },
        accountViewModel = accountViewModel,
    ) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize().keyboardTabs(pagerState),
        ) { page ->
            when (tabs[page]) {
                BountiesTab.OPEN -> {
                    BountiesListTab(open, ScrollStateKeys.BOUNTIES_OPEN, "BountiesOpenFeed", stringRes(Res.string.bounties_empty_open), accountViewModel, nav)
                }

                BountiesTab.MINE -> {
                    BountiesListTab(mine, ScrollStateKeys.BOUNTIES_MINE, "BountiesMineFeed", stringRes(Res.string.bounties_empty_mine), accountViewModel, nav)
                }

                BountiesTab.ARBITERS -> {
                    BountiesListTab(arbiters, ScrollStateKeys.BOUNTIES_ARBITERS, "BountiesArbitersFeed", stringRes(Res.string.bounties_empty_arbiters), accountViewModel, nav)
                }
            }
        }
    }
}

@Composable
private fun BountiesTabRow(
    tabs: List<BountiesTab>,
    pagerState: PagerState,
) {
    val scope = rememberCoroutineScope()

    SecondaryTabRow(
        containerColor = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
        modifier = TabRowHeight,
        selectedTabIndex = pagerState.currentPage,
    ) {
        tabs.forEachIndexed { index, tab ->
            Tab(
                selected = pagerState.currentPage == index,
                text = { Text(stringRes(tab.labelRes())) },
                onClick = { scope.launch { pagerState.animateScrollToPage(index) } },
            )
        }
    }
}

private fun BountiesTab.labelRes() =
    when (this) {
        BountiesTab.OPEN -> Res.string.bounties_tab_open
        BountiesTab.MINE -> Res.string.bounties_tab_mine
        BountiesTab.ARBITERS -> Res.string.bounties_tab_arbiters
    }

@Composable
private fun BountiesListTab(
    feedContentState: FeedContentState,
    scrollStateKey: String,
    routeForLastRead: String,
    emptyMessage: String,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    WatchLifecycleAndUpdateModel(feedContentState)

    RefresheableBox(feedContentState, true) {
        SaveableFeedContentState(feedContentState, scrollStateKey = scrollStateKey) { listState ->
            RenderFeedContentState(
                feedContentState = feedContentState,
                accountViewModel = accountViewModel,
                listState = listState,
                nav = nav,
                routeForLastRead = routeForLastRead,
                onEmpty = { BountiesEmpty(emptyMessage) },
            )
        }
    }
}

/** Newest, highest reward or due soonest: the three ways a worker scans for work. */
@Composable
private fun BountiesSortRow(feed: FeedContentState) {
    val filter = feed.localFilter as? BountiesOpenFeedFilter ?: return
    var selected by remember { mutableStateOf(filter.sortBy) }
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BountiesSort.entries.forEach { sort ->
            FilterChip(
                selected = selected == sort,
                onClick = {
                    selected = sort
                    filter.sortBy = sort
                    feed.checkKeysInvalidateDataAndSendToTop()
                },
                label = { Text(stringRes(sort.label())) },
            )
        }
    }
}

private fun BountiesSort.label(): StringResource =
    when (this) {
        BountiesSort.NEWEST -> Res.string.catallax_sort_newest
        BountiesSort.REWARD -> Res.string.catallax_sort_reward
        BountiesSort.DEADLINE -> Res.string.catallax_sort_deadline
    }

@Composable
private fun BountiesEmpty(message: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun WatchAccountForBountiesScreen(
    open: FeedContentState,
    arbiters: FeedContentState,
    accountViewModel: AccountViewModel,
) {
    val listState by accountViewModel.account.liveBountiesFollowLists.collectAsStateWithLifecycle()
    val hiddenUsers by accountViewModel.account.hiddenUsers.flow
        .collectAsStateWithLifecycle()

    LaunchedEffect(accountViewModel, listState, hiddenUsers) {
        open.checkKeysInvalidateDataAndSendToTop()
        arbiters.checkKeysInvalidateDataAndSendToTop()
    }
}
