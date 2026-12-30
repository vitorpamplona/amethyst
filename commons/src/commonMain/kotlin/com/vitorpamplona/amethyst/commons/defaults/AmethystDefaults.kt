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
import com.vitorpamplona.quartz.nip28PublicChat.list.tags.ChannelTag
import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayInfo
import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayType

/**
 * Default relay/channel bundles applied to every freshly-created Amethyst
 * account. Both the Android UI (`AccountSessionManager.createNewAccount`)
 * and the `amy` CLI (`amy create`) seed new accounts from these so users
 * land in the same connected state regardless of which client they start
 * with.
 *
 * Pure data — no platform deps, no runtime config, no i18n. Change here,
 * both clients follow. The relay lists are public relays, so a local-only run
 * ([LocalOnlyNetwork]) reads each of them without the ones it can't reach: it
 * must not plan a filter for them, let alone dial one.
 */

val DefaultChannels =
    listOf(
        // Anigma's Nostr
        ChannelTag("25e5c82273a271cb1a840d0060391a0bf4965cafeb029d5ab55350b418953fbb", Constants.nos),
        // Amethyst's Group
        ChannelTag("42224859763652914db53052103f0b744df79dfc4efef7e950fc0802fc3df3c5", Constants.nos),
    )

private val defaultNIP65RelaySetAll = setOf(Constants.ditto, Constants.primal, Constants.bitcoiner)

val DefaultNIP65RelaySet: Set<NormalizedRelayUrl> get() = LocalOnlyNetwork.reachable(defaultNIP65RelaySetAll)

private val defaultNIP65ListAll =
    listOf(
        AdvertisedRelayInfo(Constants.ditto, AdvertisedRelayType.BOTH),
        AdvertisedRelayInfo(Constants.primal, AdvertisedRelayType.BOTH),
        AdvertisedRelayInfo(Constants.bitcoiner, AdvertisedRelayType.BOTH),
    )

val DefaultNIP65List: List<AdvertisedRelayInfo> get() = if (LocalOnlyNetwork.isOn) defaultNIP65ListAll.filter { LocalOnlyNetwork.allowsRelay(it.relayUrl) } else defaultNIP65ListAll

private val defaultGlobalRelaysAll = listOf(Constants.wine, Constants.news)

val DefaultGlobalRelays: List<NormalizedRelayUrl> get() = LocalOnlyNetwork.reachable(defaultGlobalRelaysAll)

/**
 * Three at most: a DM is sent to every relay here, and the Relay Checkup flags a fourth (`RelayRole.DM_INBOX`).
 * [Constants.nostrcheck] serves gift wraps only to their recipient after a login, and honors deletions.
 */
private val defaultDMRelayListAll = listOf(Constants.nostrcheck, Constants.bitcoiner, Constants.ditto)

val DefaultDMRelayList: List<NormalizedRelayUrl> get() = LocalOnlyNetwork.reachable(defaultDMRelayListAll)

private val defaultSearchRelayListAll =
    setOf(Constants.wine, Constants.where, Constants.nostoday, Constants.ditto, Constants.brainstorm)

val DefaultSearchRelayList: Set<NormalizedRelayUrl> get() = LocalOnlyNetwork.reachable(defaultSearchRelayListAll)

/**
 * Relays that hold most people's relay lists (kind 10002), for anyone who asks. Left out because the
 * Relay Checkup fails them in this role: purplepag.es (about half of the lists, Dec 2026),
 * user.kindpag.es (often never answers a read) and search.brainstorm.world (answers only through a
 * logged-in reader's web of trust; it stays a search default).
 */
private val defaultIndexerRelayListAll =
    setOf(Constants.coracle, Constants.yabu, Constants.nostr1)

val DefaultIndexerRelayList: Set<NormalizedRelayUrl> get() = LocalOnlyNetwork.bootstrap(defaultIndexerRelayListAll)

/**
 * The account whose kind 10040 stands in for the user's own while they have none: NosFabrica's
 * Brainstorm default observer (`_@brainstorm.world`), which ranks the network from Brainstorm's
 * seed accounts. Only the observer is fixed: its list, and so the services and keys it points at,
 * are read from the relays and followed as they change. A user without a 10040 follows no one
 * the app can rank from, and spam bots DM every new profile within minutes; with the house view
 * strangers stay out of the curated notifications. Publishing any 10040, an empty one included,
 * replaces it.
 */
const val DEFAULT_TRUST_OBSERVER = "be7bf5de068c1d842ed34a7c270507ec940f5ea51671cfd062a95e9d09420d0a"

private val defaultTrustObserverRelaysAll = setOf(RelayUrlNormalizer.normalize("wss://scores.brainstorm.world"))

/** Where [DEFAULT_TRUST_OBSERVER]'s kind 10040 is read from, besides its outbox and the index relays (none in a local-only run). */
val DefaultTrustObserverRelays: Set<NormalizedRelayUrl> get() = LocalOnlyNetwork.reachable(defaultTrustObserverRelaysAll)
