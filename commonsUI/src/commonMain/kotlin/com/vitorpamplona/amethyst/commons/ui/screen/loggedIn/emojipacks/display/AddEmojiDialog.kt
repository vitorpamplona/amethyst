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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.emojipacks.display

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.add
import com.vitorpamplona.amethyst.commons.resources.cancel
import com.vitorpamplona.amethyst.commons.resources.emoji_add_dialog_title
import com.vitorpamplona.amethyst.commons.resources.emoji_pack_address_label
import com.vitorpamplona.amethyst.commons.resources.emoji_shortcode_invalid
import com.vitorpamplona.amethyst.commons.resources.emoji_shortcode_label
import com.vitorpamplona.amethyst.commons.resources.emoji_url_label
import com.vitorpamplona.amethyst.commons.ui.actions.uploads.SelectSingleFromGallery
import com.vitorpamplona.amethyst.commons.ui.components.visual.VisibilityChooser
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.DoubleVertSpacer
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip30CustomEmoji.EmojiUrlTag

@Composable
fun AddEmojiDialog(
    viewModel: EmojiPackViewModel,
    accountViewModel: AccountViewModel,
    onDismiss: () -> Unit,
    onConfirm: (EmojiUrlTag, Boolean) -> Unit,
) {
    var shortcode by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var packAddressText by remember { mutableStateOf("") }
    var isPrivate by remember { mutableStateOf(false) }

    val shortcodeValid by remember {
        derivedStateOf {
            shortcode.isNotBlank() && EmojiUrlTag.isValidShortcode(shortcode)
        }
    }

    val shortcodeShowError by remember {
        derivedStateOf {
            shortcode.isNotBlank() && !EmojiUrlTag.isValidShortcode(shortcode)
        }
    }

    val canConfirm by remember {
        derivedStateOf {
            shortcodeValid && url.isNotBlank()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringRes(Res.string.emoji_add_dialog_title)) },
        text = {
            Column(
                verticalArrangement = Arrangement.Top,
            ) {
                OutlinedTextField(
                    modifier = Modifier.fillMaxWidth(),
                    value = shortcode,
                    onValueChange = { shortcode = it.trim(':').trim() },
                    label = { Text(stringRes(Res.string.emoji_shortcode_label)) },
                    isError = shortcodeShowError,
                    supportingText = {
                        if (shortcodeShowError) {
                            Text(stringRes(Res.string.emoji_shortcode_invalid))
                        }
                    },
                )
                Spacer(DoubleVertSpacer)
                OutlinedTextField(
                    modifier = Modifier.fillMaxWidth(),
                    value = url,
                    onValueChange = { url = it },
                    label = { Text(stringRes(Res.string.emoji_url_label)) },
                    leadingIcon = {
                        SelectSingleFromGallery(
                            isUploading = viewModel.isUploadingEmojiImage,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 2.dp),
                        ) { selected ->
                            viewModel.uploadEmojiImage(
                                uri = selected,
                                uploader = accountViewModel.mediaUploader,
                                onUploaded = { uploadedUrl -> url = uploadedUrl },
                                onError = accountViewModel.toastManager::toast,
                            )
                        }
                    },
                )
                Spacer(DoubleVertSpacer)
                OutlinedTextField(
                    modifier = Modifier.fillMaxWidth(),
                    value = packAddressText,
                    onValueChange = { packAddressText = it },
                    label = { Text(stringRes(Res.string.emoji_pack_address_label)) },
                )
                Spacer(DoubleVertSpacer)
                VisibilityChooser(isPrivate = isPrivate, onPrivateChange = { isPrivate = it })
                if (shortcodeValid && url.isNotBlank()) {
                    Spacer(DoubleVertSpacer)
                    ReactionSizePreview(shortcode, url.trim(), isPrivate)
                }
            }
        },
        confirmButton = {
            Button(
                enabled = canConfirm,
                onClick = {
                    val parsedAddress =
                        packAddressText.trim().takeIf { it.isNotEmpty() }?.let {
                            runCatching { Address.parse(it) }.getOrNull()
                        }
                    onConfirm(
                        EmojiUrlTag(code = shortcode, url = url.trim(), emojiSet = parsedAddress),
                        isPrivate,
                    )
                },
            ) {
                Text(stringRes(Res.string.add))
            }
        },
        dismissButton = {
            Button(onClick = onDismiss) {
                Text(stringRes(Res.string.cancel))
            }
        },
    )
}

/**
 * The emoji at the size people will see it: inside a reaction chip with a count, and as the
 * `:code:` the autocomplete inserts, with the lock when only you can use it.
 */
@Composable
private fun ReactionSizePreview(
    shortcode: String,
    url: String,
    isPrivate: Boolean,
) {
    val colors = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier =
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(colors.secondaryContainer)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            AsyncImage(model = url, contentDescription = ":$shortcode:", modifier = Modifier.size(20.dp))
            Text("1", style = MaterialTheme.typography.labelMedium, color = colors.onSecondaryContainer)
        }
        Text(
            text = ":$shortcode:",
            style = MaterialTheme.typography.labelLarge,
            fontFamily = FontFamily.Monospace,
            color = colors.onSurfaceVariant,
        )
        if (isPrivate) {
            Icon(symbol = MaterialSymbols.Lock, contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(16.dp))
        }
    }
}
