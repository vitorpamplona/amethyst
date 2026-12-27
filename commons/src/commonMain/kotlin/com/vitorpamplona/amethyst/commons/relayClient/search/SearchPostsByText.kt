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
package com.vitorpamplona.amethyst.commons.relayClient.search

import com.vitorpamplona.amethyst.commons.actions.SearchActions
import com.vitorpamplona.amethyst.commons.model.buzz.BuzzRelayDialect
import com.vitorpamplona.amethyst.commons.relayClient.subscriptions.ExplainedFilter
import com.vitorpamplona.amethyst.commons.relayClient.subscriptions.SubPurpose
import com.vitorpamplona.amethyst.commons.search.QueryParser
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.RelayBasedFilter
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl

/**
 * The REQs a search sends, from the text the reader typed.
 *
 * The text is parsed first rather than handed to the relay whole: `from:`, `to:`, `since:`,
 * `#tag`, `label:`, `group:` and the NIP-73 scopes become NIP-01 filter fields, and only what is
 * left over travels as the NIP-50 `search` string. Before this the entire box — chips and all —
 * went into `search`, so a query like `from:npub1… bitcoin` asked relays for the literal text of
 * its own tokens and matched nothing.
 *
 * A `kind:` token names the window itself, and is asked as the one group it says. Only a query
 * that names no kind falls back to `RenderableKinds` — the kinds Amethyst can put on screen,
 * which is more than most relays accept in one filter, so it is asked in groups and the union
 * merged client-side. That list used to be spelled out here, and separately in desktop's filter
 * factory, and the two had already drifted apart. The filters come from
 * [SearchActions.searchNotesFilters], which amy and AppFunctions call too.
 */
fun searchPostsByText(
    searchString: String,
    relay: NormalizedRelayUrl,
): List<RelayBasedFilter> {
    // The one note-search filter builder: amy's `search note` and AppFunctions ask the same REQs.
    val filters = SearchActions.searchNotesFilters(searchString, limit = 100)
    return forRelay(filters, relay, hasGroups = QueryParser.parse(searchString).groups.isNotEmpty()).map { filter ->
        RelayBasedFilter(
            relay = relay,
            filter =
                ExplainedFilter(
                    purpose = SubPurpose.SEARCH,
                    kinds = filter.kinds,
                    authors = filter.authors,
                    tags = filter.tags,
                    since = filter.since,
                    until = filter.until,
                    limit = filter.limit,
                    search = filter.search,
                ),
        )
    }
}

/**
 * Buzz refuses a REQ that mixes NIP-50 filters with plain ones, and a filter with no `#h` makes
 * the whole subscription global, which never sees a channel's events. So when the search names a
 * group, a Buzz relay gets only the filters scoped to it with `#h`: the hashtag (`t`/`l`) and
 * comment-scope arms carry the search but no channel, and the bare room-metadata arm is what the
 * channel already has; any one of them was taking the channel's messages down with it. Without a
 * group, a search with text keeps only its searching filters.
 */
private fun forRelay(
    filters: List<Filter>,
    relay: NormalizedRelayUrl,
    hasGroups: Boolean,
): List<Filter> {
    if (!BuzzRelayDialect.isBuzz(relay)) return filters
    if (hasGroups) return filters.filter { it.tags?.containsKey("h") == true }
    if (filters.none { it.search != null }) return filters
    return filters.filter { it.search != null }
}

/**
 * The relays a search goes to: the account's NIP-50 [searchRelays], plus the host relay of every
 * group a `group:` token names ([groupHosts] maps a group id to the relays known to host it).
 *
 * A group's chat lives only on its host relay, which the account's search relays usually are not,
 * so a search scoped to a channel used to ask relays that had never seen its messages and found
 * nothing, while the host relay (Buzz serves NIP-50 with `#h`) had them.
 */
fun searchRelaysFor(
    searchString: String,
    searchRelays: Set<NormalizedRelayUrl>,
    groupHosts: (String) -> Collection<NormalizedRelayUrl>,
): Set<NormalizedRelayUrl> {
    val groups = QueryParser.parse(searchString).groups
    if (groups.isEmpty()) return searchRelays
    return searchRelays + groups.flatMap(groupHosts)
}
