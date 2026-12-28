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
package com.vitorpamplona.amethyst.commons.calendars.create

import com.vitorpamplona.amethyst.commons.calendars.actions.CalendarTemplates.Schedule
import com.vitorpamplona.amethyst.commons.search.calendar.LocalClock
import com.vitorpamplona.amethyst.commons.search.calendar.WallClock

/**
 * The zones the times of a timed appointment are edited in. A new one ([original] null) is on this
 * device's clock. An edited one keeps the zones it names, and its form shows and reads each time on
 * that zone's clock: a meetup in Tokyo stays at seven in Tokyo wherever it is edited from.
 *
 * A zone the event leaves out, or that this device does not know, is edited on the device's clock;
 * the event keeps what it said unless that time is changed, which then names the device's zone.
 */
class AppointmentZones(
    private val original: Schedule.Timed? = null,
) {
    val startClock: WallClock = WallClock.of(original?.startTzId)

    /** NIP-52: without an `end_tzid` the end is in the start's zone. */
    private val endZone = original?.endTzId?.ifBlank { null } ?: original?.startTzId

    val endClock: WallClock = WallClock.of(endZone)

    fun schedule(
        start: Long,
        end: Long?,
    ): Schedule.Timed {
        if (original == null) return Schedule.Timed(start, end, LocalClock.zoneId())
        val startTzId = if (start == original.start || WallClock.isKnown(original.startTzId)) original.startTzId else LocalClock.zoneId()
        val endTzId = if (end == null || end == original.end || WallClock.isKnown(endZone)) original.endTzId else LocalClock.zoneId()
        return Schedule.Timed(start, end, startTzId, endTzId)
    }
}
