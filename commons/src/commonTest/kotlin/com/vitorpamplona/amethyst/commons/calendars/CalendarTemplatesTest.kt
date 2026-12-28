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

import com.vitorpamplona.amethyst.commons.calendars.actions.CalendarTemplates
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip52Calendar.appt.tags.RSVPStatusTag
import com.vitorpamplona.quartz.nip52Calendar.appt.time.CalendarTimeSlotEvent
import com.vitorpamplona.quartz.nip52Calendar.calendar.CalendarCollectionEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The RSVPs and calendar edits the app's RSVP row / "Add to calendar" sheet and `amy calendar` both build. */
class CalendarTemplatesTest {
    private val host = "1".repeat(64)
    private val me = "2".repeat(64)
    private val appointment = Address(31923, host, "meetup")

    @Test
    fun anRsvpIsOnePerAppointmentAndTagsOnlyTheHost() {
        val template = CalendarTemplates.rsvp(appointment, "e".repeat(64), null, RSVPStatusTag.STATUS.ACCEPTED)
        assertEquals("rsvp:31923:$host:meetup", template.tags.first { it[0] == "d" }[1])
        assertEquals(listOf(appointment.toValue()), template.tags.filter { it[0] == "a" }.map { it[1] })
        assertEquals(listOf("e".repeat(64)), template.tags.filter { it[0] == "e" }.map { it[1] })
        assertEquals(listOf(host), template.tags.filter { it[0] == "p" }.map { it[1] })
        assertEquals("accepted", template.tags.first { it[0] == "status" }[1])
        assertEquals(Address(31925, me, "rsvp:31923:$host:meetup"), CalendarTemplates.rsvpAddress(me, appointment))
    }

    @Test
    fun statusesParseInAnyCase() {
        assertEquals(RSVPStatusTag.STATUS.TENTATIVE, CalendarTemplates.parseStatus(" Tentative "))
        assertNull(CalendarTemplates.parseStatus("maybe"))
    }

    @Test
    fun togglingKeepsTheCalendarsAddressAndOtherAppointments() {
        val other = Address(31922, host, "other")
        val calendar =
            CalendarCollectionEvent(
                "c".repeat(64),
                me,
                1,
                arrayOf(arrayOf("d", "mine"), arrayOf("title", "Mine"), arrayOf("a", other.toValue())),
                "about",
                "0".repeat(128),
            )
        val added = CalendarTemplates.toggle(calendar, appointment, add = true)!!
        assertEquals("mine", added.tags.first { it[0] == "d" }[1])
        assertEquals(listOf(other.toValue(), appointment.toValue()), added.tags.filter { it[0] == "a" }.map { it[1] })
        assertEquals("about", added.content)
        assertNull(CalendarTemplates.toggle(calendar, appointment, add = false), "not in it: nothing to remove")
        assertNull(CalendarTemplates.toggle(calendar, other, add = true), "already in it")
        assertEquals(emptyList(), CalendarTemplates.toggle(calendar, other, add = false)!!.tags.filter { it[0] == "a" })
    }

    private val dinner =
        CalendarTimeSlotEvent(
            "d".repeat(64),
            me,
            500,
            arrayOf(
                arrayOf("d", "dinner"),
                arrayOf("title", "Dinner"),
                arrayOf("start", "1700000000"),
                arrayOf("end", "1700003600"),
                arrayOf("start_tzid", "Europe/Lisbon"),
                arrayOf("p", host, "wss://hint.example.com", "chef"),
                arrayOf("r", "https://menu.example.com"),
                arrayOf("g", "ezs42"),
            ),
            "Long menu",
            "0".repeat(128),
        )

    private fun tags(
        tags: Array<Array<String>>,
        name: String,
    ) = tags.filter { it[0] == name }.map { it.drop(1) }

    @Test
    fun anEditKeepsWhatItDoesNotCover() {
        val details = CalendarTemplates.detailsOf(dinner)!!
        val template = CalendarTemplates.appointment(details.copy(title = "Supper", participants = listOf(host, me)), CalendarTemplates.scheduleOf(dinner)!!, dinner, now = 100)

        assertEquals(501, template.createdAt, "always newer than the version it replaces")
        assertEquals(listOf(listOf("dinner")), tags(template.tags, "d"))
        assertEquals(listOf(listOf("Supper")), tags(template.tags, "title"))
        assertEquals(listOf(listOf(host, "wss://hint.example.com", "chef"), listOf(me)), tags(template.tags, "p"))
        assertEquals(listOf(listOf("https://menu.example.com")), tags(template.tags, "r"))
        assertEquals(listOf(listOf("ezs42")), tags(template.tags, "g"))
        assertEquals("Long menu", template.content)
        assertEquals(listOf(listOf("Europe/Lisbon")), tags(template.tags, "start_tzid"))
    }

