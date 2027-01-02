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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.hosting

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.hosting.HostingPlan
import com.vitorpamplona.amethyst.commons.hosting.HostingRegion
import com.vitorpamplona.amethyst.commons.hosting.SetupReport
import com.vitorpamplona.amethyst.commons.hosting.formatPrice
import com.vitorpamplona.amethyst.commons.hosting.formatTransfer
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.hosting_change_plan
import com.vitorpamplona.amethyst.commons.resources.hosting_logs_none
import com.vitorpamplona.amethyst.commons.resources.hosting_plan_price
import com.vitorpamplona.amethyst.commons.resources.hosting_plan_specs
import com.vitorpamplona.amethyst.commons.resources.hosting_plan_transfer
import com.vitorpamplona.amethyst.commons.resources.hosting_recommended_cheapest
import com.vitorpamplona.amethyst.commons.resources.hosting_recommended_near
import com.vitorpamplona.amethyst.commons.resources.hosting_setup_stage_certificate
import com.vitorpamplona.amethyst.commons.resources.hosting_setup_stage_firewall
import com.vitorpamplona.amethyst.commons.resources.hosting_setup_stage_images
import com.vitorpamplona.amethyst.commons.resources.hosting_setup_stage_packages
import com.vitorpamplona.amethyst.commons.resources.hosting_setup_stage_start
import com.vitorpamplona.amethyst.commons.resources.hosting_setup_stage_starting
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.warningStatusText
import com.vitorpamplona.amethyst.commons.util.formatFileSize
import org.jetbrains.compose.resources.StringResource

/*
 * The pieces the personal server's screens are built from: a card without a title, a row with an
 * icon tile, a banner, the setup's stepper, the plan cards and a capped log view.
 */

/** A card that sits on the page by tone, as a settings section's does, without a title over it. */
@Composable
internal fun HostingCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(content = content)
    }
}

/** An icon in a rounded tile, the leading element of every row here. */
@Composable
internal fun IconTile(
    icon: MaterialSymbol,
    isDanger: Boolean = false,
    size: Dp = 36.dp,
) {
    Box(
        modifier =
            Modifier
                .size(size)
                .clip(RoundedCornerShape(size * 0.28f))
                .background(if (isDanger) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            symbol = icon,
            contentDescription = null,
            modifier = Modifier.size(size * 0.55f),
            tint = if (isDanger) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer,
        )
    }
}

/**
 * One row of a card: an icon tile, a title, an optional line under it, and [trailing] (a chevron, a
 * spinner, a count). Clickable when [onClick] is set.
 */
@Composable
internal fun HostingRow(
    icon: MaterialSymbol,
    title: String,
    supporting: String? = null,
    isDanger: Boolean = false,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    trailing: @Composable () -> Unit = {},
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .let { if (onClick != null) it.clickable(enabled = enabled, role = Role.Button, onClick = onClick) else it }
                .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconTile(icon, isDanger)
        Column(Modifier.weight(1f).padding(start = 16.dp, end = 8.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (isDanger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            )
            supporting?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        trailing()
    }
}

@Composable
internal fun Chevron() {
    Icon(MaterialSymbols.ChevronRight, contentDescription = null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun SmallSpinner() {
    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
}

internal enum class BannerTone { INFO, WARN, ERROR }

/**
 * A short line that stands out: a problem, a warning, or something to act on ([action], beside
 * the text; [actions], a row under it, for a choice of two that would squeeze the text).
 */
@Composable
internal fun HostingBanner(
    text: String,
    tone: BannerTone,
    icon: MaterialSymbol =
        when (tone) {
            BannerTone.INFO -> MaterialSymbols.Info
            BannerTone.WARN -> MaterialSymbols.Warning
            BannerTone.ERROR -> MaterialSymbols.Error
        },
    actions: (@Composable RowScope.() -> Unit)? = null,
    action: (@Composable () -> Unit)? = null,
) {
    val container =
        when (tone) {
            BannerTone.INFO -> MaterialTheme.colorScheme.secondaryContainer
            BannerTone.WARN -> MaterialTheme.colorScheme.surfaceContainerHighest
            BannerTone.ERROR -> MaterialTheme.colorScheme.errorContainer
        }
    val content =
        when (tone) {
            BannerTone.INFO -> MaterialTheme.colorScheme.onSecondaryContainer
            BannerTone.WARN -> MaterialTheme.colorScheme.onSurface
            BannerTone.ERROR -> MaterialTheme.colorScheme.onErrorContainer
        }
    val iconTint = if (tone == BannerTone.WARN) MaterialTheme.colorScheme.warningStatusText else content
    Surface(shape = RoundedCornerShape(16.dp), color = container, contentColor = content, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = iconTint)
                // A host's message may name a page to read (its terms, a billing screen): each
                // address in it opens in the browser.
                val linked = remember(text) { withWebLinks(text) }
                Text(linked, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                action?.invoke()
            }
            if (actions != null) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically, content = actions)
            }
        }
    }
}

