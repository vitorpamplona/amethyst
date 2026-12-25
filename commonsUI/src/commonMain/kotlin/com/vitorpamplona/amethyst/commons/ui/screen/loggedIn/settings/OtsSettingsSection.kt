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

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.nip03Timestamp.OtsSettings
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.clear
import com.vitorpamplona.amethyst.commons.resources.namecoin_badge_custom
import com.vitorpamplona.amethyst.commons.resources.ots_explorer_api_label
import com.vitorpamplona.amethyst.commons.resources.ots_reset_to_auto_select
import com.vitorpamplona.amethyst.commons.resources.ots_settings_active_explorer
import com.vitorpamplona.amethyst.commons.resources.ots_settings_badge_auto
import com.vitorpamplona.amethyst.commons.resources.ots_settings_badge_auto_tor
import com.vitorpamplona.amethyst.commons.resources.ots_settings_custom_url_hint
import com.vitorpamplona.amethyst.commons.resources.ots_settings_default_explorer_info
import com.vitorpamplona.amethyst.commons.resources.ots_settings_explorer_subtitle
import com.vitorpamplona.amethyst.commons.resources.ots_settings_explorer_title
import com.vitorpamplona.amethyst.commons.resources.ots_settings_known_explorers
import com.vitorpamplona.amethyst.commons.resources.ots_settings_mempool_hint
import com.vitorpamplona.amethyst.commons.resources.ots_settings_url_invalid
import com.vitorpamplona.amethyst.commons.resources.save
import com.vitorpamplona.amethyst.commons.ui.components.FormCard
import com.vitorpamplona.amethyst.commons.ui.components.FormControlRow
import com.vitorpamplona.amethyst.commons.ui.components.FormDivider
import com.vitorpamplona.amethyst.commons.ui.components.FormRowPadding
import com.vitorpamplona.amethyst.commons.ui.components.FormSection
import com.vitorpamplona.amethyst.commons.ui.components.FormSectionSpacing
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.LabeledField
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.BitcoinOrange
import com.vitorpamplona.quartz.nip03Timestamp.BitcoinExplorerUrls

/**
 * Settings section for configuring the blockchain explorer used for OTS verification.
 *
 * Displays the currently active explorer and allows the user to provide a
 * custom Mempool-compatible REST API URL. When a custom URL is set, it takes
 * priority over the automatic Tor-aware selection.
 *
 * @param settings         Current [OtsSettings] state
 * @param isTorActive      Whether Tor is currently active (determines default explorer shown)
 * @param onSetCustomUrl   Called with the trimmed URL string when user saves a custom URL
 * @param onReset          Called when user clears the custom URL and reverts to auto-selection
 */
@Composable
fun OtsSettingsSection(
    settings: OtsSettings,
    isTorActive: Boolean,
    onSetCustomUrl: (String?) -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(horizontal = 6.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(FormSectionSpacing),
    ) {
        FormSection(
            title = Res.string.ots_settings_explorer_title,
            subtitle = Res.string.ots_settings_explorer_subtitle,
        ) {
            ActiveExplorerDisplay(settings = settings, isTorActive = isTorActive)
        }

        CustomExplorerInput(
            currentUrl = settings.customExplorerUrl,
            hasCustomExplorer = settings.hasCustomExplorer,
            onSave = onSetCustomUrl,
            onReset = onReset,
        )

        KnownExplorersInfo()
    }
}

// ── Sub-composables ────────────────────────────────────────────────────

@Composable
private fun ActiveExplorerDisplay(
    settings: OtsSettings,
    isTorActive: Boolean,
) {
    val isCustom = settings.hasCustomExplorer
    val activeUrl =
        settings.normalizedUrl()
            ?: if (isTorActive) BitcoinExplorerUrls.MEMPOOL else BitcoinExplorerUrls.BLOCKSTREAM

    FormCard {
        FormControlRow(
            title = stringRes(Res.string.ots_settings_active_explorer),
            subtitle = activeUrl,
            icon = MaterialSymbols.CurrencyBitcoin,
        ) {
            if (isCustom) {
                Text(
                    stringRes(Res.string.namecoin_badge_custom),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = BitcoinOrange,
                    modifier =
                        Modifier
                            .background(
                                BitcoinOrange.copy(alpha = 0.1f),
                                RoundedCornerShape(4.dp),
                            ).padding(horizontal = 6.dp, vertical = 2.dp),
                )
            } else {
                Text(
                    stringRes(if (isTorActive) Res.string.ots_settings_badge_auto_tor else Res.string.ots_settings_badge_auto),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun CustomExplorerInput(
    currentUrl: String?,
    hasCustomExplorer: Boolean,
    onSave: (String?) -> Unit,
    onReset: () -> Unit,
) {
    var input by rememberSaveable(currentUrl) { mutableStateOf(currentUrl ?: "") }
    var validationError by remember(currentUrl) { mutableStateOf<String?>(null) }
    val kb = LocalSoftwareKeyboardController.current
    val invalidUrl = stringRes(Res.string.ots_settings_url_invalid)

    fun trySave() {
        val trimmed = input.trim()
        if (trimmed.isBlank()) {
            // Empty input means clear the custom URL
            validationError = null
            onSave(null)
            kb?.hide()
            return
        }
        if (!OtsSettings.isValidUrl(trimmed)) {
            validationError = invalidUrl
            return
        }
        validationError = null
        onSave(trimmed)
        kb?.hide()
    }

    FormSection {
        LabeledField(
            label = Res.string.ots_explorer_api_label,
            helper = validationError ?: stringRes(Res.string.ots_settings_custom_url_hint),
            isError = validationError != null,
            info = stringRes(Res.string.ots_settings_default_explorer_info),
        ) {
            FormTextField(
                value = input,
                onValueChange = {
                    input = it
                    validationError = null
                },
                placeholder = "https://mempool.space/api/",
                leadingIcon = MaterialSymbols.Link,
                isError = validationError != null,
                trailingIcon =
                    if (input.isNotBlank()) {
                        {
                            IconButton(onClick = {
                                input = ""
                                validationError = null
                            }) {
                                Icon(
                                    MaterialSymbols.Clear,
                                    contentDescription = stringRes(Res.string.clear),
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    } else {
                        null
                    },
                keyboardOptions =
                    KeyboardOptions(
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Done,
                    ),
                keyboardActions = KeyboardActions(onDone = { trySave() }),
                textStyle =
                    MaterialTheme.typography.bodyMedium.copy(
                        fontFamily = FontFamily.Monospace,
                    ),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (hasCustomExplorer) {
                TextButton(onClick = onReset) {
                    Icon(
                        MaterialSymbols.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(stringRes(Res.string.ots_reset_to_auto_select))
                }
            }
            Button(onClick = { trySave() }) {
                Text(stringRes(Res.string.save))
            }
        }
    }
}

@Composable
private fun KnownExplorersInfo() {
    FormSection(
        title = Res.string.ots_settings_known_explorers,
        subtitle = Res.string.ots_settings_mempool_hint,
    ) {
        FormCard {
            OtsSettings.KNOWN_EXPLORERS.forEachIndexed { index, (url, label) ->
                if (index > 0) FormDivider()
                Column(
                    modifier = Modifier.fillMaxWidth().padding(FormRowPadding),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        text = url,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
