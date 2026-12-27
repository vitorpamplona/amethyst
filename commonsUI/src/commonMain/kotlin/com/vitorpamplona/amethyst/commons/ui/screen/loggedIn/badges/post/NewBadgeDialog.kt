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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.badges.post

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.mediaServers.DEFAULT_MEDIA_SERVERS
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.badge_description_label
import com.vitorpamplona.amethyst.commons.resources.badge_description_placeholder
import com.vitorpamplona.amethyst.commons.resources.badge_name_label
import com.vitorpamplona.amethyst.commons.resources.badge_upload_image_cta
import com.vitorpamplona.amethyst.commons.resources.badge_upload_image_hint
import com.vitorpamplona.amethyst.commons.resources.file_server
import com.vitorpamplona.amethyst.commons.resources.media_compression_quality_explainer
import com.vitorpamplona.amethyst.commons.resources.media_compression_quality_label
import com.vitorpamplona.amethyst.commons.resources.new_badge
import com.vitorpamplona.amethyst.commons.resources.strip_metadata_description
import com.vitorpamplona.amethyst.commons.resources.strip_metadata_label
import com.vitorpamplona.amethyst.commons.service.upload.ui.StrippingFailureDialog
import com.vitorpamplona.amethyst.commons.ui.actions.uploads.GallerySelect
import com.vitorpamplona.amethyst.commons.ui.actions.uploads.ShowImageUploadGallery
import com.vitorpamplona.amethyst.commons.ui.components.FormCard
import com.vitorpamplona.amethyst.commons.ui.components.FormImageTile
import com.vitorpamplona.amethyst.commons.ui.components.FormProseField
import com.vitorpamplona.amethyst.commons.ui.components.FormScreenColumn
import com.vitorpamplona.amethyst.commons.ui.components.FormSection
import com.vitorpamplona.amethyst.commons.ui.components.FormSpinnerField
import com.vitorpamplona.amethyst.commons.ui.components.FormSwitchRow
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.components.LabeledField
import com.vitorpamplona.amethyst.commons.ui.components.TitleExplainer
import com.vitorpamplona.amethyst.commons.ui.insets.imePaddingSafe
import com.vitorpamplona.amethyst.commons.ui.navigation.host.ComposerDialog
import com.vitorpamplona.amethyst.commons.ui.navigation.host.ComposerSize
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.CreatingTopBar
import com.vitorpamplona.amethyst.commons.ui.note.creators.uploads.MediaQualitySlider
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList

private val UploadTileShape = RoundedCornerShape(20.dp)

