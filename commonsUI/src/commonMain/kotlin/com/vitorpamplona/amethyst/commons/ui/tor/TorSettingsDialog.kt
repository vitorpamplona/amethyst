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

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.connect_through_your_orbot_setup_short
import com.vitorpamplona.amethyst.commons.resources.invalid_port_number
import com.vitorpamplona.amethyst.commons.resources.orbot_socks_port
import com.vitorpamplona.amethyst.commons.resources.privacy_options
import com.vitorpamplona.amethyst.commons.resources.settings_section_tor_engine
import com.vitorpamplona.amethyst.commons.resources.settings_section_tor_routing
import com.vitorpamplona.amethyst.commons.resources.tor_not_available_on_this_device
import com.vitorpamplona.amethyst.commons.resources.tor_preset
import com.vitorpamplona.amethyst.commons.resources.tor_preset_explainer
import com.vitorpamplona.amethyst.commons.resources.tor_progress_notification_description
import com.vitorpamplona.amethyst.commons.resources.tor_progress_notification_title
import com.vitorpamplona.amethyst.commons.resources.tor_use_applets_and_websites
import com.vitorpamplona.amethyst.commons.resources.tor_use_applets_and_websites_explainer
import com.vitorpamplona.amethyst.commons.resources.tor_use_dm_relays
import com.vitorpamplona.amethyst.commons.resources.tor_use_dm_relays_explainer
import com.vitorpamplona.amethyst.commons.resources.tor_use_images
import com.vitorpamplona.amethyst.commons.resources.tor_use_images_explainer
import com.vitorpamplona.amethyst.commons.resources.tor_use_media_uploads
import com.vitorpamplona.amethyst.commons.resources.tor_use_media_uploads_explainer
import com.vitorpamplona.amethyst.commons.resources.tor_use_money_operations
import com.vitorpamplona.amethyst.commons.resources.tor_use_money_operations_explainer
import com.vitorpamplona.amethyst.commons.resources.tor_use_new_relays
import com.vitorpamplona.amethyst.commons.resources.tor_use_new_relays_explainer
import com.vitorpamplona.amethyst.commons.resources.tor_use_nip05_verification
import com.vitorpamplona.amethyst.commons.resources.tor_use_nip05_verification_explainer
import com.vitorpamplona.amethyst.commons.resources.tor_use_onion_address
import com.vitorpamplona.amethyst.commons.resources.tor_use_onion_address_explainer
import com.vitorpamplona.amethyst.commons.resources.tor_use_trusted_relays
import com.vitorpamplona.amethyst.commons.resources.tor_use_trusted_relays_explainer
import com.vitorpamplona.amethyst.commons.resources.tor_use_url_previews
import com.vitorpamplona.amethyst.commons.resources.tor_use_url_previews_explainer
import com.vitorpamplona.amethyst.commons.resources.tor_use_videos
import com.vitorpamplona.amethyst.commons.resources.tor_use_videos_explainer
import com.vitorpamplona.amethyst.commons.resources.use_internal_tor
import com.vitorpamplona.amethyst.commons.resources.use_internal_tor_explainer
import com.vitorpamplona.amethyst.commons.tor.TorDialogViewModel
import com.vitorpamplona.amethyst.commons.tor.TorPresetType
import com.vitorpamplona.amethyst.commons.tor.TorSettings
import com.vitorpamplona.amethyst.commons.tor.TorType
import com.vitorpamplona.amethyst.commons.tor.explainerId
import com.vitorpamplona.amethyst.commons.tor.parseTorPresetType
import com.vitorpamplona.amethyst.commons.tor.resourceId
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.components.SetDialogToEdgeToEdge
import com.vitorpamplona.amethyst.commons.ui.components.SpinnerSelectionDialog
import com.vitorpamplona.amethyst.commons.ui.components.TitleExplainer
import com.vitorpamplona.amethyst.commons.ui.components.edgeToEdgeDialogProperties
import com.vitorpamplona.amethyst.commons.ui.components.keyboardVerticalScroll
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.insets.imePaddingSafe
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.SavingTopBar
import com.vitorpamplona.amethyst.commons.ui.platform.LocalAppPlatform
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.SegmentedChoiceTile
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.SettingsBlockTile
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.SettingsControlRow
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.SettingsDivider
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.SettingsSection
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.SettingsSwitchTile
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.ThemeComparisonColumn
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.CancellationException
import org.jetbrains.compose.resources.StringResource

@Composable
fun ConnectTorDialog(
    torSettings: TorSettings = TorSettings(),
    onClose: () -> Unit,
    onPost: (torSettings: TorSettings) -> Unit,
    onError: (String) -> Unit,
) {
    Dialog(
        onDismissRequest = onClose,
        properties = edgeToEdgeDialogProperties(),
    ) {
        SetDialogToEdgeToEdge()
        TorDialogContents(
            torSettings,
            onClose,
            onPost,
            onError,
        )
    }
}

