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
package com.vitorpamplona.amethyst.commons.drss

import com.vitorpamplona.amethyst.commons.features.AmethystFeature
import com.vitorpamplona.amethyst.commons.features.FeatureDataSources
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.relayClient.drss.DrssShowEpisodesFilterAssembler
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient

/**
 * drss.io's reader, plugged into the core: the relay subscription for the latest episodes of the
 * shows on screen. The reader's account state (`Account.drss`) stays in the core.
 */
object DrssFeature : AmethystFeature {
    override fun dataSources(
        cache: LocalCache,
        client: INostrClient,
    ) = DrssDataSources(cache, client)
}

/** drss's relay subscriptions: a show card's latest episodes, one REQ per show bot. */
class DrssDataSources(
    cache: LocalCache,
    client: INostrClient,
) : FeatureDataSources() {
    val showEpisodes = DrssShowEpisodesFilterAssembler(cache, client)

    override val all = listOf(showEpisodes)
}
