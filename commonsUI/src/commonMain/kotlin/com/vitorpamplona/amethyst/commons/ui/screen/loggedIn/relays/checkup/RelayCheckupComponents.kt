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

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.relays.checkup.CheckStatus
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayVerdict
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.paid_relay
import com.vitorpamplona.amethyst.commons.ui.note.RenderRelayIcon
import com.vitorpamplona.amethyst.commons.ui.screen.LocalDisplaySettings
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.allGoodColor
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.displayUrl

/*
 * The building blocks the Checkup's screens share: pills, dots, check lines, the relay row and
 * the card. Colours always come from a [CheckStatus], so every screen reads the same way.
 */

internal val CheckupCardShape = RoundedCornerShape(16.dp)
internal val CheckupScreenPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp)

/** A rounded label tinted by [status]: "Good", "Missing", "Add 1". */
@Composable
internal fun StatusPill(
    text: String,
    status: CheckStatus,
    modifier: Modifier = Modifier,
) {
    val color = status.color()
    Surface(shape = RoundedCornerShape(50), color = color.copy(alpha = 0.15f), modifier = modifier) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = color,
            maxLines = 1,
        )
    }
}

@Composable
internal fun VerdictPill(
    verdict: RelayVerdict,
    modifier: Modifier = Modifier,
    snoozed: Boolean = false,
) = StatusPill(stringRes(verdict.labelRes()), if (snoozed) CheckStatus.NOT_TESTED else verdict.pillStatus(), modifier)

/** A verdict's pill: a note reads as information (the accent), a relay that never answered as gray. */
internal fun RelayVerdict.pillStatus(): CheckStatus =
    when {
        note -> CheckStatus.RUNNING
        this == RelayVerdict.OFFLINE -> CheckStatus.NOT_TESTED
        else -> status
    }

/**
 * True inside a report card whose verdict is a note: the checks behind it (a stranger turned away
 * by a web of trust) are how the relay chose to work, so their lines are not painted as faults.
 */
internal val LocalNoteVerdict = staticCompositionLocalOf { false }

@Composable
internal fun StatusDot(
    status: CheckStatus,
    modifier: Modifier = Modifier,
    size: Dp = 8.dp,
) {
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(status.color()),
    )
}

/** Values up to this many characters sit at the line's end; longer ones go under the label. */
private const val CHECK_VALUE_INLINE_MAX = 22

/**
 * One line of a report: a dot, what was checked and what came back ("Connects ... 210 ms").
 * A short value ("210 ms", "64 of 64") sits at the end of the line; a sentence ("served 64 to an
 * anonymous reader") goes under the label, so neither side wraps into a ragged column.
 */
@Composable
internal fun CheckLine(
    status: CheckStatus,
    label: String,
    value: String?,
    supporting: String? = null,
) {
    val status = if (LocalNoteVerdict.current && (status == CheckStatus.WARN || status == CheckStatus.BAD)) CheckStatus.RUNNING else status
    val valueColor = if (status == CheckStatus.WARN || status == CheckStatus.BAD) status.color() else MaterialTheme.colorScheme.grayText
    val inline = value != null && value.length <= CHECK_VALUE_INLINE_MAX
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        StatusDot(status, Modifier.padding(top = 6.dp))
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            if (value != null && !inline) {
                Text(value, style = MaterialTheme.typography.bodySmall, color = valueColor)
            }
            if (supporting != null) {
                Text(
                    text = supporting,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.grayText,
                )
            }
        }
        if (value != null && inline) {
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                color = valueColor,
                textAlign = TextAlign.End,
                maxLines = 1,
            )
        }
    }
}

/** The Checkup's card: an outlined, rounded surface like the mockup's. */
@Composable
internal fun CheckupCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    highlight: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors =
        CardDefaults.outlinedCardColors(
            containerColor =
                if (highlight) {
                    MaterialTheme.colorScheme.primary
                        .copy(alpha = 0.05f)
                        .compositeOver(MaterialTheme.colorScheme.surface)
                } else {
                    MaterialTheme.colorScheme.surface
                },
        )
    val border = if (highlight) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else CardDefaults.outlinedCardBorder()
    if (onClick != null) {
        OutlinedCard(onClick = onClick, modifier = modifier.fillMaxWidth(), shape = CheckupCardShape, colors = colors, border = border) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), content = content)
        }
    } else {
        OutlinedCard(modifier = modifier.fillMaxWidth(), shape = CheckupCardShape, colors = colors, border = border) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), content = content)
        }
    }
}

