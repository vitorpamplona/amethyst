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
package com.vitorpamplona.amethyst.commons.notifications

import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.nip52Calendar.CalendarReminderScanner
import com.vitorpamplona.amethyst.commons.model.nip52Calendar.DueCalendarReminder
import com.vitorpamplona.amethyst.commons.model.nip52Calendar.hasCalendarNews
import com.vitorpamplona.amethyst.commons.model.preferences.AppPreferenceStores
import com.vitorpamplona.amethyst.commons.model.preferences.calendarReminderLog
import com.vitorpamplona.amethyst.commons.model.preferences.calendarReminderSettings
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotifKind
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationDispatcher
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationSettings
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationSpec
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationTarget
import com.vitorpamplona.amethyst.commons.moderation.notifications.SendResult
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.calendar_reminder_body
import com.vitorpamplona.amethyst.commons.resources.calendar_reminder_default_title
import com.vitorpamplona.amethyst.commons.ui.loadPluralStringRes
import com.vitorpamplona.amethyst.commons.ui.loadStringRes
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * "Starting soon" notifications for appointments the user RSVP'd ACCEPTED to, for the apps that
 * notify while they run (the desktop and the web): the shared [CalendarReminderScanner], run once a
 * minute and when a calendar event arrives. Android runs the same scan from a periodic worker.
 *
 * Fires only while both switches are on: the reminder switch in the calendar settings, and the
 * app's own notifications switch, which owns the system permission. Do-not-disturb skips the
 * scan rather than the notification, so a reminder still due when it ends goes out then. So does one
 * that came due while the app was closed, as long as the appointment has not started.
 */
class CalendarReminders(
    appStores: AppPreferenceStores,
    private val notificationSettings: NotificationSettings,
    /** Asked for only when there is a reminder to post: building it can load a native library. */
    private val dispatcher: suspend () -> NotificationDispatcher,
    /** The accounts loaded on this device: their RSVPs, not their follows'. */
    private val accounts: () -> Set<HexKey>,
    private val scope: CoroutineScope,
    /** See [NotificationSpec.threadId]. */
    private val threadIdOf: (DueCalendarReminder) -> String = { THREAD_ID },
    /** False while the system would drop a notification: a dropped reminder would count as shown. */
    private val canPost: suspend () -> Boolean = { true },
    /** More moments to look for due reminders. */
    private val rescans: Flow<Unit> = emptyFlow(),
    /** Runs while reminders are on, for an app that must load the appointments first. */
    private val whileOn: suspend () -> Unit = {},
) {
    private val settings by lazy { appStores.calendarReminderSettings() }
    private val log by lazy { appStores.calendarReminderLog() }

    fun start() {
        scope.launch {
            // One scan at a time, or two would post the same reminder.
            combine(settings.flow.distinctUntilChanged(), notificationSettings.enabled) { reminders, notifications -> reminders.enabled && notifications }
                .distinctUntilChanged()
                .collectLatest { on -> if (on) remind() }
        }
    }

    private suspend fun remind(): Unit =
        coroutineScope {
            val rescan = Channel<Unit>(Channel.CONFLATED)
            launch {
                merge(
                    rescans,
                    settings.flow.distinctUntilChanged().map {},
                    LocalCache.live.newEventBundles
                        .filter { it.hasCalendarNews() }
                        .map {},
                ).collect { rescan.trySend(Unit) }
            }
            launch { whileOn() }
            while (true) {
                scanNow()
                withTimeoutOrNull(SCAN_INTERVAL_MS) { rescan.receive() }
            }
        }

    private suspend fun scanNow() {
        try {
            val now = TimeUtils.now()
            if (notificationSettings.dnd.value.isActive(now) || !canPost()) return

            CalendarReminderScanner.scan(accounts(), settings.load().leadMinutes, log, now) { due ->
                val result =
                    dispatcher().send(
                        NotificationSpec(
                            title = due.title ?: loadStringRes(Res.string.calendar_reminder_default_title),
                            body = loadPluralStringRes(Res.plurals.calendar_reminder_body, due.minutesAway, due.minutesAway),
                            kind = NotifKind.CALENDAR,
                            threadId = threadIdOf(due),
                            // The appointment's naddr: it opens by address, whichever version is cached.
                            target = NotificationTarget.Link(due.deepLink),
                        ),
                    )
                // Not posted: leave it unmarked, so the next scan tries again while it is due.
                if (result is SendResult.Failed) Log.w(TAG, "Could not post the reminder for ${due.eventId}", result.error)
                result !is SendResult.Failed
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "Calendar reminder scan failed", e)
        }
    }

    companion object {
        private const val TAG = "CalendarReminders"
        const val THREAD_ID = "calendar_reminders"

        // The reminder screen offers lead times in minutes, so a minute is the resolution worth having.
        private const val SCAN_INTERVAL_MS = 60_000L
    }
}