@Preview
@Composable
fun TorDialogContentsPreview() {
    ThemeComparisonColumn {
        TorDialogContents(
            onClose = {},
            onPost = { },
            onError = {},
            torSettings = TorSettings(torType = TorType.EXTERNAL),
        )
    }
}

@Composable
fun TorDialogContents(
    torSettings: TorSettings,
    onClose: () -> Unit,
    onPost: (torSettings: TorSettings) -> Unit,
    onError: (String) -> Unit,
) {
    val dialogViewModel = rememberViewModel { TorDialogViewModel() }

    // runs only once and before the rest of the screen is build
    // to avoid blinking and animations from the default/previous
    // state to the current state
    val init =
        remember(dialogViewModel) {
            dialogViewModel.reset(torSettings)
            torSettings
        }

    TorDialogContents(dialogViewModel, onClose, onPost, onError)
}

@Composable
fun TorDialogContents(
    dialogViewModel: TorDialogViewModel,
    onClose: () -> Unit,
    onPost: (torSettings: TorSettings) -> Unit,
    onError: (String) -> Unit,
) {
    Scaffold(
        topBar = {
            val toastMessage = stringRes(Res.string.invalid_port_number)
            SavingTopBar(
                titleRes = Res.string.privacy_options,
                onCancel = onClose,
                onPost = {
                    try {
                        onPost(dialogViewModel.save())
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        onError(toastMessage)
                    }
                },
            )
        },
    ) {
        Column(
            Modifier
                .padding(it)
                .consumeWindowInsets(it)
                // The dialog draws edge to edge (decorFitsSystemWindows = false), so its window
                // does not resize for the keyboard: lift the scroll above it here.
                .imePaddingSafe()
                .fillMaxSize()
                .keyboardVerticalScroll(
                    rememberScrollState(),
                ).padding(horizontal = 10.dp),
        ) {
            PrivacySettingsBody(dialogViewModel)
        }
    }
}