/** A card's title with an optional pill on the far end. */
@Composable
internal fun CardTitle(
    title: String,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        leading?.let {
            it()
            Spacer(Modifier.width(2.dp))
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f),
        )
        trailing()
    }
}

@Composable
internal fun CardSubtitle(
    text: String,
    modifier: Modifier = Modifier,
    status: CheckStatus? = null,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = if (status == CheckStatus.WARN || status == CheckStatus.BAD) status.color() else MaterialTheme.colorScheme.grayText,
        modifier = modifier.padding(top = 2.dp),
    )
}

@Composable
internal fun SectionLabel(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(start = 4.dp, top = 8.dp, bottom = 2.dp),
    )
}

/** The relay's own icon (NIP-11 `icon`, robohash when it has none), the app's relay favicon. */
@Composable
internal fun CheckupRelayIcon(
    relay: NormalizedRelayUrl,
    iconUrl: String?,
    size: Dp = 32.dp,
) {
    val display = LocalDisplaySettings.current
    RenderRelayIcon(
        displayUrl = relay.displayUrl(),
        iconUrl = iconUrl,
        loadProfilePicture = display.showProfilePictures,
        loadRobohash = display.loadRobohash,
        pingInMs = 0,
        iconModifier = Modifier.size(size).clip(CircleShape),
    )
}

/**
 * A relay in a list: icon, URL, one line under it, and a trailing pill or dot. [below] holds
 * whatever hangs under the row, a progress bar or the fix buttons.
 */
@Composable
internal fun CheckupRelayRow(
    relay: NormalizedRelayUrl,
    iconUrl: String?,
    line: String?,
    lineStatus: CheckStatus? = null,
    onClick: (() -> Unit)? = null,
    trailing: @Composable () -> Unit = {},
    below: (@Composable ColumnScope.() -> Unit)? = null,
    paid: Boolean = false,
) {
    val rowModifier =
        if (onClick != null) {
            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick)
        } else {
            Modifier.fillMaxWidth()
        }
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Row(
            modifier = rowModifier,
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(RelayRowGap),
        ) {
            CheckupRelayIcon(relay, iconUrl, RelayRowIconSize)
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = relay.displayUrl(),
                        modifier = Modifier.weight(1f, fill = false),
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (paid) PaidRelayIcon()
                }
                if (line != null) {
                    Text(
                        text = line,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (lineStatus == CheckStatus.WARN || lineStatus == CheckStatus.BAD) lineStatus.color() else MaterialTheme.colorScheme.grayText,
                    )
                }
            }
            trailing()
        }
        if (below != null) {
            // Under the URL, not under the icon, so the fixes read as the row's own.
            Column(Modifier.fillMaxWidth().padding(start = RelayRowIconSize + RelayRowGap), content = below)
        }
    }
}

/** The coin the relay settings show after a paid relay's URL. */
@Composable
internal fun PaidRelayIcon() {
    Icon(
        symbol = MaterialSymbols.Paid,
        contentDescription = stringRes(Res.string.paid_relay),
        modifier = Modifier.padding(start = 5.dp).size(14.dp),
        tint = MaterialTheme.colorScheme.allGoodColor,
    )
}

private val RelayRowIconSize = 32.dp
private val RelayRowGap = 12.dp

