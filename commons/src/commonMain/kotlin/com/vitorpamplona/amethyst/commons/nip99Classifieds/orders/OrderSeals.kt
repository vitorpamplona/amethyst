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
package com.vitorpamplona.amethyst.commons.nip99Classifieds.orders

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip59Giftwrap.rumors.Rumor
import com.vitorpamplona.quartz.nip59Giftwrap.seals.SealEvent
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderMessageEvent
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.runCatchingCancellable

/**
 * Whether [opened], read out of [seal], is an order message whose [rumor] names another author than
 * the seal's. Opening a seal gives the message to whoever sealed it, which hides the mismatch; an
 * order moves money, so one that lies about its author is dropped instead.
 */
fun isMisattributedOrder(
    opened: Event,
    rumor: Rumor,
    seal: SealEvent,
): Boolean = opened is OrderMessageEvent && rumor.pubKey != seal.pubKey

/** What this seal holds; null for an order message [isMisattributedOrder]. */
suspend fun SealEvent.unsealCheckingOrders(signer: NostrSigner): Event? {
    val rumor = unsealRumorThrowing(signer)
    return unsealed(rumor).takeUnless { isMisattributedOrder(it, rumor, this) }
}

/** The private event in this wrap; null when it can't be opened, has no seal, or [isMisattributedOrder]. */
suspend fun GiftWrapEvent.openCheckingOrders(signer: NostrSigner): Event? {
    val seal = unwrapOrNull(signer) as? SealEvent ?: return null
    return runCatchingCancellable { seal.unsealCheckingOrders(signer) }
        .onFailure { Log.w("OrderSeals", "Could not open the seal ${seal.id}", it) }
        .getOrNull()
}
