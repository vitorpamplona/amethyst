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

import com.vitorpamplona.quartz.utils.TimeUtils

/** Which dates the next sync covers, as the user picked them. */
sealed interface SyncDates {
    /** The range to sync at [now], in epoch seconds; null is no limit on that side. */
    fun resolve(now: Long = TimeUtils.now()): Range

    /** The [days] before the sync starts, counted then and not when it was picked. */
    data class Last(
        val days: Int,
    ) : SyncDates {
        override fun resolve(now: Long) = Range(since = now - days.toLong() * TimeUtils.ONE_DAY).resolve(now)
    }

    data class Range(
        val since: Long? = null,
        val until: Long? = null,
    ) : SyncDates {
        // Relays read these as unsigned numbers and refuse the whole request for a negative one.
        override fun resolve(now: Long) = if (since != null && since <= 0) copy(since = null) else this
    }

    companion object {
        val ALL_TIME = Range()
    }
}
