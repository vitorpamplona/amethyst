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

import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.cache.filterIntoSet
import com.vitorpamplona.amethyst.commons.model.preferences.CalendarReminderLogStore
import com.vitorpamplona.amethyst.commons.model.toNostrUriOrFallback
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip52Calendar.appt.day.CalendarDateSlotEvent
import com.vitorpamplona.quartz.nip52Calendar.appt.tags.RSVPStatusTag
import com.vitorpamplona.quartz.nip52Calendar.appt.time.CalendarTimeSlotEvent
import com.vitorpamplona.quartz.nip52Calendar.rsvp.CalendarRSVPEvent

/** An appointment the user is attending that starts within the reminder lead time. */
class DueCalendarReminder(
    val eventId: HexKey,
    /** The appointment's own title; the platform words a default when it has none. */
    val title: String?,
    val minutesAway: Int,
    /** `nostr:naddr…` of the appointment, for a tap to open it. */
    val deepLink: String,
)

/**
 * Finds the "starting soon" reminders for appointments the user RSVP'd ACCEPTED to. Each platform
 * runs [scan] on its own clock (Android's periodic worker, the desktop's timer) and posts what it
 * returns through its own notifier.
 */
object CalendarReminderScanner {
    // Don't bother remembering "I notified for this" entries for events whose start was
    // more than a day ago; they can't fire again so the entry is pure overhead.
    private const val PRUNE_AGE_SECONDS = 24L * 60L * 60L

    /**
     * The ACCEPTED kind-31925 RSVPs that [pubKeys] (the accounts on this device) wrote, from
     * LocalCache. Every account counts, not only the foreground one: looking at one alone would
     * silently drop the others' reminders when the user switches accounts during the lead window.
     *
     * Only these authors: the home feed and the calendars load the RSVPs of everyone the user
     * follows, and a follow going to an event is no reason to remind the user. A range lookup per
     * author, not a walk of the whole addressable cache.
     */
    fun acceptedRsvpsInCache(pubKeys: Collection<HexKey>): List<CalendarRSVPEvent> =
        pubKeys.flatMap { pubKey ->
            LocalCache.addressables
                .filterIntoSet(CalendarRSVPEvent.KIND, pubKey) { _, note ->
                    (note.event as? CalendarRSVPEvent)?.status() == RSVPStatusTag.STATUS.ACCEPTED
                }.mapNotNull { it.event as? CalendarRSVPEvent }
        }

    /**
     * True while at least one accepted RSVP could still produce a reminder: its target event
     * either starts in the future, or hasn't been fetched yet (start unknown, so the scan must
     * keep running until the target resolves). False means nothing could ever fire.
     */
    fun couldStillFire(
        rsvps: Collection<CalendarRSVPEvent>,
        now: Long,
    ): Boolean =
        rsvps.any { rsvp ->
            val targetAddress = rsvp.calendarEventAddress() ?: return@any false
            val start =
                LocalCache.addressables
                    .get(targetAddress)
                    ?.appointmentView()
                    ?.startSeconds
            start == null || start > now
        }

    /**
     * Calls [notify] once for every appointment [pubKeys] accepted that starts between [now] and
     * [now] + [leadMinutes] and has not been notified for at that start time, records the ones
     * [notify] delivered in [log], and prunes the log of events that ended long ago. Keyed on
     * (event id, start), so a moved appointment fires again when its new start enters the window,
     * and one that could not be posted is tried again on the next scan.
     */
    suspend fun scan(
        pubKeys: Collection<HexKey>,
        leadMinutes: Int,
        log: CalendarReminderLogStore,
        now: Long,
        notify: suspend (DueCalendarReminder) -> Boolean,
    ) {
        val windowEnd = now + leadMinutes * 60L

        upcoming(pubKeys, now).forEach { appointment ->
            if (appointment.start > windowEnd) return@forEach
            if (log.wasNotified(appointment.eventId, appointment.start)) return@forEach

            val delivered = notify(appointment.dueAt(now))
            if (delivered) log.markNotified(appointment.eventId, appointment.start)
        }

        log.forgetBefore(now - PRUNE_AGE_SECONDS)
    }

    /**
     * Every appointment [pubKeys] accepted that has not started at [now], whatever the lead time:
     * what a platform that schedules its notifications ahead (iOS) books. From LocalCache, so an
     * RSVP whose appointment has not loaded yet is left out until it does.
     */
    fun upcoming(
        pubKeys: Collection<HexKey>,
        now: Long,
    ): List<UpcomingAppointment> =
        acceptedRsvpsInCache(pubKeys)
            .mapNotNull { rsvp ->
                val targetAddress = rsvp.calendarEventAddress() ?: return@mapNotNull null
                val targetNote = LocalCache.addressables.get(targetAddress) ?: return@mapNotNull null
                val view = targetNote.appointmentView() ?: return@mapNotNull null
                val start = view.startSeconds ?: return@mapNotNull null
                val eventId =
                    (targetNote.event as? CalendarTimeSlotEvent)?.id
                        ?: (targetNote.event as? CalendarDateSlotEvent)?.id
                        ?: return@mapNotNull null
                if (start < now) return@mapNotNull null
                UpcomingAppointment(eventId, start, view.title, targetAddress.toNostrUriOrFallback(null, targetNote.event))
            }.distinctBy { it.eventId to it.start }

