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
package com.vitorpamplona.amethyst.commons.dvms

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.tags.events.isTaggedEvent
import com.vitorpamplona.quartz.nip90Dvms.contentDiscoveryResponse.DvmContentDiscoveryResponseEvent
import com.vitorpamplona.quartz.nip90Dvms.status.DvmStatusEvent

/**
 * What a DVM has answered to one request so far: its newest result (the request's kind + 1000)
 * and its newest status (kind 7000). Anyone who sees a request can answer it, so only events the
 * DVM it was sent to signed count, as in [dvmStatusFilter].
 */
@Immutable
class DvmJobReply(
    val result: Event?,
    val status: DvmStatusEvent?,
) {
    /** The notes and addresses a content-discovery result lists, in its order; null without one. */
    val references: List<String>? get() = (result as? DvmContentDiscoveryResponseEvent)?.innerTags()

    /** `payment-required`, `processing`, `error`, …; null when no status came. */
    val statusCode: String? get() = status?.status()?.code

    /** What the DVM wants paid, in millisatoshis. */
    val amountMsats: Long? get() = status?.firstAmount()?.amount

    val invoice: String? get() = status?.firstAmount()?.lnInvoice

    val needsPayment: Boolean get() = result == null && statusCode == PAYMENT_REQUIRED

    val failed: Boolean get() = result == null && statusCode == ERROR

    /** Nothing more comes unless somebody pays: a result, a price or a failure. */
    val isSettled: Boolean get() = result != null || needsPayment || failed

    companion object {
        const val PAYMENT_REQUIRED = "payment-required"
        const val ERROR = "error"

        /** A NIP-90 result's kind is its request's kind + 1000. */
        const val RESULT_KIND_OFFSET = 1_000

        fun filters(
            dvm: HexKey,
            requestId: HexKey,
            requestKind: Int,
        ): List<Filter> = listOf(dvmContentDiscoveryResponseFilter(dvm, requestId).copy(kinds = listOf(requestKind + RESULT_KIND_OFFSET)), dvmStatusFilter(dvm, requestId))

        fun of(
            events: Collection<Event>,
            dvm: HexKey,
            requestId: HexKey,
            requestKind: Int,
        ): DvmJobReply {
            val mine = events.filter { it.pubKey == dvm && it.tags.isTaggedEvent(requestId) }
            return DvmJobReply(
                result = mine.filter { it.kind == requestKind + RESULT_KIND_OFFSET }.maxByOrNull { it.createdAt },
                status = mine.filterIsInstance<DvmStatusEvent>().maxByOrNull { it.createdAt },
            )
        }
    }
}