@Composable
fun PrivacySettingsBody(dialogViewModel: TorDialogViewModel) {
    Column(
        modifier = Modifier.padding(horizontal = 6.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        SettingsSection(Res.string.settings_section_tor_engine) {
            if (!LocalAppPlatform.current.supportsTor) {
                Text(
                    text = stringRes(Res.string.tor_not_available_on_this_device),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(16.dp),
                )
                return@SettingsSection
            }
            SegmentedChoiceTile(
                icon = MaterialSymbols.Security,
                title = Res.string.use_internal_tor,
                description = Res.string.use_internal_tor_explainer,
                options = torEngineChoices(LocalAppPlatform.current.supportsExternalTor),
                labelRes = { it.resourceId },
                selected = dialogViewModel.torType.value,
                onSelect = { dialogViewModel.torType.value = it },
            )

            AnimatedVisibility(
                visible = dialogViewModel.torType.value == TorType.EXTERNAL,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                Column {
                    SettingsDivider()
                    SettingsBlockTile(
                        icon = MaterialSymbols.Dns,
                        title = stringRes(Res.string.orbot_socks_port),
                        description = stringRes(Res.string.connect_through_your_orbot_setup_short),
                    ) {
                        FormTextField(
                            value = dialogViewModel.socksPortStr.value,
                            onValueChange = { dialogViewModel.socksPortStr.value = it },
                            keyboardOptions =
                                KeyboardOptions.Default.copy(
                                    capitalization = KeyboardCapitalization.None,
                                    keyboardType = KeyboardType.Number,
                                ),
                            placeholder = "9050",
                            maxLength = 5,
                        )
                    }
                }
            }

            if (LocalAppPlatform.current.hasTorProgressNotification) {
                AnimatedVisibility(
                    visible = dialogViewModel.torType.value == TorType.INTERNAL,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically(),
                ) {
                    Column {
                        SettingsDivider()
                        SwitchSettingsRow(
                            MaterialSymbols.Notifications,
                            Res.string.tor_progress_notification_title,
                            Res.string.tor_progress_notification_description,
                            dialogViewModel.progressNotification,
                        )
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = dialogViewModel.torType.value != TorType.OFF,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
        ) {
            SettingsSection(Res.string.settings_section_tor_routing) {
                PresetRow(dialogViewModel)
                SettingsDivider()
                SwitchSettingsRow(MaterialSymbols.Public, Res.string.tor_use_onion_address, Res.string.tor_use_onion_address_explainer, dialogViewModel.onionRelaysViaTor)
                SettingsDivider()
                SwitchSettingsRow(MaterialSymbols.Mail, Res.string.tor_use_dm_relays, Res.string.tor_use_dm_relays_explainer, dialogViewModel.dmRelaysViaTor)
                SettingsDivider()
                SwitchSettingsRow(MaterialSymbols.Dns, Res.string.tor_use_new_relays, Res.string.tor_use_new_relays_explainer, dialogViewModel.newRelaysViaTor)
                SettingsDivider()
                SwitchSettingsRow(MaterialSymbols.Shield, Res.string.tor_use_trusted_relays, Res.string.tor_use_trusted_relays_explainer, dialogViewModel.trustedRelaysViaTor)
                SettingsDivider()
                SwitchSettingsRow(MaterialSymbols.CurrencyBitcoin, Res.string.tor_use_money_operations, Res.string.tor_use_money_operations_explainer, dialogViewModel.moneyOperationsViaTor)
                /*
                 * Too hard to separate Coil into regular images and profile pics
                 SwitchSettingsRow(
                 Res.string.tor_use_profile_pictures,
                 Res.string.tor_use_profile_pictures_explainer,
                 dialogViewModel.profilePicsViaTor,
                 )
                 */
                SettingsDivider()
                SwitchSettingsRow(MaterialSymbols.AlternateEmail, Res.string.tor_use_nip05_verification, Res.string.tor_use_nip05_verification_explainer, dialogViewModel.nip05VerificationsViaTor)
                SettingsDivider()
                SwitchSettingsRow(MaterialSymbols.Link, Res.string.tor_use_url_previews, Res.string.tor_use_url_previews_explainer, dialogViewModel.urlPreviewsViaTor)
                SettingsDivider()
                SwitchSettingsRow(MaterialSymbols.Image, Res.string.tor_use_images, Res.string.tor_use_images_explainer, dialogViewModel.imagesViaTor)
                SettingsDivider()
                SwitchSettingsRow(MaterialSymbols.Videocam, Res.string.tor_use_videos, Res.string.tor_use_videos_explainer, dialogViewModel.videosViaTor)
                SettingsDivider()
                SwitchSettingsRow(MaterialSymbols.CloudUpload, Res.string.tor_use_media_uploads, Res.string.tor_use_media_uploads_explainer, dialogViewModel.mediaUploadsViaTor)
                SettingsDivider()
                SwitchSettingsRow(MaterialSymbols.Language, Res.string.tor_use_applets_and_websites, Res.string.tor_use_applets_and_websites_explainer, dialogViewModel.appletsAndWebsitesViaTor)
            }
        }
    }
}

/** The preset in use, opening a picker of the named presets, as on the logged-in Privacy screen. */
@Composable
private fun PresetRow(dialogViewModel: TorDialogViewModel) {
    var showPicker by remember { mutableStateOf(false) }

    SettingsControlRow(
        icon = MaterialSymbols.Tune,
        title = stringRes(Res.string.tor_preset),
        description = stringRes(Res.string.tor_preset_explainer),
        onClick = { showPicker = true },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringRes(dialogViewModel.preset.value.resourceId),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 140.dp),
            )
            Icon(
                symbol = MaterialSymbols.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp).size(20.dp),
            )
        }
    }

    if (showPicker) {
        val options =
            persistentListOf(
                TitleExplainer(stringRes(TorPresetType.ONLY_WHEN_NEEDED.resourceId), stringRes(TorPresetType.ONLY_WHEN_NEEDED.explainerId)),
                TitleExplainer(stringRes(TorPresetType.DEFAULT.resourceId), stringRes(TorPresetType.DEFAULT.explainerId)),
                TitleExplainer(stringRes(TorPresetType.SMALL_PAYLOADS.resourceId), stringRes(TorPresetType.SMALL_PAYLOADS.explainerId)),
                TitleExplainer(stringRes(TorPresetType.FULL_PRIVACY.resourceId), stringRes(TorPresetType.FULL_PRIVACY.explainerId)),
                TitleExplainer(stringRes(TorPresetType.CUSTOM.resourceId), stringRes(TorPresetType.CUSTOM.explainerId)),
            )
        SpinnerSelectionDialog(
            options = options,
            onDismiss = { showPicker = false },
        ) { index ->
            showPicker = false
            dialogViewModel.setPreset(parseTorPresetType(index))
        }
    }
}

@Composable
fun SwitchSettingsRow(
    icon: MaterialSymbol,
    name: StringResource,
    desc: StringResource,
    checked: MutableState<Boolean>,
) {
    SettingsSwitchTile(
        icon = icon,
        title = name,
        description = desc,
        checked = checked.value,
        onCheckedChange = { checked.value = it },
    )
}

/** The Tor engines to offer: every [TorType], less EXTERNAL where no app can lend a SOCKS port. */
fun torEngineChoices(supportsExternalTor: Boolean): List<TorType> = if (supportsExternalTor) TorType.entries else TorType.entries.filter { it != TorType.EXTERNAL }
