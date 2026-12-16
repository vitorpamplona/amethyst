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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.local

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.localRelays.LocalRelaySync
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.cancel
import com.vitorpamplona.amethyst.commons.resources.local_relay_sync_description
import com.vitorpamplona.amethyst.commons.resources.local_relay_sync_events_copied
import com.vitorpamplona.amethyst.commons.resources.local_relay_sync_last_sync
import com.vitorpamplona.amethyst.commons.resources.local_relay_sync_now
import com.vitorpamplona.amethyst.commons.resources.local_relay_sync_title
import com.vitorpamplona.amethyst.commons.ui.note.timeAgo
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.allGoodColor
import com.vitorpamplona.amethyst.commons.ui.theme.grayText

/**
 * The Local Relays section's door to [LocalRelaySyncScreen]: what the last or current sync did at
 * a glance, a one-tap sync (or stop) on the right, and the whole card opens the screen.
 */
@Composable
fun LocalRelaySyncEntry(
    sync: LocalRelaySync,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by sync.state.collectAsStateWithLifecycle()
    LocalRelaySyncEntryCard(state, sync.lastFinishedAt, onOpen, sync::syncNow, sync::cancel, modifier)
}

@Composable
fun LocalRelaySyncEntryCard(
    state: LocalRelaySync.State,
    lastFinishedAt: Long,
    onOpen: () -> Unit,
    onStart: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val phase = state.phase()
    val running = phase == SyncPhase.RUNNING
    val accent = if (phase == SyncPhase.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    val shape = RoundedCornerShape(20.dp)

    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(shape)
                .background(Brush.horizontalGradient(listOf(accent.copy(alpha = 0.14f), accent.copy(alpha = 0.04f))))
                .border(1.dp, accent.copy(alpha = 0.12f), shape)
                .clickable(onClick = onOpen)
                .padding(horizontal = 14.dp, vertical = 12.dp)
                .animateContentSize(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SyncGlyph(running, accent)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = stringRes(Res.string.local_relay_sync_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(2.dp))
            EntrySubtitle(state, lastFinishedAt)
            if (state is LocalRelaySync.State.Running) {
                Spacer(Modifier.height(8.dp))
                val total = state.relays.size.coerceAtLeast(1)
                val progress by animateFloatAsState(state.finishedRelays.toFloat() / total, tween(500))
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
                    strokeCap = StrokeCap.Round,
                    gapSize = 0.dp,
                    drawStopIndicator = {},
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        FilledTonalIconButton(
            onClick = if (running) onCancel else onStart,
            colors =
                if (running) {
                    IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    )
                } else {
                    IconButtonDefaults.filledTonalIconButtonColors()
                },
        ) {
            Icon(
                if (running) MaterialSymbols.Stop else MaterialSymbols.Sync,
                contentDescription = stringRes(if (running) Res.string.cancel else Res.string.local_relay_sync_now),
                modifier = Modifier.size(20.dp),
            )
        }
        Icon(MaterialSymbols.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.grayText, modifier = Modifier.size(22.dp))
    }
}

/** A disc with the sync glyph, spinning while a sync runs. */
@Composable
private fun SyncGlyph(
    running: Boolean,
    accent: Color,
) {
    val rotation =
        if (running) {
            val transition = rememberInfiniteTransition(label = "LocalRelaySyncGlyph")
            transition.animateFloat(
                initialValue = 0f,
                targetValue = -360f,
                animationSpec = infiniteRepeatable(tween(1600, easing = LinearEasing), RepeatMode.Restart),
                label = "spin",
            )
        } else {
            null
        }

    Box(
        Modifier.size(42.dp).clip(CircleShape).background(accent.copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (running) MaterialSymbols.Sync else MaterialSymbols.CloudSync,
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(24.dp).graphicsLayer { rotationZ = rotation?.value ?: 0f },
        )
    }
}

@Composable
private fun EntrySubtitle(
    state: LocalRelaySync.State,
    lastFinishedAt: Long,
) {
    val (text, color) =
        when (state) {
            is LocalRelaySync.State.Running -> {
                pluralStringRes(Res.plurals.local_relay_sync_events_copied, state.downloaded, state.downloaded) to MaterialTheme.colorScheme.primary
            }

            is LocalRelaySync.State.Finished -> {
                val copied = pluralStringRes(Res.plurals.local_relay_sync_events_copied, state.downloaded, state.downloaded)
                "${stringRes(Res.string.local_relay_sync_last_sync, timeAgo(state.finishedAt, prefix = ""))} · $copied" to MaterialTheme.colorScheme.allGoodColor
            }

            is LocalRelaySync.State.Failed -> {
                val color = if (state.reason == LocalRelaySync.Reason.CANCELLED) MaterialTheme.colorScheme.grayText else MaterialTheme.colorScheme.error
                failureText(state) to color
            }

            LocalRelaySync.State.Idle -> {
                if (lastFinishedAt > 0) {
                    stringRes(Res.string.local_relay_sync_last_sync, timeAgo(lastFinishedAt, prefix = "")) to MaterialTheme.colorScheme.allGoodColor
                } else {
                    stringRes(Res.string.local_relay_sync_description) to MaterialTheme.colorScheme.grayText
                }
            }
        }

    Text(text = text, style = MaterialTheme.typography.bodySmall, color = color, maxLines = 2, overflow = TextOverflow.Ellipsis)
}
