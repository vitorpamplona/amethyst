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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.checkup

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.relays.checkup.CheckStatus
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheck
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheckupState
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayReach
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayResult
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRoleResult
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayVerdict
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_cell_count
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_cell_current
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_cell_finds_you
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_cell_private
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_check_list_again
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_column_ping
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_column_relay
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_not_available
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_scroll_more
import com.vitorpamplona.amethyst.commons.resources.relay_checkup_select_relay
import com.vitorpamplona.amethyst.commons.resources.relay_monitor_ms
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.displayUrl
import kotlinx.coroutines.launch

/*
 * Screen A2: the same report on a large screen, as a relay x role matrix. A relay used in four
 * roles shows once; reading across its row shows everything it is trusted with. Selecting a row
 * shows its report (C) beside the matrix, or under it when the pane is too narrow for both.
 */

// Sized so 8 role columns fit beside the relay and ping columns in about 900 dp.
private val RelayColumnWidth = 160.dp
private val RoleColumnWidth = 104.dp
private val PingColumnWidth = 64.dp
private val ReportPaneWidth = 400.dp
private val SideBySideMinWidth = 920.dp

@Composable
internal fun CheckupWide(
    state: RelayCheckupState,
    actions: RelayCheckupActions,
    iconOf: RelayIconUrl,
    latency: @Composable (NormalizedRelayUrl) -> Unit,
    onStart: () -> Unit,
    contentPadding: PaddingValues,
) {
    var selectedUrl by rememberSaveable { mutableStateOf<String?>(null) }
    val selected =
        selectedUrl?.let { NormalizedRelayUrl(it) }?.takeIf { it in state.relays }
            ?: state.relays.values
                .maxByOrNull { it.worst.status.severity }
                ?.relay
    val onSelect = { relay: NormalizedRelayUrl -> selectedUrl = relay.url }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth >= SideBySideMinWidth) {
            Row(Modifier.fillMaxSize()) {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    contentPadding = contentPadding,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    matrixItems(state, actions, selected, onSelect, onStart)
                }
                VerticalDivider()
                LazyColumn(
                    modifier = Modifier.width(ReportPaneWidth).fillMaxHeight(),
                    contentPadding = contentPadding,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    reportPaneItems(state, selected, actions, iconOf, latency)
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = contentPadding,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                matrixItems(state, actions, selected, onSelect, onStart)
                reportPaneItems(state, selected, actions, iconOf, latency)
            }
        }
    }
}

private fun LazyListScope.reportPaneItems(
    state: RelayCheckupState,
    selected: NormalizedRelayUrl?,
    actions: RelayCheckupActions,
    iconOf: RelayIconUrl,
    latency: @Composable (NormalizedRelayUrl) -> Unit,
) {
    if (selected == null) {
        item(key = "select") { CardSubtitle(stringRes(Res.string.relay_checkup_select_relay)) }
    } else {
        relayReportItems(selected, state.relays[selected], actions, iconOf, latency, showHero = true, isSnoozed = { state.isSnoozed(selected, it) }, sent = state.sent[selected])
    }
}

private fun LazyListScope.matrixItems(
    state: RelayCheckupState,
    actions: RelayCheckupActions,
    selected: NormalizedRelayUrl?,
    onSelect: (NormalizedRelayUrl) -> Unit,
    onStart: () -> Unit,
) {
    state.failure?.let { failure -> item(key = "failure") { CheckupFailureCard(failure, actions, onStart) } }
    if (state.relays.isNotEmpty()) {
        item(key = "hero") { CheckupHeadline(state, actions) }
        item(key = "matrix") { RelayRoleMatrix(state, selected, onSelect, onCheckList = { actions.start(setOf(it)) }) }
        if (state.findability.any { it.status == CheckStatus.WARN || it.status == CheckStatus.BAD }) {
            item(key = "findability") { FindabilityCard(state.findability, actions) }
        }
        val counts = state.countAdviceRoles()
        if (counts.isNotEmpty()) {
            item(key = "advice") { RelayCountCard(counts, actions) }
        }
    }
    advancedItems(actions)
}

/** The roles that get a column: every role any relay of the report holds, in the Checkup's order. */
internal fun RelayCheckupState.matrixRoles(): List<RelayRole> {
    val held = relays.values.flatMapTo(mutableSetOf()) { it.roles + it.perRole.keys }
    return RelayRole.CHECKUP_ORDER.filter { it in held }
}

