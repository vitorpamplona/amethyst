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

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.localRelays.LocalRelaySync
import com.vitorpamplona.amethyst.commons.model.nip11RelayInfo.loadRelayInfo
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.cancel
import com.vitorpamplona.amethyst.commons.resources.dm_relays_title
import com.vitorpamplona.amethyst.commons.resources.inbox_relays_title
import com.vitorpamplona.amethyst.commons.resources.local_relay_sync_cancelled
import com.vitorpamplona.amethyst.commons.resources.local_relay_sync_description
import com.vitorpamplona.amethyst.commons.resources.local_relay_sync_events_label
import com.vitorpamplona.amethyst.commons.resources.local_relay_sync_explainer
import com.vitorpamplona.amethyst.commons.resources.local_relay_sync_last_sync
import com.vitorpamplona.amethyst.commons.resources.local_relay_sync_no_local_relay
import com.vitorpamplona.amethyst.commons.resources.local_relay_sync_no_sources
import com.vitorpamplona.amethyst.commons.resources.local_relay_sync_now
import com.vitorpamplona.amethyst.commons.resources.local_relay_sync_relays_progress
import com.vitorpamplona.amethyst.commons.resources.local_relay_sync_status_done
import com.vitorpamplona.amethyst.commons.resources.local_relay_sync_status_failed
import com.vitorpamplona.amethyst.commons.resources.local_relay_sync_status_paged
import com.vitorpamplona.amethyst.commons.resources.local_relay_sync_status_syncing
import com.vitorpamplona.amethyst.commons.resources.local_relay_sync_status_waiting
import com.vitorpamplona.amethyst.commons.resources.local_relay_sync_title
import com.vitorpamplona.amethyst.commons.resources.local_relay_sync_unavailable
import com.vitorpamplona.amethyst.commons.resources.local_relay_sync_unreachable
import com.vitorpamplona.amethyst.commons.resources.outbox_relays_title
import com.vitorpamplona.amethyst.commons.resources.relay_info
import com.vitorpamplona.amethyst.commons.ui.components.RobohashFallbackAsyncImage
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.TopBarWithBackButton
import com.vitorpamplona.amethyst.commons.ui.note.timeAgo
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.screen.LocalDisplaySettings
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.RelayIconFilter
import com.vitorpamplona.amethyst.commons.ui.theme.allGoodColor
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.util.countToHumanReadable
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.displayUrl
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList

@Composable
fun LocalRelaySyncScreen(
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val sync = accountViewModel.account.localRelaySync
    val state by sync.state.collectAsStateWithLifecycle()
    val localRelays by accountViewModel.account.localRelayList.flow
        .collectAsStateWithLifecycle()

    // Before a run, the rows show the relays the next run will read: what Sync now is about to do.
    val plan = remember(state is LocalRelaySync.State.Running, localRelays) { sync.plan() }
    // Remembered, so the body can skip recomposing while the list is the same.
    val localRelayItems = remember(localRelays) { localRelays.toImmutableList() }

    Scaffold(
        topBar = {
            TopBarWithBackButton(
                caption = stringRes(Res.string.local_relay_sync_title),
                nav = nav,
            )
        },
    ) { padding ->
        LocalRelaySyncBody(
            state = state,
            plan = plan,
            localRelays = localRelayItems,
            lastFinishedAt = sync.lastFinishedAt,
            onStart = sync::syncNow,
            onCancel = sync::cancel,
            modifier = Modifier.fillMaxSize().padding(padding),
        )
    }
}

/** One row of the screen: a source relay, what it feeds, and how far it got (null before a run). */
@Immutable
data class SyncRow(
    val relay: NormalizedRelayUrl,
    val source: LocalRelaySync.Source,
    val target: NormalizedRelayUrl?,
    val status: LocalRelaySync.RelayStatus?,
    val downloaded: Int,
)

/** Where a sync stands, for the hero's diagram and colors. */
enum class SyncPhase { READY, RUNNING, DONE, FAILED }

fun LocalRelaySync.State.phase(): SyncPhase =
    when (this) {
        LocalRelaySync.State.Idle -> SyncPhase.READY
        is LocalRelaySync.State.Running -> SyncPhase.RUNNING
        is LocalRelaySync.State.Finished -> if (failedRelays > 0 && failedRelays == relays.size) SyncPhase.FAILED else SyncPhase.DONE
        is LocalRelaySync.State.Failed -> if (reason == LocalRelaySync.Reason.CANCELLED) SyncPhase.READY else SyncPhase.FAILED
    }

