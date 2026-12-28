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
package com.vitorpamplona.amethyst.commons.calendars.actions

import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.aTag.ATag
import com.vitorpamplona.quartz.nip01Core.tags.aTag.aTags
import com.vitorpamplona.quartz.nip01Core.tags.events.ETag
import com.vitorpamplona.quartz.nip01Core.tags.hashtags.hashtags
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip36SensitiveContent.contentWarning
import com.vitorpamplona.quartz.nip40Expiration.expiration
import com.vitorpamplona.quartz.nip52Calendar.appt.day.CalendarDateSlotEvent
import com.vitorpamplona.quartz.nip52Calendar.appt.tags.RSVPStatusTag
import com.vitorpamplona.quartz.nip52Calendar.appt.time.CalendarTimeSlotEvent
import com.vitorpamplona.quartz.nip52Calendar.calendar.CalendarCollectionEvent
import com.vitorpamplona.quartz.nip52Calendar.rsvp.CalendarRSVPEvent
import com.vitorpamplona.quartz.nip52Calendar.appt.day.image as dayImage
import com.vitorpamplona.quartz.nip52Calendar.appt.day.locations as dayLocations
import com.vitorpamplona.quartz.nip52Calendar.appt.day.participants as dayParticipants
import com.vitorpamplona.quartz.nip52Calendar.appt.day.summary as daySummary
import com.vitorpamplona.quartz.nip52Calendar.appt.time.image as timeImage
import com.vitorpamplona.quartz.nip52Calendar.appt.time.locations as timeLocations
import com.vitorpamplona.quartz.nip52Calendar.appt.time.participants as timeParticipants
import com.vitorpamplona.quartz.nip52Calendar.appt.time.summary as timeSummary

/**
 * NIP-52 appointments, answers and calendar edits, as the app's appointment composer, RSVP row and
 * "Add to calendar" sheet and as `amy calendar rsvp|add|remove` build them. Pure: the caller signs
 * and sends.
 */
object CalendarTemplates {
    /**
     * What an appointment carries besides its time: the shared fields of the all-day (31922) and
     * timed (31923) kinds. Blank text means "not set". A non-null [contentWarning] marks it
     * sensitive (NIP-36; blank for no reason) and a non-null [expiration] asks relays to drop it at
     * that unix time (NIP-40), which is not the appointment's own end.
     */
    data class AppointmentDetails(
        val title: String,
        val summary: String? = null,
        val location: String? = null,
        val image: String? = null,
        val hashtags: List<String> = emptyList(),
        val participants: List<PTag> = emptyList(),
        val contentWarning: String? = null,
        val expiration: Long? = null,
    )

    /**
     * An all-day appointment from [startDate] to [endDate] (`YYYY-MM-DD`). A non-null [dTag]
     * replaces the appointment at that address (an edit); null mints a new one.
     */
    fun dayAppointment(
        details: AppointmentDetails,
        startDate: String,
        endDate: String? = null,
        dTag: String? = null,
    ): EventTemplate<CalendarDateSlotEvent> {
        val summary = details.summary?.trim()?.ifBlank { null }
        val image = details.image?.trim()?.ifBlank { null }
        val location = details.location?.trim()?.ifBlank { null }
        val tags: TagArrayBuilder<CalendarDateSlotEvent>.() -> Unit = {
            summary?.let { daySummary(it) }
            image?.let { dayImage(it) }
            location?.let { dayLocations(listOf(it)) }
            if (details.hashtags.isNotEmpty()) hashtags(details.hashtags)
            if (details.participants.isNotEmpty()) dayParticipants(details.participants)
            details.contentWarning?.let { contentWarning(it) }
            details.expiration?.let { expiration(it) }
        }
        val title = details.title.trim()
        return if (dTag != null) {
            CalendarDateSlotEvent.build(title, startDate, summary.orEmpty(), endDate, dTag = dTag, initializer = tags)
        } else {
            CalendarDateSlotEvent.build(title, startDate, summary.orEmpty(), endDate, initializer = tags)
        }
    }

