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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.model.nip11RelayInfo.loadRelayInfo
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheckupState
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayVerdict
import com.vitorpamplona.amethyst.commons.relays.settings.RelayIssue
import com.vitorpamplona.amethyst.commons.relays.settings.RelayJob
import com.vitorpamplona.amethyst.commons.relays.settings.RelaySettingsEditor
import com.vitorpamplona.amethyst.commons.relays.settings.RelaysByJob
import com.vitorpamplona.amethyst.commons.relays.settings.relaySuggestions
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.relay_auth_undo
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_keep
import com.vitorpamplona.amethyst.commons.resources.relay_finder_replace
import com.vitorpamplona.amethyst.commons.resources.relay_finder_save_failed
import com.vitorpamplona.amethyst.commons.resources.relay_settings_choose_another
import com.vitorpamplona.amethyst.commons.resources.relay_settings_last_check
import com.vitorpamplona.amethyst.commons.resources.relay_settings_replace_with
import com.vitorpamplona.amethyst.commons.resources.remove
import com.vitorpamplona.amethyst.commons.tor.isHoldingRelays
import com.vitorpamplona.amethyst.commons.ui.components.RoundedDropdownMenu
import com.vitorpamplona.amethyst.commons.ui.components.RoundedMenuRow
import com.vitorpamplona.amethyst.commons.ui.components.RoundedMenuSection
import com.vitorpamplona.amethyst.commons.ui.insets.imePaddingSafe
import com.vitorpamplona.amethyst.commons.ui.loadStringRes
import com.vitorpamplona.amethyst.commons.ui.note.RenderRelayIcon
import com.vitorpamplona.amethyst.commons.ui.platform.LocalAppServices
import com.vitorpamplona.amethyst.commons.ui.screen.LocalDisplaySettings
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.FixButtons
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.OneFixButton
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.PrimaryFix
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.RelayCheckupActions
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.TertiaryFix
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.color
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup.explanationRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModelHost
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.displayUrl
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/** Everything the relay settings show, in one value: the screens render from it and [RelaySettingsActions] alone. */
@Immutable
data class RelaySettingsUiState(
    val lists: RelaysByJob,
    val assumedDefaults: Map<RelayJob, Set<NormalizedRelayUrl>>,
    val checkup: RelayCheckupState,
) {
    fun relays(job: RelayJob): List<NormalizedRelayUrl> = lists[job].orEmpty()

    fun defaults(job: RelayJob): Set<NormalizedRelayUrl> = assumedDefaults[job].orEmpty()
}

/** The edits and places the relay settings' rows lead to. */
@Immutable
class RelaySettingsActions(
    val add: (RelayJob, NormalizedRelayUrl) -> Unit = { _, _ -> },
    val remove: (RelayJob, NormalizedRelayUrl) -> Unit = { _, _ -> },
    val replace: (RelayJob, NormalizedRelayUrl, NormalizedRelayUrl) -> Unit = { _, _, _ -> },
    val move: (RelayJob, Int, Int) -> Unit = { _, _, _ -> },
    /** A relay of this job was picked up (true) or dropped. */
    val drag: (RelayJob, Boolean) -> Unit = { _, _ -> },
    val useDefaults: (RelayJob) -> Unit = {},
    val block: (NormalizedRelayUrl) -> Unit = {},
    val openJob: (RelayJob) -> Unit = {},
    val openRelay: (NormalizedRelayUrl) -> Unit = {},
    val openConnected: () -> Unit = {},
    /** Opens what the app is doing with this relay right now. */
    val openDiagnostics: (NormalizedRelayUrl) -> Unit = {},
    /** Opens the Checkup and starts it on these jobs; on every job when empty. */
    val check: (List<RelayJob>) -> Unit = {},
    /** Opens the Checkup as it is, to follow a run. */
    val openCheckup: () -> Unit = {},
    val moveData: (NormalizedRelayUrl) -> Unit = {},
    /** The relay tools' own actions: find a replacement, copy missing events, log in, keep, report. */
    val checkup: RelayCheckupActions = RelayCheckupActions.None,
)

internal val GroupShape = RoundedCornerShape(20.dp)

/** A heading over a group of rows. */
@Composable
internal fun GroupTitle(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        modifier = modifier.padding(start = 4.dp, end = 4.dp, top = 24.dp, bottom = 8.dp).semantics { heading() },
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
    )
}

/** Rows that belong together: one rounded block, a hairline of background between them. */
@Composable
internal fun RowGroup(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxWidth().clip(GroupShape), verticalArrangement = Arrangement.spacedBy(2.dp), content = content)
}

/** One row of a [RowGroup]. */
@Composable
internal fun GroupRow(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .heightIn(min = 64.dp)
                .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) { content() }
}

