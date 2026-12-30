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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.remove
import com.vitorpamplona.amethyst.commons.ui.components.HoverTooltip
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.OutlinedThinPaddingTextField
import com.vitorpamplona.amethyst.commons.ui.components.SpellCheckedOutlinedTextField
import com.vitorpamplona.amethyst.commons.ui.components.keyboardVerticalScroll
import com.vitorpamplona.amethyst.commons.ui.stringRes

// The composer's kit: the Media Studio's controls, shared by every option a composer offers.
//
// One language everywhere: filled tiles on a surfaceContainer card, 12 dp corners, no outlines,
// one text size, and the accent only on what is selected or on. No option picks its own header,
// icon colour or field style; it puts its controls in a [ComposerOptionCard] made of these tiles.

/** The corners of every tile (fields, switches, choices, action rows). */
val ComposerTileShape: Shape = RoundedCornerShape(12.dp)

/** The corners of an option's card. */
val ComposerCardShape: Shape = RoundedCornerShape(16.dp)

/** Space between the tiles inside a card. */
val ComposerTileSpacing: Dp = 8.dp

/** The fill of a tile that is not selected. */
@Composable
fun composerTileColor(): Color = MaterialTheme.colorScheme.surfaceContainerHighest

/** The fill of an option's card, one step below its tiles. */
@Composable
fun composerCardColor(): Color = MaterialTheme.colorScheme.surfaceContainer

/**
 * The container every active option sits in: a tonal [icon], its [title], a one-line [summary] of
 * what is set (or what the option does, before anything is), an [info] tooltip, and × to turn the
 * option off ([onRemove], null for an option that can't be removed here). [content] holds the
 * option's tiles, [ComposerTileSpacing] apart.
 */
@Composable
fun ComposerOptionCard(
    icon: MaterialSymbol,
    title: String,
    modifier: Modifier = Modifier,
    summary: String? = null,
    info: String? = null,
    onRemove: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) = ComposerOptionCard(
    icon = { ComposerOptionIcon(icon) },
    title = title,
    modifier = modifier,
    summary = summary,
    info = info,
    onRemove = onRemove,
    content = content,
)

/** [ComposerOptionCard] with any icon (a vector, a custom glyph) in the tonal badge. */
@Composable
fun ComposerOptionCard(
    icon: @Composable () -> Unit,
    title: String,
    modifier: Modifier = Modifier,
    summary: String? = null,
    info: String? = null,
    onRemove: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(ComposerCardShape)
            .background(composerCardColor())
            .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 12.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 44.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ComposerOptionBadge(content = icon)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        title,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (info != null) {
                        HoverTooltip(info) {
                            Icon(
                                MaterialSymbols.Info,
                                contentDescription = info,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 6.dp).size(16.dp),
                            )
                        }
                    }
                }
                if (summary != null) {
                    Text(
                        summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (onRemove != null) {
                val label = stringRes(Res.string.remove)
                HoverTooltip(label) {
                    IconButton(onClick = onRemove) {
                        Icon(
                            MaterialSymbols.Close,
                            contentDescription = label,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            } else {
                Spacer(Modifier.width(8.dp))
            }
        }
        Column(
            Modifier.fillMaxWidth().padding(top = 6.dp, end = 8.dp),
            verticalArrangement = Arrangement.spacedBy(ComposerTileSpacing),
            content = content,
        )
    }
}

/** The tonal circle an option's icon sits in, on its card and in the options sheet. */
@Composable
fun ComposerOptionBadge(
    active: Boolean = true,
    content: @Composable () -> Unit,
) {
    Box(
        Modifier
            .size(32.dp)
            .clip(CircleShape)
            .background(if (active) MaterialTheme.colorScheme.primaryContainer else composerTileColor()),
        contentAlignment = Alignment.Center,
        content = { content() },
    )
}

/** An option's glyph, sized and tinted for [ComposerOptionBadge]. */
@Composable
fun ComposerOptionIcon(
    symbol: MaterialSymbol,
    active: Boolean = true,
) {
    Icon(
        symbol,
        contentDescription = null,
        tint = composerOptionIconTint(active),
        // In the toolbar it is one of the tools, at their size; in a badge, smaller.
        modifier = Modifier.size(if (LocalComposerInlineRow.current != null) 22.dp else 18.dp),
    )
}

/**
 * A filled text field: no outline or underline, the panel's text size. [prose] fields are
 * spell-checked (desktop underlines typos) and capitalise sentences.
 */
@Composable
fun ComposerTextTile(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = 1,
    prose: Boolean = true,
    leadingIcon: MaterialSymbol? = null,
    suffix: String? = null,
    isError: Boolean = false,
    keyboardOptions: KeyboardOptions? = null,
) {
    val fill = composerTileColor()
    val colors =
        OutlinedTextFieldDefaults.colors(
            focusedContainerColor = fill,
            unfocusedContainerColor = fill,
            disabledContainerColor = fill,
            errorContainerColor = fill,
            focusedBorderColor = Color.Transparent,
            unfocusedBorderColor = Color.Transparent,
            disabledBorderColor = Color.Transparent,
        )
    val leading: (@Composable () -> Unit)? =
        leadingIcon?.let {
            { Icon(it, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp)) }
        }
    // A unit after the value ("sats"), in the trailing slot so it sits at the tile's end.
    val trailing: (@Composable () -> Unit)? =
        suffix?.let {
            { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(end = 12.dp)) }
        }
    val fieldModifier = modifier.fillMaxWidth().heightIn(min = 48.dp)
    val placeholderText: @Composable () -> Unit = { Text(placeholder, style = MaterialTheme.typography.bodyMedium) }
    if (prose) {
        SpellCheckedOutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            placeholder = placeholderText,
            textStyle = MaterialTheme.typography.bodyMedium,
            keyboardOptions = keyboardOptions ?: KeyboardOptions.Default.copy(capitalization = KeyboardCapitalization.Sentences),
            enabled = enabled,
            singleLine = maxLines == 1,
            minLines = minLines,
            maxLines = maxLines,
            isError = isError,
            leadingIcon = leading,
            trailingIcon = trailing,
            shape = ComposerTileShape,
            colors = colors,
            modifier = fieldModifier,
        )
    } else {
        // Numbers, addresses, codes: nothing to spell-check.
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            placeholder = placeholderText,
            textStyle = MaterialTheme.typography.bodyMedium,
            keyboardOptions = keyboardOptions ?: KeyboardOptions.Default,
            enabled = enabled,
            singleLine = maxLines == 1,
            minLines = minLines,
            maxLines = maxLines,
            isError = isError,
            leadingIcon = leading,
            trailingIcon = trailing,
            shape = ComposerTileShape,
            colors = colors,
            modifier = fieldModifier,
        )
    }
}

