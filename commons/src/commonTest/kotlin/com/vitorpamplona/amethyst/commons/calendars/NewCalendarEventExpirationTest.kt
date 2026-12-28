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
package com.vitorpamplona.amethyst.commons.calendars

import com.vitorpamplona.amethyst.commons.calendars.create.NewCalendarEventViewModel
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlin.test.Test
import kotlin.test.assertEquals

class NewCalendarEventExpirationTest {
    private val now = 1_800_000_000L

    @Test
    fun anEventNextWeekExpiresTheDayAfterItEnds() {
        val start = now + TimeUtils.ONE_WEEK
        val end = start + TimeUtils.ONE_HOUR
        assertEquals(end + TimeUtils.ONE_DAY, NewCalendarEventViewModel.defaultExpiration(now, start, end))
    }

    @Test
    fun anEventWithNoEndExpiresTheDayAfterItStarts() {
        val start = now + 3 * TimeUtils.ONE_DAY
        assertEquals(start + TimeUtils.ONE_DAY, NewCalendarEventViewModel.defaultExpiration(now, start, 0L))
    }

    @Test
    fun anUnsetOrPastEventExpiresADayFromNow() {
        assertEquals(now + TimeUtils.ONE_DAY, NewCalendarEventViewModel.defaultExpiration(now, 0L, 0L))
        assertEquals(now + TimeUtils.ONE_DAY, NewCalendarEventViewModel.defaultExpiration(now, now - TimeUtils.ONE_WEEK, 0L))
    }
}
