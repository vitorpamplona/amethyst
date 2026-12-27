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
package com.vitorpamplona.amethyst.commons.ui.note.creators.kit

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.composer_options
import com.vitorpamplona.amethyst.commons.resources.composer_options_active
import com.vitorpamplona.amethyst.commons.resources.composer_options_title
import com.vitorpamplona.amethyst.commons.ui.components.HoverTooltip
import com.vitorpamplona.amethyst.commons.ui.components.rememberModalSheetState
import com.vitorpamplona.amethyst.commons.ui.layouts.LocalScreenLayout
import com.vitorpamplona.amethyst.commons.ui.layouts.NavigationStyle
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes

/**
 * The toolbar's way into a composer's less frequent options (zaps, reach, extras): a tune glyph,
 * the accent and a count badge while [activeCount] of them are on. The strip keeps only what
 * people use while writing; everything else is one tap away in the [ComposerOptionsSheet].
 */
@Composable
fun ComposerOptionsButton(
    activeCount: Int,
    onClick: () -> Unit,
) {
    val label =
        if (activeCount > 0) {
            stringRes(Res.string.composer_options) + " · " + pluralStringRes(Res.plurals.composer_options_active, activeCount, activeCount)
        } else {
            stringRes(Res.string.composer_options)
        }
    HoverTooltip(label) {
        IconButton(onClick = onClick) {
            Box {
                Icon(
                    MaterialSymbols.Tune,
                    contentDescription = label,
                    tint = if (activeCount > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.height(22.dp),
                )
                if (activeCount > 0) {
                    Box(
                        Modifier
                            .align(Alignment.TopEnd)
                            .padding(start = 14.dp)
                            .size(15.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            activeCount.toString(),
                            color = MaterialTheme.colorScheme.onPrimary,
                            fontSize = 9.sp,
                            lineHeight = 9.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
    }
}

/**
 * The composer's options as a sheet of labelled tiles, in sections ([ComposerOptionsSection]).
 * A tile turns its option on or off ([ComposerOptionTile]); an option that is on shows its card
 * under the text, where it is set up and where its × turns it off again.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ComposerOptionsSheet(
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Text(
                stringRes(Res.string.composer_options_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
            content()
        }
    }
}

/** A titled group of [ComposerOptionTile]s in the [ComposerOptionsSheet]. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ComposerOptionsSection(
    title: String,
    content: @Composable FlowRowScope.() -> Unit,
) {
    // Inline, every section's tiles join the one row of chips: no titles, no rows of their own.
    val inlineRow = LocalComposerInlineRow.current
    if (inlineRow != null) {
        inlineRow.content()
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(ComposerTileSpacing),
            verticalArrangement = Arrangement.spacedBy(ComposerTileSpacing),
            maxItemsInEachRow = 4,
            content = content,
        )
    }
}

/**
 * One option in the [ComposerOptionsSheet]: its icon in a badge and its name. When [active] it
 * takes the Studio's selected look (primary container, accent edge, a check). Four share a row.
 */
@Composable
fun FlowRowScope.ComposerOptionTile(
    label: String,
    icon: MaterialSymbol,
    active: Boolean,
    onToggle: () -> Unit,
    enabled: Boolean = true,
) = ComposerOptionTile(label, { ComposerOptionIcon(icon, active) }, active, onToggle, enabled)

/** [ComposerOptionTile] with any icon (a vector, a custom glyph). */
@Composable
fun FlowRowScope.ComposerOptionTile(
    label: String,
    icon: @Composable () -> Unit,
    active: Boolean,
    onToggle: () -> Unit,
    enabled: Boolean = true,
) {
    if (LocalComposerInlineRow.current != null) {
        ComposerOptionChip(label, icon, active, onToggle, enabled)
        return
    }
    val shape = ComposerTileShape
    val color = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
    Column(
        Modifier
            .weight(1f)
            .widthIn(min = 72.dp)
            .heightIn(min = 88.dp)
            .clip(shape)
            .background(if (active) MaterialTheme.colorScheme.primaryContainer else composerTileColor())
            .border(if (active) 2.dp else 0.dp, if (active) MaterialTheme.colorScheme.primary else Color.Transparent, shape)
            .toggleable(value = active, enabled = enabled, role = Role.Switch, onValueChange = { onToggle() })
            .padding(horizontal = 6.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(contentAlignment = Alignment.Center) {
            ComposerOptionBadge(active = active, content = icon)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            label,
            color = color.copy(alpha = if (enabled) 1f else 0.5f),
            fontSize = 12.sp,
            lineHeight = 14.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
            textAlign = TextAlign.Center,
            maxLines = 2,
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Inline: where the window has room (the docked, desktop-sized tier), the options are not behind a
// button. Their tiles show as a row of toggle chips above the toolbar, the same tiles the sheet
// holds, in the same order.
// ---------------------------------------------------------------------------------------------

/** Whether a composer's options show inline as chips rather than behind the options button. */
@Composable
fun composerOptionsInline(): Boolean = LocalScreenLayout.current.navigationStyle == NavigationStyle.PERMANENT_DRAWER

/**
 * A composer's options, put among its [com.vitorpamplona.amethyst.commons.ui.note.creators.toolbar.ComposerToolbar]'s
 * tools. Where [composerOptionsInline], [content]'s tiles show as chips in a row the toolbar draws
 * above itself; elsewhere they sit behind a [ComposerOptionsButton] badged with [activeCount], in
 * the [ComposerOptionsSheet]. [content] is the sheet's sections ([ComposerOptionsSection]).
 */
@Composable
fun ComposerOptions(
    activeCount: Int,
    content: @Composable () -> Unit,
) {
    val slot = LocalComposerInlineOptionsSlot.current
    if (slot != null && composerOptionsInline()) {
        val latest by rememberUpdatedState(content)
        val forwarder = remember { ComposerOptionsContent { latest() } }
        DisposableEffect(slot, forwarder) {
            slot.content = forwarder
            onDispose { if (slot.content === forwarder) slot.content = null }
        }
    } else {
        var showOptions by remember { mutableStateOf(false) }
        ComposerOptionsButton(activeCount = activeCount, onClick = { showOptions = true })
        if (showOptions) {
            ComposerOptionsSheet(onDismiss = { showOptions = false }, content = content)
        }
    }
}

/** The options a toolbar draws inline, as a stable holder so the row recomposes only on change. */
@Stable
class ComposerOptionsContent(
    val content: @Composable () -> Unit,
)

/** Where a toolbar receives the [ComposerOptions] its tools hold, to draw them inline above itself. */
@Stable
class ComposerInlineOptionsSlot {
    var content by mutableStateOf<ComposerOptionsContent?>(null)
}

val LocalComposerInlineOptionsSlot = staticCompositionLocalOf<ComposerInlineOptionsSlot?> { null }

/** Set inside the inline row: sections pass their tiles through, and tiles draw as chips. */
private val LocalComposerInlineRow = staticCompositionLocalOf<FlowRowScope?> { null }

/** The row of option chips a toolbar draws above itself, when its tools hold inline [ComposerOptions]. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ComposerInlineOptionsRow(
    slot: ComposerInlineOptionsSlot,
    modifier: Modifier = Modifier,
) {
    val options = slot.content ?: return
    FlowRow(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        CompositionLocalProvider(LocalComposerInlineRow provides this) {
            options.content()
        }
    }
}

private val ChipShape = RoundedCornerShape(50)

/** One option as an inline toggle chip: its glyph and name; on, the Studio's selected look. */
@Composable
private fun ComposerOptionChip(
    label: String,
    icon: @Composable () -> Unit,
    active: Boolean,
    onToggle: () -> Unit,
    enabled: Boolean,
) {
    val color = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
    Row(
        Modifier
            .heightIn(min = 32.dp)
            .clip(ChipShape)
            .background(if (active) MaterialTheme.colorScheme.primaryContainer else composerTileColor())
            .border(if (active) 1.5.dp else 0.dp, if (active) MaterialTheme.colorScheme.primary else Color.Transparent, ChipShape)
            .toggleable(value = active, enabled = enabled, role = Role.Switch, onValueChange = { onToggle() })
            .padding(start = 4.dp, end = 12.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The glyph without its badge: a chip is too small for a circle in a pill.
        Box(Modifier.size(26.dp), contentAlignment = Alignment.Center) { icon() }
        Spacer(Modifier.width(4.dp))
        Text(
            label,
            color = color.copy(alpha = if (enabled) 1f else 0.5f),
            fontSize = 13.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
        )
    }
}