/**
 * The relay x role table. The relay and ping columns stay put; the role columns scroll under them
 * when they don't fit, with a fade and an arrow at the edge that is cut off.
 */
@Composable
internal fun RelayRoleMatrix(
    state: RelayCheckupState,
    selected: NormalizedRelayUrl?,
    onSelect: (NormalizedRelayUrl) -> Unit,
    onCheckList: ((RelayRole) -> Unit)? = null,
) {
    val roles = state.matrixRoles()
    val relays = state.relays.values.toList()
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val divider = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    val rolesWidth = RoleColumnWidth * roles.size

    CheckupCard {
        Row {
            Column(Modifier.width(RelayColumnWidth + PingColumnWidth)) {
                Row(Modifier.height(MatrixHeaderHeight), verticalAlignment = Alignment.CenterVertically) {
                    HeaderCell(stringRes(Res.string.relay_checkup_column_relay), RelayColumnWidth, Alignment.CenterStart)
                    HeaderCell(stringRes(Res.string.relay_checkup_column_ping), PingColumnWidth, Alignment.CenterEnd)
                }
                relays.forEach { result ->
                    HorizontalDivider(color = divider)
                    MatrixRowFrame(result.relay == selected, StickyRowShape, { onSelect(result.relay) }) {
                        RelayNameCell(result)
                        PingCell(result)
                    }
                }
            }
            Box(Modifier.weight(1f)) {
                Column(Modifier.horizontalScroll(scroll)) {
                    Row(Modifier.height(MatrixHeaderHeight), verticalAlignment = Alignment.CenterVertically) {
                        roles.forEach { role ->
                            if (onCheckList != null) {
                                RoleHeaderCell(role) { onCheckList(role) }
                            } else {
                                HeaderCell(stringRes(role.shortRes()), RoleColumnWidth, Alignment.Center)
                            }
                        }
                    }
                    relays.forEach { result ->
                        HorizontalDivider(Modifier.width(rolesWidth), color = divider)
                        MatrixRowFrame(result.relay == selected, ScrolledRowShape, { onSelect(result.relay) }) {
                            roles.forEach { role ->
                                Box(Modifier.width(RoleColumnWidth).padding(horizontal = 2.dp), contentAlignment = Alignment.Center) {
                                    result.perRole[role]?.let { MatrixCell(it, state.isSnoozed(result.relay, role)) }
                                }
                            }
                        }
                    }
                }
                if (scroll.canScrollBackward || scroll.canScrollForward) {
                    Box(Modifier.matchParentSize()) {
                        val surface = MaterialTheme.colorScheme.surface
                        if (scroll.canScrollBackward) {
                            Box(
                                Modifier
                                    .align(Alignment.CenterStart)
                                    .fillMaxHeight()
                                    .width(EdgeFadeWidth)
                                    .background(Brush.horizontalGradient(listOf(surface, surface.copy(alpha = 0f)))),
                            )
                        }
                        if (scroll.canScrollForward) {
                            Box(
                                Modifier
                                    .align(Alignment.CenterEnd)
                                    .fillMaxHeight()
                                    .width(EdgeFadeWidth)
                                    .background(Brush.horizontalGradient(listOf(surface.copy(alpha = 0f), surface))),
                            )
                            ScrollMoreButton(
                                modifier = Modifier.align(Alignment.TopEnd).padding(top = (MatrixHeaderHeight - ScrollButtonSize) / 2),
                                onClick = { scope.launch { scroll.animateScrollBy(scroll.viewportSize * 0.8f) } },
                            )
                        }
                    }
                }
            }
        }
    }
}

private val MatrixHeaderHeight = 36.dp
private val MatrixRowHeight = 44.dp
private val EdgeFadeWidth = 40.dp
private val ScrollButtonSize = 28.dp
private val StickyRowShape = RoundedCornerShape(topStart = 8.dp, bottomStart = 8.dp)
private val ScrolledRowShape = RoundedCornerShape(topEnd = 8.dp, bottomEnd = 8.dp)

