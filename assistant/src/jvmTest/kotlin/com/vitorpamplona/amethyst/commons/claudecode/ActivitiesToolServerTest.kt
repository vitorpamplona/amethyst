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
package com.vitorpamplona.amethyst.commons.claudecode

import com.vitorpamplona.amethyst.commons.claudecode.ActivitiesToolServer.CalendarTime
import com.vitorpamplona.amethyst.commons.search.calendar.SearchDate
import com.vitorpamplona.quartz.nip52Calendar.appt.tags.RSVPStatusTag
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ActivitiesToolServerTest {
    private val christmas = SearchDate.parse("2026-12-25")!!

    // 2026-12-25T00:00:00Z
    private val christmasUtc = 1_798_156_800L

    @Test
    fun readsDaysWallClockTimesAndMoments() {
        assertEquals(CalendarTime.Day(christmas), ActivitiesToolServer.timeOf("2026-12-25"))
        assertEquals(CalendarTime.Local(christmas, 19 * 3600 + 30 * 60), ActivitiesToolServer.timeOf("2026-12-25T19:30"))
        assertEquals(CalendarTime.Local(christmas, 19 * 3600 + 30 * 60 + 5), ActivitiesToolServer.timeOf("2026-12-25 19:30:05"))
        assertEquals(CalendarTime.At(christmasUtc + 19 * 3600), ActivitiesToolServer.timeOf("2026-12-25T19:00Z"))
        assertEquals(CalendarTime.At(christmasUtc + 22 * 3600), ActivitiesToolServer.timeOf("2026-12-25T19:00-03:00"))
        assertEquals(CalendarTime.At(christmasUtc + 17 * 3600 + 30 * 60), ActivitiesToolServer.timeOf("2026-12-25T23:00+05:30"))
    }

    @Test
    fun refusesWhatIsNotADateOrTime() {
        listOf(null, "", "tomorrow", "2026-02-30", "2026-12-25T25:00", "2026-12-25T19", "2026-12-25T19:00+5", "2026-12-25T19:00+19:00").forEach {
            assertNull(ActivitiesToolServer.timeOf(it), "$it")
        }
    }

    @Test
    fun wallClockTimesTakeTheZonesOffset() {
        // São Paulo: always UTC-3.
        assertEquals(christmasUtc + 22 * 3600, ActivitiesToolServer.unixOf(CalendarTime.Local(christmas, 19 * 3600)) { -3 * 3600L })
        // A day starts at the zone's midnight.
        assertEquals(christmasUtc - 3600, ActivitiesToolServer.unixOf(CalendarTime.Day(christmas)) { 3600L })
    }

    @Test
    fun aTimeAcrossAClockChangeTakesThatSidesOffset() {
        // A zone at UTC+0 that moves to UTC+1 at 2026-12-25T10:00Z: 12:00 local is after the change.
        val change = christmasUtc + 10 * 3600
        val offset = { at: Long -> if (at >= change) 3600L else 0L }
        assertEquals(christmasUtc + 11 * 3600, ActivitiesToolServer.unixOf(CalendarTime.Local(christmas, 12 * 3600), offset))
        assertEquals(christmasUtc + 8 * 3600, ActivitiesToolServer.unixOf(CalendarTime.Local(christmas, 8 * 3600), offset))
    }

    @Test
    fun rsvpStatusesInTheWordsPeopleUse() {
        assertEquals(RSVPStatusTag.STATUS.ACCEPTED, ActivitiesToolServer.statusOf("accepted"))
        assertEquals(RSVPStatusTag.STATUS.ACCEPTED, ActivitiesToolServer.statusOf("Going"))
        assertEquals(RSVPStatusTag.STATUS.DECLINED, ActivitiesToolServer.statusOf("not going"))
        assertEquals(RSVPStatusTag.STATUS.TENTATIVE, ActivitiesToolServer.statusOf("maybe"))
        assertNull(ActivitiesToolServer.statusOf("perhaps later"))
    }

    @Test
    fun everyActionAsksAndTheSpecSaysSo() {
        val names = ActivitiesToolServer.TOOLS.map { it.name }.toSet()
        assertEquals(names, ActivitiesToolServer.ALWAYS_ASK + ActivitiesToolServer.READ_ONLY_TOOLS)
        assertEquals(ActivitiesToolServer.READ_ONLY_TOOLS, ActivitiesToolServer.SPEC.readOnly)
    }
}
