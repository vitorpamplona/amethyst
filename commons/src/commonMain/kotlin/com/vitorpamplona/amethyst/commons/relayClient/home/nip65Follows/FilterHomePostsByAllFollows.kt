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
package com.vitorpamplona.amethyst.commons.relayClient.home.nip65Follows

import com.vitorpamplona.amethyst.commons.model.topNavFeeds.allFollows.AllFollowsTopNavPerRelayFilterSet
import com.vitorpamplona.amethyst.commons.relayClient.home.nip01Core.filterHomePostsByGeohashes
import com.vitorpamplona.amethyst.commons.relayClient.home.nip01Core.filterHomePostsByHashtags
import com.vitorpamplona.amethyst.commons.relayClient.home.nip72Communities.filterHomePostsFromAllCommunities
import com.vitorpamplona.amethyst.commons.relayClient.nip22Comments.filterHomePostsByScopes
import com.vitorpamplona.amethyst.commons.relays.SincePerRelayMap
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.RelayBasedFilter
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl

fun filterHomePostsByAllFollows(
    followsSet: AllFollowsTopNavPerRelayFilterSet,
    since: SincePerRelayMap?,
    sinceBoundaryNew: Long?,
    sinceBoundaryReply: Long?,
): List<RelayBasedFilter> {
    if (followsSet.set.isEmpty()) return emptyList()

    // Not split by relay, unlike the authors: built once for every relay asked from the same time.
    val geohashes = SameOnEveryRelay { relay, tags, from -> filterHomePostsByGeohashes(relay, tags, from) }
    val geohashScopes = SameOnEveryRelay { relay, scopes, from -> filterHomePostsByScopes(relay, scopes, from) }
    val hashtags = SameOnEveryRelay { relay, tags, from -> filterHomePostsByHashtags(relay, tags, from) }
    val hashtagScopes = SameOnEveryRelay { relay, scopes, from -> filterHomePostsByScopes(relay, scopes, from) }

    return followsSet.set.flatMap { (relay, filter) ->
        val since = since?.get(relay)?.time
        val authors = filter.authors?.sorted()

        listOfNotNull(
            authors?.let {
                filterNewHomePostsByAuthors(relay, it, since ?: sinceBoundaryNew)
            },
            authors?.let {
                filterReplyHomePostsByAuthors(relay, it, since ?: sinceBoundaryReply)
            },
            filter.geotags?.let {
                geohashes.on(relay, it, since ?: sinceBoundaryNew)
            },
            filter.geotagScopes?.let {
                geohashScopes.on(relay, it, since ?: sinceBoundaryNew)
            },
            filter.hashtags?.let {
                hashtags.on(relay, it, since ?: sinceBoundaryNew)
            },
            filter.hashtagScopes?.let {
                hashtagScopes.on(relay, it, since ?: sinceBoundaryNew)
            },
            filter.communities?.let {
                filterHomePostsFromAllCommunities(relay, it, since ?: sinceBoundaryNew)
            },
        ).flatten()
    }
}

/** The last filters [build] made, given to the next relay that asks for the same values from the same time. */
private class SameOnEveryRelay(
    private val build: (relay: NormalizedRelayUrl, values: Set<String>, since: Long?) -> List<RelayBasedFilter>,
) {
    private var values: Set<String>? = null
    private var since: Long? = null
    private var filters: List<Filter> = emptyList()

    fun on(
        relay: NormalizedRelayUrl,
        values: Set<String>,
        since: Long?,
    ): List<RelayBasedFilter> {
        if (this.values != values || this.since != since) {
            filters = build(relay, values, since).map { it.filter }
            this.values = values
            this.since = since
        }
        return filters.map { RelayBasedFilter(relay, it) }
    }
}