/**
 * An on/off choice as a tile: its icon, its name and what it does, and a switch. The whole tile
 * toggles.
 */
@Composable
fun ComposerSwitchTile(
    title: String,
    subtitle: String?,
    checked: Boolean,
    modifier: Modifier = Modifier,
    icon: MaterialSymbol? = null,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(ComposerTileShape)
            .background(composerTileColor())
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .heightIn(min = 52.dp)
            .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        // Null: the tile is the toggle, so the switch must not take the click for itself.
        Switch(checked = checked, onCheckedChange = null, enabled = enabled, colors = composerSwitchColors(), modifier = Modifier.scale(0.8f))
    }
}

/** A white thumb on the accent when on (the scheme's onPrimary is black in dark mode), a quiet track when off. */
@Composable
fun composerSwitchColors() =
    SwitchDefaults.colors(
        checkedThumbColor = Color.White,
        checkedTrackColor = MaterialTheme.colorScheme.primary,
        checkedBorderColor = Color.Transparent,
        uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
        uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainer,
        uncheckedBorderColor = MaterialTheme.colorScheme.outlineVariant,
        // A locked choice stays readable: the accent, dimmed.
        disabledCheckedThumbColor = Color.White.copy(alpha = 0.8f),
        disabledCheckedTrackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
        disabledCheckedBorderColor = Color.Transparent,
    )

/**
 * One choice among a few, as a tile: the Studio's quality levels. Selected, it takes the
 * primary container and a 2 dp accent edge. Lay several in a [Row] with [Modifier.weight] (see
 * [ComposerChoiceRow]). [busy] puts a spinner in its icon's place while the choice is applied.
 */
@Composable
fun ComposerChoiceTile(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    detail: String? = null,
    subDetail: String? = null,
    icon: MaterialSymbol? = null,
    enabled: Boolean = true,
    busy: Boolean = false,
) {
    val color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
    Column(
        modifier
            .clip(ComposerTileShape)
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else composerTileColor())
            .border(if (selected) 2.dp else 0.dp, if (selected) MaterialTheme.colorScheme.primary else Color.Transparent, ComposerTileShape)
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(vertical = 8.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        val alpha = if (enabled) 1f else 0.5f
        if (busy) {
            // Working on this choice (a voice being re-pitched): a spinner where its icon goes.
            CircularProgressIndicator(Modifier.size(16.dp).padding(bottom = 2.dp), color = color, strokeWidth = 2.dp)
        } else if (icon != null) {
            Icon(icon, contentDescription = null, tint = color.copy(alpha = alpha), modifier = Modifier.size(20.dp).padding(bottom = 2.dp))
        }
        Text(
            title,
            color = color.copy(alpha = alpha),
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.sp,
            lineHeight = 15.sp,
            maxLines = 2,
            textAlign = TextAlign.Center,
        )
        if (detail != null) Text(detail, color = color.copy(alpha = alpha), fontSize = 12.sp, textAlign = TextAlign.Center, maxLines = 2)
        if (subDetail != null) Text(subDetail, color = color.copy(alpha = 0.6f * alpha), fontSize = 11.sp, maxLines = 1)
    }
}

