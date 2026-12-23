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
import com.vitorpamplona.quartz.nip52Calendar.calendar.CalendarCollectionEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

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
}
