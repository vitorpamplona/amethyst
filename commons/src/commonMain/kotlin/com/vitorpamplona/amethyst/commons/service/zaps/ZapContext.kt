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

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner

/**
 * What [ZapPlanner] needs from the sender's side to pick a zap's recipients and build its
 * NIP-57 requests: the signer, the sender's own inbox, and lookups of other people's
 * Lightning address, BOLT12 offer and inbox relays.
 *
 * The app implements it over its `Account` and `LocalCache` (`AccountZapContext`); amy
 * implements it over its store and relays ([OneShotZapContext]). Both then build the same
 * requests, with the same receipt relays, through [ZapPlanner].
 */
interface ZapContext {
    /** Signs the zap requests. An anonymous zap still signs with a throwaway key inside quartz. */
    val signer: NostrSigner

    /**
     * The sender's NIP-65 inbox (read) relays: where the LNURL provider publishes the receipt
     * so the sender's own clients see the zap land. Never the outbox.
     */
    suspend fun ownInboxRelays(): Set<NormalizedRelayUrl>

    /**
     * The host relays of the NIP-29 group [event] belongs to, or empty when it belongs to none
     * (or the group is unknown). A receipt for group content belongs where the content lives.
     */
    suspend fun relayGroupHostsFor(event: Event): Set<NormalizedRelayUrl>

    /** [pubKey]'s Lightning address (`lud16`, else `lud06`), or null when none is known. */
    suspend fun lnAddressOf(pubKey: HexKey): String?

    /** The first BOLT12 offer [pubKey] publishes (kind:10058), or null. */
    suspend fun bolt12OfferOf(pubKey: HexKey): String?

    /** [pubKey]'s NIP-65 inbox relays others can dial; empty when unknown. */
    suspend fun inboxRelaysOf(pubKey: HexKey): Set<NormalizedRelayUrl>

    /**
     * Loads what [pubKeys]' lookups above need in one go, before they run one by one. A context
     * backed by a live cache has it already (the default does nothing); one that fetches on a
     * miss ([OneShotZapContext]) asks for all of them in one request instead of one per key.
     */
    suspend fun prefetch(pubKeys: Collection<HexKey>) {}
}
