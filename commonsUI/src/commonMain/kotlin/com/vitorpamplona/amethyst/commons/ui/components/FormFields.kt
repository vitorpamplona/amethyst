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

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.form_hide_secret
import com.vitorpamplona.amethyst.commons.resources.form_more_info
import com.vitorpamplona.amethyst.commons.resources.form_show_secret
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import kotlinx.collections.immutable.ImmutableList
import org.jetbrains.compose.resources.StringResource

// Form fields in the look of the settings search field: a label above, a soft tonal fill with
// rounded corners and no outline until focus (then a primary ring), helper text below.

val FormFieldShape = RoundedCornerShape(14.dp)

/** Space between fields inside a [FormSection]. */
val FormFieldSpacing = 16.dp

/** Space between the [FormSection]s of a screen. */
val FormSectionSpacing = 28.dp

/** Padding of a form screen's scrolling column (see [FormScreenColumn]). */
val FormScreenPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)

/** Colors for an [OutlinedTextField] in the form look; pass with [FormFieldShape]. */
@Composable
fun formFieldColors(): TextFieldColors {
    val colors = MaterialTheme.colorScheme
    val fill = colors.surfaceContainerHigh
    val hint = colors.onSurfaceVariant.copy(alpha = 0.6f)
    return OutlinedTextFieldDefaults.colors(
        focusedContainerColor = fill,
        unfocusedContainerColor = fill,
        errorContainerColor = fill,
        disabledContainerColor = fill.copy(alpha = 0.6f),
        focusedBorderColor = colors.primary,
        unfocusedBorderColor = Color.Transparent,
        disabledBorderColor = Color.Transparent,
        errorBorderColor = colors.error,
        focusedPlaceholderColor = hint,
        unfocusedPlaceholderColor = hint,
        focusedLeadingIconColor = colors.primary,
        unfocusedLeadingIconColor = colors.onSurfaceVariant,
        focusedPrefixColor = colors.grayText,
        unfocusedPrefixColor = colors.grayText,
        focusedSuffixColor = colors.grayText,
        unfocusedSuffixColor = colors.grayText,
    )
}

/**
 * A [label] above [field], and [helper] text (red when [isError]) below it. [info] adds an info
 * icon beside the label that unfolds a longer explanation; [counter] (e.g. "42/280") sits at the
 * end of the helper line.
 */
@Composable
fun LabeledField(
    label: StringResource,
    modifier: Modifier = Modifier,
    helper: String? = null,
    isError: Boolean = false,
    info: String? = null,
    counter: String? = null,
    field: @Composable () -> Unit,
) {
    LabeledField(stringRes(label), modifier, helper, isError, info, counter, field)
}

/** [LabeledField] for a label that is already a string (formatted, or composed of several keys). */
@Composable
fun LabeledField(
    label: String,
    modifier: Modifier = Modifier,
    helper: String? = null,
    isError: Boolean = false,
    info: String? = null,
    counter: String? = null,
    field: @Composable () -> Unit,
) {
    var showInfo by rememberSaveable { mutableStateOf(false) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium,
                color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(start = 4.dp).weight(1f, fill = false),
            )
            if (info != null) {
                val moreInfo = stringRes(Res.string.form_more_info)
                Icon(
                    symbol = MaterialSymbols.Info,
                    contentDescription = null,
                    tint = if (showInfo) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.grayText,
                    modifier =
                        Modifier
                            .padding(start = 2.dp)
                            .clip(CircleShape)
                            .toggleable(value = showInfo, role = Role.Switch, onValueChange = { showInfo = it })
                            .semantics { contentDescription = moreInfo }
                            .padding(4.dp)
                            .size(16.dp),
                )
            }
        }
        if (info != null) {
            AnimatedVisibility(visible = showInfo, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                Text(
                    text = info,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.grayText,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }
        CompositionLocalProvider(LocalFormFieldLabel provides label) { field() }
        if (helper != null || counter != null) {
            Row(Modifier.padding(horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = helper ?: "",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.grayText,
                    modifier = Modifier.weight(1f),
                )
                if (counter != null) {
                    Text(
                        text = counter,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.grayText,
                    )
                }
            }
        }
    }
}

/** The label of the enclosing [LabeledField], read by its field as its accessible name. */
val LocalFormFieldLabel = compositionLocalOf<String?> { null }