/** A row's name and the line under it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RowText(
    title: String,
    line: String?,
    modifier: Modifier = Modifier,
    lineColor: Color = MaterialTheme.colorScheme.grayText,
    aside: String? = null,
) {
    Column(modifier) {
        // The aside goes below the name when it doesn't fit beside it.
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = title,
                modifier = Modifier.alignByBaseline(),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (aside != null) {
                Text(
                    text = aside,
                    modifier = Modifier.alignByBaseline(),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.grayText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (line != null) {
            Text(line, style = MaterialTheme.typography.bodySmall, color = lineColor, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** A relay's own picture (NIP-11 icon, robohash without one), as a rounded square. */
@Composable
internal fun RelayFace(
    relay: NormalizedRelayUrl,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val display = LocalDisplaySettings.current
    val info by loadRelayInfo(relay)
    Box(modifier.size(size).clip(RoundedCornerShape(size / 3)).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
        RenderRelayIcon(
            displayUrl = info.id ?: relay.displayUrl(),
            iconUrl = info.icon,
            loadProfilePicture = display.showProfilePictures,
            loadRobohash = display.loadRobohash,
            pingInMs = 0,
            iconModifier = Modifier.size(size),
        )
    }
}

private val SlotSize = 36.dp

/** One place in a job: the relay that fills it, ringed and marked when it fails there, or outlined when it is only a default. */
@Composable
internal fun RelaySlot(
    relay: NormalizedRelayUrl,
    issue: RelayIssue?,
    isDefault: Boolean,
) {
    val shape = RoundedCornerShape(SlotSize / 3)
    val ring =
        when {
            issue != null -> issue.verdict.status.color()
            isDefault -> MaterialTheme.colorScheme.outline
            else -> null
        }
    Box(Modifier.size(SlotSize)) {
        RelayFace(relay, SlotSize, if (ring != null) Modifier.border(1.5.dp, ring, shape).padding(3.dp) else Modifier)
        if (issue != null) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .offset(4.dp, (-4).dp)
                    .size(16.dp)
                    .background(issue.verdict.status.color(), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text("!", Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.surface)
            }
        }
    }
}

/** Room for one more relay. */
@Composable
internal fun EmptySlot() {
    val outline = MaterialTheme.colorScheme.outline
    Box(
        Modifier.size(SlotSize).drawBehind {
            val stroke = 1.5.dp.toPx()
            drawRoundRect(
                color = outline,
                topLeft =
                    Offset(stroke / 2, stroke / 2),
                size =
                    Size(size.width - stroke, size.height - stroke),
                cornerRadius = CornerRadius(size.width / 3),
                style = Stroke(stroke, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))),
            )
        },
        contentAlignment = Alignment.Center,
    ) {
        Text("+", Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.grayText)
    }
}

/** Verdicts whose fix keeps the relay: send it what it lacks, log in, pay. */
private fun RelayVerdict.fixedInPlace() = this == RelayVerdict.MISSING_DATA || this == RelayVerdict.STALE || this == RelayVerdict.NEEDS_LOGIN || this == RelayVerdict.PAID

/** Why [issue] matters, and what to do about it. */
@Composable
internal fun RelayIssueFix(
    issue: RelayIssue,
    state: RelaySettingsUiState,
    actions: RelaySettingsActions,
    modifier: Modifier = Modifier,
) {
    val role = issue.job.role ?: return
    val result = state.checkup.relays[issue.relay]
    val roleResult = result?.perRole?.get(role)
    val suggestion = remember(state, issue) { relaySuggestions(issue.job, state.lists, state.checkup).firstOrNull()?.relay }

    Column(modifier.fillMaxWidth()) {
        explanationRes(role, issue.verdict)?.let { Text(stringRes(it), style = MaterialTheme.typography.bodyMedium) }
        FixButtons {
            if (issue.verdict.fixedInPlace() && result != null && roleResult != null) {
                OneFixButton(result, roleResult, actions.checkup)
                TertiaryFix(stringRes(Res.string.relay_finder_replace)) { actions.checkup.findReplacement(role, issue.relay) }
            } else {
                if (suggestion != null) {
                    PrimaryFix(stringRes(Res.string.relay_settings_replace_with, suggestion.displayUrl())) { actions.replace(issue.job, issue.relay, suggestion) }
                    TertiaryFix(stringRes(Res.string.relay_settings_choose_another)) { actions.checkup.findReplacement(role, issue.relay) }
                } else {
                    PrimaryFix(stringRes(Res.string.relay_finder_replace)) { actions.checkup.findReplacement(role, issue.relay) }
                }
            }
            TertiaryFix(stringRes(Res.string.relay_checkup_keep)) { actions.checkup.keep(issue.relay, role) }
        }
    }
}

