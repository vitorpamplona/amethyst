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
package com.vitorpamplona.amethyst.commons.ui.note.creators.expiration

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDialog
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.composer.IExpiration
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.confirm
import com.vitorpamplona.amethyst.commons.resources.duration_days
import com.vitorpamplona.amethyst.commons.resources.duration_hours
import com.vitorpamplona.amethyst.commons.resources.duration_months
import com.vitorpamplona.amethyst.commons.resources.duration_weeks
import com.vitorpamplona.amethyst.commons.resources.expiration_date_select
import com.vitorpamplona.amethyst.commons.resources.expiration_time
import com.vitorpamplona.amethyst.commons.resources.next
import com.vitorpamplona.amethyst.commons.search.calendar.LocalClock
import com.vitorpamplona.amethyst.commons.search.calendar.SearchDate
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerActionTile
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerChoiceRow
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerChoiceTile
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerTileSpacing
import com.vitorpamplona.amethyst.commons.ui.note.dateAndTimeOfDay
import com.vitorpamplona.amethyst.commons.ui.note.rememberIs24HourClock
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.quartz.utils.TimeUtils
import com.vitorpamplona.quartz.utils.currentTimeMillis
import kotlin.math.abs

/** The expiration presets, as seconds from now. */
private val EXPIRATION_PRESETS =
    listOf(
        TimeUtils.ONE_HOUR.toLong(),
        TimeUtils.ONE_DAY.toLong(),
        TimeUtils.ONE_WEEK.toLong(),
        TimeUtils.ONE_MONTH.toLong(),
    )

/** The preset [expiresAt] was set from, if it is within a few minutes of one. */
private fun matchingPreset(expiresAt: Long): Long? {
    val ahead = expiresAt - TimeUtils.now()
    return EXPIRATION_PRESETS.firstOrNull { abs(it - ahead) <= TimeUtils.TEN_MINUTES }
}

/**
 * The expiration option's tiles: presets (1 hour, 1 day, 1 week, 1 month) and a custom date and
 * time, which opens the date then the time picker. No header: [ExpirationOptionCard] gives it one.
 */
@Composable
fun ExpirationDatePicker(model: IExpiration) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(ComposerTileSpacing)) {
        var preset by remember { mutableStateOf(matchingPreset(model.expirationDate)) }
        var showPicker by remember { mutableStateOf(false) }

        ComposerChoiceRow {
            EXPIRATION_PRESETS.forEach { seconds ->
                ComposerChoiceTile(
                    title = expirationPresetLabel(seconds),
                    selected = preset == seconds,
                    onClick = {
                        preset = seconds
                        model.expirationDate = TimeUtils.now() + seconds
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        ComposerActionTile(
            label = stringRes(Res.string.expiration_date_select),
            value = dateAndTimeOfDay(model.expirationDate),
            icon = MaterialSymbols.CalendarMonth,
            onClick = { showPicker = true },
        )

        if (showPicker) {
            DateThenTimePickerDialogs(
                initialSec = model.expirationDate,
                timeTitle = stringRes(Res.string.expiration_time),
                onDismiss = { showPicker = false },
                onPicked = {
                    preset = null
                    model.expirationDate = it
                    showPicker = false
                },
            )
        }
    }
}

@Composable
private fun expirationPresetLabel(seconds: Long): String =
    when (seconds) {
        TimeUtils.ONE_HOUR.toLong() -> pluralStringRes(Res.plurals.duration_hours, 1, 1)
        TimeUtils.ONE_DAY.toLong() -> pluralStringRes(Res.plurals.duration_days, 1, 1)
        TimeUtils.ONE_WEEK.toLong() -> pluralStringRes(Res.plurals.duration_weeks, 1, 1)
        else -> pluralStringRes(Res.plurals.duration_months, 1, 1)
    }

/**
 * The composer's custom date and time: Material's date picker, then its time picker, both in this
 * device's zone. [onPicked] gets the chosen moment in epoch seconds. Shared by the expiration and
 * the schedule options.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DateThenTimePickerDialogs(
    initialSec: Long,
    timeTitle: String,
    onDismiss: () -> Unit,
    onPicked: (Long) -> Unit,
) {
    var showTimePicker by remember { mutableStateOf(false) }

    // The initial moment as a local wall-clock time: seconds since the epoch shifted by this zone's offset.
    val localSeconds = initialSec + LocalClock.utcOffsetSeconds(initialSec)
    val localSecondOfDay = localSeconds.mod(TimeUtils.ONE_DAY)
    val currentYear = SearchDate.civilFromDays(localSeconds.floorDiv(TimeUtils.ONE_DAY)).year

    val datePickerState =
        rememberDatePickerState(
            initialSelectedDateMillis = initialSec * 1000,
            yearRange = currentYear..2050,
            selectableDates =
                object : SelectableDates {
                    override fun isSelectableDate(utcTimeMillis: Long): Boolean = utcTimeMillis >= currentTimeMillis() - 86_400_000
                },
        )

    val timePickerState =
        rememberTimePickerState(
            initialHour = localSecondOfDay / TimeUtils.ONE_HOUR,
            initialMinute = (localSecondOfDay % TimeUtils.ONE_HOUR) / TimeUtils.ONE_MINUTE,
            is24Hour = rememberIs24HourClock(),
        )

    if (!showTimePicker) {
        DatePickerDialog(
            onDismissRequest = onDismiss,
            confirmButton = {
                TextButton(onClick = { showTimePicker = true }) { Text(stringRes(Res.string.next)) }
            },
        ) {
            DatePicker(state = datePickerState)
        }
    } else {
        TimePickerDialog(
            title = { Text(timeTitle) },
            onDismissRequest = onDismiss,
            confirmButton = {
                TextButton(
                    onClick = {
                        val datetimeLocalTimeZone =
                            datePickerState.selectedDateMillis?.let { localDayAtZeroHourMillis ->
                                (localDayAtZeroHourMillis / 1000) +
                                    (timePickerState.hour * TimeUtils.ONE_HOUR) +
                                    (timePickerState.minute * TimeUtils.ONE_MINUTE)
                            } ?: TimeUtils.oneDayAhead()

                        onPicked(datetimeLocalTimeZone - LocalClock.utcOffsetSeconds(TimeUtils.now()))
                    },
                ) { Text(stringRes(Res.string.confirm)) }
            },
        ) {
            TimePicker(state = timePickerState)
        }
    }
}
