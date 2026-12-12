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
package com.vitorpamplona.amethyst.commons.ui.tor

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.ic_tor
import com.vitorpamplona.amethyst.commons.resources.tor_relay
import com.vitorpamplona.amethyst.commons.resources.tor_use_applets_and_websites
import com.vitorpamplona.amethyst.commons.resources.tor_use_dm_relays
import com.vitorpamplona.amethyst.commons.resources.tor_use_images
import com.vitorpamplona.amethyst.commons.resources.tor_use_media_uploads
import com.vitorpamplona.amethyst.commons.resources.tor_use_money_operations
import com.vitorpamplona.amethyst.commons.resources.tor_use_new_relays
import com.vitorpamplona.amethyst.commons.resources.tor_use_nip05_verification
import com.vitorpamplona.amethyst.commons.resources.tor_use_onion_address
import com.vitorpamplona.amethyst.commons.resources.tor_use_trusted_relays
import com.vitorpamplona.amethyst.commons.resources.tor_use_url_previews
import com.vitorpamplona.amethyst.commons.resources.tor_use_videos
import com.vitorpamplona.amethyst.commons.tor.TorPresetType
import com.vitorpamplona.amethyst.commons.tor.TorSettings
import com.vitorpamplona.amethyst.commons.tor.resourceId
import com.vitorpamplona.amethyst.commons.tor.torDefaultPreset
import com.vitorpamplona.amethyst.commons.tor.torFullyPrivate
import com.vitorpamplona.amethyst.commons.tor.torOnlyWhenNeededPreset
import com.vitorpamplona.amethyst.commons.tor.torSmallPayloadsPreset
import com.vitorpamplona.amethyst.commons.ui.painterRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.allGoodColor
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.ui.theme.placeholderText
import org.jetbrains.compose.resources.StringResource
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon as SymbolIcon

/**
 * One kind of traffic Tor can carry, as a tile of the coverage grid. The grid replaces eleven
 * "Force Tor when…" switch rows: each tile is the glyph and name of what it routes, lit with the
 * onion while Tor carries it.
 */
enum class TorRoute(
    val symbol: MaterialSymbol,
    val label: StringResource,
    val isOn: (TorSettings) -> Boolean,
) {
    ONION(MaterialSymbols.VpnLock, Res.string.tor_use_onion_address, { it.onionRelaysViaTor }),
    DM_RELAYS(MaterialSymbols.Mail, Res.string.tor_use_dm_relays, { it.dmRelaysViaTor }),
    OTHER_RELAYS(MaterialSymbols.TravelExplore, Res.string.tor_use_new_relays, { it.newRelaysViaTor }),
    YOUR_RELAYS(MaterialSymbols.Dns, Res.string.tor_use_trusted_relays, { it.trustedRelaysViaTor }),
    MONEY(MaterialSymbols.CurrencyBitcoin, Res.string.tor_use_money_operations, { it.moneyOperationsViaTor }),
    NIP05(MaterialSymbols.AlternateEmail, Res.string.tor_use_nip05_verification, { it.nip05VerificationsViaTor }),
    URL_PREVIEWS(MaterialSymbols.Link, Res.string.tor_use_url_previews, { it.urlPreviewsViaTor }),
    IMAGES(MaterialSymbols.Image, Res.string.tor_use_images, { it.imagesViaTor }),
    VIDEOS(MaterialSymbols.Videocam, Res.string.tor_use_videos, { it.videosViaTor }),
    UPLOADS(MaterialSymbols.CloudUpload, Res.string.tor_use_media_uploads, { it.mediaUploadsViaTor }),
    WEB(MaterialSymbols.Language, Res.string.tor_use_applets_and_websites, { it.appletsAndWebsitesViaTor }),
}

/** The settings each named preset applies; [TorPresetType.CUSTOM] has none, it is what's left. */
fun TorPresetType.settingsOrNull(): TorSettings? =
    when (this) {
        TorPresetType.ONLY_WHEN_NEEDED -> torOnlyWhenNeededPreset
        TorPresetType.DEFAULT -> torDefaultPreset
        TorPresetType.SMALL_PAYLOADS -> torSmallPayloadsPreset
        TorPresetType.FULL_PRIVACY -> torFullyPrivate
        TorPresetType.CUSTOM -> null
    }

