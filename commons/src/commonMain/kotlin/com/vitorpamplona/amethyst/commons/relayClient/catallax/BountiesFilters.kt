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
package com.vitorpamplona.amethyst.commons.relayClient.catallax

import com.vitorpamplona.amethyst.commons.model.topNavFeeds.IFeedTopNavPerRelayFilterSet
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.allFollows.AllFollowsTopNavPerRelayFilterSet
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.aroundMe.LocationTopNavPerRelayFilterSet
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.global.GlobalTopNavPerRelayFilterSet
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.hashtag.HashtagTopNavPerRelayFilterSet
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.noteBased.allcommunities.AllCommunitiesTopNavPerRelayFilterSet
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.noteBased.author.AuthorsTopNavPerRelayFilterSet
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.noteBased.community.SingleCommunityTopNavPerRelayFilterSet
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.noteBased.muted.MutedAuthorsTopNavPerRelayFilterSet
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.relay.RelayTopNavPerRelayFilterSet
import com.vitorpamplona.amethyst.commons.relayClient.subscriptions.ExplainedFilter
import com.vitorpamplona.amethyst.commons.relayClient.subscriptions.SubPurpose
import com.vitorpamplona.amethyst.commons.relayClient.subscriptions.scopedTo
import com.vitorpamplona.amethyst.commons.relays.SincePerRelayMap
import com.vitorpamplona.quartz.catallax.arbiter.CatallaxArbiterEvent
import com.vitorpamplona.quartz.catallax.conclusion.CatallaxTaskConclusionEvent
import com.vitorpamplona.quartz.catallax.task.CatallaxTaskEvent
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.RelayBasedFilter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip72ModCommunities.approval.CommunityPostApprovalEvent

/**
 * Every kind the Bounties screen renders: task proposals (Open, Mine) and arbiter services
 * (Arbiters). Kind 33401 is shared with other protocols; the feed filters keep only the notes
 * that parsed as [CatallaxTaskEvent].
 *
 * Each kind goes out as its own filter with its own limit: relays hold far more tasks than
 * arbiter services, so one shared limit fills up with tasks and leaves the Arbiters tab empty.
 */
val BountiesFeedKinds = listOf(CatallaxTaskEvent.KIND, CatallaxArbiterEvent.KIND)

/**
 * What the subscription asks for: the feed's kinds, plus the conclusions (kind 3402) that close a
 * task, so the Open tab can tell a concluded task from an open one.
 */
private val BountiesFetchKinds = BountiesFeedKinds + CatallaxTaskConclusionEvent.KIND

private val BountiesFeedKindsStr = BountiesFeedKinds.map { it.toString() }

private const val BOUNTIES_LIMIT = 200

/**
 * Where the other Catallax apps publish and read: grantless.org and Canvasstr use
 * relay.grantless.org, the reference client relay.primal.net. Global asks them too, so a bounty
 * posted there shows here even when the user's relays do not carry it.
 */
val CatallaxHomeRelays =
    listOf("wss://relay.grantless.org", "wss://relay.primal.net").mapNotNull { RelayUrlNormalizer.normalizeOrNull(it) }

private val CatallaxTag = mapOf("t" to listOf(CatallaxTaskEvent.CATALLAX_HASHTAG))