/** The "more columns this way" arrow at the scrolled-off edge. */
@Composable
private fun ScrollMoreButton(
    modifier: Modifier,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = modifier.size(ScrollButtonSize),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                MaterialSymbols.ChevronRight,
                contentDescription = stringRes(Res.string.relay_checkup_scroll_more),
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/** One relay's row, in the sticky half or the scrolled one: both halves select it and show it selected. */
@Composable
private fun MatrixRowFrame(
    isSelected: Boolean,
    shape: Shape,
    onClick: () -> Unit,
    content: @Composable RowScope.() -> Unit,
) {
    val background = if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f) else MaterialTheme.colorScheme.surface
    Row(
        modifier =
            Modifier
                .clip(shape)
                .background(background)
                .clickable(onClick = onClick)
                .height(MatrixRowHeight),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

@Composable
private fun HeaderCell(
    text: String,
    width: Dp,
    alignment: Alignment,
) {
    Box(Modifier.width(width).padding(horizontal = 6.dp), contentAlignment = alignment) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.grayText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** A list's column header: tap it to check that list again. */
@Composable
private fun RoleHeaderCell(
    role: RelayRole,
    onCheck: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box(Modifier.width(RoleColumnWidth)) {
        // A drop-down caret says the header is a button, not just a label.
        Row(
            Modifier
                .fillMaxWidth()
                .height(MatrixHeaderHeight)
                .padding(horizontal = 2.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable(role = Role.Button) { open = true }
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Text(
                stringRes(role.shortRes()),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.grayText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false).padding(horizontal = 3.dp),
            )
            Icon(MaterialSymbols.ExpandMore, contentDescription = null, tint = MaterialTheme.colorScheme.grayText, modifier = Modifier.size(14.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(stringRes(Res.string.relay_checkup_check_list_again)) },
                onClick = {
                    open = false
                    onCheck()
                },
            )
        }
    }
}

@Composable
private fun RelayNameCell(result: RelayResult) {
    Box(Modifier.width(RelayColumnWidth).padding(horizontal = 6.dp), contentAlignment = Alignment.CenterStart) {
        Text(
            result.relay.displayUrl(),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** The socket's ping, or "Offline" in the bad colour when the relay never answered. */
@Composable
private fun PingCell(result: RelayResult) {
    val ms = result.connectMs
    val reach = result.common.firstNotNullOfOrNull { it as? RelayCheck.Connects }?.reach
    val unreachable = ms == null && (result.worst == RelayVerdict.OFFLINE || (reach != null && reach != RelayReach.CONNECTED && reach != RelayReach.AUTH_REQUIRED))
    Box(Modifier.width(PingColumnWidth).padding(horizontal = 6.dp), contentAlignment = Alignment.CenterEnd) {
        Text(
            text =
                when {
                    ms != null -> stringRes(Res.string.relay_monitor_ms, ms)
                    unreachable -> stringRes(RelayVerdict.OFFLINE.labelRes())
                    else -> stringRes(Res.string.relay_checkup_not_available)
                },
            style = MaterialTheme.typography.bodySmall,
            fontWeight = if (unreachable) FontWeight.SemiBold else null,
            color = if (unreachable) CheckStatus.BAD.color() else MaterialTheme.colorScheme.grayText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** A cell: counts where the role holds the user's notes, else the verdict in the role's words. */
@Composable
private fun MatrixCell(
    roleResult: RelayRoleResult,
    snoozed: Boolean,
) {
    val verdict = roleResult.verdict
    val holds = roleResult.holds
    val text =
        when {
            holds != null && roleResult.role == RelayRole.OUTBOX && verdict.status != CheckStatus.BAD -> {
                stringRes(Res.string.relay_checkup_cell_count, grouped(holds.found), grouped(holds.expected))
            }

            verdict == RelayVerdict.GOOD -> {
                when (roleResult.role) {
                    RelayRole.DM_INBOX, RelayRole.PRIVATE_HOME -> stringRes(Res.string.relay_checkup_cell_private)
                    RelayRole.INDEXER, RelayRole.KEY_PACKAGE -> stringRes(Res.string.relay_checkup_cell_current)
                    RelayRole.SEARCH -> stringRes(Res.string.relay_checkup_cell_finds_you)
                    else -> stringRes(verdict.labelRes())
                }
            }

            else -> {
                stringRes(verdict.labelRes())
            }
        }
    MatrixPill(text, if (snoozed) CheckStatus.NOT_TESTED else verdict.status)
}

/**
 * [StatusPill] for a matrix cell: tighter padding, and a label that wraps to a second line instead
 * of being cut, so a long word in any language still shows whole inside its column.
 */
@Composable
private fun MatrixPill(
    text: String,
    status: CheckStatus,
) {
    val color = status.color()
    Surface(shape = RoundedCornerShape(50), color = color.copy(alpha = 0.15f)) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = color,
            textAlign = TextAlign.Center,
            maxLines = 2,
        )
    }
}
