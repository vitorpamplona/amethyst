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
package com.vitorpamplona.amethyst.ios.calendar

import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.nip52Calendar.CalendarReminderScanner
import com.vitorpamplona.amethyst.commons.model.nip52Calendar.ReminderBookings
import com.vitorpamplona.amethyst.commons.model.nip52Calendar.UpcomingAppointment
import com.vitorpamplona.amethyst.commons.model.preferences.AppPreferenceStores
import com.vitorpamplona.amethyst.commons.model.preferences.CALENDAR_REMINDER_LOG_STORE
import com.vitorpamplona.amethyst.commons.model.preferences.CALENDAR_REMINDER_SETTINGS_STORE
import com.vitorpamplona.amethyst.commons.model.preferences.CalendarReminderLogStore
import com.vitorpamplona.amethyst.commons.model.preferences.CalendarReminderSettingsStore
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.calendar_reminder_body
import com.vitorpamplona.amethyst.commons.resources.calendar_reminder_default_title
import com.vitorpamplona.amethyst.commons.ui.loadPluralStringRes
import com.vitorpamplona.amethyst.commons.ui.loadStringRes
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip52Calendar.appt.day.CalendarDateSlotEvent
import com.vitorpamplona.quartz.nip52Calendar.appt.time.CalendarTimeSlotEvent
import com.vitorpamplona.quartz.nip52Calendar.rsvp.CalendarRSVPEvent
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import platform.Foundation.NSError
import platform.UserNotifications.UNAuthorizationOptionAlert
import platform.UserNotifications.UNAuthorizationOptionSound
import platform.UserNotifications.UNMutableNotificationContent
import platform.UserNotifications.UNNotification
import platform.UserNotifications.UNNotificationPresentationOptionBanner
import platform.UserNotifications.UNNotificationPresentationOptionList
import platform.UserNotifications.UNNotificationPresentationOptionSound
import platform.UserNotifications.UNNotificationPresentationOptions
import platform.UserNotifications.UNNotificationRequest
import platform.UserNotifications.UNNotificationResponse
import platform.UserNotifications.UNNotificationSound
import platform.UserNotifications.UNTimeIntervalNotificationTrigger
import platform.UserNotifications.UNUserNotificationCenter
import platform.UserNotifications.UNUserNotificationCenterDelegateProtocol
import platform.darwin.NSObject
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.resume

/**
 * "Starting soon" reminders for appointments the user RSVP'd ACCEPTED to, as iOS local
 * notifications. Android's worker and the desktop's timer scan for reminders that are due
 * ([CalendarReminderScanner.scan]); iOS suspends the app soon after it leaves the screen, so this
 * books each reminder ahead with the system instead, which delivers it whether the app runs or
 * not. The bookings follow the cache while the app is open: an appointment that moves, a new RSVP,
 * the lead time or the switch changing all rebook within [REBOOK_INTERVAL_MS].
 *
 * A tap opens the appointment ([IosNotificationClicks]).
 */