fun makeBountiesFilter(
    feedSettings: IFeedTopNavPerRelayFilterSet,
    since: SincePerRelayMap?,
    defaultSince: Long? = null,
): List<RelayBasedFilter> =
    when (feedSettings) {
        is AllCommunitiesTopNavPerRelayFilterSet -> {
            feedSettings.set.flatMap { (relay, value) ->
                filterBountiesByCommunities(relay, value.communities.sorted(), null, since?.get(relay)?.time ?: defaultSince)
            }
        }

        is SingleCommunityTopNavPerRelayFilterSet -> {
            feedSettings.set.flatMap { (relay, value) ->
                filterBountiesByCommunities(relay, listOf(value.community), value.authors, since?.get(relay)?.time ?: defaultSince)
            }
        }

        is AllFollowsTopNavPerRelayFilterSet -> {
            feedSettings.set.flatMap { (relay, value) ->
                value.authors?.let { filterBountiesByAuthors(relay, it, since?.get(relay)?.time ?: defaultSince) } ?: emptyList()
            }
        }

        is AuthorsTopNavPerRelayFilterSet -> {
            feedSettings.set.flatMap { (relay, value) ->
                filterBountiesByAuthors(relay, value.authors, since?.get(relay)?.time ?: defaultSince)
            }
        }

        is MutedAuthorsTopNavPerRelayFilterSet -> {
            feedSettings.set.flatMap { (relay, value) ->
                filterBountiesByAuthors(relay, value.authors, since?.get(relay)?.time ?: defaultSince)
            }
        }

        // Bounties are few and live for weeks, so Global asks each relay for its newest ones
        // without the recent-window fallback other Global feeds use; the limit bounds it.
        //
        // Kind 33401 is also NIP-101e's exercise template, whose many events can use up the
        // limit, so each relay is also asked for the tasks tagged `catallax`, as every Catallax
        // app tags them, and the Catallax apps' own relays are asked as well.
        is GlobalTopNavPerRelayFilterSet -> {
            (feedSettings.set.keys + CatallaxHomeRelays).distinct().flatMap { relay ->
                val relaySince = since?.get(relay)?.time ?: defaultSince
                bountiesFilters(relay, relaySince) + catallaxTaggedTasks(relay, relaySince)
            }
        }

        is RelayTopNavPerRelayFilterSet -> {
            bountiesFilters(feedSettings.relayUrl, since?.get(feedSettings.relayUrl)?.time ?: defaultSince)
        }

        is HashtagTopNavPerRelayFilterSet -> {
            feedSettings.set.flatMap { (relay, value) ->
                if (value.hashtags.isEmpty()) {
                    emptyList()
                } else {
                    bountiesFilters(relay, since?.get(relay)?.time ?: defaultSince, SubPurpose.TAG_FEED, tags = mapOf("t" to value.hashtags.sorted()))
                }
            }
        }

        is LocationTopNavPerRelayFilterSet -> {
            feedSettings.set.flatMap { (relay, value) ->
                if (value.geotags.isEmpty()) {
                    emptyList()
                } else {
                    bountiesFilters(relay, since?.get(relay)?.time ?: defaultSince, SubPurpose.TAG_FEED, tags = mapOf("g" to value.geotags.sorted()))
                }
            }
        }

        else -> {
            emptyList()
        }
    }.scopedTo(feedSettings)

/** One filter per kind in [BountiesFetchKinds], each with its own limit. */
private fun bountiesFilters(
    relay: NormalizedRelayUrl,
    since: Long?,
    purpose: SubPurpose = SubPurpose.TOPIC_FEED,
    authors: List<HexKey>? = null,
    tags: Map<String, List<String>>? = null,
) = BountiesFetchKinds.map { kind ->
    RelayBasedFilter(
        relay = relay,
        filter =
            ExplainedFilter(
                purpose = purpose,
                authors = authors,
                kinds = listOf(kind),
                tags = tags,
                limit = BOUNTIES_LIMIT,
                since = since,
            ),
    )
}

/** The tasks tagged `catallax`, which no exercise template is. */
private fun catallaxTaggedTasks(
    relay: NormalizedRelayUrl,
    since: Long?,
) = RelayBasedFilter(
    relay = relay,
    filter =
        ExplainedFilter(
            purpose = SubPurpose.TOPIC_FEED,
            kinds = listOf(CatallaxTaskEvent.KIND),
            tags = CatallaxTag,
            limit = BOUNTIES_LIMIT,
            since = since,
        ),
)

private fun filterBountiesByAuthors(
    relay: NormalizedRelayUrl,
    authors: Set<HexKey>,
    since: Long?,
): List<RelayBasedFilter> = if (authors.isEmpty()) emptyList() else bountiesFilters(relay, since, authors = authors.sorted())

private fun filterBountiesByCommunities(
    relay: NormalizedRelayUrl,
    communities: List<String>,
    authors: Set<HexKey>?,
    since: Long?,
): List<RelayBasedFilter> {
    if (communities.isEmpty()) return emptyList()
    val authorList = authors?.sorted()
    return listOf(
        // approved
        RelayBasedFilter(
            relay = relay,
            filter =
                ExplainedFilter(
                    purpose = SubPurpose.COMMUNITY_FEED,
                    authors = authorList,
                    kinds = CommunityPostApprovalEvent.KIND_LIST,
                    tags = mapOf("a" to communities, "k" to BountiesFeedKindsStr),
                    limit = BOUNTIES_LIMIT,
                    since = since,
                ),
        ),
    ) + bountiesFilters(relay, since, SubPurpose.COMMUNITY_FEED, authors = authorList, tags = mapOf("a" to communities)) // not approved
}
