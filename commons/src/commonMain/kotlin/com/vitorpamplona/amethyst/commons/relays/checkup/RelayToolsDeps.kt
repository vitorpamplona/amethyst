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
package com.vitorpamplona.amethyst.commons.relays.checkup

import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.relays.eventsync.EventSync
import com.vitorpamplona.amethyst.commons.relays.health.RelayHealthStore
import com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.stats.RelayStats
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlinx.coroutines.CoroutineScope

/**
 * What the relay tools (Checkup, Finder, Move) need from the account's host, built once in
 * `BaseAccountViewModel`. Every client a builder returns is the caller's to `close()`.
 */
class RelayToolsDeps(
    val account: Account,
    /** Lives as long as the account's view model: a check or a copy survives leaving its screen. */
    val scope: CoroutineScope,
    /** Logs in where asked (NIP-42), skips blocked relays, keeps what it reads out of LocalCache. */
    val crawlClient: () -> INostrClient,
    /** Like [crawlClient] without its cache of whole events: for copying histories of any size. */
    val copyClient: () -> INostrClient,
    /** Like [crawlClient] but never logs in: the privacy probes read as a stranger would. */
    val anonymousClient: () -> INostrClient,
    /** False while the socket builder would not dial the relay (Tor not up yet). */
    val canDial: (NormalizedRelayUrl) -> Boolean,
    /** Every relay the app knows worth crawling, busiest first (`crawlRelayDb`). */
    val knownRelays: () -> List<NormalizedRelayUrl>,
    val relayStats: RelayStats,
    /** Passive health (7-day silence, slow p50). Null on hosts without it (iOS today). */
    val relayHealth: RelayHealthStore?,
    /** The copy engine Relay Sync uses; Move and "Copy missing" drive it. */
    val eventSync: EventSync,
    /** See `AccountCrawler.relaysAtOnce`. */
    val relaysAtOnce: (Int) -> Int = { it },
)
