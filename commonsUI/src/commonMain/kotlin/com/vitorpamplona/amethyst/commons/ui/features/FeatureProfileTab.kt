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
package com.vitorpamplona.amethyst.commons.ui.features

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import com.vitorpamplona.amethyst.commons.feeds.FeedContentState
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel

/**
 * A tab a feature adds to a user's profile ([AmethystUiFeature.rememberProfileTabs]), made once per
 * profile screen and holding that screen's state for the tab.
 */
@Stable
interface FeatureProfileTab {
    /** Unique among the profile's tabs: the pager keys its page with it. */
    val key: String

    /** The feeds the profile's relay subscription fills for this tab while the screen lives. */
    val feeds: List<FeedContentState> get() = emptyList()

    /** Keeps the tab's data current while the profile screen is shown (lifecycle, invalidation). */
    @Composable
    fun Watch() {}

    /** Whether the tab shows now: most features show theirs only once its feed found something. */
    @Composable
    fun isVisible(): Boolean = true

    @Composable
    fun Title()

    @Composable
    fun Page(
        accountViewModel: AccountViewModel,
        nav: INav,
    )
}
