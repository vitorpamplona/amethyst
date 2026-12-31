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
package com.vitorpamplona.amethyst.commons.ui.screen

import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import com.vitorpamplona.amethyst.commons.feeds.FeedContentState
import com.vitorpamplona.amethyst.commons.feeds.FeedState
import com.vitorpamplona.amethyst.commons.ui.components.CrossfadeIfEnabled
import com.vitorpamplona.amethyst.commons.ui.components.keyboardVerticalScroll
import com.vitorpamplona.amethyst.commons.ui.feeds.FeedEmpty
import com.vitorpamplona.amethyst.commons.ui.feeds.FeedError
import com.vitorpamplona.amethyst.commons.ui.feeds.FeedLoaded
import com.vitorpamplona.amethyst.commons.ui.feeds.LoadingFeed
import com.vitorpamplona.amethyst.commons.ui.feeds.PrefetchLoadedFeedMedia
import com.vitorpamplona.amethyst.commons.ui.feeds.RefresheableBox
import com.vitorpamplona.amethyst.commons.ui.feeds.StickToTopOnPrepend
import com.vitorpamplona.amethyst.commons.ui.feeds.WatchScrollToTop
import com.vitorpamplona.amethyst.commons.ui.feeds.rememberForeverLazyGridState
import com.vitorpamplona.amethyst.commons.ui.feeds.rememberForeverLazyListState
import com.vitorpamplona.amethyst.commons.ui.layouts.rememberFeedContentPadding
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.state.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.ui.theme.FeedPadding
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.amethyst.commons.viewmodels.FeedViewModel

@Composable
fun RefresheableFeedView(
    viewModel: FeedViewModel,
    routeForLastRead: String?,
    enablePullRefresh: Boolean = true,
    scrollStateKey: String? = null,
    accountViewModel: AccountViewModel,
    nav: INav,
    // Drawn first, in every state: as the list's first item once loaded (a custom [onLoaded] places
    // it itself), above the empty, error and loading states before. The feeds' inline composers.
    header: (@Composable () -> Unit)? = null,
    onLoaded: (@Composable (FeedState.Loaded, LazyListState) -> Unit)? = null,
) {
    RefresheableBox(viewModel, enablePullRefresh) {
        SaveableFeedState(viewModel.feedState, scrollStateKey) { listState ->
            if (onLoaded != null) {
                RenderFeedState(
                    viewModel,
                    accountViewModel,
                    listState,
                    nav,
                    routeForLastRead,
                    header = header,
                    onLoaded = { onLoaded(it, listState) },
                )
            } else {
                RenderFeedState(viewModel, accountViewModel, listState, nav, routeForLastRead, header = header)
            }
        }
    }
}

@Composable
fun SaveableFeedState(
    feedContentState: FeedContentState,
    scrollStateKey: String? = null,
    content: @Composable (LazyListState) -> Unit,
) {
    val listState =
        if (scrollStateKey != null) {
            rememberForeverLazyListState(scrollStateKey)
        } else {
            rememberLazyListState()
        }

    WatchScrollToTop(feedContentState, listState)
    StickToTopOnPrepend(feedContentState, listState)

    content(listState)
}

@Composable
fun SaveableGridFeedState(
    viewModel: FeedViewModel,
    scrollStateKey: String? = null,
    content: @Composable (LazyGridState) -> Unit,
) {
    val gridState =
        if (scrollStateKey != null) {
            rememberForeverLazyGridState(scrollStateKey)
        } else {
            rememberLazyGridState()
        }

    WatchScrollToTop(viewModel.feedState, gridState)
    StickToTopOnPrepend(viewModel.feedState, gridState)

    content(gridState)
}

@Composable
fun RenderFeedState(
    viewModel: FeedViewModel,
    accountViewModel: AccountViewModel,
    listState: LazyListState,
    nav: INav,
    routeForLastRead: String?,
    // Above the empty, error and loading states, and the default list's first item; a custom
    // [onLoaded] places it itself.
    header: (@Composable () -> Unit)? = null,
    // Null draws the feed as note cards (FeedLoaded).
    onLoaded: (@Composable (FeedState.Loaded) -> Unit)? = null,
    onEmpty: @Composable () -> Unit = { FeedEmpty { viewModel.invalidateData() } },
    onError: @Composable (String) -> Unit = { FeedError(it) { viewModel.invalidateData() } },
    onLoading: @Composable () -> Unit = { LoadingFeed() },
    // The prefetch decodes at the note's content width: right for note cards, the default renderer.
    prefetchAtNoteWidth: Boolean = onLoaded == null,
) {
    val feedState by viewModel.feedState.feedContent.collectAsStateWithLifecycle()

    CrossfadeIfEnabled(
        targetState = feedState,
        animationSpec = tween(durationMillis = 100),
    ) { state ->
        when (state) {
            is FeedState.Empty -> {
                WithFeedHeader(header) { onEmpty() }
            }

            is FeedState.FeedError -> {
                WithFeedHeader(header) { onError(state.errorMessage) }
            }

            is FeedState.Loaded -> {
                PrefetchLoadedFeedMedia(state, listState, accountViewModel, mediaAtNoteWidth = prefetchAtNoteWidth)
                if (onLoaded != null) onLoaded(state) else FeedLoaded(state, listState, routeForLastRead, accountViewModel, nav, header = header)
            }

            is FeedState.Loading -> {
                WithFeedHeader(header) { onLoading() }
            }
        }
    }
}

/**
 * [header] above a feed state that is not a list yet (empty, error, loading), where the list's
 * first item would be: under the bars, as wide as the feed. [content] takes the rest.
 */
@Composable
fun WithFeedHeader(
    header: (@Composable () -> Unit)?,
    content: @Composable () -> Unit,
) {
    if (header == null) {
        content()
        return
    }
    val padding = rememberFeedContentPadding(FeedPadding)
    val layoutDirection = LocalLayoutDirection.current
    Column(Modifier.fillMaxSize()) {
        // Unweighted, so it takes its height and the state gets the rest; it scrolls when taller.
        Column(
            Modifier
                .keyboardVerticalScroll(rememberScrollState())
                .padding(
                    start = padding.calculateStartPadding(layoutDirection),
                    top = padding.calculateTopPadding(),
                    end = padding.calculateEndPadding(layoutDirection),
                ),
        ) {
            header()
        }
        Box(Modifier.weight(1f)) { content() }
    }
}
