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
package com.vitorpamplona.amethyst.commons.relayClient.eoseManagers

import com.vitorpamplona.amethyst.commons.relayClient.LocalRelayCopyClient
import com.vitorpamplona.amethyst.commons.relays.SincePerRelayMap
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.RelayBasedFilter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl

/**
 * [filters] plus, for each of [localRelays], every other relay's filters merged into one set
 * ([LocalRelayCopyClient.mergeForLocalRelay]), so the local relay is asked for everything the
 * subscription asks anyone. The copies are ordinary [RelayBasedFilter]s, so cursor planning, EOSEs
 * and live events treat the local relay like any other relay.
 *
 * A builder may target a local relay itself: the account's own relay sets include them, so my
 * posts are asked there while the follows' go to their outboxes. Its filters for the local relay
 * stay as they are, and the copies add only what they do not ask already.
 *
 * A local relay [since] names gets that time as its `since` (never before the merged floor): the
 * builders only know the relays they target, so the second pass of a windowed build
 * ([SingleSubEoseManager]) sets it here.
 */
fun withLocalRelays(
    filters: List<RelayBasedFilter>?,
    localRelays: Set<NormalizedRelayUrl>,
    since: SincePerRelayMap? = null,
): List<RelayBasedFilter>? {
    if (filters.isNullOrEmpty() || localRelays.isEmpty()) return filters

    // The usual case: no builder filter targets a local relay, so one merge serves all of them.
    val targetsLocal = filters.any { it.relay in localRelays }
    val shared = if (targetsLocal) null else LocalRelayCopyClient.mergeForLocalRelay(filters.map { it.filter })
    if (shared != null && shared.isEmpty()) return filters

    var result: ArrayList<RelayBasedFilter>? = null
    localRelays.forEach { relay ->
        val lacking =
            shared ?: LocalRelayCopyClient.mergeForLocalRelay(
                filters = filters.filter { it.relay != relay }.map { it.filter },
                alreadyAsked = filters.filter { it.relay == relay }.map { it.filter },
            )
        if (lacking.isEmpty()) return@forEach

        val into = result ?: ArrayList<RelayBasedFilter>(filters.size + lacking.size * localRelays.size).also { it.addAll(filters) }
        result = into
        val cursor = since?.get(relay)?.time
        lacking.forEach { filter ->
            val windowed =
                if (cursor == null || filter.until != null) {
                    filter
                } else {
                    filter.copy(since = filter.since?.let { maxOf(it, cursor) } ?: cursor)
                }
            into.add(RelayBasedFilter(relay, windowed))
        }
    }
    return result ?: filters
}
