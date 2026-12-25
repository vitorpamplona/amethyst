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

import com.vitorpamplona.amethyst.commons.feeds.FeedContentState
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.relayClient.composeSubscriptionManagers.ComposeSubscriptionManagerControls
import com.vitorpamplona.amethyst.commons.viewmodels.AccountFeedContentStates
import com.vitorpamplona.amethyst.commons.viewmodels.FeedsKeptCurrent
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import kotlinx.coroutines.CoroutineScope
import kotlin.concurrent.Volatile

/**
 * A feature that lives in a module above the core (`:features:<name>`) and plugs into it.
 *
 * The core never imports a feature. It asks the installed features for what they add: relay
 * subscriptions, made once per [com.vitorpamplona.amethyst.commons.relayClient.reqCommand.RelaySubscriptionsCoordinator],
 * and account feeds, made once per [AccountFeedContentStates]. Each front end installs its
 * features at start-up, before the first account loads (see [AmethystFeatures.install]).
 *
 * The Compose half of a feature (screens, note cards, bottom-bar preloads) is
 * `AmethystUiFeature` in `:commonsUI`, which installs this half too.
 */
interface AmethystFeature {
    /** This feature's relay subscriptions, or null when it has none. */
    fun dataSources(
        cache: LocalCache,
        client: INostrClient,
    ): FeatureDataSources? = null

    /** This feature's feeds for one account, or null when it has none. */
    fun feeds(states: AccountFeedContentStates): FeatureFeeds? = null

    /**
     * [dataSources] for a feature whose subscriptions run on the coordinator's [scope] (a
     * `MutableComposeSubscriptionManager`). The coordinator calls this one; it defaults to
     * [dataSources], so a feature overrides one or the other.
     */
    fun dataSources(
        cache: LocalCache,
        client: INostrClient,
        scope: CoroutineScope,
    ): FeatureDataSources? = dataSources(cache, client)
}

/** A feature's filter assemblers. The coordinator destroys them with its own. */
abstract class FeatureDataSources {
    abstract val all: List<ComposeSubscriptionManagerControls>
}

/**
 * A feature's feeds for one account. [AccountFeedContentStates] treats them like its own: new
 * event bundles update them, deletions remove from them, memory pressure trims them, a warm
 * account rebuilds them, and they hold the notes their relay cursors vouch for.
 */
abstract class FeatureFeeds {
    abstract val feeds: List<FeedContentState>

    /** The feeds kept current instead of rebuilt when their screen comes back. */
    open val keptCurrent: List<FeedsKeptCurrent> = emptyList()

    /**
     * The feeds that hide reported authors (`Account.isAcceptable`, as Video and the media feeds
     * do): a report is not one of their items, so a new one refilters what they show. Such a
     * feed is kept current on [AccountFeedContentStates.acceptableInputs] too.
     */
    open val hideReported: List<FeedContentState> = emptyList()

    open fun destroy() {}
}

/**
 * The features installed in this process. Each front end installs the same list at start-up,
 * before it creates the relay coordinator or loads an account; a feature installed later only
 * reaches the coordinators and accounts made after it.
 *
 * Process-wide, like `LocalCache`. On Android only the main process installs features: the
 * `:napplet` sandbox never builds an account.
 */
object AmethystFeatures {
    @Volatile
    private var installed: List<AmethystFeature> = emptyList()

    val all: List<AmethystFeature> get() = installed

    fun install(feature: AmethystFeature) {
        if (feature !in installed) installed = installed + feature
    }
}
