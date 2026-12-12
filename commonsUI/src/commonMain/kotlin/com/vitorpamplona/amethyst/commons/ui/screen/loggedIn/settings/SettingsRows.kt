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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.model.ConnectivityType
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.connectivity_type_always
import com.vitorpamplona.amethyst.commons.resources.connectivity_type_never
import com.vitorpamplona.amethyst.commons.resources.connectivity_type_unmetered_wifi_only_short
import com.vitorpamplona.amethyst.commons.ui.components.TextSpinner
import com.vitorpamplona.amethyst.commons.ui.components.TitleExplainer
import com.vitorpamplona.amethyst.commons.ui.platform.LocalAppPlatform
import com.vitorpamplona.amethyst.commons.ui.stringRes
import kotlinx.collections.immutable.ImmutableList
import org.jetbrains.compose.resources.StringResource

/**
 * A [SettingsBlockTile] whose control is a full-width [SingleChoiceSegmentedButtonRow].
 * This is the in-screen replacement for the old dropdown ([TextSpinner]) rows: every
 * option is visible and one tap away. Best for 2–4 mutually-exclusive options.
 *
 * [optionTextStyle] lets each option render its own label preview — e.g. the font tiles
 * draw each label in the very typeface / size it selects, so the row demonstrates the
 * choices instead of only naming them.
 */
@Composable
fun <T> SegmentedChoiceTile(
    icon: MaterialSymbol,
    title: StringResource,
    description: StringResource,
    options: List<T>,
    labelRes: (T) -> StringResource,
    selected: T,
    onSelect: (T) -> Unit,
    optionTextStyle: (@Composable (T) -> TextStyle)? = null,
) {
    SettingsBlockTile(
        icon = icon,
        title = stringRes(title),
        description = stringRes(description),
    ) {
        SegmentedChoiceRow(options, labelRes, selected, onSelect, optionTextStyle)
    }
}

/**
 * The control of a [SegmentedChoiceTile] on its own: a full-width [SingleChoiceSegmentedButtonRow]
 * under whatever title and description the caller draws. For a screen whose rows put their control
 * below the text instead of beside a leading icon.
 */
@Composable
fun <T> SegmentedChoiceRow(
    options: List<T>,
    labelRes: (T) -> StringResource,
    selected: T,
    onSelect: (T) -> Unit,
    optionTextStyle: (@Composable (T) -> TextStyle)? = null,
) {
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        options.forEachIndexed { index, option ->
            SegmentedButton(
                selected = option == selected,
                onClick = { onSelect(option) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                // Drop the default check icon: the fill already signals selection, and the icon
                // steals ~24dp that the label needs in a 3–4-up row.
                icon = {},
            ) {
                Text(
                    text = stringRes(labelRes(option)),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = optionTextStyle?.invoke(option) ?: LocalTextStyle.current,
                )
            }
        }
    }
}

/**
 * The connectivity choices a row can offer on this platform. "Wi-Fi" only differs from "Always"
 * where the platform detects metered connections; elsewhere it is left out, unless it is the saved
 * choice, which the row must still show as selected.
 */
@Composable
internal fun connectivityOptions(selected: ConnectivityType): List<ConnectivityType> =
    if (LocalAppPlatform.current.detectsMeteredConnections || selected == ConnectivityType.WIFI_ONLY) {
        ConnectivityType.entries
    } else {
        ConnectivityType.entries.filter { it != ConnectivityType.WIFI_ONLY }
    }

// Compact labels for the connectivity segmented rows — "Unmetered WiFi" does not fit a 3-up
// segment, so it collapses to "Wi-Fi"; the others are already short.
internal fun ConnectivityType.shortLabelRes(): StringResource =
    when (this) {
        ConnectivityType.ALWAYS -> Res.string.connectivity_type_always
        ConnectivityType.WIFI_ONLY -> Res.string.connectivity_type_unmetered_wifi_only_short
        ConnectivityType.NEVER -> Res.string.connectivity_type_never
    }

@Composable
fun SettingsRow(
    name: StringResource,
    description: StringResource?,
    selectedItems: ImmutableList<TitleExplainer>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
) {
    SettingsRow(name, description) {
        TextSpinner(
            label = "",
            placeholder = selectedItems[selectedIndex].title,
            options = selectedItems,
            onSelect = onSelect,
            modifier = Modifier.windowInsetsPadding(WindowInsets(0.dp, 0.dp, 0.dp, 0.dp)),
        )
    }
}

@Composable
fun SettingsRow(
    name: StringResource,
    description: StringResource?,
    modifier: Modifier = Modifier.fillMaxWidth(),
    content: @Composable () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Column(
            modifier = Modifier.weight(2.0f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = stringRes(name),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (description != null) {
                Text(
                    text = stringRes(description),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.Gray,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Column(
            Modifier.weight(1f),
            horizontalAlignment = Alignment.End,
        ) {
            content()
        }
    }
}

@Composable
fun SettingsRow(
    name: StringResource,
    description: StringResource,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Column(
            modifier = Modifier.weight(2.0f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = stringRes(name),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = stringRes(description),
                style = MaterialTheme.typography.bodySmall,
                color = Color.Gray,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
