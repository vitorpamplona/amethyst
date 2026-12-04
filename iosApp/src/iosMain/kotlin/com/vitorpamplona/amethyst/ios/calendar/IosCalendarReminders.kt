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

import com.vitorpamplona.amethyst.commons.model.nip52Calendar.CalendarReminderScanner
import com.vitorpamplona.amethyst.commons.model.nip52Calendar.ReminderTime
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
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
    private val accounts: () -> Set<HexKey>,
    private val scope: CoroutineScope,
) {
    private val settings = CalendarReminderSettingsStore(appStores.getDataStore(CALENDAR_REMINDER_SETTINGS_STORE))
    private val log = CalendarReminderLogStore(appStores.getDataStore(CALENDAR_REMINDER_LOG_STORE))
    private val center get() = UNUserNotificationCenter.currentNotificationCenter()

    // The timer and a change of the settings must not book the same reminder twice.
    private val booking = Mutex()

    fun start() {
        IosNotificationClicks.install()
        scope.launch {
            settings.flow.distinctUntilChanged().collectLatest {
                while (true) {
                    rebook()
                    delay(REBOOK_INTERVAL_MS)
                }
            }
        }
    }

    private suspend fun rebook() {
        try {
            booking.withLock {
                val reminderSettings = settings.load()
                val now = TimeUtils.now()
                val pending = pendingIds()

                if (!reminderSettings.enabled) {
                    if (pending.isNotEmpty()) center.removePendingNotificationRequestsWithIdentifiers(pending.toList())
                    return
                }
                if (!authorized()) return

                val wanted = mutableMapOf<String, Pair<UpcomingAppointment, ReminderTime>>()
                CalendarReminderScanner
                    .upcoming(accounts(), now)
                    .sortedBy { it.start }
                    .forEach { appointment ->
                        val time = appointment.reminderTime(reminderSettings.leadMinutes, now, log.wasNotified(appointment.eventId, appointment.start))
                        val fireAt =
                            when (time) {
                                is ReminderTime.At -> time.epochSeconds
                                ReminderTime.Now -> now
                                ReminderTime.Never -> return@forEach
                            }
                        if (wanted.size < MAX_BOOKED) wanted[idFor(appointment, fireAt)] = appointment to time
                    }

                // A booking about to fire is left alone: taken away now, it would be lost, since it is marked sent.
                val stale = pending.filter { it !in wanted && (fireAtOf(it) ?: 0L) > now + KEEP_DUE_SECONDS }
                if (stale.isNotEmpty()) center.removePendingNotificationRequestsWithIdentifiers(stale)

                wanted.forEach { (id, entry) ->
                    if (id in pending) return@forEach
                    val (appointment, time) = entry
                    val (inSeconds, minutesAway) =
                        when (time) {
                            is ReminderTime.At -> (time.epochSeconds - now) to ((appointment.start - time.epochSeconds) / 60L).toInt()
                            else -> 1L to appointment.dueAt(now).minutesAway
                        }
                    if (book(id, appointment, inSeconds, minutesAway)) log.markNotified(appointment.eventId, appointment.start)
                }

                CalendarReminderScanner.prune(log, now)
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
                        .filterTo(HashSet()) { it.startsWith(ID_PREFIX) },
                )
            }
        }

    /** Asks once (iOS shows its prompt only the first time); a refusal books nothing. */
    private suspend fun authorized(): Boolean =
        suspendCancellableCoroutine { cont ->
            center.requestAuthorizationWithOptions(UNAuthorizationOptionAlert or UNAuthorizationOptionSound) { granted, _ -> cont.resume(granted) }
        }

    private fun idFor(
        appointment: UpcomingAppointment,
        fireAt: Long,
    ) = "$ID_PREFIX${appointment.eventId}:${appointment.start}:$fireAt"

    private fun fireAtOf(id: String) = id.substringAfterLast(':').toLongOrNull()

    companion object {
        private const val TAG = "IosCalendarReminders"
        private const val THREAD_ID = "calendar_reminders"
        private const val ID_PREFIX = "calendar-reminder:"

        private const val REBOOK_INTERVAL_MS = 60_000L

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