class IosCalendarReminders(
    appStores: AppPreferenceStores,
    // The accounts loaded on this phone: their RSVPs, not their follows'.
    private val accounts: Flow<Set<HexKey>>,
    private val scope: CoroutineScope,
) {
    private val settings = CalendarReminderSettingsStore(appStores.getDataStore(CALENDAR_REMINDER_SETTINGS_STORE))
    private val log = CalendarReminderLogStore(appStores.getDataStore(CALENDAR_REMINDER_LOG_STORE))
    private val center get() = UNUserNotificationCenter.currentNotificationCenter()

    // The bookings are made ahead, so they only change when an RSVP or an appointment does.
    private val calendarChanged = Channel<Unit>(Channel.CONFLATED)

    fun start() {
        IosNotificationClicks.install()
        scope.launch {
            merge(LocalCache.live.newEventBundles, LocalCache.live.deletedEventBundles)
                .filter { notes -> notes.any { it.event?.kind in CALENDAR_KINDS } }
                .collect { calendarChanged.trySend(Unit) }
        }
        scope.launch {
            combine(settings.flow.distinctUntilChanged(), accounts.distinctUntilChanged()) { _, pubKeys -> pubKeys }
                .collectLatest { pubKeys ->
                    while (true) {
                        rebook(pubKeys)
                        // A slow fallback still books what lies past the booking limit and prunes the log.
                        withTimeoutOrNull(FALLBACK_INTERVAL_MS) { calendarChanged.receive() }
                        // Events arrive in bursts: one booking for the lot.
                        delay(SETTLE_MS)
                    }
                }
        }
    }

    // collectLatest runs one rebook at a time, so two of them can't book the same reminder.
    private suspend fun rebook(pubKeys: Set<HexKey>) {
        try {
            val reminderSettings = settings.load()
            val now = TimeUtils.now()

            if (!reminderSettings.enabled) {
                val pending = pendingIds()
                if (pending.isNotEmpty()) center.removePendingNotificationRequestsWithIdentifiers(pending.toList())
                return
            }

            val appointments = CalendarReminderScanner.upcoming(pubKeys, now)
            val notified = appointments.filterTo(HashSet()) { log.wasNotified(it.eventId, it.start) }
            val plan = ReminderBookings.plan(appointments, reminderSettings.leadMinutes, now, { it in notified }, pendingIds(), MAX_BOOKED, KEEP_DUE_SECONDS)

            if (plan.toRemove.isNotEmpty()) center.removePendingNotificationRequestsWithIdentifiers(plan.toRemove)
            CalendarReminderScanner.prune(log, now)

            // Asked only when there is a reminder to show, so nobody meets the prompt before they
            // have an appointment (iOS shows it only the first time).
            if (plan.toBook.isEmpty() || !authorized()) return

            plan.toBook.forEach { booking ->
                if (book(booking.id, booking.appointment, booking.inSeconds, booking.minutesAway)) {
                    log.markNotified(booking.appointment.eventId, booking.appointment.start)
                }
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "Booking the calendar reminders failed", e)
        }
    }

    private suspend fun book(
        id: String,
        appointment: UpcomingAppointment,
        inSeconds: Long,
        minutesAway: Int,
    ): Boolean {
        val content = UNMutableNotificationContent()
        content.setTitle(appointment.title ?: loadStringRes(Res.string.calendar_reminder_default_title))
        content.setBody(loadPluralStringRes(Res.plurals.calendar_reminder_body, minutesAway, minutesAway))
        content.setSound(UNNotificationSound.defaultSound())
        content.setThreadIdentifier(THREAD_ID)
        content.setUserInfo(mapOf<Any?, Any?>(IosNotificationClicks.LINK_KEY to appointment.deepLink))
        val trigger = UNTimeIntervalNotificationTrigger.triggerWithTimeInterval(inSeconds.coerceAtLeast(1L).toDouble(), repeats = false)
        val request = UNNotificationRequest.requestWithIdentifier(id, content, trigger)
        val error =
            suspendCancellableCoroutine<NSError?> { cont ->
                center.addNotificationRequest(request) { error -> cont.resume(error) }
            }
        if (error != null) Log.w(TAG) { "Could not book the reminder for ${appointment.eventId}: ${error.localizedDescription}" }
        return error == null
    }

    private suspend fun pendingIds(): Set<String> =
        suspendCancellableCoroutine { cont ->
            center.getPendingNotificationRequestsWithCompletionHandler { requests ->
                cont.resume(
                    requests
                        .orEmpty()
                        .mapNotNull { (it as? UNNotificationRequest)?.identifier }
                        .filterTo(HashSet()) { it.startsWith(ReminderBookings.ID_PREFIX) },
                )
            }
        }

    /** Asks once (iOS shows its prompt only the first time); a refusal books nothing. */
    private suspend fun authorized(): Boolean =
        suspendCancellableCoroutine { cont ->
            center.requestAuthorizationWithOptions(UNAuthorizationOptionAlert or UNAuthorizationOptionSound) { granted, _ -> cont.resume(granted) }
        }

    companion object {
        private const val TAG = "IosCalendarReminders"
        private const val THREAD_ID = "calendar_reminders"

        private const val FALLBACK_INTERVAL_MS = 15 * 60_000L
        private const val SETTLE_MS = 2_000L

        private val CALENDAR_KINDS = setOf(CalendarRSVPEvent.KIND, CalendarTimeSlotEvent.KIND, CalendarDateSlotEvent.KIND)

        // iOS keeps 64 pending local notifications per app: the soonest, with room for others.
        private const val MAX_BOOKED = 48
        private const val KEEP_DUE_SECONDS = 60L
    }
}

/**
 * Taps on the app's local notifications: the link they carry waits in [pending] for the logged-in
 * shell (`IosAppRoot.NavigationEffects`), which opens it. A notification that comes in while the
 * app is on screen still shows as a banner.
 */
object IosNotificationClicks {
    const val LINK_KEY = "link"

    /** The newest tapped link; the shell clears it as it opens it. */
    val pending = MutableStateFlow<String?>(null)

    // The center holds its delegate weakly.
    private val delegate = Delegate()

    fun install() {
        UNUserNotificationCenter.currentNotificationCenter().delegate = delegate
    }

    private class Delegate :
        NSObject(),
        UNUserNotificationCenterDelegateProtocol {
        override fun userNotificationCenter(
            center: UNUserNotificationCenter,
            willPresentNotification: UNNotification,
            withCompletionHandler: (UNNotificationPresentationOptions) -> Unit,
        ) {
            withCompletionHandler(UNNotificationPresentationOptionBanner or UNNotificationPresentationOptionList or UNNotificationPresentationOptionSound)
        }

        override fun userNotificationCenter(
            center: UNUserNotificationCenter,
            didReceiveNotificationResponse: UNNotificationResponse,
            withCompletionHandler: () -> Unit,
        ) {
            (didReceiveNotificationResponse.notification.request.content.userInfo[LINK_KEY] as? String)?.let { pending.value = it }
            withCompletionHandler()
        }
    }
}
