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
package com.vitorpamplona.amethyst.commons.nipCCGeocaching.ui

import androidx.compose.runtime.Composable
import com.vitorpamplona.amethyst.commons.feeds.FeedContentState
import com.vitorpamplona.amethyst.commons.geocaches.GeocachesFeature
import com.vitorpamplona.amethyst.commons.geocaches.GeocachesFeeds
import com.vitorpamplona.amethyst.commons.model.navigation.NavBarItem
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.ui.features.AmethystUiFeature
import com.vitorpamplona.amethyst.commons.ui.features.NoteKindRenderers
import com.vitorpamplona.amethyst.commons.ui.features.noteCard
import com.vitorpamplona.amethyst.commons.ui.navigation.host.ComposerSize
import com.vitorpamplona.amethyst.commons.ui.navigation.host.NavDestinations
import com.vitorpamplona.amethyst.commons.ui.navigation.host.composableFromEndArgs
import com.vitorpamplona.amethyst.commons.ui.navigation.host.composerArgs
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderGeocache
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderGeocacheCurationList
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderGeocacheFoundLog
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderGeocacheVerification
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.geocaches.GeocachesScreen
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.geocaches.create.NewGeocacheScreen
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.geocaches.datasource.GeocachesFilterAssemblerSubscription
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.geocaches.detail.GeocacheDetailScreen
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.geocaches.hunt.GeocacheHuntScreen
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.geocaches.hunt.NewGeocacheHuntScreen
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.geocaches.log.LogGeocacheFindScreen
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.geohash.GeocachesHereChip
import com.vitorpamplona.amethyst.commons.viewmodels.AccountFeedContentStates
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nipCCGeocaching.curation.GeocacheCurationListEvent
import com.vitorpamplona.quartz.nipCCGeocaching.foundLog.GeocacheFoundLogEvent
import com.vitorpamplona.quartz.nipCCGeocaching.listing.GeocacheListingEvent
import com.vitorpamplona.quartz.nipCCGeocaching.verification.GeocacheVerificationEvent

/**
 * Geocaching (NIP-CC) in the shared shell: the Geocaches screen (the drawer's "Geocaches" and
 * "Cache hunts" both open it), the cache, hunt and form screens, the four geocache feed cards, both
 * entries' bottom-bar preload, and the "N caches here" chip over a geohash feed.
 */
object GeocachesUiFeature : AmethystUiFeature {
    override val headless = GeocachesFeature

    override fun NavDestinations.destinations(accountViewModel: AccountViewModel) {
        composableFromEndArgs<Route.Geocaches> { GeocachesScreen(it.initialTab, accountViewModel, nav) }
        composableFromEndArgs<Route.GeocacheDetail> {
            GeocacheDetailScreen(it.kind, it.pubKeyHex, it.dTag, accountViewModel, nav)
        }
        composableFromEndArgs<Route.GeocacheHunt> {
            GeocacheHuntScreen(it.kind, it.pubKeyHex, it.dTag, accountViewModel, nav)
        }
        composerArgs<Route.LogGeocacheFind>(ComposerSize.QUICK) {
            LogGeocacheFindScreen(it.kind, it.pubKeyHex, it.dTag, accountViewModel, nav)
        }
        composerArgs<Route.NewGeocache>(ComposerSize.FORM) {
            NewGeocacheScreen(nav, accountViewModel, prefillGeohash = it.geohash)
        }
        composerArgs<Route.EditGeocache>(ComposerSize.FORM) {
            NewGeocacheScreen(nav, accountViewModel, editKind = it.kind, editPubKeyHex = it.pubKeyHex, editDTag = it.dTag)
        }
        composerArgs<Route.NewGeocacheHunt>(ComposerSize.FORM) { NewGeocacheHuntScreen(nav, accountViewModel, seedCache = it.seedCache) }
        composerArgs<Route.EditGeocacheHunt>(ComposerSize.FORM) {
            NewGeocacheHuntScreen(nav, accountViewModel, editKind = it.kind, editPubKeyHex = it.pubKeyHex, editDTag = it.dTag)
        }
    }

    override fun NoteKindRenderers.noteCards() {
        noteCard<GeocacheListingEvent> { RenderGeocache(it.baseNote, it.accountViewModel) }
        noteCard<GeocacheFoundLogEvent> { RenderGeocacheFoundLog(it.baseNote, it.accountViewModel) }
        noteCard<GeocacheCurationListEvent> { RenderGeocacheCurationList(it.baseNote, it.accountViewModel, it.nav) }
        noteCard<GeocacheVerificationEvent> { RenderGeocacheVerification(it.baseNote, it.quotesLeft, it.backgroundColor, it.accountViewModel, it.nav) }
    }

    override fun ownsNavBarItem(item: NavBarItem) = item == NavBarItem.GEOCACHES || item == NavBarItem.GEOCACHE_HUNTS

    // Both entries ride the same subscription: GeocacheFeedKinds fetches listings, found logs and
    // curation lists together, so the Hunts shortcut needs no REQ of its own.
    @Composable
    override fun Preload(
        item: NavBarItem,
        accountViewModel: AccountViewModel,
    ) {
        GeocachesFilterAssemblerSubscription(accountViewModel)
    }

    override fun feedsShownBy(
        item: NavBarItem,
        states: AccountFeedContentStates,
    ): List<FeedContentState> =
        with(states.feature<GeocachesFeeds>()) {
            listOf(geocachesFeed, geocacheFindsFeed, geocacheMineFeed, geocacheHuntsFeed)
        }

    @Composable
    override fun GeohashFeedHeader(
        geohash: String,
        accountViewModel: AccountViewModel,
        nav: INav,
    ) {
        GeocachesHereChip(geohash, accountViewModel, nav)
    }
}
