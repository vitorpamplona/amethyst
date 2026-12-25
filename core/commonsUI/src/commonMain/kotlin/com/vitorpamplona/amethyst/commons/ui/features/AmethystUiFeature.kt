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
import androidx.compose.runtime.State
import com.vitorpamplona.amethyst.commons.features.AmethystFeature
import com.vitorpamplona.amethyst.commons.features.AmethystFeatures
import com.vitorpamplona.amethyst.commons.feeds.FeedContentState
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.navigation.NavBarItem
import com.vitorpamplona.amethyst.commons.notifications.NotificationDraft
import com.vitorpamplona.amethyst.commons.ui.components.GenericLoadable
import com.vitorpamplona.amethyst.commons.ui.navigation.host.NavDestinations
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.types.EditState
import com.vitorpamplona.amethyst.commons.viewmodels.AccountFeedContentStates
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip23LongContent.LongFormContentEvent
import kotlin.concurrent.Volatile

/**
 * The Compose half of a feature module (`:features:<name>UI`): what it adds to the shared shell.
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
    // Git (NIP-34) brought the hooks below: edits shown on a card, the thread view, profile tabs
    // and system notifications.

    /**
     * How the card of a note with [event] observes its edits, when this feature presents its kind's
     * edits its own way (a git item's cover notes); null leaves them to the core (`observeEdits`).
     */
    fun editsObserverFor(event: Event): (@Composable (Note) -> State<GenericLoadable<EditState>>)? = null

    /** How this feature shapes the thread screen around its kinds; null when it does not. */
    val threadParts: FeatureThreadParts? get() = null

    /** The tabs this feature adds to [baseUser]'s profile, after Apps; remembered per profile screen. */
    @Composable
    fun rememberProfileTabs(
        baseUser: User,
        accountViewModel: AccountViewModel,
    ): List<FeatureProfileTab> = emptyList()

    /** The system notification for [event] when its kind is this feature's, else null. */
    suspend fun composeNotification(
        account: Account,
        event: Event,
    ): NotificationDraft? = null

    /**
     * A line a text note of this feature's kind shows under its reply quote, saying where it sits
     * (a legacy git reply names its issue or patch); null when [event] is not this feature's.
     * `shownParent` is the quote shown above it, if any.
     */
    fun replyContextFor(event: Event): (@Composable (shownParent: Note?, accountViewModel: AccountViewModel, nav: INav) -> Unit)? = null

    /**
     * Keeps loaded, while a reply composer to [replyingTo] is open, what a draft into this feature's
     * note needs: a NIP-72 community's rules, which the composer checks the draft against. Nothing
     * by default.
     */
    @Composable
    fun ReplyComposerSubscription(
        replyingTo: Note,
        accountViewModel: AccountViewModel,
    ) {}

    /**
     * Drawn under a long-form article's byline: on its feed card ([inThread] false) and in the
     * thread view's header ([inThread] true). drss shows a podcast episode's heard badge on the card
     * and its player in the thread. Nothing by default.
     */
    @Composable
    fun LongFormExtras(
        note: AddressableNote,
        event: LongFormContentEvent,
        inThread: Boolean,
        accountViewModel: AccountViewModel,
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
