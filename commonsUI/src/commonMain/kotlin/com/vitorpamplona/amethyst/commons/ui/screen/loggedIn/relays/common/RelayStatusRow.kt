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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.common

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.connection_success_rate_description
import com.vitorpamplona.amethyst.commons.resources.read_from_relay
import com.vitorpamplona.amethyst.commons.resources.read_from_relay_description
import com.vitorpamplona.amethyst.commons.resources.spam
import com.vitorpamplona.amethyst.commons.resources.spam_description
import com.vitorpamplona.amethyst.commons.resources.uptime
import com.vitorpamplona.amethyst.commons.resources.write_to_relay
import com.vitorpamplona.amethyst.commons.resources.write_to_relay_description
import com.vitorpamplona.amethyst.commons.ui.components.visual.HealthDot
import com.vitorpamplona.amethyst.commons.ui.components.visual.HealthLevel
import com.vitorpamplona.amethyst.commons.ui.components.visual.HealthScale
import com.vitorpamplona.amethyst.commons.ui.layouts.LocalScreenLayout
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.Font12SP
import com.vitorpamplona.amethyst.commons.ui.theme.HalfStartPadding
import com.vitorpamplona.amethyst.commons.ui.theme.Size15Modifier
import com.vitorpamplona.amethyst.commons.ui.theme.allGoodColor
import com.vitorpamplona.amethyst.commons.ui.theme.placeholderText
import com.vitorpamplona.amethyst.commons.ui.theme.warningColor
import com.vitorpamplona.amethyst.commons.util.countToHumanReadable
import com.vitorpamplona.amethyst.commons.util.countToHumanReadableBytes
import com.vitorpamplona.quartz.nip01Core.relay.client.stats.RelayStat
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl
import kotlinx.coroutines.launch

@Composable
@Preview
fun RelayStatusRowPreview() {
    RelayStatusRow(
        BasicRelaySetupInfo(
            "nos.lol".normalizeRelayUrl(),
            relayStat =
                RelayStat(
                    receivedBytes = 10000,
                    sentBytes = 10000,
                    spamCounter = 3,
                    errorCounter = 4,
                    pingInMs = 300,
                    compression = true,
                    connectionTentatives = 20,
                    connectionCompleted = 10,
                ),
            paidRelay = true,
            forcesTor = true,
            users = listOf(),
        ),
        onClick = {},
        modifier = Modifier,
    )
}

/**
 * Bytes read, bytes written, connection success and spam for a relay row. Each cell names itself in
 * a tooltip (hover on desktop, long press on a phone) instead of a modal. Success is a health dot on
 * the shared scale, with no number until the app has tried to connect.
 */
@Composable
fun RelayStatusRow(
    item: BasicRelaySetupInfo,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceEvenly,
        modifier = modifier,
    ) {
        StatCell(
            symbol = MaterialSymbols.Download,
            tint = MaterialTheme.colorScheme.allGoodColor,
            value = countToHumanReadableBytes(item.relayStat.receivedBytes),
            tooltip = stringRes(Res.string.read_from_relay) + ": " + stringRes(Res.string.read_from_relay_description),
            weight = 1f,
            onClick = onClick,
        )

        StatCell(
            symbol = MaterialSymbols.Upload,
            tint = MaterialTheme.colorScheme.allGoodColor,
            value = countToHumanReadableBytes(item.relayStat.sentBytes),
            tooltip = stringRes(Res.string.write_to_relay) + ": " + stringRes(Res.string.write_to_relay_description),
            weight = 1f,
            onClick = onClick,
        )

        val tries = item.relayStat.connectionTentatives
        val rate = if (tries > 0) item.relayStat.connectionCompleted / tries.toDouble() else null
        val level = HealthScale.ofSuccessRate(rate)
        StatCell(
            symbol = null,
            health = level,
            tint = MaterialTheme.colorScheme.placeholderText,
            value = rate?.let { stringRes(Res.string.uptime, (it * 100).toInt()) } ?: "",
            tooltip = stringRes(Res.string.connection_success_rate_description),
            weight = 1.3f,
            onClick = onClick,
        )

        StatCell(
            symbol = MaterialSymbols.DeleteSweep,
            tint = if (item.relayStat.spamCounter > 0) MaterialTheme.colorScheme.warningColor else MaterialTheme.colorScheme.allGoodColor,
            value = countToHumanReadable(item.relayStat.spamCounter, "spam"),
            tooltip = stringRes(Res.string.spam) + ": " + stringRes(Res.string.spam_description),
            weight = 0.9f,
            onClick = onClick,
            modifier = Modifier.padding(end = 5.dp),
            arrangement = Arrangement.End,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RowScope.StatCell(
    symbol: MaterialSymbol?,
    tint: Color,
    value: String,
    tooltip: String,
    weight: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    health: HealthLevel? = null,
    arrangement: Arrangement.Horizontal = Arrangement.Start,
) {
    val state = rememberTooltipState()
    val scope = rememberCoroutineScope()
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip = { PlainTooltip { Text(tooltip) } },
        state = state,
        // Hover opens it on large windows; on a phone the long press below does.
        enableUserInput = LocalScreenLayout.current.isLargeScreen,
        modifier = Modifier.weight(weight),
    ) {
        Row(
            modifier =
                modifier
                    .semantics(mergeDescendants = true) { contentDescription = tooltip }
                    .pointerInput(onClick) {
                        detectTapGestures(
                            onTap = { onClick() },
                            onLongPress = { scope.launch { state.show() } },
                        )
                    },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = arrangement,
        ) {
            if (health != null) {
                HealthDot(health, contentDescription = null)
            } else if (symbol != null) {
                Icon(symbol = symbol, contentDescription = null, modifier = Size15Modifier, tint = tint)
            }
            if (value.isNotEmpty()) {
                Text(
                    text = value,
                    maxLines = 1,
                    fontSize = Font12SP,
                    modifier = HalfStartPadding,
                    color = MaterialTheme.colorScheme.placeholderText,
                )
            }
        }
    }
}