    @Test
    fun anEndCanBeTakenOut() {
        val template = CalendarTemplates.appointment(CalendarTemplates.detailsOf(dinner)!!, CalendarTemplates.Schedule.Timed(1700000000, null, null), dinner)
        assertEquals(emptyList(), tags(template.tags, "end"))
        assertEquals(emptyList(), tags(template.tags, "start_tzid"))
    }

    @Test
    fun anAllDayEventCannotBecomeTimed() {
        assertFailsWith<IllegalArgumentException> {
            CalendarTemplates.appointment(CalendarTemplates.detailsOf(dinner)!!, CalendarTemplates.Schedule.AllDay("2026-01-01", null), dinner)
        }
    }

    @Test
    fun aCalendarEditKeepsHintsAndForeignTags() {
        val calendar =
            CalendarCollectionEvent(
                "c".repeat(64),
                me,
                500,
                arrayOf(arrayOf("d", "mine"), arrayOf("title", "Mine"), arrayOf("a", appointment.toValue(), "wss://hint.example.com"), arrayOf("color", "red")),
                "about",
                "0".repeat(128),
            )
        val added = Address(31922, host, "other")
        val template = CalendarTemplates.calendar("Ours", "about", listOf(appointment, added), calendar, now = 100)
        assertEquals(501, template.createdAt)
        assertEquals(listOf(listOf("Ours")), tags(template.tags, "title"))
        assertEquals(listOf(listOf(appointment.toValue(), "wss://hint.example.com"), listOf(added.toValue())), tags(template.tags, "a"))
        assertEquals(listOf(listOf("red")), tags(template.tags, "color"))
    }

    @Test
    fun anAppointmentCarriesItsWarningAndExpirationApartFromItsEnd() {
        val details =
            CalendarTemplates.Appointment(
                title = " Meetup ",
                summary = " bring snacks ",
                locations = listOf(" "),
                hashtags = listOf("nostr"),
                participants = listOf(me),
                contentWarning = "spoilers",
                expiration = 1_900_000_000L,
            )
        val timed = CalendarTemplates.appointment(details, CalendarTemplates.Schedule.Timed(1_800_000_000L, 1_800_003_600L, "UTC"))
        assertEquals(31923, timed.kind)
        assertEquals(listOf(listOf("Meetup")), tags(timed.tags, "title"))
        assertEquals("bring snacks", timed.content)
        assertEquals(listOf(listOf("1800003600")), tags(timed.tags, "end"))
        assertEquals(listOf(listOf("spoilers")), tags(timed.tags, "content-warning"))
        assertEquals(listOf(listOf("1900000000")), tags(timed.tags, "expiration"))
        assertEquals(emptyList(), tags(timed.tags, "location"), "a blank location is not set")
        assertEquals(listOf(listOf(me)), tags(timed.tags, "p"))

        val day = CalendarTemplates.appointment(details.copy(contentWarning = "", expiration = null), CalendarTemplates.Schedule.AllDay("2027-01-02", "2027-01-03"))
        assertEquals(31922, day.kind)
        assertEquals(listOf(listOf("2027-01-02")), tags(day.tags, "start"))
        assertEquals(1, tags(day.tags, "content-warning").size, "a blank reason still marks it sensitive")
        assertEquals(emptyList(), tags(day.tags, "expiration"))
        assertNotEquals(tags(timed.tags, "d"), tags(day.tags, "d"), "no original: a new appointment")

        val plain = CalendarTemplates.appointment(CalendarTemplates.Appointment(title = "x"), CalendarTemplates.Schedule.Timed(1, null, null))
        assertTrue(plain.tags.none { it[0] == "content-warning" || it[0] == "expiration" })
    }

    @Test
    fun anEditKeepsTheWarningAndExpirationUntilTheyAreTakenOut() {
        val warned = CalendarTimeSlotEvent("d".repeat(64), me, 500, dinner.tags + arrayOf(arrayOf("content-warning", "spicy"), arrayOf("expiration", "1900000000")), "Long menu", "0".repeat(128))
        val details = CalendarTemplates.detailsOf(warned)!!
        val schedule = CalendarTemplates.scheduleOf(warned)!!

        val kept = CalendarTemplates.appointment(details.copy(title = "Supper"), schedule, warned).tags
        assertEquals(listOf(listOf("spicy")), tags(kept, "content-warning"))
        assertEquals(listOf(listOf("1900000000")), tags(kept, "expiration"))

        val cleared = CalendarTemplates.appointment(details.copy(contentWarning = null, expiration = null), schedule, warned).tags
        assertTrue(cleared.none { it[0] == "content-warning" || it[0] == "expiration" })
    }
}
