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
package com.vitorpamplona.amethyst.commons.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import org.jetbrains.compose.resources.StringResource

// Structure for forms in the look of FormFields.kt: sections with a small title, tonal cards that
// group toggle rows (the look of the settings cards), and rows whose whole width toggles.

/** The corners of a [FormCard]. */
val FormCardShape = RoundedCornerShape(20.dp)

/** Padding inside a toggle row; the rows are meant to sit in a [FormCard]. */
val FormRowPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)

/**
 * The scrolling column of a form screen: [FormScreenPadding] around it, [FormSectionSpacing]
 * between its children (the [FormSection]s), and it scrolls the focused field above the keyboard.
 */
@Composable
fun FormScreenColumn(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier =
            modifier
                .fillMaxSize()
                .keyboardVerticalScroll(rememberScrollState())
                .padding(FormScreenPadding),
        verticalArrangement = Arrangement.spacedBy(FormSectionSpacing),
        content = content,
    )
}

/**
 * A group of related fields: an optional [title] (red when [isDanger]) with a one-line [subtitle],
 * then [content] with [FormFieldSpacing] between its children.
 */
@Composable
fun FormSection(
    title: String? = null,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    isDanger: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(FormFieldSpacing)) {
        if (title != null) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isDanger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                )
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.grayText,
                    )
                }
            }
        }
        content()
    }
}

/** [FormSection] with its title and subtitle from string resources. */
@Composable
fun FormSection(
    title: StringResource,
    subtitle: StringResource? = null,
    modifier: Modifier = Modifier,
    isDanger: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    FormSection(stringRes(title), modifier, subtitle?.let { stringRes(it) }, isDanger, content)
}

/**
 * A tonal rounded card (the settings cards' look) that groups rows: toggle rows, list items to
 * pick from, a summary. Separate rows with [FormDivider]. Its fill is surfaceContainer, so it
 * stands out on a page and on a dialog's surfaceContainerLow.
 */
@Composable
fun FormCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = FormCardShape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(content = content)
    }
}

/** A hairline between the rows of a [FormCard]; [startIndent] lines it up with the row text. */
@Composable
fun FormDivider(startIndent: Dp = 16.dp) {
    HorizontalDivider(
        modifier = Modifier.padding(start = startIndent),
        thickness = 0.5.dp,
        color = MaterialTheme.colorScheme.outlineVariant,
    )
}

/** The [startIndent] of a [FormDivider] under rows that have a leading icon. */
val FormDividerIconIndent = 68.dp

/**
 * An on/off setting: [title], an optional one-line [subtitle] and [icon], and a trailing [Switch].
 * The whole row toggles (Role.Switch). Put it in a [FormCard].
 */
@Composable
fun FormSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: MaterialSymbol? = null,
    enabled: Boolean = true,
    isDanger: Boolean = false,
) {
    FormControlRow(
        title = title,
        subtitle = subtitle,
        icon = icon,
        enabled = enabled,
        isDanger = isDanger,
        modifier = modifier.toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange),
    ) {
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

/**
 * An item to tick (a relay to include, a word to select, "I understand"): [title], an optional
 * one-line [subtitle] and [icon], and a trailing [Checkbox]. The whole row toggles (Role.Checkbox).
 */
@Composable
fun FormCheckboxRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: MaterialSymbol? = null,
    enabled: Boolean = true,
    isDanger: Boolean = false,
) {
    FormControlRow(
        title = title,
        subtitle = subtitle,
        icon = icon,
        enabled = enabled,
        isDanger = isDanger,
        modifier = modifier.toggleable(value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = onCheckedChange),
    ) {
        Checkbox(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

/**
 * One choice of several: [title], an optional one-line [subtitle] and [icon], and a trailing
 * [RadioButton]. The whole row selects it (Role.RadioButton); give the parent
 * `Modifier.selectableGroup()`.
 */
@Composable
fun FormRadioRow(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: MaterialSymbol? = null,
    enabled: Boolean = true,
) {
    FormControlRow(
        title = title,
        subtitle = subtitle,
        icon = icon,
        enabled = enabled,
        isDanger = false,
        modifier = modifier.selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick),
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled)
    }
}

/**
 * The layout of the toggle rows: optional tonal [icon] tile, [title] over [subtitle], then
 * [control]. The caller's [modifier] carries the click (toggleable/selectable/clickable), so the
 * row can also host a custom trailing control (a stepper, a button).
 */
@Composable
fun FormControlRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: MaterialSymbol? = null,
    enabled: Boolean = true,
    isDanger: Boolean = false,
    control: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(FormRowPadding)
                .alpha(if (enabled) 1f else 0.5f),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (icon != null) {
            Box(
                modifier =
                    Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isDanger) colors.errorContainer else colors.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    symbol = icon,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = if (isDanger) colors.onErrorContainer else colors.onPrimaryContainer,
                )
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (isDanger) colors.error else colors.onSurface,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
        control()
    }
}

/** Colors for the button of a destructive action (delete, vanish, wipe): error fill. */
@Composable
fun formDangerButtonColors(): ButtonColors =
    ButtonDefaults.buttonColors(
        containerColor = MaterialTheme.colorScheme.error,
        contentColor = MaterialTheme.colorScheme.onError,
    )