/**
 * Creates a NIP-58 badge: the square picture on top, then its name and description, then how the
 * picture uploads (server, quality, metadata stripping).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewBadgeDialog(
    onClose: () -> Unit,
    postViewModel: NewBadgeModel,
    accountViewModel: AccountViewModel,
) {
    val account = accountViewModel.account

    LaunchedEffect(account) {
        postViewModel.init(account)
    }

    StrippingFailureDialog(postViewModel.strippingFailureConfirmation)

    var wantsToPickImage by remember { mutableStateOf(false) }

    if (wantsToPickImage) {
        GallerySelect(
            onImageUri = { uris ->
                wantsToPickImage = false
                postViewModel.setPickedMedia(
                    if (uris.isNotEmpty()) persistentListOf(uris.first()) else persistentListOf(),
                )
            },
        )
    }

    // Full screen on a touch screen, a dialog over the feed on a wide desktop window, like every other composer.
    ComposerDialog(
        size = ComposerSize.FORM,
        onDismissRequest = onClose,
    ) {
        Scaffold(
            topBar = {
                CreatingTopBar(
                    titleRes = Res.string.new_badge,
                    isActive = postViewModel::canPost,
                    onCancel = {
                        postViewModel.cancelModel()
                        onClose()
                    },
                    onPost = {
                        postViewModel.upload(
                            accountViewModel.mediaUploader,
                            onSuccess = onClose,
                            onError = accountViewModel.toastManager::toast,
                        )
                    },
                )
            },
        ) { pad ->
            Surface(
                modifier =
                    Modifier
                        .padding(pad)
                        .consumeWindowInsets(pad)
                        .imePaddingSafe(),
            ) {
                FormScreenColumn {
                    BadgeImagePicker(
                        postViewModel = postViewModel,
                        accountViewModel = accountViewModel,
                        onPickImage = { wantsToPickImage = true },
                    )

                    FormSection {
                        BadgeTextFields(postViewModel)
                    }

                    FormSection {
                        UploadSettings(postViewModel, accountViewModel)
                    }
                }
            }
        }
    }
}

@Composable
private fun BadgeImagePicker(
    postViewModel: NewBadgeModel,
    accountViewModel: AccountViewModel,
    onPickImage: () -> Unit,
) {
    FormImageTile {
        if (postViewModel.hasPickedImage()) {
            postViewModel.multiOrchestrator?.let {
                // Tap the preview to swap to a different image.
                Box(modifier = Modifier.clickable(onClick = onPickImage)) {
                    ShowImageUploadGallery(
                        list = it,
                        onDelete = { postViewModel.setPickedMedia(persistentListOf()) },
                        accountViewModel = accountViewModel,
                    )
                }
            }
        } else {
            UploadPlaceholder(onClick = onPickImage)
        }
    }
}

@Composable
private fun UploadPlaceholder(onClick: () -> Unit) {
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(UploadTileShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .clickable(onClick = onClick)
                .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                symbol = MaterialSymbols.AddPhotoAlternate,
                contentDescription = null,
                modifier = Modifier.size(48.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = stringRes(Res.string.badge_upload_image_cta),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            )
            Text(
                text = stringRes(Res.string.badge_upload_image_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun BadgeTextFields(postViewModel: NewBadgeModel) {
    LabeledField(Res.string.badge_name_label) {
        FormTextField(
            value = postViewModel.name,
            onValueChange = { postViewModel.name = it },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        )
    }

    LabeledField(Res.string.badge_description_label) {
        FormProseField(
            value = postViewModel.description,
            onValueChange = { postViewModel.description = it },
            placeholder = stringRes(Res.string.badge_description_placeholder),
            minLines = 3,
            maxLines = 6,
        )
    }
}

@Composable
private fun UploadSettings(
    postViewModel: NewBadgeModel,
    accountViewModel: AccountViewModel,
) {
    val fileServers by accountViewModel.account.blossomServers.hostNameFlow
        .collectAsState()

    val fileServerOptions =
        remember(fileServers) {
            fileServers
                .map { TitleExplainer(it.name, it.baseUrl) }
                .toImmutableList()
        }

    LabeledField(Res.string.file_server) {
        FormSpinnerField(
            placeholder =
                fileServers
                    .firstOrNull { it == accountViewModel.account.settings.defaultFileServer }
                    ?.name
                    ?: fileServers.firstOrNull()?.name
                    ?: DEFAULT_MEDIA_SERVERS[0].name,
            options = fileServerOptions,
            onSelect = { postViewModel.selectedServer = fileServers[it] },
            leadingIcon = MaterialSymbols.Dns,
        )
    }

    // The long explanation of the quality stops sits behind the label's info icon.
    LabeledField(
        label = Res.string.media_compression_quality_label,
        info = stringRes(Res.string.media_compression_quality_explainer),
    ) {
        MediaQualitySlider(
            position = postViewModel.mediaQualitySlider,
            onPositionChange = { postViewModel.mediaQualitySlider = it },
            media = postViewModel.multiOrchestrator,
            uploader = accountViewModel.mediaUploader,
        )
    }

    FormCard {
        FormSwitchRow(
            title = stringRes(Res.string.strip_metadata_label),
            subtitle = stringRes(Res.string.strip_metadata_description),
            icon = MaterialSymbols.Shield,
            checked = postViewModel.stripMetadata,
            onCheckedChange = { postViewModel.stripMetadata = it },
        )
    }
}
