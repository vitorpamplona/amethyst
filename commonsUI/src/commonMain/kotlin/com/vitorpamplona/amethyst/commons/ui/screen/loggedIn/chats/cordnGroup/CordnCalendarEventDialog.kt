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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.cordnGroup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.calendar_event_all_day
import com.vitorpamplona.amethyst.commons.resources.calendar_event_end
import com.vitorpamplona.amethyst.commons.resources.calendar_event_end_before_start
import com.vitorpamplona.amethyst.commons.resources.calendar_event_invalid
import com.vitorpamplona.amethyst.commons.resources.calendar_event_location
import com.vitorpamplona.amethyst.commons.resources.calendar_event_pick_date
import com.vitorpamplona.amethyst.commons.resources.calendar_event_start
import com.vitorpamplona.amethyst.commons.resources.calendar_event_summary
import com.vitorpamplona.amethyst.commons.resources.calendar_event_title
import com.vitorpamplona.amethyst.commons.resources.cancel
import com.vitorpamplona.amethyst.commons.resources.cordn_calendar_new_event
import com.vitorpamplona.amethyst.commons.resources.cordn_calendar_share_event
import com.vitorpamplona.amethyst.commons.search.calendar.LocalClock
import com.vitorpamplona.amethyst.commons.search.calendar.SearchDate
import com.vitorpamplona.amethyst.commons.ui.components.SpellCheckedOutlinedTextField
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.calendars.create.CalendarDateTimePickerButton
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.cordn.spec02Envelopes.CordnCalendar
import kotlinx.coroutines.launch

/**
 * Writes a NIP-52 calendar event into a cordn group, as cordn-web's event dialog does: a title, a
 * start and an optional end (a time in the reader's zone, or whole days), a location and a
 * description. [onCreate] sends the [CordnCalendar.Outbound] cordn-kmp built and says whether it
 * went; the dialog closes on true.
 *
 * An all-day event's end is the last day it covers, as the picker reads; NIP-52 and cordn-kmp
 * take the day after (exclusive), so one is added here.
 */
@Composable
fun CordnCalendarEventDialog(
    accountViewModel: AccountViewModel,
    onCreate: suspend (CordnCalendar.Outbound) -> Boolean,
    onDismiss: () -> Unit,
) {
    var title by remember { mutableStateOf("") }
    var allDay by remember { mutableStateOf(false) }
    var start by remember { mutableLongStateOf(0L) }
    var end by remember { mutableLongStateOf(0L) }
    var location by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var refused by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val endBeforeStart = end > 0L && start > 0L && end < start
    val ready = title.isNotBlank() && start > 0L && !endBeforeStart

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringRes(Res.string.cordn_calendar_new_event)) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = {
                        title = it
                        refused = false
                    },
                    label = { Text(stringRes(Res.string.calendar_event_title)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringRes(Res.string.calendar_event_all_day), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    Switch(checked = allDay, onCheckedChange = { allDay = it })
                }
                Text(stringRes(Res.string.calendar_event_start), style = MaterialTheme.typography.labelLarge)
                CalendarDateTimePickerButton(
                    unixSeconds = start,
                    placeholder = stringRes(Res.string.calendar_event_pick_date),
                    includeTime = !allDay,
                    onChange = { start = it },
                )
                Text(stringRes(Res.string.calendar_event_end), style = MaterialTheme.typography.labelLarge)
                CalendarDateTimePickerButton(
                    unixSeconds = end,
                    placeholder = stringRes(Res.string.calendar_event_pick_date),
                    includeTime = !allDay,
                    onChange = { end = it },
                )
                if (endBeforeStart) {
                    Text(stringRes(Res.string.calendar_event_end_before_start), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                OutlinedTextField(
                    value = location,
                    onValueChange = { location = it },
                    label = { Text(stringRes(Res.string.calendar_event_location)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                SpellCheckedOutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text(stringRes(Res.string.calendar_event_summary)) },
                    singleLine = false,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (refused) {
                    Text(stringRes(Res.string.calendar_event_invalid), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = ready && !sending,
                onClick = {
                    if (accountViewModel.refusesSecretKey(title, location, description)) return@TextButton
                    val outbound = buildCordnCalendarEvent(title, allDay, start, end, location, description)
                    if (outbound == null) {
                        refused = true
                        return@TextButton
                    }
                    sending = true
                    scope.launch {
                        if (onCreate(outbound)) {
                            onDismiss()
                        } else {
                            refused = true
                            sending = false
                        }
                    }
                },
            ) {
                Text(stringRes(Res.string.cordn_calendar_share_event))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringRes(Res.string.cancel)) } },
    )
}

/**
 * The zone id a timed event carries for a device in [zoneId]: as it is when it is a name other
 * cordn clients accept, else none. A zone with no region (`GMT+05:30`, `+05:30`, what java.time
 * names a fixed offset) is not one, and refusing the event for it left the user unable to create
 * any; with no zone the start, an absolute instant, still shows right in each reader's own zone.
 */
internal fun cordnEventZone(zoneId: String): String = zoneId.takeIf(CordnCalendar::isTimeZoneId).orEmpty()

/**
 * The event cordn-kmp builds from the dialog's fields, or null when it refuses them (text no
 * client would show, an end before the start).
 */
internal fun buildCordnCalendarEvent(
    title: String,
    allDay: Boolean,
    start: Long,
    end: Long,
    location: String,
    description: String,
    zoneId: String = LocalClock.zoneId(),
): CordnCalendar.Outbound? =
    try {
        val d = CordnCalendar.newIdentifier()
        if (allDay) {
            val days = LocalClock.epochDayCounter()
            val startDay = days.epochDay(start)
            val lastDay = if (end > 0L) days.epochDay(end) else startDay
            CordnCalendar.allDayEvent(
                d = d,
                title = title,
                startDate = SearchDate.civilFromDays(startDay).ymd(),
                // Exclusive: the day after the last one it covers; none for a single day.
                endDate = if (lastDay > startDay) SearchDate.civilFromDays(lastDay + 1).ymd() else null,
                description = description,
                location = location,
            )
        } else {
            CordnCalendar.timedEvent(
                d = d,
                title = title,
                startSeconds = start,
                endSeconds = end.takeIf { it > start },
                timeZone = cordnEventZone(zoneId),
                description = description,
                location = location,
            )
        }
    } catch (_: IllegalArgumentException) {
        null
    }
