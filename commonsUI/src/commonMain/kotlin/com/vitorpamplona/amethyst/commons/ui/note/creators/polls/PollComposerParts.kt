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
package com.vitorpamplona.amethyst.commons.ui.note.creators.polls

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.marmot_poll_deadline_days
import com.vitorpamplona.amethyst.commons.resources.marmot_poll_deadline_hours
import com.vitorpamplona.amethyst.commons.resources.marmot_poll_no_deadline
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.quartz.utils.TimeUtils

// The small pieces both poll composers draw with: the poll card in New Post and the group-chat
// sheet. The rest (option tiles, the deadline choices) is in PollComposer.kt.

/** The mark a voter taps: round for one answer, square for several. It morphs as the mode changes. */
@Composable
fun PollChoiceGlyph(
    multiple: Boolean,
    active: Boolean,
) {
    val corner by animateDpAsState(if (multiple) 5.dp else 10.dp)
    val color by animateColorAsState(if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline)
    Box(Modifier.size(20.dp).border(2.dp, color, RoundedCornerShape(corner)))
}

/** "Never", "1 hour", "7 days": how long a poll stays open, as its choice says it. */
@Composable
fun pollDeadlineLabel(seconds: Long?): String =
    when {
        seconds == null -> stringRes(Res.string.marmot_poll_no_deadline)
        seconds < TimeUtils.ONE_DAY -> (seconds / TimeUtils.ONE_HOUR).toInt().let { pluralStringRes(Res.plurals.marmot_poll_deadline_hours, it, it) }
        else -> (seconds / TimeUtils.ONE_DAY).toInt().let { pluralStringRes(Res.plurals.marmot_poll_deadline_days, it, it) }
    }