@Composable
fun LocalRelaySyncBody(
    state: LocalRelaySync.State,
    plan: Map<LocalRelaySync.Source, Set<NormalizedRelayUrl>>,
    localRelays: ImmutableList<NormalizedRelayUrl>,
    lastFinishedAt: Long,
    onStart: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val rows =
        remember(state, plan) {
            val progress =
                when (state) {
                    is LocalRelaySync.State.Running -> state.relays
                    is LocalRelaySync.State.Finished -> state.relays
                    else -> emptyList()
                }
            if (progress.isNotEmpty()) {
                progress.map { SyncRow(it.relay, it.source, it.target, it.status, it.downloaded) }
            } else {
                plan.flatMap { (source, relays) -> relays.map { SyncRow(it, source, null, null, 0) } }
            }
        }
    val bySource = remember(rows) { LocalRelaySync.Source.entries.associateWith { source -> rows.filter { it.source == source }.toImmutableList() } }
    val sources = remember(rows) { rows.map { it.relay }.distinct().toImmutableList() }
    val showTarget = localRelays.size > 1

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "hero") {
            SyncHero(state, sources, localRelays.firstOrNull(), lastFinishedAt, onStart, onCancel)
        }
        LocalRelaySync.Source.entries.forEach { source ->
            val sourceRows = bySource[source] ?: return@forEach
            if (sourceRows.isNotEmpty()) {
                item(key = "header $source") { SourceHeader(source, sourceRows) }
                item(key = "rows $source") { SourceCard(sourceRows, showTarget) }
            }
        }
        item(key = "footnote") { Footnote() }
    }
}

// ---------------------------------------------------------------------------------------------
// Hero: the flow from your relays to the local one, the count, and the one action.
// ---------------------------------------------------------------------------------------------

@Composable
private fun SyncHero(
    state: LocalRelaySync.State,
    sources: ImmutableList<NormalizedRelayUrl>,
    target: NormalizedRelayUrl?,
    lastFinishedAt: Long,
    onStart: () -> Unit,
    onCancel: () -> Unit,
) {
    val phase = state.phase()
    val accent = phase.accent()
    val shape = RoundedCornerShape(28.dp)

    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(Brush.verticalGradient(listOf(accent.copy(alpha = 0.18f), accent.copy(alpha = 0.03f))))
                .border(1.dp, accent.copy(alpha = 0.15f), shape)
                .padding(horizontal = 20.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SyncFlow(sources, target, phase)
        Spacer(Modifier.height(20.dp))
        HeroHeadline(state)
        Spacer(Modifier.height(12.dp))
        HeroStatus(state, lastFinishedAt)
        Spacer(Modifier.height(20.dp))
        HeroAction(running = phase == SyncPhase.RUNNING, onStart, onCancel)
    }
}

@Composable
private fun SyncPhase.accent(): Color =
    when (this) {
        SyncPhase.DONE -> MaterialTheme.colorScheme.allGoodColor
        SyncPhase.FAILED -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.primary
    }

@Composable
private fun HeroHeadline(state: LocalRelaySync.State) {
    val count =
        when (state) {
            is LocalRelaySync.State.Running -> state.downloaded
            is LocalRelaySync.State.Finished -> state.downloaded
            else -> null
        }

    if (count == null) {
        Text(
            text = stringRes(Res.string.local_relay_sync_title),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = stringRes(Res.string.local_relay_sync_description),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.grayText,
            textAlign = TextAlign.Center,
        )
    } else {
        // Ticks up between the sync's progress updates (every LocalRelaySync.PROGRESS_MS) instead
        // of jumping; one update long, so it never lags behind the next.
        val shown by animateIntAsState(count, tween(LocalRelaySync.PROGRESS_MS.toInt(), easing = LinearEasing))
        Text(
            text = formatSyncCount(shown),
            style = MaterialTheme.typography.displayMedium,
            fontWeight = FontWeight.Bold,
            color = state.phase().accent(),
        )
        Text(
            text = pluralStringRes(Res.plurals.local_relay_sync_events_label, count),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.grayText,
        )
    }
}

