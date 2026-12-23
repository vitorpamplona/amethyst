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
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.aTag.ATag
import com.vitorpamplona.quartz.nip01Core.tags.aTag.aTags
import com.vitorpamplona.quartz.nip01Core.tags.events.ETag
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip52Calendar.appt.tags.RSVPStatusTag
import com.vitorpamplona.quartz.nip52Calendar.calendar.CalendarCollectionEvent
import com.vitorpamplona.quartz.nip52Calendar.rsvp.CalendarRSVPEvent

/**
 * NIP-52 answers and calendar edits, as the app's RSVP row and "Add to calendar" sheet and as
 * `amy calendar rsvp|add|remove` build them. Pure: the caller signs and sends.
 */
object CalendarTemplates {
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
