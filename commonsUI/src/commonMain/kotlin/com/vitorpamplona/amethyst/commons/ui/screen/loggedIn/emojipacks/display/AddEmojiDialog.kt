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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.add
import com.vitorpamplona.amethyst.commons.resources.cancel
import com.vitorpamplona.amethyst.commons.resources.emoji_add_dialog_title
import com.vitorpamplona.amethyst.commons.resources.emoji_pack_address_label
import com.vitorpamplona.amethyst.commons.resources.emoji_private_explainer
import com.vitorpamplona.amethyst.commons.resources.emoji_private_toggle
import com.vitorpamplona.amethyst.commons.resources.emoji_public_explainer
import com.vitorpamplona.amethyst.commons.resources.emoji_shortcode
import com.vitorpamplona.amethyst.commons.resources.emoji_shortcode_invalid
import com.vitorpamplona.amethyst.commons.resources.emoji_url_label
import com.vitorpamplona.amethyst.commons.ui.actions.uploads.SelectSingleFromGallery
import com.vitorpamplona.amethyst.commons.ui.components.FormCard
import com.vitorpamplona.amethyst.commons.ui.components.FormFieldSpacing
import com.vitorpamplona.amethyst.commons.ui.components.FormSwitchRow
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.components.LabeledField
import com.vitorpamplona.amethyst.commons.ui.components.keyboardVerticalScroll
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip30CustomEmoji.EmojiUrlTag

/**
 * Adds one custom emoji: its `:shortcode:`, its image (a URL or an upload), the pack it came from
 * (optional), and whether it is stored privately.
 */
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
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        title = { Text(text = stringRes(Res.string.emoji_add_dialog_title)) },
        text = {
            Column(
                modifier = Modifier.keyboardVerticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(FormFieldSpacing),
            ) {
                LabeledField(
                    label = Res.string.emoji_shortcode,
                    helper = if (shortcodeShowError) stringRes(Res.string.emoji_shortcode_invalid) else null,
                    isError = shortcodeShowError,
                ) {
                    FormTextField(
                        value = shortcode,
                        onValueChange = { shortcode = it.trim(':').trim() },
                        placeholder = "smile",
                        prefix = ":",
                        suffix = ":",
                        isError = shortcodeShowError,
                        keyboardOptions =
                            KeyboardOptions(
                                keyboardType = KeyboardType.Ascii,
                                autoCorrectEnabled = false,
                                imeAction = ImeAction.Next,
                            ),
                    )
                }

                LabeledField(Res.string.emoji_url_label) {
                    FormTextField(
                        value = url,
                        onValueChange = { url = it },
                        placeholder = "https://\u2026",
                        keyboardOptions =
                            KeyboardOptions(
                                keyboardType = KeyboardType.Uri,
                                autoCorrectEnabled = false,
                                imeAction = ImeAction.Next,
                            ),
                        leadingContent = {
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
                }

                LabeledField(Res.string.emoji_pack_address_label) {
                    FormTextField(
                        value = packAddressText,
                        onValueChange = { packAddressText = it },
                        placeholder = "30030:\u2026",
                        keyboardOptions =
                            KeyboardOptions(
                                keyboardType = KeyboardType.Uri,
                                autoCorrectEnabled = false,
                                imeAction = ImeAction.Done,
                            ),
                    )
                }

                FormCard {
                    FormSwitchRow(
                        title = stringRes(Res.string.emoji_private_toggle),
                        subtitle =
                            stringRes(
                                if (isPrivate) {
                                    Res.string.emoji_private_explainer
                                } else {
                                    Res.string.emoji_public_explainer
                                },
                            ),
                        icon = if (isPrivate) MaterialSymbols.Lock else MaterialSymbols.LockOpen,
                        checked = isPrivate,
                        onCheckedChange = { isPrivate = it },
                    )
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
            TextButton(onClick = onDismiss) {
                Text(stringRes(Res.string.cancel))
            }
        },
    )
}