@Composable
private fun HeroStatus(
    state: LocalRelaySync.State,
    lastFinishedAt: Long,
) {
    when (state) {
        is LocalRelaySync.State.Running -> {
            val total = state.relays.size.coerceAtLeast(1)
            val progress by animateFloatAsState(state.finishedRelays.toFloat() / total, tween(500))
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth(0.8f).height(6.dp).clip(CircleShape),
                strokeCap = StrokeCap.Round,
                gapSize = 0.dp,
                drawStopIndicator = {},
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = pluralStringRes(Res.plurals.local_relay_sync_relays_progress, state.relays.size, state.finishedRelays, state.relays.size),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.grayText,
            )
        }

        is LocalRelaySync.State.Failed -> {
            StatusLine(
                symbol = if (state.reason == LocalRelaySync.Reason.CANCELLED) MaterialSymbols.Info else MaterialSymbols.ErrorOutline,
                text = failureText(state),
                color = if (state.reason == LocalRelaySync.Reason.CANCELLED) MaterialTheme.colorScheme.grayText else MaterialTheme.colorScheme.error,
            )
        }

        is LocalRelaySync.State.Finished -> {
            LastSyncLine(state.finishedAt)
        }

        LocalRelaySync.State.Idle -> {
            if (lastFinishedAt > 0) LastSyncLine(lastFinishedAt)
        }
    }
}

@Composable
private fun LastSyncLine(at: Long) {
    StatusLine(
        symbol = MaterialSymbols.CheckCircle,
        text = stringRes(Res.string.local_relay_sync_last_sync, timeAgo(at, prefix = "")),
        color = MaterialTheme.colorScheme.allGoodColor,
    )
}

@Composable
private fun StatusLine(
    symbol: MaterialSymbol,
    text: String,
    color: Color,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(symbol, contentDescription = null, tint = color, modifier = Modifier.size(16.dp))
        Text(text = text, style = MaterialTheme.typography.bodySmall, color = color, textAlign = TextAlign.Center)
    }
}