/** A row of [ComposerChoiceTile]s that share its width. */
@Composable
fun ComposerChoiceRow(
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ComposerTileSpacing), content = content)
}

/**
 * A tappable tile that opens a picker: its icon, a [label], the [value] chosen, and a chevron.
 * For dates, times, servers, lists.
 */
@Composable
fun ComposerActionTile(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    value: String? = null,
    icon: MaterialSymbol? = null,
    enabled: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(ComposerTileShape)
            .background(composerTileColor())
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 52.dp)
            .padding(start = 14.dp, end = 10.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            if (value != null) {
                Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            } else {
                Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            }
        }
        if (trailing != null) {
            trailing()
        } else {
            Icon(MaterialSymbols.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
        }
    }
}

/** The card's main action (Add to text, Create invoice): full width, a tile's corners. */
@Composable
fun ComposerButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: MaterialSymbol? = null,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = ComposerTileShape,
        colors = ButtonDefaults.buttonColors(),
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, fontWeight = FontWeight.SemiBold)
    }
}

/** A quiet line of help under the tiles: what the option does, or what will happen. */
@Composable
fun ComposerHelpText(
    text: String,
    modifier: Modifier = Modifier,
    icon: MaterialSymbol? = null,
) {
    Row(modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * [ComposerTextTile] over a [TextFieldState], for fields that drive suggestions (a user search
 * with `@mention` transformations): [onTextChanged] runs on every edit. [trailingContent] sits at
 * the tile's end (shortcut buttons, for one).
 */
@Composable
fun ComposerTextTile(
    state: TextFieldState,
    placeholder: String,
    modifier: Modifier = Modifier,
    onTextChanged: (() -> Unit)? = null,
    leadingIcon: MaterialSymbol? = null,
    inputTransformation: InputTransformation? = null,
    outputTransformation: OutputTransformation? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    trailingContent: (@Composable () -> Unit)? = null,
) {
    val fill = composerTileColor()
    OutlinedThinPaddingTextField(
        state = state,
        onTextChanged = onTextChanged,
        inputTransformation = inputTransformation,
        outputTransformation = outputTransformation,
        placeholder = { Text(placeholder, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) },
        leadingIcon =
            leadingIcon?.let {
                { Icon(it, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp)) }
            },
        trailingIcon = trailingContent,
        textStyle = MaterialTheme.typography.bodyMedium,
        keyboardOptions = keyboardOptions,
        singleLine = true,
        shape = ComposerTileShape,
        colors =
            OutlinedTextFieldDefaults.colors(
                focusedContainerColor = fill,
                unfocusedContainerColor = fill,
                disabledContainerColor = fill,
                errorContainerColor = fill,
                focusedBorderColor = Color.Transparent,
                unfocusedBorderColor = Color.Transparent,
                disabledBorderColor = Color.Transparent,
            ),
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp),
    )
}

/**
 * A form field's [label] over its tile ([content]): what the field is, still there once a value
 * replaces the placeholder. [isError] reddens the label with the field.
 */
@Composable
fun ComposerLabeledTile(
    label: String,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        content()
    }
}

/**
 * A plain (not spell-checked) [ComposerTextTile] whose keyboard action does something: Go joins,
 * Done submits ([keyboardActions]).
 */
@Composable
fun ComposerTextTile(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    keyboardActions: KeyboardActions,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingIcon: MaterialSymbol? = null,
    isError: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
) {
    val fill = composerTileColor()
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = { Text(placeholder, style = MaterialTheme.typography.bodyMedium) },
        textStyle = MaterialTheme.typography.bodyMedium,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        enabled = enabled,
        singleLine = true,
        isError = isError,
        leadingIcon =
            leadingIcon?.let {
                { Icon(it, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp)) }
            },
        shape = ComposerTileShape,
        colors =
            OutlinedTextFieldDefaults.colors(
                focusedContainerColor = fill,
                unfocusedContainerColor = fill,
                disabledContainerColor = fill,
                errorContainerColor = fill,
                focusedBorderColor = Color.Transparent,
                unfocusedBorderColor = Color.Transparent,
                disabledBorderColor = Color.Transparent,
            ),
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp),
    )
}

/**
 * A form screen's scrolling body in the composer look: its section cards ([ComposerOptionCard]
 * with no remove) 10 dp apart.
 */
@Composable
fun ComposerFormColumn(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .fillMaxSize()
            .keyboardVerticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )
}
