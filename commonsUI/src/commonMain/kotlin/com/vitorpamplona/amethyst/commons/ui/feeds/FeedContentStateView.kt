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
package com.vitorpamplona.amethyst.commons.ui.feeds

import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import com.vitorpamplona.amethyst.commons.feeds.FeedContentState
import com.vitorpamplona.amethyst.commons.feeds.FeedState
import com.vitorpamplona.amethyst.commons.ui.components.CrossfadeIfEnabled
import com.vitorpamplona.amethyst.commons.ui.feeds.FeedEmpty
import com.vitorpamplona.amethyst.commons.ui.feeds.FeedError
import com.vitorpamplona.amethyst.commons.ui.feeds.LoadingFeed
import com.vitorpamplona.amethyst.commons.ui.feeds.RefresheableBox
import com.vitorpamplona.amethyst.commons.ui.feeds.StickToTopOnPrepend
import com.vitorpamplona.amethyst.commons.ui.feeds.WatchScrollToTop
import com.vitorpamplona.amethyst.commons.ui.feeds.rememberForeverLazyGridState
import com.vitorpamplona.amethyst.commons.ui.feeds.rememberForeverLazyListState
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.state.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel

@Composable
fun RefresheableFeedContentStateView(
    feedContentState: FeedContentState,
    routeForLastRead: String?,
    enablePullRefresh: Boolean = true,
    scrollStateKey: String? = null,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    RefresheableBox(feedContentState, enablePullRefresh) {
        SaveableFeedContentState(feedContentState, scrollStateKey) { listState ->
            RenderFeedContentState(feedContentState, accountViewModel, listState, nav, routeForLastRead)
        }
    }
}

@Composable
fun SaveableFeedContentState(
    feedContentState: FeedContentState,
    scrollStateKey: String? = null,
    // Composes a screen of items ahead (rememberForeverLazyListState): only for a list whose items
    // sit in a FirstShownItem.
    cacheAhead: Boolean = false,
    content: @Composable (LazyListState) -> Unit,
) {
    val listState =
        if (scrollStateKey != null) {
            rememberForeverLazyListState(scrollStateKey, cacheAhead = cacheAhead)
        } else {
            rememberLazyListState()
        }

    WatchScrollToTop(feedContentState, listState)
    StickToTopOnPrepend(feedContentState, listState)

    content(listState)
}

@Composable
fun SaveableGridFeedContentState(
    feedContentState: FeedContentState,
    scrollStateKey: String? = null,
    content: @Composable (LazyGridState) -> Unit,
) {
    val gridState =
        if (scrollStateKey != null) {
            rememberForeverLazyGridState(scrollStateKey)
        } else {
            rememberLazyGridState()
        }

    WatchScrollToTop(feedContentState, gridState)
    StickToTopOnPrepend(feedContentState, gridState)

    content(gridState)
}

@Composable
fun RenderFeedContentState(
    feedContentState: FeedContentState,
    accountViewModel: AccountViewModel,
    listState: LazyListState,
    nav: INav,
    routeForLastRead: String?,
    // Null draws the feed as note cards (FeedLoaded).
    onLoaded: (@Composable (FeedState.Loaded) -> Unit)? = null,
    onEmpty: @Composable () -> Unit = { FeedEmpty(feedContentState::invalidateData) },
    onError: @Composable (String) -> Unit = { FeedError(it, feedContentState::invalidateData) },
    onLoading: @Composable () -> Unit = { LoadingFeed() },
    // The prefetch decodes at the note's content width: right for note cards, the default renderer.
    prefetchAtNoteWidth: Boolean = onLoaded == null,
) {
    val feedState by feedContentState.feedContent.collectAsStateWithLifecycle()

    CrossfadeIfEnabled(
        targetState = feedState,
        animationSpec = tween(durationMillis = 100),
    ) { state ->
        when (state) {
            is FeedState.Empty -> {
                onEmpty()
            }

            is FeedState.FeedError -> {
                onError(state.errorMessage)
            }

            is FeedState.Loaded -> {
                PrefetchLoadedFeedMedia(state, listState, accountViewModel, mediaAtNoteWidth = prefetchAtNoteWidth)
                if (onLoaded != null) onLoaded(state) else FeedLoaded(state, listState, routeForLastRead, accountViewModel, nav)
            }

            is FeedState.Loading -> {
                onLoading()
            }
        }
    }
}
