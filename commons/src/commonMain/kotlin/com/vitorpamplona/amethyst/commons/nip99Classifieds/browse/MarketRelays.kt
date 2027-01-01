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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.browse

import com.vitorpamplona.amethyst.commons.model.topNavFeeds.IFeedTopNavPerRelayFilterSet
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.allFollows.AllFollowsTopNavPerRelayFilterSet
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.aroundMe.LocationTopNavPerRelayFilterSet
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.global.GlobalTopNavPerRelayFilterSet
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.hashtag.HashtagTopNavPerRelayFilterSet
import com.vitorpamplona.amethyst.commons.model.topNavFeeds.noteBased.author.AuthorsTopNavPerRelayFilterSet
import com.vitorpamplona.amethyst.commons.relayClient.discover.nip99Classifieds.makeClassifiedsFilter
import com.vitorpamplona.amethyst.commons.relayClient.subscriptions.ExplainedFilter
import com.vitorpamplona.amethyst.commons.relayClient.subscriptions.SubPurpose
import com.vitorpamplona.amethyst.commons.relays.SincePerRelayMap
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.RelayBasedFilter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import kotlinx.serialization.Serializable

/** Whether the marketplace also asks [MARKET_RELAYS]. Until the reader says yes, nothing contacts them. */
@Serializable
enum class MarketRelayChoice {
    /** Not asked yet: the marketplace shows the card. */
    UNASKED,

    /** Said no, or turned them off again. */
    OFF,
    ON,
}

/** The two relays the Open Markets shops publish to. */
val MARKET_RELAYS: Set<NormalizedRelayUrl> =
    setOf(
        NormalizedRelayUrl("wss://relay.conduit.market/"),
        NormalizedRelayUrl("wss://relay.plebeian.market/"),
    )

/** The relays this choice adds to the marketplace. */
fun MarketRelayChoice.relays(): Set<NormalizedRelayUrl> = if (this == MarketRelayChoice.ON) MARKET_RELAYS else emptySet()

private const val PAGE = 100

/** The most authors one filter names: past it the lists are left to the authors' own relays. */
private const val MAX_AUTHORS = 500

/**
 * The marketplace's REQs: the ones [selection] always makes, plus the same question put to
 * [extra]. A list that is about where notes are (one relay, a community) is left as it is.
 */
fun makeMarketFilters(
    selection: IFeedTopNavPerRelayFilterSet,
    since: SincePerRelayMap?,
    defaultSince: Long?,
    extra: Set<NormalizedRelayUrl>,
): List<RelayBasedFilter> {
    val own = makeClassifiedsFilter(selection, since, defaultSince)
    if (extra.isEmpty()) return own
    val asked = own.mapTo(HashSet()) { it.relay }
    val question = questionOf(selection) ?: return own
    return own +
        (extra - asked).flatMap { relay ->
            val from = since?.get(relay)?.time ?: defaultSince
            question.map { (authors, tags) ->
                RelayBasedFilter(
                    relay,
                    ExplainedFilter(
                        purpose = SubPurpose.DISCOVER_FEED,
                        kinds = listOf(ClassifiedsEvent.KIND),
                        authors = authors,
                        tags = tags,
                        limit = PAGE,
                        since = from,
                    ),
                )
            }
        }
}

/**
 * How far back the marketplace looks for [filters]: the same relays, with the categories and the
 * words asked of the relays too, so a page is not spent on listings the filters leave out.
 */
fun makeMarketHistoryFilters(
    selection: IFeedTopNavPerRelayFilterSet,
    filters: MarketFilters,
    marketRelays: Set<NormalizedRelayUrl>,
    searchRelays: Set<NormalizedRelayUrl>,
): List<RelayBasedFilter> {
    val topics =
        filters.categories
            .map { it.relayTags }
            .inTurns()
            .distinct()
            .take(MAX_TOPICS)
    val everything =
        makeMarketFilters(selection, null, null, marketRelays).map { asked ->
            // One `t` at a time: a list of hashtags already takes it.
            if (topics.isEmpty() || asked.filter.tags?.containsKey("t") == true) {
                asked
            } else {
                RelayBasedFilter(asked.relay, asked.filter.copy(tags = asked.filter.tags.orEmpty() + ("t" to topics)))
            }
        }
    val words = filters.query.trim()
    if (words.length < MIN_SEARCH) return everything
    val matches =
        questionOf(selection).orEmpty().flatMap { (authors, tags) ->
            searchRelays.map { relay ->
                RelayBasedFilter(
                    relay,
                    ExplainedFilter(purpose = SubPurpose.SEARCH, kinds = listOf(ClassifiedsEvent.KIND), authors = authors, tags = tags, search = words, limit = PAGE),
                )
            }
        }
    return matches + everything
}

/** The first of every list, then the second of every list: when not all fit, no category is left out. */
private fun List<List<String>>.inTurns(): List<String> = (0 until (maxOfOrNull { it.size } ?: 0)).flatMap { turn -> mapNotNull { it.getOrNull(turn) } }

/** The most values relays take in one `t`. */
private const val MAX_TOPICS = 100

private const val MIN_SEARCH = 2

private typealias Question = Pair<List<String>?, Map<String, List<String>>?>

/** What [selection] asks for, without where. Null when it can't be asked of another relay. */
private fun questionOf(selection: IFeedTopNavPerRelayFilterSet): List<Question>? {
    fun byAuthors(authors: Set<String>): Question? = authors.takeIf { it.isNotEmpty() && it.size <= MAX_AUTHORS }?.let { Question(it.sorted(), null) }

    fun byTag(
        name: String,
        values: Set<String>,
    ): Question? = values.takeIf { it.isNotEmpty() }?.let { Question(null, mapOf(name to it.sorted())) }

    return when (selection) {
        is GlobalTopNavPerRelayFilterSet -> {
            listOf(Question(null, null))
        }

        is AuthorsTopNavPerRelayFilterSet -> {
            listOfNotNull(byAuthors(selection.set.values.flatMapTo(HashSet()) { it.authors }))
        }

        is HashtagTopNavPerRelayFilterSet -> {
            listOfNotNull(byTag("t", selection.set.values.flatMapTo(HashSet()) { it.hashtags }))
        }

        // Where the reader is stays between them and their own relays.
        is LocationTopNavPerRelayFilterSet -> {
            null
        }

        is AllFollowsTopNavPerRelayFilterSet -> {
            listOfNotNull(
                byAuthors(selection.set.values.flatMapTo(HashSet()) { it.authors.orEmpty() }),
                byTag("t", selection.set.values.flatMapTo(HashSet()) { it.hashtags.orEmpty() }),
                byTag("g", selection.set.values.flatMapTo(HashSet()) { it.geotags.orEmpty() }),
            )
        }

        else -> {
            null
        }
    }
}
