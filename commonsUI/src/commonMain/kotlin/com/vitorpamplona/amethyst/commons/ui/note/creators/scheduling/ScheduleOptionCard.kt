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

import androidx.compose.runtime.Composable
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.schedule_post
import com.vitorpamplona.amethyst.commons.resources.schedule_post_helper
import com.vitorpamplona.amethyst.commons.resources.schedule_post_pick_label
import com.vitorpamplona.amethyst.commons.resources.schedule_post_publishes_in
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerOptionCard
import com.vitorpamplona.amethyst.commons.ui.note.durationPhrase
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.quartz.utils.TimeUtils

/** The schedule option's card: when the post goes out ("Publishes in 2 hours"). */
@Composable
fun ScheduleOptionCard(
    scheduledForSec: Long,
    onChanged: (Long) -> Unit,
    alwaysOnEnabled: Boolean,
    hasMultipleAccounts: Boolean,
    onRemove: () -> Unit,
) {
    val ahead = scheduledForSec - TimeUtils.now()
    ComposerOptionCard(
        icon = MaterialSymbols.Schedule,
        title = stringRes(Res.string.schedule_post),
        summary =
            if (ahead > 0) {
                stringRes(Res.string.schedule_post_publishes_in, durationPhrase(ahead))
            } else {
                stringRes(Res.string.schedule_post_pick_label)
            },
        info = stringRes(Res.string.schedule_post_helper),
        onRemove = onRemove,
    ) {
        ScheduleAtPicker(scheduledForSec, onChanged, alwaysOnEnabled, hasMultipleAccounts)
    }
}
