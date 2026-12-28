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
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.core.builder
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.update
import com.vitorpamplona.quartz.nip01Core.tags.aTag.ATag
import com.vitorpamplona.quartz.nip01Core.tags.aTag.aTag
import com.vitorpamplona.quartz.nip01Core.tags.aTag.removeAddress
import com.vitorpamplona.quartz.nip01Core.tags.dTag.DTag
import com.vitorpamplona.quartz.nip01Core.tags.events.ETag
import com.vitorpamplona.quartz.nip01Core.tags.geohash.GeoHashTag
import com.vitorpamplona.quartz.nip01Core.tags.hashtags.HashtagTag
import com.vitorpamplona.quartz.nip01Core.tags.hashtags.hashtags
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip23LongContent.tags.ImageTag
import com.vitorpamplona.quartz.nip23LongContent.tags.SummaryTag
import com.vitorpamplona.quartz.nip23LongContent.tags.TitleTag
import com.vitorpamplona.quartz.nip36SensitiveContent.ContentWarningTag
import com.vitorpamplona.quartz.nip36SensitiveContent.contentWarning
import com.vitorpamplona.quartz.nip36SensitiveContent.contentWarningReason
import com.vitorpamplona.quartz.nip36SensitiveContent.isSensitive
import com.vitorpamplona.quartz.nip40Expiration.ExpirationTag
import com.vitorpamplona.quartz.nip40Expiration.expiration
import com.vitorpamplona.quartz.nip52Calendar.appt.day.CalendarDateSlotEvent
import com.vitorpamplona.quartz.nip52Calendar.appt.tags.DayIndexTag
import com.vitorpamplona.quartz.nip52Calendar.appt.tags.LocationTag
import com.vitorpamplona.quartz.nip52Calendar.appt.tags.RSVPStatusTag
import com.vitorpamplona.quartz.nip52Calendar.appt.time.CalendarTimeSlotEvent
import com.vitorpamplona.quartz.nip52Calendar.calendar.CalendarCollectionEvent
import com.vitorpamplona.quartz.nip52Calendar.rsvp.CalendarRSVPEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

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
     * What a calendar event says besides when it is. Blank text is left out. [description] is the
     * event's body; null writes [summary] there too, as the app's editor (one text field) does,
     * except in an edit of an event whose body says more than its summary, which is then kept.
     */
    data class Appointment(
        val title: String,
        val summary: String = "",
        val description: String? = null,
        val imageUrl: String = "",
        val locations: List<String> = emptyList(),
        val hashtags: List<String> = emptyList(),
        val participants: List<HexKey> = emptyList(),
        /** Null leaves the location code of an edited event alone. */
        val geohash: String? = null,
        /** Marks it sensitive (NIP-36), blank for no reason; null for no warning. */
        val contentWarning: String? = null,
        /** When relays drop it (NIP-40), which is not when it ends; null for never. */
        val expiration: Long? = null,
    )

    /** When a calendar event is, which also decides its kind. */
    sealed interface Schedule {
        val kind: Int

        /** Kind 31922: `YYYY-MM-DD` dates. NIP-52's [end] is exclusive. */
        class AllDay(
            val start: String,
            val end: String?,
        ) : Schedule {
            override val kind: Int get() = CalendarDateSlotEvent.KIND
        }

        /** Kind 31923: unix seconds, shown in the named time zones. */
        class Timed(
            val start: Long,
            val end: Long?,
            val startTzId: String?,
            val endTzId: String? = startTzId,
        ) : Schedule {
            override val kind: Int get() = CalendarTimeSlotEvent.KIND
        }
    }

    /**
     * A calendar event, new or, with [original], the next version of that one at the same address.
     * An edit starts from the original's tags, so what [details] does not cover (references,
     * participants' relay hints and roles, other clients' tags) survives it.
     */
    @OptIn(ExperimentalUuidApi::class)
    fun appointment(
        details: Appointment,
        schedule: Schedule,
        original: Event? = null,
        now: Long = TimeUtils.now(),
    ): EventTemplate<Event> {
        require(original == null || original.kind == schedule.kind) { "an edit can't turn an all-day event into a timed one, or back" }
        val summary = details.summary.trim()
        return EventTemplate(
            createdAt = TimeUtils.nextCreatedAt(original?.createdAt, now),
            kind = schedule.kind,
            tags =
                (original?.tags ?: emptyArray()).builder<Event> {
                    if (original == null) addUnique(DTag.assemble(Uuid.random().toString()))
                    addUnique(TitleTag.assemble(details.title.trim()))
                    schedule(schedule)
                    single(SummaryTag.TAG_NAME, summary)
                    single(ImageTag.TAG_NAME, details.imageUrl.trim())

                    remove(LocationTag.TAG_NAME)
                    addAll(
                        details.locations
                            .map { it.trim() }
                            .filter { it.isNotEmpty() }
                            .map { LocationTag.assemble(it) },
                    )

                    remove(HashtagTag.TAG_NAME)
                    if (details.hashtags.isNotEmpty()) hashtags(details.hashtags)

                    val invited = original?.tags?.filter { it.size > 1 && it[0] == PTag.TAG_NAME }.orEmpty()
                    remove(PTag.TAG_NAME)
                    details.participants.distinct().forEach { key -> add(invited.firstOrNull { it[1] == key } ?: PTag.assemble(key, null)) }

                    details.geohash?.trim()?.let { code ->
                        remove(GeoHashTag.TAG_NAME)
                        if (code.isNotEmpty()) addAll(GeoHashTag.assemble(code).toList())
                    }

                    remove(ContentWarningTag.TAG_NAME)
                    details.contentWarning?.let { contentWarning(it.trim()) }
                    remove(ExpirationTag.TAG_NAME)
                    details.expiration?.let { expiration(it) }
                },
            content = body(details.description, summary, original),
        )
    }

    private fun TagArrayBuilder<Event>.schedule(schedule: Schedule) {
        when (schedule) {
            is Schedule.AllDay -> {
                addUnique(arrayOf("start", schedule.start))
                single("end", schedule.end.orEmpty())
            }

            is Schedule.Timed -> {
                addUnique(arrayOf("start", schedule.start.toString()))
                single("end", schedule.end?.toString().orEmpty())
                single("start_tzid", schedule.startTzId.orEmpty())
                single("end_tzid", schedule.endTzId.orEmpty())
                // NIP-52 requires the day index on a timed event: date-indexed clients query by it.
                remove(DayIndexTag.TAG_NAME)
                addAll(DayIndexTag.assembleAll(schedule.start, schedule.end))
            }
        }
    }

    /** The one [name] tag set to [value], or taken out when that is blank. */
    private fun TagArrayBuilder<Event>.single(
        name: String,
        value: String,
    ) {
        if (value.isEmpty()) remove(name) else addUnique(arrayOf(name, value))
    }

    private fun body(
        description: String?,
        summary: String,
        original: Event?,
    ): String {
        if (description != null) return description.trim()
        val before = original?.content?.takeIf { it.isNotBlank() } ?: return summary
        val summaryBefore = original.tags.firstNotNullOfOrNull(SummaryTag::parse)
        return if (summaryBefore.isNullOrBlank() || summaryBefore.trim() == before.trim()) summary else before
    }

    /**
     * What [event] (kind 31922 or 31923) says, to edit; null for any other kind. Its description is
     * null when it has a summary (an edit then keeps a body that says more than that), else its body.
     */
    fun detailsOf(event: Event): Appointment? =
        when (event) {
            is CalendarTimeSlotEvent -> event.details(event.title(), event.summary(), event.image(), event.locations(), event.hashtags(), event.participantKeys())
            is CalendarDateSlotEvent -> event.details(event.title(), event.summary(), event.image(), event.locations(), event.hashtags(), event.participantKeys())
            else -> null
        }

    private fun Event.details(
        title: String?,
        summary: String?,
        image: String?,
        locations: List<String>,
        hashtags: List<String>,
        participants: List<HexKey>,
    ) = Appointment(
        title = title.orEmpty(),
        summary = summary.orEmpty(),
        description = content.takeIf { summary.isNullOrBlank() },
        imageUrl = image.orEmpty(),
        locations = locations,
        hashtags = hashtags,
        participants = participants,
        contentWarning = if (isSensitive()) contentWarningReason().orEmpty() else null,
        expiration = expiration(),
    )

    /** When [event] is, to edit; null for any other kind or an event without a valid start. */
    fun scheduleOf(event: Event): Schedule? =
        when (event) {
            is CalendarTimeSlotEvent -> event.start()?.let { Schedule.Timed(it, event.end(), event.startTzId(), event.endTzId()) }
            is CalendarDateSlotEvent -> event.start()?.let { Schedule.AllDay(it, event.end()) }
            else -> null
        }

    /**
     * A calendar (kind 31924) listing [appointments], new or, with [original], its next version at
     * the same address. The entries it keeps keep their relay hints, and its other tags survive.
     */
    @OptIn(ExperimentalUuidApi::class)
    fun calendar(
        title: String,
        description: String,
        appointments: List<Address>,
        original: CalendarCollectionEvent? = null,
        now: Long = TimeUtils.now(),
    ): EventTemplate<CalendarCollectionEvent> =
        EventTemplate(
            createdAt = TimeUtils.nextCreatedAt(original?.createdAt, now),
            kind = CalendarCollectionEvent.KIND,
            tags =
                (original?.tags ?: emptyArray()).builder<CalendarCollectionEvent> {
                    if (original == null) addUnique(DTag.assemble(Uuid.random().toString()))
                    addUnique(TitleTag.assemble(title.trim()))
                    val listed = original?.tags?.filter { it.isNotEmpty() && it[0] == ATag.TAG_NAME }.orEmpty()
                    remove(ATag.TAG_NAME)
                    appointments.distinct().forEach { address ->
                        add(listed.firstOrNull { ATag.parseAddress(it) == address } ?: ATag.assemble(address, null))
                    }
                },
            content = description.trim(),
        )

    /**
     * [calendar] with [appointment] added to it or taken out of it, at the same address (so the
     * broadcast replaces it), everything else on it as it was. Null when there is nothing to change.
     */
    fun toggle(
        calendar: CalendarCollectionEvent,
        appointment: Address,
        add: Boolean,
    ): EventTemplate<CalendarCollectionEvent>? {
        if (add == (appointment in calendar.calendarEventAddresses())) return null
        return calendar.update(TimeUtils.nextCreatedAt(calendar.createdAt, TimeUtils.now())) {
            if (add) aTag(ATag(appointment)) else removeAddress(appointment)
        }
    }
}
