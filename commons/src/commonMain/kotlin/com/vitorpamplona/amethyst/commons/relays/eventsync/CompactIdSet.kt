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
package com.vitorpamplona.amethyst.commons.relays.eventsync

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.utils.concurrent.PlatformLock
import com.vitorpamplona.quartz.utils.concurrent.withLock

/**
 * A grow-only set of event ids at 16 bytes per slot (21 to 43 bytes per id), against some 150 for
 * the id's string in a hash set: a copy remembers every id it saw to the end, which can be millions.
 *
 * It keeps the first 128 bits of each id. Ids are SHA-256 hashes, so two of a copy's events never
 * share them.
 */
internal class CompactIdSet {
    private val lock = PlatformLock()

    // Pairs of longs, open addressing with linear probing. A zero pair is a free slot.
    private var slots = LongArray(INITIAL_SLOTS * 2)
    private var count = 0

    /** True when [id] was not there yet. */
    fun add(id: HexKey): Boolean {
        val high = bits(id, 0)
        val low = bits(id, 16).orOne(high)
        return lock.withLock {
            val at = slotOf(slots, high, low)
            if (!isFree(slots, at)) return@withLock false
            slots[at] = high
            slots[at + 1] = low
            count++
            // Kept under three quarters full, so probes stay short.
            if (count * 4L > (slots.size / 2) * 3L) grow()
            true
        }
    }

    operator fun contains(id: HexKey): Boolean {
        val high = bits(id, 0)
        val low = bits(id, 16).orOne(high)
        return lock.withLock { !isFree(slots, slotOf(slots, high, low)) }
    }

    fun size(): Int = lock.withLock { count }

    private fun grow() {
        val old = slots
        val bigger = LongArray(old.size * 2)
        for (i in old.indices step 2) {
            if (isFree(old, i)) continue
            val at = slotOf(bigger, old[i], old[i + 1])
            bigger[at] = old[i]
            bigger[at + 1] = old[i + 1]
        }
        slots = bigger
    }

    /** Where the pair is in [table], or the free slot it would go to. */
    private fun slotOf(
        table: LongArray,
        high: Long,
        low: Long,
    ): Int {
        val mask = table.size / 2 - 1
        // Both halves: a proof-of-work id starts with zeros.
        var slot = (high xor low xor (low ushr 32)).toInt() and mask
        while (true) {
            val at = slot * 2
            if (isFree(table, at) || (table[at] == high && table[at + 1] == low)) return at
            slot = (slot + 1) and mask
        }
    }

    private fun isFree(
        table: LongArray,
        at: Int,
    ) = table[at] == 0L && table[at + 1] == 0L

    /** Keeps an all-zero id from looking like a free slot. */
    private fun Long.orOne(high: Long) = if (this == 0L && high == 0L) 1L else this

    /** 16 hex digits of [id] from [start]. Never throws: a relay may send an id that is not hex. */
    private fun bits(
        id: HexKey,
        start: Int,
    ): Long {
        var value = 0L
        for (i in start until minOf(start + 16, id.length)) {
            val c = id[i]
            val digit = if (c in '0'..'9') c - '0' else (c.code and 0xF) + 9
            value = (value shl 4) or (digit and 0xF).toLong()
        }
        return value
    }

    private companion object {
        /** A power of two, as [slotOf]'s mask needs. */
        const val INITIAL_SLOTS = 1024
    }
}
