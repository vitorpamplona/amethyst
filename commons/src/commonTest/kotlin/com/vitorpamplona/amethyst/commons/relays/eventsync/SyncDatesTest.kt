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

import kotlin.test.Test
import kotlin.test.assertEquals

class SyncDatesTest {
    @Test
    fun theLastDaysAreCountedFromWhenTheSyncStarts() {
        val month = SyncDates.Last(30)
        assertEquals(SyncDates.Range(since = 7_408_000), month.resolve(now = 10_000_000))
        assertEquals(SyncDates.Range(since = 7_408_600), month.resolve(now = 10_000_600))
    }

    @Test
    fun aStartBeforeAllEventsIsNoStart() {
        assertEquals(SyncDates.Range(), SyncDates.Last(30_000).resolve(now = 1_800_000_000))
        assertEquals(SyncDates.Range(until = 200), SyncDates.Range(since = -5, until = 200).resolve(now = 10_000_000))
    }

    @Test
    fun aRangeStaysAsPicked() {
        val range = SyncDates.Range(since = 100, until = 200)
        assertEquals(range, range.resolve(now = 10_000_000))
        assertEquals(SyncDates.Range(null, null), SyncDates.ALL_TIME.resolve(now = 10_000_000))
    }
}
