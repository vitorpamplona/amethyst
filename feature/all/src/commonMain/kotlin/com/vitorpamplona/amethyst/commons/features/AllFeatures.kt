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
package com.vitorpamplona.amethyst.commons.features

import com.vitorpamplona.amethyst.commons.buzz.ui.BuzzUiFeature
import com.vitorpamplona.amethyst.commons.nip34Git.ui.GitUiFeature
import com.vitorpamplona.amethyst.commons.nip52Calendar.ui.CalendarsUiFeature
import com.vitorpamplona.amethyst.commons.nip64Chess.ui.ChessUiFeature
import com.vitorpamplona.amethyst.commons.nip72ModCommunities.ui.CommunitiesUiFeature
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.MarketplaceUiFeature
import com.vitorpamplona.amethyst.commons.nipCCGeocaching.ui.GeocachesUiFeature
import com.vitorpamplona.amethyst.commons.ui.features.AmethystUiFeatures
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.drss.DrssUiFeature
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.music.MusicUiFeature
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.nests.NestsUiFeature
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.podcasts.PodcastsUiFeature
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.workouts.WorkoutsUiFeature

/**
 * Every feature module the apps ship, installed once by each front end at start-up, before it
 * builds the relay coordinator, loads an account or composes the app. One list, so Android,
 * desktop and iOS offer the same features.
 */
object AllFeatures {
    fun install() =
        AmethystUiFeatures.install(
            ChessUiFeature,
            WorkoutsUiFeature,
            GeocachesUiFeature,
            CalendarsUiFeature,
            MarketplaceUiFeature,
            GitUiFeature,
            MusicUiFeature,
            PodcastsUiFeature,
            CommunitiesUiFeature,
            NestsUiFeature,
            BuzzUiFeature,
            DrssUiFeature,
        )
}
