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
import com.vitorpamplona.amethyst.commons.features.AmethystFeature
import com.vitorpamplona.amethyst.commons.features.AmethystFeatures
import com.vitorpamplona.amethyst.commons.feeds.FeedContentState
import com.vitorpamplona.amethyst.commons.model.navigation.NavBarItem
import com.vitorpamplona.amethyst.commons.ui.navigation.host.NavDestinations
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.viewmodels.AccountFeedContentStates
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import kotlin.concurrent.Volatile

/**
 * The Compose half of a feature module (`:feature:<name>UI`): what it adds to the shared shell.
 * Each hook defaults to nothing, so a feature implements only the ones it has.
 *
 * The shell never imports a feature: `AmethystApp` registers the installed features' screens after
 * the shared ones, `RenderNoteRow` asks [NoteKindRenderers] before its own kinds, and the bottom bar
 * asks each feature whether it preloads an item.
 */
interface AmethystUiFeature {
    /** The headless half, installed with this one; null when the feature has none. */
    val headless: AmethystFeature? get() = null

    /** Registers this feature's screens. */
    fun NavDestinations.destinations(accountViewModel: AccountViewModel) {}

    /** Registers this feature's feed cards, with [noteCard]. */
    fun NoteKindRenderers.noteCards() {}

    /** Whether [item], pinned to the bottom bar, is this feature's: then [Preload] and [feedsShownBy] are asked. */
    fun ownsNavBarItem(item: NavBarItem): Boolean = false

    /** Starts the relay subscription that preloads [item]'s feed while it is pinned. */
    @Composable
    fun Preload(
        item: NavBarItem,
        accountViewModel: AccountViewModel,
    ) {}

    /** The feeds [item]'s screen shows, built as soon as it is pinned. */
    fun feedsShownBy(
        item: NavBarItem,
        states: AccountFeedContentStates,
    ): List<FeedContentState> = emptyList()

    /** Drawn above a place's feed (`GeoHashScreen`), e.g. geocaching's "N caches here" chip. Nothing by default. */
    @Composable
    fun GeohashFeedHeader(
        geohash: String,
        accountViewModel: AccountViewModel,
        nav: INav,
    ) {}

    /** Registers this feature's thread headers and pages and Discover cards, with [threadHeader], [threadPage] and [discoverCard]. */
    fun FeatureKindSlots.kindSlots() {}

    /** The floating button over the Discover tab that lists events of [kind]; nothing when the tab is not this feature's. */
    @Composable
    fun DiscoverTabButton(
        kind: Int,
        nav: INav,
    ) {}
}

/**
 * The UI features installed in this process, and through them the headless ones
 * ([AmethystFeatures]). Each front end calls [install] with every feature at start-up, before it
 * builds the relay coordinator, loads an account or composes the app.
 */
object AmethystUiFeatures {
    @Volatile
    private var installed: List<AmethystUiFeature> = emptyList()

    val all: List<AmethystUiFeature> get() = installed

    fun install(vararg features: AmethystUiFeature) {
        features.forEach { feature ->
            if (feature in installed) return@forEach
            feature.headless?.let(AmethystFeatures::install)
            with(feature) { NoteKindRenderers.noteCards() }
            with(feature) { FeatureKindSlots.kindSlots() }
            installed = installed + feature
        }
    }

    fun featureOf(item: NavBarItem): AmethystUiFeature? = installed.firstOrNull { it.ownsNavBarItem(item) }
}