/** Names the field after the enclosing [LabeledField]'s label, which sits outside the field. */
@Composable
fun Modifier.formFieldLabel(): Modifier {
    val label = LocalFormFieldLabel.current ?: return this
    return this.semantics { contentDescription = label }
}

/**
 * A full-width text field in the form look. Pair it with [LabeledField] for its label.
 * [leadingContent] replaces [leadingIcon] when the leading slot is a control (an upload button);
 * [suffix] holds a unit ("sats"); [maxLength] drops typing past that many characters.
 */
@Composable
fun FormTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    leadingIcon: MaterialSymbol? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    prefix: String? = null,
    textStyle: TextStyle = MaterialTheme.typography.bodyLarge,
    isError: Boolean = false,
    singleLine: Boolean = true,
    minLines: Int = 1,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    /** How the text shows: [PasswordVisualTransformation] for a secret (or use [FormSecretField]). */
    @Suppress("DEPRECATION") visualTransformation: VisualTransformation = VisualTransformation.None, // Deprecated with the value-based text fields this one still is.
    suffix: String? = null,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    maxLength: Int? = null,
    leadingContent: @Composable (() -> Unit)? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = { if (maxLength == null || it.length <= maxLength) onValueChange(it) else onValueChange(it.take(maxLength)) },
        visualTransformation = visualTransformation,
        modifier = modifier.fillMaxWidth().formFieldLabel(),
        enabled = enabled,
        readOnly = readOnly,
        placeholder = placeholder?.let { { Text(it, style = textStyle) } },
        leadingIcon = leadingContent ?: leadingIcon?.let { { Icon(it, contentDescription = null, modifier = Modifier.size(20.dp)) } },
        trailingIcon = trailingIcon,
        prefix = prefix?.let { { Text(it, style = textStyle, color = MaterialTheme.colorScheme.grayText) } },
        suffix = suffix?.let { { Text(it, style = textStyle, color = MaterialTheme.colorScheme.grayText) } },
        textStyle = textStyle,
        isError = isError,
        singleLine = singleLine,
        minLines = minLines,
        maxLines = maxLines,
        shape = FormFieldShape,
        colors = formFieldColors(),
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
    )
}

/**
 * A [FormTextField] for a secret (nsec, password, PIN, API key): masked, with an eye button that
 * reveals it. [keyboardOptions] defaults to a password keyboard with autocorrect off.
 */
@Composable
fun FormSecretField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    leadingIcon: MaterialSymbol? = MaterialSymbols.Key,
    textStyle: TextStyle = MaterialTheme.typography.bodyLarge,
    isError: Boolean = false,
    enabled: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password),
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    var visible by remember { mutableStateOf(false) }
    FormTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        placeholder = placeholder,
        leadingIcon = leadingIcon,
        trailingIcon = {
            IconButton(onClick = { visible = !visible }) {
                Icon(
                    symbol = if (visible) MaterialSymbols.VisibilityOff else MaterialSymbols.Visibility,
                    contentDescription = stringRes(if (visible) Res.string.form_hide_secret else Res.string.form_show_secret),
                    modifier = Modifier.size(20.dp),
                )
            }
        },
        textStyle = textStyle,
        isError = isError,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        visualTransformation = @Suppress("DEPRECATION") if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        enabled = enabled,
    )
}

/**
 * A multi-line prose field (description, about, summary, reason) in the form look, spell-checked
 * on desktop. [onImeAction] runs on the keyboard's action key; [maxLength] drops typing past it.
 */
@Composable
fun FormProseField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    minLines: Int = 3,
    maxLines: Int = 8,
    maxLength: Int? = null,
    isError: Boolean = false,
    enabled: Boolean = true,
    textStyle: TextStyle = MaterialTheme.typography.bodyLarge,
    keyboardOptions: KeyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
    onImeAction: (() -> Unit)? = null,
) {
    SpellCheckedOutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth().formFieldLabel(),
        maxLength = maxLength,
        enabled = enabled,
        textStyle = textStyle,
        placeholder = placeholder?.let { { Text(it, style = textStyle) } },
        isError = isError,
        keyboardOptions = keyboardOptions,
        onImeAction = onImeAction,
        singleLine = minLines == 1 && maxLines == 1,
        maxLines = maxLines,
        minLines = minLines,
        shape = FormFieldShape,
        colors = formFieldColors(),
    )
}

