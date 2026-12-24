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
package com.vitorpamplona.amethyst.commons.model.marmot

import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.marmot.WelcomeDelivery
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent

/**
 * Where an invitee's Marmot Welcome gift wrap goes, for the app (`AccountMarmotActions`) and
 * `amy marmot group add`:
 *
 *  - the NIP-17 gift-wrap route ([wrapRoute]: the app's and amy's
 *    `BroadcastRelayPlanner.computeRelayListToBroadcast`, kind 10050 → NIP-65 read → relay hints),
 *  - plus the inviter's own outbox ([ownOutbox]), so the inviter can re-read it,
 *  - plus the invitee's DM inbox as [cache] knows it, in case the planner missed it.
 *
 * There is no public default set: an invitee who advertised nothing gets the Welcome only where
 * the inviter publishes and where the invitee was seen, as in a NIP-17 DM to them.
 */
object MarmotWelcomeRelays {
    fun choose(
        delivery: WelcomeDelivery,
        wrapRoute: (GiftWrapEvent) -> Set<NormalizedRelayUrl>,
        cache: EventCache,
        ownOutbox: Set<NormalizedRelayUrl>,
    ): Set<NormalizedRelayUrl> =
        wrapRoute(delivery.giftWrapEvent) +
            ownOutbox +
            cache
                .getOrCreateUser(delivery.recipientPubKey)
                .dmInboxRelays()
                .orEmpty()
}
