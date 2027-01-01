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
@file:OptIn(ExperimentalAtomicApi::class)

package com.vitorpamplona.amethyst.commons.model.cache

import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlin.concurrent.atomics.AtomicLongArray
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/**
 * What the relay hint index was already given, by relay, so it isn't given it again. Most arrivals
 * are repeats: one per relay that has the event, and one per subscription it matches.
 *
 * A fixed-size table where an entry overwrites whatever had its slot: forgetting only means indexing
 * once more.
 */
internal class IndexedHints {
    /** What an id was indexed as. An event that was only linked still has its own links to index. */
    enum class Role { ARRIVED, EVENT, ADDRESS, KEY }

    private val slots = AtomicLongArray(SIZE)

    /** Records that [id] was indexed as [role] for [relay]. False when it is known to have been. */
    fun add(
        role: Role,
        id: String,
        relay: NormalizedRelayUrl,
    ): Boolean {
        val entry = ((id.hashCode() * 31 + role.ordinal).toLong() shl 32) or (relay.hashCode().toLong() and 0xffffffffL)
        val slot = ((entry * MIX) ushr (Long.SIZE_BITS - SIZE_BITS)).toInt()
        if (slots.loadAt(slot) == entry) return false
        slots.storeAt(slot, entry)
        return true
    }

    private companion object {
        /** 512 KB, beside the 10 MB of the index itself. */
        const val SIZE_BITS = 16
        const val SIZE = 1 shl SIZE_BITS

        /** 2^64 divided by the golden ratio: spreads both halves of the entry into the top bits. */
        const val MIX = -7046029254386353131L
    }
}
