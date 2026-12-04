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
package com.vitorpamplona.amethyst.commons.model.cache

import com.vitorpamplona.amethyst.commons.util.KmpLock
import com.vitorpamplona.amethyst.commons.util.withLock
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent

/**
 * Zap receipts that can't be validated yet because their recipient's profile, and so their
 * lightning address, hasn't loaded. Relays don't send a receipt again once a subscription is past
 * EOSE, so the receipt waits here and is looked at again when that profile arrives.
 *
 * Bounded: at most [maxRecipients] recipients, [maxPerRecipient] receipts each, the oldest
 * dropped first.
 */
class ZapReceiptsAwaitingProfile(
    private val maxRecipients: Int = 256,
    private val maxPerRecipient: Int = 64,
) {
    class Waiting(
        val receipt: ZapReceiptEvent,
        val relay: NormalizedRelayUrl?,
    )

    private val lock = KmpLock()
    private val waiting = LinkedHashMap<HexKey, LinkedHashMap<HexKey, Waiting>>()

    fun hold(
        recipient: HexKey,
        receipt: ZapReceiptEvent,
        relay: NormalizedRelayUrl?,
    ) = lock.withLock {
        val receipts = waiting.remove(recipient) ?: LinkedHashMap()
        // Most recently held last, so the eviction below drops the recipient waited on longest.
        waiting[recipient] = receipts
        if (!receipts.containsKey(receipt.id)) receipts[receipt.id] = Waiting(receipt, relay)
        while (receipts.size > maxPerRecipient) receipts.remove(receipts.keys.first())
        while (waiting.size > maxRecipients) waiting.remove(waiting.keys.first())
    }

    /** Every receipt held for [recipient]; they are no longer held. */
    fun release(recipient: HexKey): List<Waiting> = lock.withLock { waiting.remove(recipient)?.values?.toList() ?: emptyList() }

    fun heldCount(recipient: HexKey): Int = lock.withLock { waiting[recipient]?.size ?: 0 }
}