    /**
     * A timed appointment from [start] to [end] (unix seconds) in [tzId]. A non-null [dTag]
     * replaces the appointment at that address (an edit); null mints a new one.
     */
    fun timeAppointment(
        details: AppointmentDetails,
        start: Long,
        end: Long? = null,
        tzId: String? = null,
        dTag: String? = null,
    ): EventTemplate<CalendarTimeSlotEvent> {
        val summary = details.summary?.trim()?.ifBlank { null }
        val image = details.image?.trim()?.ifBlank { null }
        val location = details.location?.trim()?.ifBlank { null }
        val tags: TagArrayBuilder<CalendarTimeSlotEvent>.() -> Unit = {
            summary?.let { timeSummary(it) }
            image?.let { timeImage(it) }
            location?.let { timeLocations(listOf(it)) }
            if (details.hashtags.isNotEmpty()) hashtags(details.hashtags)
            if (details.participants.isNotEmpty()) timeParticipants(details.participants)
            details.contentWarning?.let { contentWarning(it) }
            details.expiration?.let { expiration(it) }
        }
        val title = details.title.trim()
        return if (dTag != null) {
            CalendarTimeSlotEvent.build(title, start, summary.orEmpty(), end, tzId, tzId, dTag = dTag, initializer = tags)
        } else {
            CalendarTimeSlotEvent.build(title, start, summary.orEmpty(), end, tzId, tzId, initializer = tags)
        }
    }

    /**
     * The user's one RSVP per appointment: a `d` tag derived from the appointment's coordinate,
     * so a changed answer replaces the old one (`rsvp:31923:<pubkey>:<dtag>`, readable on purpose).
     */
    fun rsvpDTag(appointment: Address): String = "rsvp:${appointment.kind}:${appointment.pubKeyHex}:${appointment.dTag}"

    /** Where [me]'s RSVP to [appointment] lives. */
    fun rsvpAddress(
        me: HexKey,
        appointment: Address,
    ): Address = Address(CalendarRSVPEvent.KIND, me, rsvpDTag(appointment))

    /**
     * [status] for [appointment], pinning the exact revision [appointmentId] that was answered (the
     * optional `e`: the `a` follows the host's edits). Only the host is `p`-tagged, as NIP-52 says;
     * the other invitees still get it, since the broadcaster follows the `a` into the appointment's
     * own `p` tags.
     */
    fun rsvp(
        appointment: Address,
        appointmentId: HexKey?,
        relayHint: NormalizedRelayUrl?,
        status: RSVPStatusTag.STATUS,
        content: String = "",
    ): EventTemplate<CalendarRSVPEvent> =
        CalendarRSVPEvent.build(
            calendarEventAddress = ATag(appointment, relayHint),
            status = status,
            content = content,
            calendarEventId = appointmentId?.let { ETag(it, relayHint, appointment.pubKeyHex) },
            calendarEventAuthor = PTag(appointment.pubKeyHex),
            dTag = rsvpDTag(appointment),
        )

    /** `accepted`, `declined` or `tentative`, in any case. */
    fun parseStatus(raw: String): RSVPStatusTag.STATUS? = RSVPStatusTag.STATUS.entries.firstOrNull { it.name.equals(raw.trim(), true) || it.value.equals(raw.trim(), true) }

    /**
     * [calendar] with [appointment] added to it or taken out of it, at the same address (so the
     * broadcast replaces it). Null when there is nothing to change.
     */
    fun toggle(
        calendar: CalendarCollectionEvent,
        appointment: Address,
        add: Boolean,
    ): EventTemplate<CalendarCollectionEvent>? {
        val current = calendar.calendarEventAddresses()
        if (add == (appointment in current)) return null
        val next = if (add) current + appointment else current.filterNot { it == appointment }
        return CalendarCollectionEvent.build(
            title = calendar.title().orEmpty(),
            content = calendar.content,
            dTag = calendar.dTag(),
        ) {
            if (next.isNotEmpty()) aTags(next.map { ATag(it) })
        }
    }
}
