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
package com.vitorpamplona.amethyst.commons.chats.privateDM.history

import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.amethyst.commons.nip99Classifieds.orders.openCheckingOrders
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import com.vitorpamplona.quartz.utils.TimeUtils

/** A private event and the gift wrap that carried it. */
class OpenedDm(
    val rumor: Event,
    val wrap: GiftWrapEvent,
)

/**
 * Reads a NIP-17 inbox newest first, opening no more wraps than the answer needs: each one costs
 * the signer two decryptions, a round trip each with a remote signer.
 *
 * What bounds it is NIP-59's backdating: a wrap is dated up to [BACKDATE_SECS] before what it
 * carries, so once enough messages are found, no wrap older than the last of them minus
 * that margin can hold a newer one, nor the deletion of one of them.
 */
class DmInboxReader(
    private val signer: NostrSigner,
) {
    /**
     * The newest [limit] of what [wraps] carry that a chat still shows ([visibleDmRumors]), that is
     * from [since] on and that [accept] takes; oldest first. A message wrapped more than once
     * (each member's copy, a resend) comes once. [accept] is asked about everything opened, even
     * what [since] leaves out, and again once more is open.
     */
    suspend fun newest(
        wraps: Collection<GiftWrapEvent>,
        limit: Int = Int.MAX_VALUE,
        since: Long? = null,
        cache: EventCache = EventCache(),
        accept: (Event) -> Boolean = { true },
    ): List<OpenedDm> {
        if (limit <= 0) return emptyList()
        val pending = wraps.distinctBy { it.id }.sortedByDescending { it.createdAt }
        val opened = LinkedHashMap<HexKey, OpenedDm>()
        val fits = { rumor: Event -> accept(rumor) && (since == null || rumor.createdAt >= since) }
        var floor = since?.minus(BACKDATE_SECS) ?: Long.MIN_VALUE
        var candidates = 0
        var next = 0
        while (next < pending.size && pending[next].createdAt >= floor) {
            val end = minOf(next + BATCH, pending.size)
            while (next < end) {
                val wrap = pending[next++]
                // Quartz forces the rumor's author to the seal's, so NIP-17's impersonation check is done.
                val rumor = wrap.openCheckingOrders(signer) ?: continue
                if (rumor.id in opened) continue
                opened[rumor.id] = OpenedDm(rumor, wrap)
                if (fits(rumor)) candidates++
            }
            if (candidates < limit) continue
            // Deletions and expirations take some of the candidates away, so only what is left counts.
            val found = visible(opened, cache, fits)
            if (found.size >= limit) floor = maxOf(floor, found[found.size - limit].rumor.createdAt - BACKDATE_SECS)
        }
        return visible(opened, cache, fits).takeLast(limit)
    }

    private fun visible(
        opened: Map<HexKey, OpenedDm>,
        cache: EventCache,
        fits: (Event) -> Boolean,
    ): List<OpenedDm> =
        visibleDmRumors(opened.values.map { it.rumor }, cache)
            .filter(fits)
            .mapNotNull { opened[it.id] }
            .sortedBy { it.rumor.createdAt }

    companion object {
        /** How far before its message a seal or wrap may be dated (NIP-59). */
        const val BACKDATE_SECS = 2L * TimeUtils.ONE_DAY

        internal const val BATCH = 100
    }
}