/** An `http(s)://` address in a message, up to the next space or quote. */
private val WEB_LINK = Regex("""https?://[^\s<>"']+""")

/** Punctuation that ends the sentence around an address, not the address itself. */
private const val TRAILING = ".,;:!?)]}"

/** Where the web addresses in [text] are, without the punctuation that follows them in a sentence. */
internal fun webLinkRanges(text: String): List<IntRange> =
    WEB_LINK
        .findAll(text)
        .mapNotNull { match ->
            var end = match.range.last
            while (end > match.range.first && text[end] in TRAILING) end--
            // "https://" alone is no address.
            (match.range.first..end).takeIf { text.substring(it).substringAfter("://").isNotEmpty() }
        }.toList()

/** [text] with each web address in it a link that opens it, underlined. */
private fun withWebLinks(text: String): AnnotatedString {
    val ranges = webLinkRanges(text)
    if (ranges.isEmpty()) return AnnotatedString(text)
    val style = TextLinkStyles(SpanStyle(textDecoration = TextDecoration.Underline))
    return buildAnnotatedString {
        var at = 0
        ranges.forEach { range ->
            append(text, at, range.first)
            val url = text.substring(range)
            withLink(LinkAnnotation.Url(url, style)) { append(url) }
            at = range.last + 1
        }
        append(text, at, text.length)
    }
}

/** The host name in a pill, selectable so it can be copied. */
@Composable
internal fun HostPill(host: String) {
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(MaterialSymbols.Dns, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            SelectionContainer { Text(host, style = MaterialTheme.typography.labelLarge, fontFamily = FontFamily.Monospace) }
        }
    }
}

internal fun SetupReport.Stage.label(): StringResource =
    when (this) {
        SetupReport.Stage.START -> Res.string.hosting_setup_stage_start
        SetupReport.Stage.PACKAGES -> Res.string.hosting_setup_stage_packages
        SetupReport.Stage.FIREWALL -> Res.string.hosting_setup_stage_firewall
        SetupReport.Stage.IMAGES -> Res.string.hosting_setup_stage_images
        SetupReport.Stage.STARTING -> Res.string.hosting_setup_stage_starting
        SetupReport.Stage.CERTIFICATE -> Res.string.hosting_setup_stage_certificate
    }

private enum class StepState { DONE, ACTIVE, FAILED, PENDING }

/**
 * The setup's stages as a vertical stepper: done ones checked, the [current] one spinning (or
 * marked [failed]), the rest waiting. Before the machine reports anything ([started] false) every
 * stage waits.
 */
@Composable
internal fun SetupStepper(
    current: SetupReport.Stage?,
    started: Boolean,
    failed: Boolean = false,
) {
    val at = current?.ordinal ?: 0
    Column {
        SetupReport.Stage.entries.forEachIndexed { index, stage ->
            val state =
                when {
                    !started -> StepState.PENDING
                    index < at -> StepState.DONE
                    index == at -> if (failed) StepState.FAILED else StepState.ACTIVE
                    else -> StepState.PENDING
                }
            if (index > 0) {
                Box(
                    Modifier
                        .padding(start = 11.dp)
                        .width(2.dp)
                        .height(10.dp)
                        .background(if (state == StepState.PENDING) MaterialTheme.colorScheme.outlineVariant else MaterialTheme.colorScheme.primary),
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                StepDot(state)
                Text(
                    stringRes(stage.label()),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (state == StepState.ACTIVE || state == StepState.FAILED) FontWeight.SemiBold else FontWeight.Normal,
                    color =
                        when (state) {
                            StepState.PENDING -> MaterialTheme.colorScheme.onSurfaceVariant
                            StepState.FAILED -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.onSurface
                        },
                )
            }
        }
    }
}

@Composable
private fun StepDot(state: StepState) {
    val size = 24.dp
    when (state) {
        StepState.DONE -> {
            Box(Modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                Icon(MaterialSymbols.Check, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onPrimary)
            }
        }

        StepState.ACTIVE -> {
            Box(Modifier.size(size), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(size), strokeWidth = 2.5.dp)
            }
        }

        StepState.FAILED -> {
            Box(Modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.error), contentAlignment = Alignment.Center) {
                Icon(MaterialSymbols.Close, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onError)
            }
        }

        StepState.PENDING -> {
            Box(Modifier.size(size).border(2.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape))
        }
    }
}

