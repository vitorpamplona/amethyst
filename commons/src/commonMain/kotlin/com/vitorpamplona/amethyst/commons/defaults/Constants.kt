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
package com.vitorpamplona.amethyst.commons.defaults

import com.vitorpamplona.amethyst.commons.account.startup.LocalOnlyNetwork
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer

/**
 * Relay URLs that Amethyst (and `amy`) seed new accounts with and use as
 * sensible defaults across the app. Pure data — lives in commons so JVM /
 * iOS / desktop builds get the same URLs without duplicating the list.
 */
object Constants {
    val nos = RelayUrlNormalizer.normalize("wss://nos.lol")
    val mom = RelayUrlNormalizer.normalize("wss://nostr.mom")
    val primal = RelayUrlNormalizer.normalize("wss://relay.primal.net")
    val wine = RelayUrlNormalizer.normalize("wss://nostr.wine")

    val where = RelayUrlNormalizer.normalize("wss://relay.noswhere.com")

    val bitcoiner = RelayUrlNormalizer.normalize("wss://nostr.bitcoiner.social")
    val oxtr = RelayUrlNormalizer.normalize("wss://nostr.oxtr.dev")

    val nostoday = RelayUrlNormalizer.normalize("wss://search.nos.today")
    val ditto = RelayUrlNormalizer.normalize("wss://relay.ditto.pub")
    val brainstorm = RelayUrlNormalizer.normalize("wss://search.brainstorm.world")

    val nostrcheck = RelayUrlNormalizer.normalize("wss://relay.nostrcheck.me")

    val news = RelayUrlNormalizer.normalize("wss://news.utxo.one")

    val coracle = RelayUrlNormalizer.normalize("wss://indexer.coracle.social")
    val yabu = RelayUrlNormalizer.normalize("wss://directory.yabu.me")
    val nostr1 = RelayUrlNormalizer.normalize("wss://profiles.nostr1.com")

    private val bootstrapInboxAll = setOf(primal, ditto, bitcoiner, oxtr, yabu)
    private val eventFinderRelaysAll = setOf(wine, primal, ditto, bitcoiner, oxtr)

    /**
     * The inbox an account is assumed to have until its own kind 10002 loads. A local-only run
     * ([LocalOnlyNetwork]) has none of these: its subscriptions must not plan a public relay, even
     * one the socket gate would refuse. With none of them reachable, it bootstraps from the relays
     * the run may reach instead ([LocalOnlyNetwork.bootstrap]).
     */
    val bootstrapInbox: Set<NormalizedRelayUrl> get() = LocalOnlyNetwork.bootstrap(bootstrapInboxAll)

    /** The outbox an account is assumed to have until its own list loads; see [bootstrapInbox]. */
    val eventFinderRelays: Set<NormalizedRelayUrl> get() = LocalOnlyNetwork.bootstrap(eventFinderRelaysAll)

    private val brainstormAll = setOf(brainstorm)

    /** [brainstorm] as a set, or none on a local-only run; see [bootstrapInbox]. */
    val brainstormIfReachable: Set<NormalizedRelayUrl> get() = LocalOnlyNetwork.reachable(brainstormAll)
}