@Composable
private fun HeroAction(
    running: Boolean,
    onStart: () -> Unit,
    onCancel: () -> Unit,
) {
    AnimatedContent(
        targetState = running,
        transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(220)) },
        label = "LocalRelaySyncAction",
    ) { isRunning ->
        if (isRunning) {
            OutlinedButton(
                onClick = onCancel,
                modifier = Modifier.fillMaxWidth().height(48.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) {
                Icon(MaterialSymbols.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringRes(Res.string.cancel))
            }
        } else {
            Button(
                onClick = onStart,
                modifier = Modifier.fillMaxWidth().height(48.dp),
            ) {
                Icon(MaterialSymbols.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringRes(Res.string.local_relay_sync_now))
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// The diagram: your relays, a line events travel along, the local relay.
// ---------------------------------------------------------------------------------------------

@Composable
private fun SyncFlow(
    sources: ImmutableList<NormalizedRelayUrl>,
    target: NormalizedRelayUrl?,
    phase: SyncPhase,
) {
    // Top-aligned so the stack and the line center on the disc, not on the disc plus its label.
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
    ) {
        Box(Modifier.height(NODE), contentAlignment = Alignment.Center) { RelayStack(sources) }
        FlowLine(phase, Modifier.weight(1f).height(NODE).padding(horizontal = 10.dp))
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            LocalRelayNode(phase)
            if (target != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = target.displayUrl(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.grayText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.width(96.dp),
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

private const val STACK_MAX = 4
private val STACK_ICON = 38.dp
private val STACK_STEP = 24.dp

/** Up to four source relays, overlapping, and a "+N" for the rest. */
@Composable
private fun RelayStack(sources: ImmutableList<NormalizedRelayUrl>) {
    val shown = sources.take(STACK_MAX)
    val extra = sources.size - shown.size
    val slots = shown.size + if (extra > 0) 1 else 0
    val ring = MaterialTheme.colorScheme.surface

    Box(Modifier.width(if (slots == 0) STACK_ICON else STACK_ICON + STACK_STEP * (slots - 1)).height(STACK_ICON)) {
        if (slots == 0) {
            Box(
                Modifier.size(STACK_ICON).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                Icon(MaterialSymbols.CloudOff, contentDescription = null, tint = MaterialTheme.colorScheme.grayText, modifier = Modifier.size(20.dp))
            }
        }
        shown.forEachIndexed { index, relay ->
            RelayAvatar(
                relay,
                STACK_ICON,
                Modifier.offset(x = STACK_STEP * index).border(2.dp, ring, CircleShape),
            )
        }
        if (extra > 0) {
            Box(
                Modifier
                    .offset(x = STACK_STEP * shown.size)
                    .size(STACK_ICON)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.secondaryContainer)
                    .border(2.dp, ring, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "+$extra",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        }
    }
}

/** Dashed and still when ready, dots streaming toward the local relay while running, solid when done. */
@Composable
private fun FlowLine(
    phase: SyncPhase,
    modifier: Modifier,
) {
    val accent = phase.accent()
    val track = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
    val running = phase == SyncPhase.RUNNING
    val travel =
        if (running) {
            val transition = rememberInfiniteTransition(label = "LocalRelaySyncFlow")
            transition.animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart),
                label = "travel",
            )
        } else {
            null
        }

    Canvas(modifier) {
        val y = size.height / 2
        val stroke = 3.dp.toPx()
        when (phase) {
            SyncPhase.READY, SyncPhase.FAILED -> {
                drawLine(
                    color = if (phase == SyncPhase.FAILED) accent.copy(alpha = 0.6f) else track.copy(alpha = 0.3f),
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 8.dp.toPx())),
                )
            }

            SyncPhase.DONE -> {
                drawLine(accent.copy(alpha = 0.7f), Offset(0f, y), Offset(size.width, y), stroke, StrokeCap.Round)
            }

            SyncPhase.RUNNING -> {
                drawLine(track, Offset(0f, y), Offset(size.width, y), stroke, StrokeCap.Round)
                val t = travel?.value ?: 0f
                val dots = 4
                for (i in 0 until dots) {
                    val p = (t + i / dots.toFloat()) % 1f
                    // Fades in on the left and out on arrival, so the stream reads as moving right.
                    val alpha =
                        (
                            if (p < 0.15f) {
                                p / 0.15f
                            } else if (p > 0.85f) {
                                (1f - p) / 0.15f
                            } else {
                                1f
                            }
                        ).coerceIn(0f, 1f)
                    drawCircle(accent.copy(alpha = alpha), radius = 4.dp.toPx(), center = Offset(size.width * p, y))
                }
            }
        }
    }
}

private val NODE = 56.dp

/** The local relay: a solid disc, with a halo pulsing while events arrive and a badge for the outcome. */
@Composable
private fun LocalRelayNode(phase: SyncPhase) {
    val accent = phase.accent()
    val pulse =
        if (phase == SyncPhase.RUNNING) {
            val transition = rememberInfiniteTransition(label = "LocalRelayNodePulse")
            transition.animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart),
                label = "pulse",
            )
        } else {
            null
        }

    Box(
        modifier =
            Modifier.size(NODE).drawBehind {
                val p = pulse?.value ?: return@drawBehind
                drawCircle(accent.copy(alpha = 0.35f * (1f - p)), radius = size.minDimension / 2 * (1f + 0.45f * p))
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(NODE).clip(CircleShape).background(accent),
            contentAlignment = Alignment.Center,
        ) {
            Icon(MaterialSymbols.Storage, contentDescription = null, tint = MaterialTheme.colorScheme.surface, modifier = Modifier.size(28.dp))
        }
        val badge =
            when (phase) {
                SyncPhase.DONE -> MaterialSymbols.CheckCircle
                SyncPhase.FAILED -> MaterialSymbols.ErrorOutline
                else -> null
            }
        if (badge != null) {
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = 4.dp, y = 4.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface),
                contentAlignment = Alignment.Center,
            ) {
                Icon(badge, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp), filled = true)
            }
        }
    }
}

@Composable
private fun RelayAvatar(
    relay: NormalizedRelayUrl,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val info by loadRelayInfo(relay, LocalCache.appHost.nip11Cache)
    val display = LocalDisplaySettings.current
    RobohashFallbackAsyncImage(
        robot = info.id ?: relay.displayUrl(),
        model = info.icon,
        contentDescription = stringRes(Res.string.relay_info, relay.displayUrl()),
        colorFilter = RelayIconFilter,
        modifier = modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
        loadProfilePicture = display.showProfilePictures,
        loadRobohash = display.loadRobohash,
    )
}

// ---------------------------------------------------------------------------------------------
// Per-source sections
// ---------------------------------------------------------------------------------------------