/** The small onion that marks a tile, a dot or a relay as going through Tor. */
@Composable
fun OnionMark(
    on: Boolean,
    modifier: Modifier = Modifier,
) {
    Icon(
        painter = painterRes(Res.drawable.ic_tor, 2),
        contentDescription = if (on) stringRes(Res.string.tor_relay) else null,
        modifier = modifier.size(14.dp),
        tint = if (on) MaterialTheme.colorScheme.allGoodColor else MaterialTheme.colorScheme.placeholderText.copy(alpha = 0.4f),
    )
}

/**
 * Every kind of traffic as a grid of toggle tiles: lit with an onion badge when Tor carries it, an
 * outline when it goes direct. Three tiles a row on a phone, four on a wide window.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TorCoverageGrid(
    isOn: (TorRoute) -> Boolean,
    onToggle: (TorRoute, Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val columns = if (maxWidth >= 520.dp) 4 else 3
        val gap = 8.dp
        val tileWidth = (maxWidth - gap * (columns - 1)) / columns
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalArrangement = Arrangement.spacedBy(gap),
            maxItemsInEachRow = columns,
        ) {
            TorRoute.entries.forEach { route ->
                TorRouteTile(
                    route = route,
                    on = isOn(route),
                    onToggle = { onToggle(route, it) },
                    modifier = Modifier.width(tileWidth),
                )
            }
        }
    }
}

private val TileShape = RoundedCornerShape(14.dp)

@Composable
private fun TorRouteTile(
    route: TorRoute,
    on: Boolean,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = MaterialTheme.colorScheme.allGoodColor
    val background by animateColorAsState(if (on) accent.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surface, label = "torTileBg")
    val border by animateColorAsState(if (on) accent.copy(alpha = 0.6f) else MaterialTheme.colorScheme.outlineVariant, label = "torTileBorder")
    Box(
        modifier =
            modifier
                .heightIn(min = 76.dp)
                .clip(TileShape)
                .background(background)
                .border(1.dp, border, TileShape)
                .toggleable(value = on, role = Role.Switch, onValueChange = onToggle),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            SymbolIcon(
                symbol = route.symbol,
                contentDescription = null,
                tint = if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.grayText,
                modifier = Modifier.size(22.dp),
            )
            Text(
                text = stringRes(route.label),
                style = MaterialTheme.typography.labelSmall,
                color = if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.grayText,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        OnionMark(on = on, modifier = Modifier.align(Alignment.TopEnd).padding(5.dp))
    }
}

/**
 * The presets as cards, each with a miniature of the coverage grid it lights, so the difference
 * between "Basic" and "All but Media" is seen, not read. [current] is the preset the switches
 * match now; Custom only appears while they match none, drawn from the switches themselves.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TorPresetPicker(
    current: TorPresetType,
    currentSettings: TorSettings,
    onSelect: (TorPresetType) -> Unit,
    modifier: Modifier = Modifier,
) {
    val options = TorPresetType.entries.filter { it != TorPresetType.CUSTOM || current == TorPresetType.CUSTOM }
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { preset ->
            val settings = preset.settingsOrNull() ?: currentSettings
            val selected = preset == current
            val borderColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
            Column(
                modifier =
                    Modifier
                        .clip(TileShape)
                        .border(if (selected) 2.dp else 1.dp, borderColor, TileShape)
                        .background(if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f) else MaterialTheme.colorScheme.surface)
                        .selectable(selected = selected, role = Role.RadioButton, enabled = preset != TorPresetType.CUSTOM, onClick = { onSelect(preset) })
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                MiniCoverage(settings)
                Text(
                    text = stringRes(preset.resourceId),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
            }
        }
    }
}

/** The coverage grid in miniature: one dot per [TorRoute], lit where the preset sends it through Tor. */
@Composable
private fun MiniCoverage(settings: TorSettings) {
    val lit = MaterialTheme.colorScheme.allGoodColor
    val off = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        TorRoute.entries.chunked(4).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                row.forEach { route ->
                    Box(
                        Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (route.isOn(settings)) lit else off),
                    )
                }
            }
        }
    }
}