/** The row of fix buttons under a problem; wraps on narrow windows. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FixButtons(
    modifier: Modifier = Modifier,
    content: @Composable FlowRowScope.() -> Unit,
) {
    FlowRow(
        modifier = modifier.fillMaxWidth().padding(top = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        content = content,
    )
}

private val FixButtonPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
private val TextFixPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)

@Composable
internal fun PrimaryFix(
    text: String,
    onClick: () -> Unit,
) {
    Button(onClick = onClick, contentPadding = FixButtonPadding) {
        Text(text, style = MaterialTheme.typography.labelMedium)
    }
}

/** A softer filled button: a good option that is not the one we recommend first. */
@Composable
internal fun TonalFix(
    text: String,
    onClick: () -> Unit,
) {
    FilledTonalButton(onClick = onClick, contentPadding = FixButtonPadding) {
        Text(text, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
internal fun SecondaryFix(
    text: String,
    onClick: () -> Unit,
) {
    OutlinedButton(onClick = onClick, contentPadding = FixButtonPadding) {
        Text(text, style = MaterialTheme.typography.labelMedium)
    }
}

/** A fix row holds one filled and one outlined button at most; anything else ("Keep anyway", "Check again") is a text button. */
@Composable
internal fun TertiaryFix(
    text: String,
    onClick: () -> Unit,
) {
    TextButton(onClick = onClick, contentPadding = TextFixPadding) {
        Text(text, style = MaterialTheme.typography.labelMedium)
    }
}

/** The spinner of a relay or a run in progress: large enough to read as motion, with a track so it never looks like a speck. */
@Composable
internal fun CheckupSpinner(
    modifier: Modifier = Modifier,
    size: Dp = 18.dp,
) {
    CircularProgressIndicator(
        modifier = modifier.size(size),
        strokeWidth = 2.dp,
        trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.3f),
    )
}

/** Up to three relay icons overlapping, for a collapsed group of relays. */
@Composable
internal fun StackedRelayIcons(
    relays: List<Pair<NormalizedRelayUrl, String?>>,
    size: Dp = 22.dp,
) {
    val shown = relays.take(3)
    val step = size * 0.6f
    Box(Modifier.size(width = size + step * (shown.size - 1).coerceAtLeast(0), height = size)) {
        shown.forEachIndexed { index, (relay, icon) ->
            Box(
                Modifier
                    .padding(start = step * index)
                    .size(size)
                    .clip(CircleShape)
                    .border(1.5.dp, MaterialTheme.colorScheme.surface, CircleShape),
            ) {
                CheckupRelayIcon(relay, icon, size)
            }
        }
    }
}

/** A row that opens or closes what is under it: a leading slot, a label and a chevron. */
@Composable
internal fun ExpandToggleRow(
    label: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    leading: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable(onClick = onToggle)
                .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(RelayRowGap),
    ) {
        leading?.invoke()
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            if (supporting != null) {
                Text(supporting, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.grayText)
            }
        }
        Icon(
            if (expanded) MaterialSymbols.ExpandLess else MaterialSymbols.ExpandMore,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.grayText,
        )
    }
}

/**
 * The hero's ring: how many relays are fine, out of all of them. The filled arc is those relays,
 * so it is always green; the rest of the ring takes the report's [status] (red, amber).
 */
@Composable
internal fun ProgressRing(
    good: Int,
    total: Int,
    status: CheckStatus,
    text: String,
    size: Dp = 64.dp,
) {
    // Sweeps in from empty when the report opens, then follows the count.
    val target = if (total == 0) 0f else good.toFloat() / total
    val sweep = remember { Animatable(0f) }
    LaunchedEffect(target) { sweep.animateTo(target, tween(900, easing = FastOutSlowInEasing)) }
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(size)) {
        CircularProgressIndicator(
            progress = { sweep.value },
            modifier = Modifier.size(size),
            color = CheckStatus.GOOD.color(),
            trackColor = status.color().copy(alpha = 0.35f),
            strokeWidth = 6.dp,
            strokeCap = StrokeCap.Round,
            gapSize = 0.dp,
        )
        Text(text, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
    }
}

/** A list's icon in a circle tinted by [status]: the list's face on the map, its card and its tile. */
@Composable
internal fun RoleIconBadge(
    role: RelayRole,
    status: CheckStatus,
    modifier: Modifier = Modifier,
    size: Dp = 32.dp,
) = IconBadge(role.icon(), status, modifier, size)

/** [symbol] in a circle tinted by [status]. */
@Composable
internal fun IconBadge(
    symbol: MaterialSymbol,
    status: CheckStatus,
    modifier: Modifier = Modifier,
    size: Dp = 32.dp,
) {
    val color = if (status == CheckStatus.NOT_TESTED || status == CheckStatus.RUNNING) MaterialTheme.colorScheme.primary else status.color()
    Box(
        modifier = modifier.size(size).clip(CircleShape).background(color.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(symbol, contentDescription = null, tint = color, modifier = Modifier.size(size * 0.56f))
    }
}

/** The hero's wash: the status colour fading down the card, so the top of the report reads at a glance. */
@Composable
internal fun heroBrush(status: CheckStatus): Brush {
    val color = status.color()
    return Brush.verticalGradient(listOf(color.copy(alpha = 0.20f), color.copy(alpha = 0.05f)))
}

/** A tinted banner at the top of a screen: a leading visual, a headline and a line under it. */
@Composable
internal fun CheckupHero(
    status: CheckStatus,
    title: String,
    subtitle: String?,
    modifier: Modifier = Modifier,
    leading: @Composable () -> Unit,
) {
    Surface(
        shape = CheckupCardShape,
        color = status.color().copy(alpha = 0.10f),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            leading()
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                if (subtitle != null) {
                    Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.grayText)
                }
            }
        }
    }
}
