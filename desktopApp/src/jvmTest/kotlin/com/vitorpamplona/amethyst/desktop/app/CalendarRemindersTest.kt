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
package com.vitorpamplona.amethyst.desktop.app

import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.preferences.AppPreferenceStores
import com.vitorpamplona.amethyst.commons.model.preferences.CALENDAR_REMINDER_LOG_STORE
import com.vitorpamplona.amethyst.commons.model.preferences.CALENDAR_REMINDER_SETTINGS_STORE
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationDispatcher
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationSpec
import com.vitorpamplona.amethyst.commons.moderation.notifications.NotificationTarget
import com.vitorpamplona.amethyst.commons.moderation.notifications.PermissionState
import com.vitorpamplona.amethyst.commons.moderation.notifications.PreferencesNotificationSettings
import com.vitorpamplona.amethyst.commons.moderation.notifications.SendResult
import com.vitorpamplona.amethyst.commons.notifications.CalendarReminders
import com.vitorpamplona.quartz.nip01Core.core.AddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip52Calendar.appt.time.CalendarTimeSlotEvent
import com.vitorpamplona.quartz.nip52Calendar.rsvp.CalendarRSVPEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okio.Path.Companion.toOkioPath
import java.nio.file.Files
import java.util.Collections
import java.util.UUID
import java.util.prefs.Preferences
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The calendar reminders the desktop and the web post while they run. */
class CalendarRemindersTest {
    private val scopes = ArrayList<CoroutineScope>()
    private val dir = Files.createTempDirectory("calendar-reminders").toFile()
    private val stores = AppPreferenceStores(rootFilesDir = { dir.toOkioPath() })
    private val prefs = Preferences.userRoot().node("amethyst-test-" + UUID.randomUUID())
    private val settings = PreferencesNotificationSettings(prefs).apply { setEnabled(true) }
    private val sent: MutableList<NotificationSpec> = Collections.synchronizedList(ArrayList())
    private var result: SendResult = SendResult.Delivered
    private var allowed = true
    private val rescans = MutableSharedFlow<Unit>()

    private val me = Random.nextBytes(32).toHexKey()
    private val organizer = Random.nextBytes(32).toHexKey()

    // The cache holds notes weakly.
    private val held = ArrayList<Note>()

    private val dispatcher =
        object : NotificationDispatcher {
            override val permission = MutableStateFlow<PermissionState>(PermissionState.Granted)
            override val nativeAvailable = MutableStateFlow(true)

            override suspend fun requestPermission() = permission.value

            override suspend fun refreshPermission() = permission.value

            override suspend fun send(spec: NotificationSpec): SendResult {
                sent.add(spec)
                return result
            }

            override fun release() = Unit
        }

    @AfterTest
    fun tearDown() {
        // Windows deletes no file that is still open: wait for the reminders, then for their stores.
        runBlocking {
            scopes.forEach { it.coroutineContext.job.cancelAndJoin() }
            stores.release(CALENDAR_REMINDER_SETTINGS_STORE)
            stores.release(CALENDAR_REMINDER_LOG_STORE)
        }
        prefs.removeNode()
        assertTrue(dir.deleteRecursively())
    }

    /** One run of the app: closing it leaves only what it stored. */
    private fun open(): CoroutineScope {
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob()).also { scopes.add(it) }
        CalendarReminders(stores, settings, { dispatcher }, { setOf(me) }, scope, canPost = { allowed }, rescans = rescans).start()
        return scope
    }

    private fun consume(event: Event) {
        held.add(LocalCache.getOrCreateAddressableNote((event as AddressableEvent).address()))
        held.add(LocalCache.getOrCreateNote(event.id))
        LocalCache.justConsume(event, null, true)
    }

    private fun attend(
        name: String,
        inSeconds: Long,
    ) {
        val now = TimeUtils.now()
        consume(CalendarTimeSlotEvent(Random.nextBytes(32).toHexKey(), organizer, now, arrayOf(arrayOf("d", name), arrayOf("title", name), arrayOf("start", (now + inSeconds).toString())), "", "sig"))
        consume(CalendarRSVPEvent(Random.nextBytes(32).toHexKey(), me, now, arrayOf(arrayOf("d", "rsvp-$name"), arrayOf("status", "accepted"), arrayOf("a", "${CalendarTimeSlotEvent.KIND}:$organizer:$name")), "", "sig"))
    }

    private suspend fun waitForSent(count: Int) = withTimeout(10_000) { while (sent.size < count) delay(20) }

    @Test
    fun remindsOnceAcrossRestarts() =
        runBlocking {
            attend("standup", 10 * 60)
            attend("over", -60)
            attend("tomorrow", 24 * 60 * 60)
            val first = open()
            waitForSent(1)
            delay(300)
            first.cancel()

            open()
            delay(500)

            val spec = sent.single()
            assertEquals("standup", spec.title)
            assertTrue((spec.target as NotificationTarget.Link).uri.startsWith("nostr:naddr1"))
        }

    @Test
    fun remindsOfAnAppointmentThatArrivesLater() =
        runBlocking {
            open()
            delay(300)
            attend("late", 5 * 60)
            waitForSent(1)
            assertEquals("late", sent.single().title)
        }

    @Test
    fun aReminderThatCouldNotBeShownIsTriedAgain() =
        runBlocking {
            allowed = false
            attend("blocked", 10 * 60)
            open()
            delay(500)
            assertTrue(sent.isEmpty())

            allowed = true
            result = SendResult.Failed(IllegalStateException("no notifier"))
            rescans.emit(Unit)
            waitForSent(1)
            result = SendResult.Delivered
            rescans.emit(Unit)
            waitForSent(2)
            rescans.emit(Unit)
            delay(500)
            assertEquals(2, sent.size)
        }

    @Test
    fun staysQuietWhileNotificationsAreOff() =
        runBlocking {
            settings.setEnabled(false)
            attend("quiet", 10 * 60)
            open()
            delay(500)
            assertTrue(sent.isEmpty())

            settings.setEnabled(true)
            waitForSent(1)
            assertEquals("quiet", sent.single().title)
        }
}
