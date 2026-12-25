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

import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip52Calendar.appt.day.CalendarDateSlotEvent
import com.vitorpamplona.quartz.nip52Calendar.appt.time.CalendarTimeSlotEvent
import com.vitorpamplona.quartz.nip52Calendar.rsvp.CalendarRSVPEvent

// Which RSVP is each author's current answer. In the core, not the calendars feature, because the
// home feed reads it too (HomeNewThreadFeedFilter shows only an author's latest answer).

/**
 * Each author's newest RSVP to each appointment, keyed (appointment, author). RSVPs are
 * addressable with a free-form `d` tag, so one person can hold several live answers to the same
 * appointment (said "going", then "can't go" under a new d tag); only the newest is their answer.
 * RSVPs pointing at anything but an appointment kind are skipped.
 */
fun latestRsvpAnswers(rsvps: Collection<CalendarRSVPEvent>): Map<Pair<Address, HexKey>, CalendarRSVPEvent> {
    val latest = HashMap<Pair<Address, HexKey>, CalendarRSVPEvent>()
    rsvps.forEach { rsvp ->
        val target = rsvp.calendarEventAddress() ?: return@forEach
        if (target.kind != CalendarTimeSlotEvent.KIND && target.kind != CalendarDateSlotEvent.KIND) return@forEach
        val key = target to rsvp.pubKey
        val current = latest[key]
        if (current == null || rsvp.isNewerThan(current)) {
            latest[key] = rsvp
        }
    }
    return latest
}

/** Whether this RSVP is its author's current answer in [latest] (see [latestRsvpAnswers]). */
fun CalendarRSVPEvent.isLatestAnswerIn(latest: Map<Pair<Address, HexKey>, CalendarRSVPEvent>): Boolean {
    val target = calendarEventAddress() ?: return false
    return latest[target to pubKey]?.id == id
}

/** Newest first; the id breaks a same-second tie so the answer never depends on input order. */
val RSVP_NEWEST_FIRST =
    compareByDescending<CalendarRSVPEvent> { it.createdAt }.thenBy { it.id }

private fun CalendarRSVPEvent.isNewerThan(other: CalendarRSVPEvent) = RSVP_NEWEST_FIRST.compare(this, other) < 0