/** The short way out of [issue] from the overview: a menu naming the relay that would come in. */
@Composable
internal fun ReplaceMenuButton(
    issue: RelayIssue,
    state: RelaySettingsUiState,
    actions: RelaySettingsActions,
) {
    val role = issue.job.role ?: return
    var open by remember { mutableStateOf(false) }
    val suggestions = remember(state, issue) { relaySuggestions(issue.job, state.lists, state.checkup).take(2) }

    fun pick(action: () -> Unit) {
        open = false
        action()
    }

    Box {
        OutlinedButton(onClick = { open = true }) { Text(stringRes(Res.string.relay_finder_replace)) }
        RoundedDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            RoundedMenuSection {
                suggestions.forEach { (relay, _) ->
                    RoundedMenuRow(stringRes(Res.string.relay_settings_replace_with, relay.displayUrl()), onClick = { pick { actions.replace(issue.job, issue.relay, relay) } })
                }
                RoundedMenuRow(stringRes(Res.string.relay_settings_choose_another), onClick = { pick { actions.checkup.findReplacement(role, issue.relay) } })
            }
            RoundedMenuSection {
                RoundedMenuRow(stringRes(Res.string.relay_settings_last_check), onClick = { pick { actions.checkup.openReport(issue.relay) } })
                RoundedMenuRow(stringRes(Res.string.remove), onClick = { pick { actions.remove(issue.job, issue.relay) } })
                RoundedMenuRow(stringRes(Res.string.relay_checkup_keep), onClick = { pick { actions.checkup.keep(issue.relay, role) } })
            }
        }
    }
}

/** How long after an edit another screen still offers to undo it. */
private const val UNDO_WINDOW_SECONDS = 10L

/**
 * The message after each edit, with its Undo. Closing the screen publishes what is still waiting,
 * and the next relay settings screen offers the undo again while it is fresh.
 */
@Composable
internal fun RelayEditSnackbarHost(editor: RelaySettingsEditor) {
    val hostState = remember { SnackbarHostState() }
    val edit by editor.lastEdit.collectAsStateWithLifecycle()

    LaunchedEffect(edit?.id) {
        val current = edit ?: return@LaunchedEffect
        if (TimeUtils.now() - current.madeAt > UNDO_WINDOW_SECONDS) {
            editor.forget(current)
            return@LaunchedEffect
        }
        val result = hostState.showSnackbar(current.message(), loadStringRes(Res.string.relay_auth_undo), duration = SnackbarDuration.Long)
        if (result == SnackbarResult.ActionPerformed) editor.undo(current) else editor.forget(current)
    }

    DisposableEffect(editor) { onDispose { editor.flush() } }

    LaunchedEffect(editor) {
        editor.refused.collectLatest { hostState.showSnackbar(loadStringRes(Res.string.relay_finder_save_failed)) }
    }

    // Adding a relay by its address leaves the keyboard up.
    SnackbarHost(hostState, Modifier.imePaddingSafe())
}

/** What the app measured about a relay since it opened. */
@Immutable
internal data class RelayTraffic(
    val downloaded: Long,
    val uploaded: Long,
    /** Share of connection attempts that worked, 0 to 100; null before the first attempt. */
    val connectionRate: Int?,
    val spam: Int,
)

/** [relay]'s counters, read again every couple of seconds: they change without telling anyone. */
@Composable
internal fun rememberRelayTraffic(
    relay: NormalizedRelayUrl,
    host: AccountViewModelHost,
): State<RelayTraffic> {
    fun read(): RelayTraffic {
        val stat = host.relayStats.get(relay)
        val attempts = stat.connectionTentatives
        return RelayTraffic(
            downloaded = stat.receivedBytes.toLong(),
            uploaded = stat.sentBytes.toLong(),
            connectionRate = if (attempts > 0) (stat.connectionCompleted * 100 / attempts).coerceIn(0, 100) else null,
            spam = stat.spamCounter,
        )
    }
    return produceState(read(), relay, host) {
        while (true) {
            value = read()
            delay(2_000)
        }
    }
}

/** True while [relay] goes through Tor and Tor can't carry traffic yet: it isn't dialed at all, so nothing is wrong with it. */
@Composable
internal fun isWaitingForTor(
    relay: NormalizedRelayUrl,
    host: AccountViewModelHost,
): Boolean {
    val services = LocalAppServices.current
    val torStatus by remember(services) { services.torStatus }.collectAsStateWithLifecycle(null)
    val evaluation by host.torRelayEvaluation.collectAsStateWithLifecycle()
    return torStatus?.isHoldingRelays == true && evaluation.useTor(relay)
}
