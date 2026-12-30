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

import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.schedule_post_warning_multi
import com.vitorpamplona.amethyst.commons.resources.schedule_post_warning_single
import com.vitorpamplona.amethyst.commons.resources.schedule_post_warning_title
import com.vitorpamplona.amethyst.commons.resources.schedule_post_warning_while_open
import com.vitorpamplona.amethyst.commons.resources.schedule_post_warning_while_open_multi
import com.vitorpamplona.amethyst.commons.ui.platform.ScheduledPostDelivery
import org.jetbrains.compose.resources.StringResource

/** Why a scheduled post may not go out at its time, shown under the schedule picker. */
enum class ScheduleWarning(
    val title: StringResource?,
    val text: StringResource,
) {
    ALWAYS_ON_OFF(Res.string.schedule_post_warning_title, Res.string.schedule_post_warning_single),
    ALWAYS_ON_OFF_MULTI(Res.string.schedule_post_warning_title, Res.string.schedule_post_warning_multi),
    WHILE_OPEN(null, Res.string.schedule_post_warning_while_open),
    WHILE_OPEN_MULTI(null, Res.string.schedule_post_warning_while_open_multi),
    ;

    companion object {
        /** None where posts go out with the app closed, or the always-on service runs. */
        fun of(
            delivery: ScheduledPostDelivery,
            alwaysOnEnabled: Boolean,
            hasMultipleAccounts: Boolean,
        ): ScheduleWarning? =
            when (delivery) {
                ScheduledPostDelivery.BACKGROUND -> {
                    null
                }

                ScheduledPostDelivery.ALWAYS_ON_SERVICE -> {
                    when {
                        alwaysOnEnabled -> null
                        hasMultipleAccounts -> ALWAYS_ON_OFF_MULTI
                        else -> ALWAYS_ON_OFF
                    }
                }

                ScheduledPostDelivery.WHILE_OPEN -> {
                    if (hasMultipleAccounts) WHILE_OPEN_MULTI else WHILE_OPEN
                }
            }
    }
}
