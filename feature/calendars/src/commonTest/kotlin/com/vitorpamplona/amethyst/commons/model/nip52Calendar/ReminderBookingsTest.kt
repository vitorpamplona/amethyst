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
package com.vitorpamplona.amethyst.commons.model.nip52Calendar

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** [ReminderBookings]: what iOS books ahead and what it takes away. */
class ReminderBookingsTest {
    private val now = 1_000_000L
    private val eventId = "a".repeat(64)

    private fun appointment(startsIn: Long) = UpcomingAppointment(eventId, now + startsIn, "Standup", "nostr:naddr1x")

    private fun plan(
        appointments: List<UpcomingAppointment>,
        leadMinutes: Int,
        notified: Boolean = false,
        pending: Set<String> = emptySet(),
        maxBooked: Int = 48,
    ) = ReminderBookings.plan(appointments, leadMinutes, now, { notified }, pending, maxBooked, keepDueSeconds = 60)

    @Test
    fun booksAheadAtTheLeadTime() {
        val a = appointment(startsIn = 3_600)
        val plan = plan(listOf(a), leadMinutes = 15)

        val booking = plan.toBook.single()
        assertEquals(ReminderBookings.idFor(a, a.start - 900), booking.id)
        assertEquals(3_600L - 900, booking.inSeconds)
        assertEquals(15, booking.minutesAway)
        assertTrue(plan.toRemove.isEmpty())
    }

    @Test
    fun anAlreadyBookedReminderIsNotBookedAgain() {
        val a = appointment(startsIn = 3_600)
        val plan = plan(listOf(a), leadMinutes = 15, notified = true, pending = setOf(ReminderBookings.idFor(a, a.start - 900)))

        assertTrue(plan.toBook.isEmpty())
        assertTrue(plan.toRemove.isEmpty())
    }

    @Test
    fun aLongerLeadThatHasAlreadyBegunKeepsTheBookedReminder() {
        // Booked 15 minutes ahead; the appointment is 30 minutes away when the lead becomes 60.
        val a = appointment(startsIn = 1_800)
        val booked = ReminderBookings.idFor(a, a.start - 900)
        val plan = plan(listOf(a), leadMinutes = 60, notified = true, pending = setOf(booked))

        assertTrue(plan.toBook.isEmpty())
        assertTrue(plan.toRemove.isEmpty(), "the booked reminder is the only one left: it stays")
    }

    @Test
    fun aShorterLeadMovesTheBookedReminder() {
        val a = appointment(startsIn = 7_200)
        val old = ReminderBookings.idFor(a, a.start - 3_600)
        val plan = plan(listOf(a), leadMinutes = 15, notified = true, pending = setOf(old))

        assertEquals(ReminderBookings.idFor(a, a.start - 900), plan.toBook.single().id)
        assertEquals(listOf(old), plan.toRemove)
    }

    @Test
    fun anAppointmentThatIsGoneLosesItsBooking() {
        val a = appointment(startsIn = 7_200)
        val old = ReminderBookings.idFor(a, a.start - 900)

        assertEquals(listOf(old), plan(emptyList(), leadMinutes = 15, pending = setOf(old)).toRemove)
    }

    @Test
    fun aBookingAboutToFireIsLeftAlone() {
        val a = appointment(startsIn = 7_200)
        val firing = ReminderBookings.idFor(a, now + 30)

        assertTrue(plan(emptyList(), leadMinutes = 15, pending = setOf(firing)).toRemove.isEmpty())
    }

    @Test
    fun insideTheWindowItFiresAtOnceUnlessAlreadySent() {
        val a = appointment(startsIn = 600)

        val booking = plan(listOf(a), leadMinutes = 15).toBook.single()
        assertEquals(1L, booking.inSeconds)
        assertEquals(10, booking.minutesAway)

        assertTrue(plan(listOf(a), leadMinutes = 15, notified = true).toBook.isEmpty())
    }

    @Test
    fun onlyTheSoonestAreBooked() {
        val later = UpcomingAppointment("b".repeat(64), now + 9_000, null, "nostr:naddr1y")
        val sooner = appointment(startsIn = 5_000)

        assertEquals(listOf(sooner), plan(listOf(later, sooner), leadMinutes = 15, maxBooked = 1).toBook.map { it.appointment })
    }
}
