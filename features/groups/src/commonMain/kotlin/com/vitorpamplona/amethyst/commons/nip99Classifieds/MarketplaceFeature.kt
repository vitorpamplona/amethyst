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
package com.vitorpamplona.amethyst.commons.nip99Classifieds

import com.vitorpamplona.amethyst.commons.features.AmethystFeature
import com.vitorpamplona.amethyst.commons.features.FeatureDataSources
import com.vitorpamplona.amethyst.commons.features.FeatureFeeds
import com.vitorpamplona.amethyst.commons.feeds.FeedContentState
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.products.dal.ProductsFeedFilter
import com.vitorpamplona.amethyst.commons.relayClient.products.ProductsFilterAssembler
import com.vitorpamplona.amethyst.commons.viewmodels.AccountFeedContentStates
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient

/**
 * The marketplace (NIP-99 classifieds and the Open Markets kinds around them): the Marketplace
 * screen's feed and its relay subscription, plugged into the core.
 *
 * The Discover screen's marketplace tab is not here: it shares one subscription with the
 * long-form and DVM tabs (DiscoveryLongFormClassifiedsAndDVMSubAssembler1), so its feed and
 * filters stay in the core with that screen.
 */
object MarketplaceFeature : AmethystFeature {
    override fun dataSources(
        cache: LocalCache,
        client: INostrClient,
    ) = MarketplaceDataSources(client)

    override fun feeds(states: AccountFeedContentStates) = MarketplaceFeeds(states)
}

/** The Marketplace screen's relay subscription. */
class MarketplaceDataSources(
    client: INostrClient,
) : FeatureDataSources() {
    val products = ProductsFilterAssembler(client)

    override val all = listOf(products)
}

/** One account's marketplace feeds. */
class MarketplaceFeeds(
    states: AccountFeedContentStates,
) : FeatureFeeds() {
    val products = with(states) { FeedContentState(ProductsFeedFilter(account), scope, LocalCache, lazy = true, refreshOnResume = false) }

    override val feeds = listOf(products)

    override val keptCurrent = listOf(states.keptCurrent(products, states.account.liveProductsFollowLists))
}
