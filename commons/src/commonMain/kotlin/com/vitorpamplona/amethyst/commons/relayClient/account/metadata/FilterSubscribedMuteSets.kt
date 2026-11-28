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
package com.vitorpamplona.amethyst.commons.relayClient.account.metadata

import com.vitorpamplona.amethyst.commons.relayClient.subscriptions.ExplainedFilter
import com.vitorpamplona.amethyst.commons.relayClient.subscriptions.SubPurpose
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.RelayBasedFilter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.AddressBookmark
import com.vitorpamplona.quartz.nip51Lists.muteSet.MuteSetEvent

/**
 * The mute sets in [entries] (the subscription lists of [accountPubKeys]), and their curators'
 * deletions of them, asked where each set should be: the entry's relay hint and the curator's
 * outbox relays when [outboxOf] knows them. An entry with neither asks nowhere; its row stays
 * unavailable rather than asking every relay.
 *
 * Per relay: one set filter per curator carrying all of that curator's `d` values, and one deletion
 * filter whose `#a` names every address asked there. No `since`: these are replaceable, and a
 * restart empties the cache, so a `since` could skip the only version this device would ever see.
 */
fun filterSubscribedMuteSets(
    entries: List<AddressBookmark>,
    outboxOf: (HexKey) -> Collection<NormalizedRelayUrl>?,
    accountPubKeys: List<HexKey>,
): List<RelayBasedFilter> {
    if (entries.isEmpty()) return emptyList()

    // relay -> curator -> d values; sorted below, so an unchanged list rebuilds equal filters.
    val perRelay = mutableMapOf<NormalizedRelayUrl, MutableMap<HexKey, MutableSet<String>>>()
    entries.forEach { entry ->
        val address = entry.address
        val relays = outboxOf(address.pubKeyHex).orEmpty() + listOfNotNull(entry.relayHint)
        relays.forEach { relay ->
            perRelay.getOrPut(relay) { mutableMapOf() }.getOrPut(address.pubKeyHex) { mutableSetOf() }.add(address.dTag)
        }
    }

    return perRelay.entries.sortedBy { it.key.url }.flatMap { (relay, unsorted) ->
        val byCurator = unsorted.entries.sortedBy { it.key }.map { (curator, dTags) -> curator to dTags.sorted() }
        byCurator.map { (curator, dTags) ->
            RelayBasedFilter(
                relay = relay,
                filter =
                    ExplainedFilter(
                        purpose = SubPurpose.MODERATION,
                        accountPubKeys = accountPubKeys,
                        kinds = listOf(MuteSetEvent.KIND),
                        authors = listOf(curator),
                        tags = mapOf("d" to dTags),
                    ),
            )
        } +
            RelayBasedFilter(
                relay = relay,
                filter =
                    ExplainedFilter(
                        purpose = SubPurpose.MODERATION,
                        accountPubKeys = accountPubKeys,
                        kinds = listOf(DeletionRequestEvent.KIND),
                        authors = byCurator.map { it.first },
                        tags = mapOf("a" to byCurator.flatMap { (curator, dTags) -> dTags.map { MuteSetEvent.createAddress(curator, it).toValue() } }),
                    ),
            )
    }
}
