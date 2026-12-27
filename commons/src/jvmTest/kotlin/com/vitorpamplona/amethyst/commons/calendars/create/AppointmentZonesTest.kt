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

import com.vitorpamplona.amethyst.commons.calendars.actions.CalendarTemplates
import com.vitorpamplona.amethyst.commons.search.calendar.WallClock
import com.vitorpamplona.quartz.nip52Calendar.appt.time.CalendarTimeSlotEvent
import java.time.Instant
import java.time.ZonedDateTime
import java.util.TimeZone
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** Editing an appointment from New York that happens somewhere else. */
class AppointmentZonesTest {
    private val deviceZone = TimeZone.getDefault()

    @BeforeTest
    fun inNewYork() = TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))

    @AfterTest
    fun backHome() = TimeZone.setDefault(deviceZone)

    private fun at(text: String) = ZonedDateTime.parse(text).toEpochSecond()

    private fun event(
        start: Long,
        end: Long?,
        vararg zones: Array<String>,
    ) = CalendarTimeSlotEvent(
        id = "id",
        pubKey = "pub",
        createdAt = 1L,
        tags = arrayOf(arrayOf("d", "x"), arrayOf("title", "Meetup"), arrayOf("start", "$start"), *listOfNotNull(end?.let { arrayOf("end", "$it") }).toTypedArray(), *zones),
        content = "",
        sig = "sig",
    )

    private fun zonesOf(event: CalendarTimeSlotEvent) = AppointmentZones(CalendarTemplates.scheduleOf(event) as CalendarTemplates.Schedule.Timed)

    /** The tags the form publishes for [event] with these times and another title. */
    private fun saved(
        event: CalendarTimeSlotEvent,
        start: Long,
        end: Long?,
    ): Map<String, List<String>> =
        CalendarTemplates
            .appointment(CalendarTemplates.Appointment("Renamed"), zonesOf(event).schedule(start, end), event)
            .tags
            .groupBy({ it[0] }, { it[1] })

    /** What the picker does when only the hour is changed on [clock]. */
    private fun withHour(
        clock: WallClock,
        seconds: Long,
        hour: Int,
    ) = clock.moved(seconds, clock.dateAt(seconds), hour, clock.secondOfDay(seconds) / 60 % 60)

    // Eight in the morning in Tokyo is the evening before in New York and in UTC.
    private val start = at("2026-07-10T08:00:00+09:00[Asia/Tokyo]")
    private val end = at("2026-07-10T14:00:00+08:00[Asia/Shanghai]")
    private val tokyo = event(start, end, arrayOf("start_tzid", "Asia/Tokyo"), arrayOf("end_tzid", "Asia/Shanghai"))

    @Test
    fun aNewTitleLeavesTheTimesAndZonesAlone() {
        val tags = saved(tokyo, start, end)

        assertEquals(listOf("Renamed"), tags["title"])
        assertEquals(listOf("$start"), tags["start"])
        assertEquals(listOf("$end"), tags["end"])
        assertEquals(listOf("Asia/Tokyo"), tags["start_tzid"])
        assertEquals(listOf("Asia/Shanghai"), tags["end_tzid"])
    }

    @Test
    fun theFormShowsEachTimeOnItsOwnClock() {
        val zones = zonesOf(tokyo)

        assertEquals("Asia/Tokyo", zones.startClock.zoneId)
        assertEquals("Asia/Shanghai", zones.endClock.zoneId)
        assertEquals(8 * 3600, zones.startClock.secondOfDay(start))
        assertEquals(14 * 3600, zones.endClock.secondOfDay(end))
        assertEquals("2026-07-10", zones.startClock.dateAt(start).ymd())
    }

    @Test
    fun anotherHourMovesItByThatMuch() {
        val later = withHour(zonesOf(tokyo).startClock, start, 10)

        assertEquals(start + 2 * 3600, later)
        assertEquals(listOf("Asia/Tokyo"), saved(tokyo, later, end)["start_tzid"])
    }

    @Test
    fun theDayTagsFollowTheMovedStart() {
        assertEquals(listOf("${start / 86_400}", "${end / 86_400}"), saved(tokyo, start, end)["D"])

        // From 23:00 UTC of the day before to 01:00 UTC of the same day as the end.
        val later = withHour(zonesOf(tokyo).startClock, start, 10)
        assertEquals(listOf("${end / 86_400}"), saved(tokyo, later, end)["D"])
    }

    @Test
    fun aDateAcrossAClockChangeKeepsTheLocalHour() {
        // Lisbon leaves summer time on Oct 25, 2026, New York a week later.
        val before = at("2026-10-24T19:00:00+01:00[Europe/Lisbon]")
        val clock = zonesOf(event(before, null, arrayOf("start_tzid", "Europe/Lisbon"))).startClock

        val after = clock.moved(before, clock.dateAt(before).plusDays(1), 19, 0)

        assertEquals("2026-10-25T19:00:00Z", Instant.ofEpochSecond(after).toString())
        assertEquals(25 * 3600L, after - before)
    }

    @Test
    fun confirmingTheRepeatedHourDoesNotMoveIt() {
        // 01:30 happens twice in Lisbon on Oct 25, 2026; this is the second one.
        val second = at("2026-10-25T01:30:00Z[UTC]")
        val clock = zonesOf(event(second, null, arrayOf("start_tzid", "Europe/Lisbon"))).startClock

        assertEquals(second, withHour(clock, second, 1))
        assertEquals(second + 3600, withHour(clock, second, 2))
    }

    @Test
    fun anUnknownOrMissingZoneIsEditedOnTheDevicesClock() {
        for (zones in listOf(emptyArray(), arrayOf(arrayOf("start_tzid", "Mars/Olympus")))) {
            val event = event(start, end, *zones)
            val clock = zonesOf(event).startClock
            assertEquals(WallClock.DEVICE, clock)
            assertEquals(19 * 3600, clock.secondOfDay(start))

            val untouched = saved(event, start, end)
            assertEquals(listOf("$start"), untouched["start"])
            assertEquals(zones.firstOrNull()?.let { listOf(it[1]) }, untouched["start_tzid"])

            val moved = withHour(clock, start, 20)
            assertEquals(start + 3600, moved)
            assertEquals(listOf("America/New_York"), saved(event, moved, end)["start_tzid"])
        }
    }

    @Test
    fun aNewEventIsInTheDevicesZone() {
        val new = AppointmentZones().schedule(start, end)

        assertEquals("America/New_York", new.startTzId)
        assertEquals("America/New_York", new.endTzId)
        assertEquals(WallClock.DEVICE, AppointmentZones().startClock)
    }
}
