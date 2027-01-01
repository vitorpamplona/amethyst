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
package com.vitorpamplona.amethyst.commons.relayClient.profile

import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.cache.ICacheProvider
import com.vitorpamplona.amethyst.commons.relayClient.subscriptions.ExplainedFilter
import com.vitorpamplona.amethyst.commons.relayClient.subscriptions.SubPurpose
import com.vitorpamplona.amethyst.commons.relays.SincePerRelayMap
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.client.pool.RelayBasedFilter
import com.vitorpamplona.quartz.nip02FollowList.ContactListEvent

val UserProfileFollowersKinds = listOf(ContactListEvent.KIND)

fun filterUserProfileFollowers(
    cache: ICacheProvider,
    user: User,
    since: SincePerRelayMap?,
): List<RelayBasedFilter> {
    val relays =
        user.inboxRelays()?.ifEmpty { null }
            ?: user.allUsedRelaysOrNull()
            ?: cache.relayHints.hintsForKey(user.pubkeyHex)

    return relays.map {
        RelayBasedFilter(
            relay = it,
            filter =
                ExplainedFilter(
                    purpose = SubPurpose.USER_PROFILE,
                    kinds = UserProfileFollowersKinds,
                    tags = mapOf("p" to listOf(user.pubkeyHex)),
                    since = since?.get(it)?.time,
                ),
        )
    }
}

/**
 * The follow lists of [authors] that name [user]: who among them follows this profile. Bounded by
 * [authors], unlike [filterUserProfileFollowers], which asks for every follower's list.
 */
fun filterUserProfileKnownFollowers(
    cache: ICacheProvider,
    user: User,
    authors: Set<HexKey>,
    since: SincePerRelayMap?,
): List<RelayBasedFilter> {
    if (authors.isEmpty()) return emptyList()

    val relays =
        user.inboxRelays()?.ifEmpty { null }
            ?: user.allUsedRelaysOrNull()
            ?: cache.relayHints.hintsForKey(user.pubkeyHex)

    // Relays refuse filters past a few hundred values, and an account can follow thousands.
    val chunks = authors.sorted().chunked(KNOWN_FOLLOWERS_PER_FILTER)
    return relays.flatMap { relay ->
        chunks.map { chunk ->
            RelayBasedFilter(
                relay = relay,
                filter =
                    ExplainedFilter(
                        purpose = SubPurpose.USER_PROFILE,
                        kinds = UserProfileFollowersKinds,
                        authors = chunk,
                        tags = mapOf("p" to listOf(user.pubkeyHex)),
                        since = since?.get(relay)?.time,
                    ),
            )
        }
    }
}

/** Matches what the app's other author lists send per filter (`MAX_FILTER_VALUES`). */
private const val KNOWN_FOLLOWERS_PER_FILTER = 500
