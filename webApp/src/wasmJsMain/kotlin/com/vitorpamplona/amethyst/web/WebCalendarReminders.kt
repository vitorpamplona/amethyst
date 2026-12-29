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
package com.vitorpamplona.amethyst.web

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.graph.AppGraph
import com.vitorpamplona.amethyst.commons.model.nip52Calendar.AttendedAppointmentsLoader
import com.vitorpamplona.amethyst.commons.model.preferences.AppPreferenceStores
import com.vitorpamplona.amethyst.commons.moderation.notifications.PermissionState
import com.vitorpamplona.amethyst.commons.notifications.CalendarReminders
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.web_calendar_reminders_need_notifications
import com.vitorpamplona.amethyst.commons.resources.web_calendar_reminders_need_tab
import com.vitorpamplona.amethyst.commons.resources.web_calendar_reminders_unsupported
import com.vitorpamplona.amethyst.commons.resources.web_notifications
import com.vitorpamplona.amethyst.commons.resources.web_notifications_blocked
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.SettingsSubControlRow
import com.vitorpamplona.amethyst.commons.ui.stringRes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource

/**
 * The shared [CalendarReminders] in a page. The browser runs a hidden tab's timers about once a
 * minute and stops them in a tab it froze, so coming back to the tab looks at once. The cache starts
 * empty at each visit: the appointments are loaded first, and one that came due while the page was
 * closed is reminded of if it has not started.
 */
internal fun startCalendarReminders(
    appStores: AppPreferenceStores,
    notifications: WebNotifications,
    graph: AppGraph,
    scope: CoroutineScope,
) {
    if (!canNotify()) return
    val loader = AttendedAppointmentsLoader(graph.client, graph.sources.eventFinder)
    CalendarReminders(
        appStores = appStores,
        notificationSettings = notifications.settings,
        dispatcher = { notifications.dispatcher },
        accounts = { graph.accountsCache.accounts.value.keys },
        scope = scope,
        // A browser shows one notification per tag, so each appointment has its own.
        threadIdOf = { due -> "${CalendarReminders.THREAD_ID}-${due.eventId}" },
        canPost = { notifications.dispatcher.refreshPermission() == PermissionState.Granted },
        rescans = merge(visibilityChanges(), notifications.dispatcher.permission.map {}),
        whileOn = {
            graph.accountsCache.accounts.collectLatest { accounts ->
                coroutineScope {
                    accounts.values.forEach { account -> launch { loader.follow(account) } }
                }
            }
        },
    ).start()
}

/** Under the reminder switch: reminders need this tab, and the browser's permission. */
@Composable
internal fun CalendarRemindersNeed(notifications: WebNotifications) {
    if (!canNotify()) {
        ReminderNote(Res.string.web_calendar_reminders_unsupported, MaterialTheme.colorScheme.error)
        return
    }
    val enabled by notifications.settings.enabled.collectAsState()
    val permission by notifications.dispatcher.permission.collectAsState()
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) { notifications.dispatcher.refreshPermission() }

    ReminderNote(Res.string.web_calendar_reminders_need_tab, MaterialTheme.colorScheme.onSurfaceVariant)
    if (enabled && permission == PermissionState.Granted) return

    SettingsSubControlRow(stringRes(Res.string.web_notifications), stringRes(Res.string.web_calendar_reminders_need_notifications)) {
        Switch(
            checked = enabled,
            onCheckedChange = { on ->
                notifications.settings.setEnabled(on)
                if (on) scope.launch { notifications.dispatcher.requestPermission() }
            },
        )
    }
    if (enabled && permission == PermissionState.Denied) ReminderNote(Res.string.web_notifications_blocked, MaterialTheme.colorScheme.error)
}

@Composable
private fun ReminderNote(
    text: StringResource,
    color: Color,
) = Text(
    text = stringRes(text),
    style = MaterialTheme.typography.bodySmall,
    color = color,
    // Under the switch's own text, past its icon.
    modifier = Modifier.padding(start = 68.dp, end = 16.dp, bottom = 12.dp),
)