/** [FormProseField] for a [TextFieldValue] (a field that tracks selection, e.g. for mentions). */
@Composable
fun FormProseField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    minLines: Int = 3,
    maxLines: Int = 8,
    isError: Boolean = false,
    enabled: Boolean = true,
    textStyle: TextStyle = MaterialTheme.typography.bodyLarge,
    keyboardOptions: KeyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
    onImeAction: (() -> Unit)? = null,
) {
    SpellCheckedOutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth().formFieldLabel(),
        enabled = enabled,
        textStyle = textStyle,
        placeholder = placeholder?.let { { Text(it, style = textStyle) } },
        isError = isError,
        keyboardOptions = keyboardOptions,
        onImeAction = onImeAction,
        singleLine = minLines == 1 && maxLines == 1,
        maxLines = maxLines,
        minLines = minLines,
        shape = FormFieldShape,
        colors = formFieldColors(),
    )
}

/** [FormProseField] for a ViewModel-owned [TextFieldState]. */
@Composable
fun FormProseField(
    state: TextFieldState,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    minLines: Int = 3,
    maxLines: Int = 8,
    maxLength: Int? = null,
    isError: Boolean = false,
    enabled: Boolean = true,
    textStyle: TextStyle = MaterialTheme.typography.bodyLarge,
    keyboardOptions: KeyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
    onImeAction: (() -> Unit)? = null,
) {
    SpellCheckedOutlinedTextField(
        state = state,
        modifier = modifier.fillMaxWidth().formFieldLabel(),
        enabled = enabled,
        textStyle = textStyle,
        placeholder = placeholder?.let { { Text(it, style = textStyle) } },
        isError = isError,
        keyboardOptions = keyboardOptions,
        onImeAction = onImeAction,
        singleLine = minLines == 1 && maxLines == 1,
        maxLines = maxLines,
        minLines = minLines,
        shape = FormFieldShape,
        colors = formFieldColors(),
        maxLength = maxLength,
    )
}

/**
 * A read-only [FormTextField] with a dropdown arrow that opens a picker of [options] (the form
 * look of [TextSpinner]); [placeholder] shows until one is picked.
 */
@Composable
fun FormSpinnerField(
    placeholder: String,
    options: ImmutableList<TitleExplainer>,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: MaterialSymbol? = null,
) {
    TextSpinner(placeholder = placeholder, options = options, onSelect = onSelect, modifier = modifier) { current, fieldModifier ->
        FormTextField(
            value = current,
            onValueChange = {},
            modifier = fieldModifier,
            leadingIcon = leadingIcon,
            readOnly = true,
            trailingIcon = { Icon(MaterialSymbols.ExpandMore, contentDescription = null, modifier = Modifier.size(20.dp)) },
        )
    }
}

/**
 * Chips for [items] (tap one to remove it) above a field where the next one is typed: a
 * comma, space or the keyboard's Done key finishes it ([onCommit]). [chipLabel] formats a chip
 * and [removeDescription] is the accessibility label of its remove icon.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChipsInputField(
    items: List<String>,
    draft: String,
    onDraftChange: (String) -> Unit,
    onCommit: () -> Unit,
    onRemove: (String) -> Unit,
    removeDescription: @Composable (String) -> String,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    leadingIcon: MaterialSymbol? = null,
    chipLabel: (String) -> String = { it },
    /** When given, a tap on a chip edits it and only its × removes it. */
    onEdit: ((String) -> Unit)? = null,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (items.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items.forEach { item ->
                    val remove = removeDescription(item)
                    InputChip(
                        selected = true,
                        onClick = { if (onEdit == null) onRemove(item) else onEdit(item) },
                        label = { Text(chipLabel(item)) },
                        trailingIcon = {
                            val tap = if (onEdit == null) Modifier else Modifier.clickable(role = Role.Button) { onRemove(item) }
                            Icon(MaterialSymbols.Close, contentDescription = remove, modifier = tap.size(16.dp))
                        },
                        shape = RoundedCornerShape(50),
                    )
                }
            }
        }
        FormTextField(
            value = draft,
            onValueChange = { value ->
                onDraftChange(value)
                if (value.endsWith(',') || value.endsWith(' ') || value.endsWith('\n')) onCommit()
            },
            placeholder = placeholder,
            leadingIcon = leadingIcon,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onCommit() }),
        )
    }
}
