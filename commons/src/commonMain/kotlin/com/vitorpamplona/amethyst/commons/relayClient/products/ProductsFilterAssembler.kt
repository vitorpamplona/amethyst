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
package com.vitorpamplona.amethyst.commons.relayClient.products

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.makeMarketFilters
import com.vitorpamplona.amethyst.commons.nip99Classifieds.browse.relays
import com.vitorpamplona.amethyst.commons.relayClient.topNavFeeds.TopNavFeedFilterAssembler
import com.vitorpamplona.amethyst.commons.relayClient.topNavFeeds.TopNavFeedQueryState
import com.vitorpamplona.amethyst.commons.relayClient.topNavFeeds.TopNavFeedSubAssembler
import com.vitorpamplona.amethyst.commons.relays.SincePerRelayMap
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.RelayBasedFilter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

class ProductsFilterAssembler(
    client: INostrClient,
) : TopNavFeedFilterAssembler<TopNavFeedQueryState>({ keys -> listOf(ProductsSubAssembler(client, keys)) })

/** The marketplace's newest listings, from the list's relays and the market relays the reader allowed. */
private class ProductsSubAssembler(
    client: INostrClient,
    allKeys: () -> Set<TopNavFeedQueryState>,
) : TopNavFeedSubAssembler<TopNavFeedQueryState>(client, allKeys) {
    private fun marketStore(key: TopNavFeedQueryState) = (key.account as? Account)?.marketStore

    override fun updateFilter(
        key: TopNavFeedQueryState,
        since: SincePerRelayMap?,
    ): List<RelayBasedFilter> =
        makeMarketFilters(
            selection = key.followsPerRelay.value,
            since = since,
            defaultSince = key.feeds.firstOrNull()?.lastNoteCreatedAtIfFilled(),
            extra =
                marketStore(key)
                    ?.flow
                    ?.value
                    ?.relays
                    ?.relays()
                    .orEmpty(),
        )

    override fun extraInvalidators(key: TopNavFeedQueryState): List<Flow<*>> = listOfNotNull(marketStore(key)?.flow?.map { it.relays }?.distinctUntilChanged())
}