    /** Forgets the reminders of appointments that started more than a day before [now]. */
    suspend fun prune(
        log: CalendarReminderLogStore,
        now: Long,
    ) = log.forgetBefore(now - PRUNE_AGE_SECONDS)
}

/** An accepted appointment that has not started yet. */
class UpcomingAppointment(
    val eventId: HexKey,
    /** Its start, in seconds. */
    val start: Long,
    val title: String?,
    /** `nostr:naddr…` of the appointment, for a tap to open it. */
    val deepLink: String,
) {
    /** The reminder for it at [now]. */
    fun dueAt(now: Long) = DueCalendarReminder(eventId, title, ((start - now).coerceAtLeast(0L) / 60L).toInt(), deepLink)

    /**
     * When to remind the user, [leadMinutes] before [start], seen at [now]: [ReminderTime.At] that
     * time when it is still ahead; [ReminderTime.Now] when the lead window has begun and no reminder
     * went out for this start ([alreadyNotified]); else [ReminderTime.Never].
     */
    fun reminderTime(
        leadMinutes: Int,
        now: Long,
        alreadyNotified: Boolean,
    ): ReminderTime {
        val fireAt = start - leadMinutes * 60L
        return when {
            start < now -> ReminderTime.Never
            fireAt > now -> ReminderTime.At(fireAt)
            alreadyNotified -> ReminderTime.Never
            else -> ReminderTime.Now
        }
    }
}

sealed interface ReminderTime {
    /** At [epochSeconds], ahead of now. */
    class At(
        val epochSeconds: Long,
    ) : ReminderTime

    data object Now : ReminderTime

    data object Never : ReminderTime
}

/**
 * Which local notifications a platform that books reminders ahead (iOS) adds and takes away. A
 * booking's id is `<prefix><eventId>:<start>:<fireAt>`, so the pending list alone says what is booked.
 */
object ReminderBookings {
    const val ID_PREFIX = "calendar-reminder:"

    /** What to book now, and which pending bookings to take away first. */
    class Plan(
        val toBook: List<Booking>,
        val toRemove: List<String>,
    )

    /** A reminder to book: [id] fires in [inSeconds], saying the appointment is [minutesAway]. */
    class Booking(
        val id: String,
        val appointment: UpcomingAppointment,
        val inSeconds: Long,
        val minutesAway: Int,
    )

    /**
     * Books each of [appointments] [leadMinutes] before its start, the soonest first and at most
     * [maxBooked]; one whose lead window has begun is booked to fire at once, unless [notified]
     * says its reminder was already booked or shown. A pending booking goes when its appointment is
     * gone or booked again at another time, but one of a [notified] appointment that is not
     * rebooked stays: taken away, it could never be booked again. So does one firing within
     * [keepDueSeconds], which would otherwise be lost while it is being shown.
     */
    fun plan(
        appointments: List<UpcomingAppointment>,
        leadMinutes: Int,
        now: Long,
        notified: (UpcomingAppointment) -> Boolean,
        pending: Set<String>,
        maxBooked: Int,
        keepDueSeconds: Long,
    ): Plan {
        val wanted = LinkedHashMap<String, Booking>()
        val settled = mutableSetOf<String>()
        appointments.sortedBy { it.start }.forEach { appointment ->
            val wasNotified = notified(appointment)
            if (wasNotified) settled += keyOf(appointment)
            if (wanted.size >= maxBooked) return@forEach
            when (val time = appointment.reminderTime(leadMinutes, now, wasNotified)) {
                is ReminderTime.At -> {
                    val id = idFor(appointment, time.epochSeconds)
                    wanted[id] = Booking(id, appointment, time.epochSeconds - now, ((appointment.start - time.epochSeconds) / 60L).toInt())
                }

                ReminderTime.Now -> {
                    val id = idFor(appointment, now)
                    wanted[id] = Booking(id, appointment, 1L, appointment.dueAt(now).minutesAway)
                }

                ReminderTime.Never -> {}
            }
        }

        val toBook = wanted.values.filter { it.id !in pending }
        val rebooked = toBook.mapTo(HashSet()) { keyOf(it.appointment) }
        val toRemove =
            pending.filter { id ->
                id !in wanted &&
                    (keyOf(id) in rebooked || keyOf(id) !in settled) &&
                    (fireAtOf(id) ?: 0L) > now + keepDueSeconds
            }
        return Plan(toBook, toRemove)
    }

    fun idFor(
        appointment: UpcomingAppointment,
        fireAt: Long,
    ) = "${keyOf(appointment)}:$fireAt"

    private fun keyOf(appointment: UpcomingAppointment) = "$ID_PREFIX${appointment.eventId}:${appointment.start}"

    private fun keyOf(id: String) = id.substringBeforeLast(':')

    private fun fireAtOf(id: String) = id.substringAfterLast(':').toLongOrNull()
}
