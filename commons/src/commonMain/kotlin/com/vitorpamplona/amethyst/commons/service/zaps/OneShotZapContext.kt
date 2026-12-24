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
package com.vitorpamplona.amethyst.commons.service.zaps

import com.vitorpamplona.amethyst.commons.relayClient.oneshot.OneShotRelayAccess
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.fetch
import com.vitorpamplona.amethyst.commons.relayClient.oneshot.relayListOf
import com.vitorpamplona.amethyst.commons.relays.dialableReadRelays
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.isValid
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip65RelayList.AdvertisedRelayListEvent
import com.vitorpamplona.quartz.nipB1Bolt12Zaps.offer.Bolt12OfferListEvent

/**
 * A [ZapContext] over a [OneShotRelayAccess]: what a front end without a live cache (amy, a
 * test) zaps with. A person's profile (kind:0), relay list (kind:10002) and BOLT12 offers
 * (kind:10058) come from the store, and the first time one is missing they are fetched in one
 * request from the index and bootstrap relays, as the app's cache would have them.
 *
 * @param ownInbox the sender's NIP-65 inbox relays.
 * @param groupHosts the NIP-29 host relays of an event's group, when the front end knows it.
 * @param includeOffers whether a stored person without BOLT12 offers is fetched too: on when
 *   the zap can pay an offer, so a missing kind:10058 is looked for, not taken as "none".
 */
class OneShotZapContext(
    private val access: OneShotRelayAccess,
    override val signer: NostrSigner,
    private val ownInbox: suspend () -> Set<NormalizedRelayUrl>,
    private val groupHosts: suspend (Event) -> Set<NormalizedRelayUrl> = { emptySet() },
    private val timeoutMs: Long = 8_000,
    private val includeOffers: Boolean = false,
) : ZapContext {
    private val looked = HashSet<HexKey>()

    /** Fetches what the store lacks for [pubKeys] in one request; each key is asked for once. */
    override suspend fun prefetch(pubKeys: Collection<HexKey>) {
        val missing = pubKeys.filter { it.isValid() && looked.add(it) && !isStored(it) }
        if (missing.isEmpty()) return
        val filter = Filter(authors = missing, kinds = listOf(MetadataEvent.KIND, AdvertisedRelayListEvent.KIND, Bolt12OfferListEvent.KIND))
        access.fetch(access.indexRelays() + access.bootstrapRelays(), filter, timeoutMs)
    }

    private suspend fun isStored(pubKey: HexKey) =
        latest(pubKey, MetadataEvent.KIND) != null &&
            access.relayListOf(pubKey) != null &&
            (!includeOffers || latest(pubKey, Bolt12OfferListEvent.KIND) != null)

    private suspend fun latest(
        pubKey: HexKey,
        kind: Int,
    ): Event? = access.query(Filter(authors = listOf(pubKey), kinds = listOf(kind), limit = 1)).firstOrNull()

    override suspend fun ownInboxRelays(): Set<NormalizedRelayUrl> = ownInbox()

    override suspend fun relayGroupHostsFor(event: Event): Set<NormalizedRelayUrl> = groupHosts(event)

    override suspend fun lnAddressOf(pubKey: HexKey): String? {
        prefetch(listOf(pubKey))
        return (latest(pubKey, MetadataEvent.KIND) as? MetadataEvent)
            ?.contactMetaData()
            ?.lnAddress()
            ?.takeIf { it.isNotBlank() }
    }

    override suspend fun bolt12OfferOf(pubKey: HexKey): String? {
        prefetch(listOf(pubKey))
        return (latest(pubKey, Bolt12OfferListEvent.KIND) as? Bolt12OfferListEvent)?.offers()?.firstOrNull()
    }

    override suspend fun inboxRelaysOf(pubKey: HexKey): Set<NormalizedRelayUrl> {
        prefetch(listOf(pubKey))
        return access
            .relayListOf(pubKey)
            ?.dialableReadRelays()
            ?.toSet()
            .orEmpty()
    }
}