@Composable
private fun SourceHeader(
    source: LocalRelaySync.Source,
    rows: ImmutableList<SyncRow>,
) {
    val total = rows.sumOf { it.downloaded }
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 12.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(source.symbol(), contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            text = sourceLabel(source),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f),
        )
        if (total > 0) {
            Text(
                text = countToHumanReadable(total),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

private fun LocalRelaySync.Source.symbol(): MaterialSymbol =
    when (this) {
        LocalRelaySync.Source.OUTBOX -> MaterialSymbols.AutoMirrored.Send
        LocalRelaySync.Source.INBOX -> MaterialSymbols.AlternateEmail
        LocalRelaySync.Source.DM -> MaterialSymbols.Lock
    }

@Composable
private fun SourceCard(
    rows: ImmutableList<SyncRow>,
    showTarget: Boolean,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        rows.forEachIndexed { index, row ->
            if (index > 0) {
                HorizontalDivider(
                    modifier = Modifier.padding(start = 64.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                )
            }
            SyncRowView(row, showTarget)
        }
    }
}

@Composable
private fun SyncRowView(
    row: SyncRow,
    showTarget: Boolean,
) {
    val syncing = row.status == LocalRelaySync.RelayStatus.Syncing
    val highlight by animateColorAsState(
        if (syncing) MaterialTheme.colorScheme.primary.copy(alpha = 0.07f) else Color.Transparent,
        tween(300),
    )

    Row(
        modifier = Modifier.fillMaxWidth().background(highlight).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RelayAvatar(row.relay, 36.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = row.relay.displayUrl(),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (row.status != null) RowStatus(row.status)
            if (showTarget && row.target != null) {
                Text(
                    text = "→ " + row.target.displayUrl(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.grayText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (row.status != null) {
            Spacer(Modifier.width(8.dp))
            val shown by animateIntAsState(row.downloaded, tween(LocalRelaySync.PROGRESS_MS.toInt(), easing = LinearEasing))
            Text(
                text = countToHumanReadable(shown),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = if (row.downloaded > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.grayText,
            )
        }
    }
}

@Composable
private fun RowStatus(status: LocalRelaySync.RelayStatus) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        when (status) {
            LocalRelaySync.RelayStatus.Waiting -> {
                Icon(MaterialSymbols.HourglassEmpty, contentDescription = null, tint = MaterialTheme.colorScheme.grayText, modifier = Modifier.size(13.dp))
                StatusText(stringRes(Res.string.local_relay_sync_status_waiting), MaterialTheme.colorScheme.grayText)
            }

            LocalRelaySync.RelayStatus.Syncing -> {
                CircularProgressIndicator(Modifier.size(11.dp), strokeWidth = 1.5.dp)
                StatusText(stringRes(Res.string.local_relay_sync_status_syncing), MaterialTheme.colorScheme.primary)
            }

            is LocalRelaySync.RelayStatus.Done -> {
                Icon(MaterialSymbols.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.allGoodColor, modifier = Modifier.size(13.dp), filled = true)
                StatusText(
                    stringRes(if (status.paged) Res.string.local_relay_sync_status_paged else Res.string.local_relay_sync_status_done),
                    MaterialTheme.colorScheme.grayText,
                )
            }

            is LocalRelaySync.RelayStatus.Failed -> {
                Icon(MaterialSymbols.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(13.dp))
                StatusText(stringRes(Res.string.local_relay_sync_status_failed, status.message), MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun StatusText(
    text: String,
    color: Color,
) {
    Text(text = text, style = MaterialTheme.typography.bodySmall, color = color, maxLines = 2, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun Footnote() {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 12.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(MaterialSymbols.Info, contentDescription = null, tint = MaterialTheme.colorScheme.grayText, modifier = Modifier.size(16.dp))
        Text(
            text = stringRes(Res.string.local_relay_sync_explainer),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.grayText,
        )
    }
}

/** Exact while small, so it visibly ticks; compact (12K) once it would crowd the hero. */
fun formatSyncCount(count: Int): String = if (count < 100_000) count.toString() else countToHumanReadable(count)

@Composable
internal fun failureText(state: LocalRelaySync.State.Failed): String =
    when (state.reason) {
        LocalRelaySync.Reason.NO_LOCAL_RELAY -> stringRes(Res.string.local_relay_sync_no_local_relay)
        LocalRelaySync.Reason.NO_SOURCE_RELAYS -> stringRes(Res.string.local_relay_sync_no_sources)
        LocalRelaySync.Reason.UNAVAILABLE -> stringRes(Res.string.local_relay_sync_unavailable)
        LocalRelaySync.Reason.LOCAL_RELAY_UNREACHABLE -> stringRes(Res.string.local_relay_sync_unreachable, state.detail ?: "")
        LocalRelaySync.Reason.CANCELLED -> stringRes(Res.string.local_relay_sync_cancelled)
    }

@Composable
private fun sourceLabel(source: LocalRelaySync.Source): String =
    when (source) {
        LocalRelaySync.Source.OUTBOX -> stringRes(Res.string.outbox_relays_title)
        LocalRelaySync.Source.INBOX -> stringRes(Res.string.inbox_relays_title)
        LocalRelaySync.Source.DM -> stringRes(Res.string.dm_relays_title)
    }
