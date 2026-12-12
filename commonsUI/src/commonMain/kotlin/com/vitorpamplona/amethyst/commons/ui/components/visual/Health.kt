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
package com.vitorpamplona.amethyst.commons.ui.components.visual

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.media_server_status_offline
import com.vitorpamplona.amethyst.commons.resources.media_server_status_online
import com.vitorpamplona.amethyst.commons.resources.media_server_status_slow
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.placeholderText

/** How well a server, relay, mint or coordinator answers: one scale for every health dot. */
enum class HealthLevel {
    GOOD,
    SLOW,
    DOWN,
    CHECKING,
    UNKNOWN,
    ;

    val tone: VisualTone
        get() =
            when (this) {
                GOOD -> VisualTone.GOOD
                SLOW -> VisualTone.WARN
                DOWN -> VisualTone.BAD
                CHECKING, UNKNOWN -> VisualTone.NEUTRAL
            }
}

/**
 * The one latency scale. Relay rows, relay info, media servers and the latency chips used to
 * disagree (150/300 ms on one screen, 300/1000 ms on another), so the same relay read green on one
 * screen and amber on the next.
 */
object HealthScale {
    const val GOOD_UNDER_MS = 300L
    const val SLOW_UNDER_MS = 1000L

    fun ofLatency(ms: Long?): HealthLevel =
        when {
            ms == null || ms <= 0 -> HealthLevel.UNKNOWN
            ms < GOOD_UNDER_MS -> HealthLevel.GOOD
            ms < SLOW_UNDER_MS -> HealthLevel.SLOW
            else -> HealthLevel.DOWN
        }

    /** Share of successful attempts (0..1) on the same three steps: 95% and up is healthy. */
    fun ofSuccessRate(rate: Double?): HealthLevel =
        when {
            rate == null -> HealthLevel.UNKNOWN
            rate >= 0.95 -> HealthLevel.GOOD
            rate >= 0.75 -> HealthLevel.SLOW
            else -> HealthLevel.DOWN
        }
}

@Composable
fun HealthLevel.defaultLabel(): String? =
    when (this) {
        HealthLevel.GOOD -> stringRes(Res.string.media_server_status_online)
        HealthLevel.SLOW -> stringRes(Res.string.media_server_status_slow)
        HealthLevel.DOWN -> stringRes(Res.string.media_server_status_offline)
        else -> null
    }

/** A coloured dot for [level] (a small spinner while checking). Glyph-free, so it fits beside a favicon. */
@Composable
fun HealthDot(
    level: HealthLevel,
    modifier: Modifier = Modifier,
    size: Dp = 9.dp,
    contentDescription: String? = level.defaultLabel(),
) {
    if (level == HealthLevel.CHECKING) {
        CircularProgressIndicator(
            modifier = modifier.size(size + 3.dp),
            strokeWidth = 2.dp,
            color = MaterialTheme.colorScheme.placeholderText,
        )
        return
    }
    val color = if (level == HealthLevel.UNKNOWN) MaterialTheme.colorScheme.placeholderText else level.tone.color()
    Box(
        modifier =
            modifier
                .size(size)
                .clip(CircleShape)
                .background(color)
                .then(if (contentDescription != null) Modifier.semantics { this.contentDescription = contentDescription } else Modifier),
    )
}

/** [HealthDot] followed by its word ("Online", "Slow", "Offline"), or by [label] when given. */
@Composable
fun HealthIndicator(
    level: HealthLevel,
    modifier: Modifier = Modifier,
    label: String? = level.defaultLabel(),
) {
    if (level == HealthLevel.UNKNOWN) return
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        HealthDot(level, contentDescription = null)
        if (label != null) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = level.tone.color(),
                maxLines = 1,
            )
        }
    }
}
