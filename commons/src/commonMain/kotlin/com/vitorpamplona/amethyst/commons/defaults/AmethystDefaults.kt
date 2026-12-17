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

import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip28PublicChat.list.tags.ChannelTag
import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayInfo
import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayType
import com.vitorpamplona.quartz.nip85TrustedAssertions.list.tags.ProviderTypes
import com.vitorpamplona.quartz.nip85TrustedAssertions.list.tags.ServiceProviderTag

/**
 * Default relay/channel bundles applied to every freshly-created Amethyst
 * account. Both the Android UI (`AccountSessionManager.createNewAccount`)
 * and the `amy` CLI (`amy create`) seed new accounts from these so users
 * land in the same connected state regardless of which client they start
 * with.
 *
 * Pure data — no platform deps, no runtime config, no i18n. Change here,
 * both clients follow.
 */

val DefaultChannels =
    listOf(
        // Anigma's Nostr
        ChannelTag("25e5c82273a271cb1a840d0060391a0bf4965cafeb029d5ab55350b418953fbb", Constants.nos),
        // Amethyst's Group
        ChannelTag("42224859763652914db53052103f0b744df79dfc4efef7e950fc0802fc3df3c5", Constants.nos),
    )

val DefaultNIP65RelaySet = setOf(Constants.ditto, Constants.primal, Constants.bitcoiner)

val DefaultNIP65List =
    listOf(
        AdvertisedRelayInfo(Constants.ditto, AdvertisedRelayType.BOTH),
        AdvertisedRelayInfo(Constants.primal, AdvertisedRelayType.BOTH),
        AdvertisedRelayInfo(Constants.bitcoiner, AdvertisedRelayType.BOTH),
    )

val DefaultGlobalRelays = listOf(Constants.wine, Constants.news)

val DefaultDMRelayList = listOf(Constants.auth, Constants.primal, Constants.ditto, Constants.bitcoiner)

val DefaultSearchRelayList =
    setOf(Constants.wine, Constants.where, Constants.nostoday, Constants.ditto, Constants.brainstorm)

val DefaultIndexerRelayList =
    setOf(Constants.purplepages, Constants.coracle, Constants.userkinds, Constants.yabu, Constants.nostr1, Constants.brainstorm)

/**
 * The key Brainstorm signs its house view's kind 30382 cards with: the rank and follower rows of
 * the kind 10040 its default observer (`_@brainstorm.world`, `be7bf5de…0d0a`) publishes. The
 * house view ranks the network from Brainstorm's own seed accounts, not from the user's follows.
 */
const val BRAINSTORM_HOUSE_SERVICE_KEY = "78ed0837eba0ba244384195ce41d2a21575476a8e99e43f02d6e9729860e29e6"

/**
 * The Web of Trust a new account starts with: Brainstorm's house view, copied from its default
 * observer's kind 10040. A new user follows no one and has no provider of their own, so without
 * it nothing tells a stranger from a known account: spam bots DM every new profile within
 * minutes. With a rank provider the trust network turns on (once its cards download) and sorts
 * strangers out of the DM inbox and the curated notifications. The user can swap it for their
 * own provider, or a Brainstorm sign-up computed from their follows, in the Web of Trust settings.
 */
val DefaultTrustProviderList: List<ServiceProviderTag> =
    RelayUrlNormalizer.normalize("wss://scores.brainstorm.world").let { relay ->
        listOf(
            ServiceProviderTag(ProviderTypes.rank, BRAINSTORM_HOUSE_SERVICE_KEY, relay),
            ServiceProviderTag(ProviderTypes.followerCount, BRAINSTORM_HOUSE_SERVICE_KEY, relay),
        )
    }

/**
 * Whether this is the provider a new account starts with ([DefaultTrustProviderList]) rather than
 * one the user chose. The house view is the same for everyone, so screens that invite the user to
 * set up a Web of Trust of their own keep inviting them while it is the one in use.
 */
fun ServiceProviderTag.isDefaultTrustProvider(): Boolean = pubkey == BRAINSTORM_HOUSE_SERVICE_KEY
