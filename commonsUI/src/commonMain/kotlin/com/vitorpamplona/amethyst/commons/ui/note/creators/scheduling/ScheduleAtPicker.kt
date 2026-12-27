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
package com.vitorpamplona.amethyst.commons.ui.note.creators.scheduling

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.schedule_post_pick_time
import com.vitorpamplona.amethyst.commons.resources.schedule_post_picker_time_title
import com.vitorpamplona.amethyst.commons.resources.schedule_post_preset_in_one_hour
import com.vitorpamplona.amethyst.commons.resources.schedule_post_preset_next_monday_morning
import com.vitorpamplona.amethyst.commons.resources.schedule_post_preset_tomorrow_morning
import com.vitorpamplona.amethyst.commons.resources.schedule_post_warning_multi
import com.vitorpamplona.amethyst.commons.resources.schedule_post_warning_single
import com.vitorpamplona.amethyst.commons.resources.schedule_post_warning_title
import com.vitorpamplona.amethyst.commons.search.calendar.LocalClock
import com.vitorpamplona.amethyst.commons.search.calendar.SearchDate
import com.vitorpamplona.amethyst.commons.ui.note.creators.expiration.DateThenTimePickerDialogs
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerActionTile
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerChoiceRow
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerChoiceTile
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerHelpText
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerTileSpacing
import com.vitorpamplona.amethyst.commons.ui.note.dateAndTimeOfDay
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.quartz.utils.TimeUtils
import com.vitorpamplona.quartz.utils.currentTimeMillis
import org.jetbrains.compose.resources.StringResource
import kotlin.math.abs

private enum class SchedulePreset(
    val label: StringResource,
) {
    IN_ONE_HOUR(Res.string.schedule_post_preset_in_one_hour),
    TOMORROW_MORNING(Res.string.schedule_post_preset_tomorrow_morning),
    NEXT_MONDAY_MORNING(Res.string.schedule_post_preset_next_monday_morning),
    ;

    /** When this preset publishes, picked now, on the quarter hour the worker fires on. */
    fun pick(): Long =
        roundUpToNextQuarterHour(
            when (this) {
                IN_ONE_HOUR -> presetInOneHour()
                TOMORROW_MORNING -> presetTomorrowMorning()
                NEXT_MONDAY_MORNING -> presetNextMondayMorning()
            },
        )
}

/** The preset [scheduledForSec] matches (within the worker's quarter hour), if any. */
private fun matchingPreset(scheduledForSec: Long): SchedulePreset? = SchedulePreset.entries.firstOrNull { abs(it.pick() - scheduledForSec) <= TimeUtils.FIFTEEN_MINUTES }

/**
 * The schedule option's tiles: presets (in 1 hour, tomorrow 9 AM, next Monday 9 AM), a custom
 * date and time (the date then the time picker), and, when always-on notifications are off, a
 * warning that the post may not fire in the background. No header: [ScheduleOptionCard] gives it one.
 *
 * The selected time is rounded up to the next quarter-hour to set realistic
 * expectations: the periodic worker that fires scheduled posts runs at
 * WorkManager's minimum 15-min interval, so per-minute precision is misleading.
 */
@Composable
fun ScheduleAtPicker(
    scheduledForSec: Long,
    onChanged: (Long) -> Unit,
    alwaysOnEnabled: Boolean = true,
    hasMultipleAccounts: Boolean = false,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(ComposerTileSpacing)) {
        var preset by remember { mutableStateOf(matchingPreset(scheduledForSec)) }
        var showPicker by remember { mutableStateOf(false) }

        ComposerChoiceRow {
            SchedulePreset.entries.forEach { option ->
                ComposerChoiceTile(
                    title = stringRes(option.label),
                    selected = preset == option,
                    onClick = {
                        preset = option
                        onChanged(option.pick())
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        ComposerActionTile(
            label = stringRes(Res.string.schedule_post_pick_time),
            value = dateAndTimeOfDay(scheduledForSec),
            icon = MaterialSymbols.CalendarMonth,
            onClick = { showPicker = true },
        )

        if (!alwaysOnEnabled) {
            ComposerHelpText(stringRes(Res.string.schedule_post_warning_title), icon = MaterialSymbols.Warning)
            ComposerHelpText(
                stringRes(if (hasMultipleAccounts) Res.string.schedule_post_warning_multi else Res.string.schedule_post_warning_single),
            )
        }

        if (showPicker) {
            DateThenTimePickerDialogs(
                initialSec = scheduledForSec,
                timeTitle = stringRes(Res.string.schedule_post_picker_time_title),
                onDismiss = { showPicker = false },
                onPicked = {
                    preset = null
                    onChanged(roundUpToNextQuarterHour(it))
                    showPicker = false
                },
            )
        }
    }
}

private fun presetInOneHour(): Long = (currentTimeMillis() / 1000) + 3600

private fun presetTomorrowMorning(): Long = nineAm(LocalClock.today().plusDays(1))

private fun presetNextMondayMorning(): Long {
    // Always step at least one day forward — if today is Monday, return next Monday.
    val tomorrow = LocalClock.today().plusDays(1)
    val monday = 1
    return nineAm(tomorrow.plusDays((monday - tomorrow.dayOfWeek()).mod(7)))
}

/** 09:00 local time on [date], read with the offset in force at 09:00, not at midnight. */
private fun nineAm(date: SearchDate): Long {
    val midnight = LocalClock.startOfDay(date)
    val guess = midnight + 9 * TimeUtils.ONE_HOUR
    return guess + LocalClock.utcOffsetSeconds(midnight) - LocalClock.utcOffsetSeconds(guess)
}

/**
 * Rounds [epochSec] up to the next 15-minute boundary. If already on a boundary,
 * returns the boundary itself. Edge case: if rounding yields a moment in the past
 * (rare — only if the user picks the exact current quarter-hour), bump forward
 * one slot.
 */
fun roundUpToNextQuarterHour(epochSec: Long): Long {
    val quarter = 15 * 60L
    val rounded = ((epochSec + quarter - 1) / quarter) * quarter
    val nowSec = currentTimeMillis() / 1000
    return if (rounded <= nowSec) rounded + quarter else rounded
}