/**
 * The plans as a grid of cards, the [selected] one outlined: two across on a phone, three where
 * the column is wider.
 */
@Composable
internal fun PlanGrid(
    plans: List<HostingPlan>,
    /**
     * Which card is outlined. By the whole plan, not its id: a host that prices one size per place
     * (Hetzner) lists it once per price under the same id.
     */
    selected: (HostingPlan) -> Boolean,
    enabled: Boolean = true,
    onSelect: (HostingPlan) -> Unit,
) {
    // A host that prices one size differently per place (Hetzner) lists it once per price: those
    // cards would read the same but for the price, so they say where.
    val sameSpecs = plans.groupingBy { it.specsKey() }.eachCount()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (maxWidth >= WIDE_GRID) 3 else 2
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            plans.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { plan ->
                        val where = if ((sameSpecs[plan.specsKey()] ?: 0) > 1) plan.regions.joinToString(" · ") { it.name } else null
                        PlanCard(plan, selected(plan), enabled, where, Modifier.weight(1f)) { onSelect(plan) }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun PlanCard(
    plan: HostingPlan,
    selected: Boolean,
    enabled: Boolean,
    /** The plan's regions, when another card has the same specs. */
    where: String?,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    Surface(
        shape = shape,
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
        border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier =
            modifier
                .heightIn(min = 92.dp)
                .clip(shape)
                .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringRes(Res.string.hosting_plan_price, formatPrice(plan.monthlyPriceCents, plan.currency)),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                if (selected) Icon(MaterialSymbols.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
            }
            Text(
                planSpecs(plan),
                style = MaterialTheme.typography.bodySmall,
                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            where?.let {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(MaterialSymbols.LocationOn, contentDescription = null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                    Text(it, style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

private fun HostingPlan.specsKey() = listOf(cpus, memoryMb, diskGb, transferGb, disk)

/**
 * Log lines in a monospace box no taller than [maxHeight], scrolling inside, so a long log never
 * pushes what follows it down the page. Long lines scroll sideways instead of wrapping.
 */
@Composable
internal fun LogView(
    lines: List<String>,
    maxHeight: Dp = 280.dp,
) {
    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest, modifier = Modifier.fillMaxWidth()) {
        SelectionContainer {
            Text(
                if (lines.isEmpty()) stringRes(Res.string.hosting_logs_none) else lines.joinToString("\n"),
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                softWrap = false,
                overflow = TextOverflow.Clip,
                modifier =
                    Modifier
                        .heightIn(max = maxHeight)
                        .verticalScroll(rememberScrollState())
                        .horizontalScroll(rememberScrollState())
                        .padding(12.dp),
            )
        }
    }
}

/** A heading that opens and closes what is under it. */
@Composable
internal fun Expandable(
    title: String,
    initiallyOpen: Boolean = false,
    content: @Composable () -> Unit,
) {
    var open by remember { mutableStateOf(initiallyOpen) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(role = Role.Button) { open = !open }
                    .padding(vertical = 8.dp, horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Icon(if (open) MaterialSymbols.ExpandLess else MaterialSymbols.ExpandMore, contentDescription = null, modifier = Modifier.size(20.dp))
        }
        if (open) content()
    }
}

/** A number over its label, for the status card's row of figures. */
@Composable
internal fun StatTile(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.onSurface,
) {
    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = modifier) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private val WIDE_GRID = 520.dp
internal const val MIB = 1024L * 1024
internal const val GIB = 1024L * MIB

/** The suggested size and place, at a glance, with the way out to choose another. */
@Composable
internal fun RecommendedPlanCard(
    plan: HostingPlan,
    region: HostingRegion,
    nearYou: Boolean,
    onChange: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringRes(Res.string.hosting_plan_price, formatPrice(plan.monthlyPriceCents, plan.currency)),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onChange) { Text(stringRes(Res.string.hosting_change_plan)) }
            }
            Text(
                planSpecs(plan),
                style = MaterialTheme.typography.bodyMedium,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(MaterialSymbols.LocationOn, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                Text(region.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            }
            Text(
                stringRes(if (nearYou) Res.string.hosting_recommended_near else Res.string.hosting_recommended_cheapest),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
            )
        }
    }
}

/** Processors, memory and disk, and the monthly transfer when the host lists it. */
@Composable
internal fun planSpecs(plan: HostingPlan): String {
    val specs = stringRes(Res.string.hosting_plan_specs, plan.cpus, formatFileSize(plan.memoryMb * MIB), formatFileSize(plan.diskGb * GIB))
    val transfer = plan.transferBytes?.takeIf { it > 0 } ?: return specs
    return specs + " · " + stringRes(Res.string.hosting_plan_transfer, formatTransfer(transfer, plan.transferBinary))
}
