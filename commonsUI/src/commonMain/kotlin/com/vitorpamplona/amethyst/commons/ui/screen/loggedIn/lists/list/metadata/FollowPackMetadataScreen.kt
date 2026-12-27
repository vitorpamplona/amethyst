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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.lists.list.metadata

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.backup_profile_field_picture
import com.vitorpamplona.amethyst.commons.resources.description
import com.vitorpamplona.amethyst.commons.resources.follow_pack_creation_dialog_title
import com.vitorpamplona.amethyst.commons.resources.follow_pack_creation_name_label
import com.vitorpamplona.amethyst.commons.resources.follow_pack_edit_list_metadata
import com.vitorpamplona.amethyst.commons.resources.follow_pack_explainer
import com.vitorpamplona.amethyst.commons.resources.login_with_a_private_key_to_be_able_to_sign_events
import com.vitorpamplona.amethyst.commons.resources.read_only_user
import com.vitorpamplona.amethyst.commons.ui.actions.uploads.SelectSingleFromGallery
import com.vitorpamplona.amethyst.commons.ui.components.FormFieldShape
import com.vitorpamplona.amethyst.commons.ui.components.FormProseField
import com.vitorpamplona.amethyst.commons.ui.components.FormScreenColumn
import com.vitorpamplona.amethyst.commons.ui.components.FormSection
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.components.LabeledField
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.insets.imePaddingSafe
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.EmptyNav
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.CreatingTopBar
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.SavingTopBar
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.ThemeComparisonRow
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.amethyst.commons.viewmodels.mockAccountViewModel
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions

@Composable
fun FollowPackMetadataScreen(
    selectedDTag: String?,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val postViewModel: FollowPackMetadataViewModel = rememberViewModel { FollowPackMetadataViewModel() }
    postViewModel.init(accountViewModel)

    if (selectedDTag != null) {
        LaunchedEffect(postViewModel) {
            postViewModel.load(selectedDTag)
        }
    } else {
        LaunchedEffect(postViewModel) {
            postViewModel.new()
        }
    }

    FollowPackMetadataScaffold(
        postViewModel = postViewModel,
        accountViewModel = accountViewModel,
        nav = nav,
    )
}

@Preview(device = "spec:width=2160px,height=2340px,dpi=440")
@Composable
private fun DialogContentPreview() {
    val accountViewModel = mockAccountViewModel()
    val postViewModel: FollowPackMetadataViewModel = rememberViewModel { FollowPackMetadataViewModel() }
    postViewModel.init(accountViewModel)

    ThemeComparisonRow {
        FollowPackMetadataScaffold(
            postViewModel = postViewModel,
            accountViewModel = accountViewModel,
            nav = EmptyNav(),
        )
    }
}

/**
 * The pack's name, picture and description, under a notice that this metadata is public and
 * often shown on websites as a starter kit.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FollowPackMetadataScaffold(
    postViewModel: FollowPackMetadataViewModel,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    Scaffold(
        topBar = {
            FollowPackMetadataTopBar(
                postViewModel = postViewModel,
                accountViewModel = accountViewModel,
                nav = nav,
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
                FormSection {
                    PublicMetadataNotice(stringRes(Res.string.follow_pack_explainer))

                    ListName(postViewModel)

                    Picture(postViewModel, accountViewModel)

                    Description(postViewModel)
                }
            }
        }
    }
}

@Composable
fun FollowPackMetadataTopBar(
    postViewModel: FollowPackMetadataViewModel,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    if (postViewModel.isNewPack) {
        CreatingTopBar(
            titleRes = Res.string.follow_pack_creation_dialog_title,
            isActive = postViewModel::canPost,
            onCancel = {
                postViewModel.clear()
                nav.popBack()
            },
            onPost = {
                try {
                    postViewModel.createOrUpdate()
                    nav.popBack()
                } catch (e: SignerExceptions.ReadOnlyException) {
                    accountViewModel.toastManager.toast(
                        Res.string.read_only_user,
                        Res.string.login_with_a_private_key_to_be_able_to_sign_events,
                    )
                }
            },
        )
    } else {
        SavingTopBar(
            titleRes = Res.string.follow_pack_edit_list_metadata,
            isActive = postViewModel::canPost,
            onCancel = {
                postViewModel.clear()
                nav.popBack()
            },
            onPost = {
                try {
                    postViewModel.createOrUpdate()
                    nav.popBack()
                } catch (e: SignerExceptions.ReadOnlyException) {
                    accountViewModel.toastManager.toast(
                        Res.string.read_only_user,
                        Res.string.login_with_a_private_key_to_be_able_to_sign_events,
                    )
                }
            },
        )
    }
}

private val contentDirection = TextStyle(textDirection = TextDirection.Content)

/** A tonal one-line note with a globe: who can read what this screen saves. */
@Composable
private fun PublicMetadataNotice(text: String) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(FormFieldShape)
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            symbol = MaterialSymbols.Public,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ListName(postViewModel: FollowPackMetadataViewModel) {
    LabeledField(Res.string.follow_pack_creation_name_label) {
        FormTextField(
            value = postViewModel.name.value.text,
            onValueChange = { postViewModel.name.value = TextFieldValue(it) },
            textStyle = MaterialTheme.typography.bodyLarge.merge(contentDirection),
            keyboardOptions =
                KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences,
                    imeAction = ImeAction.Next,
                ),
        )
    }
}

@Composable
private fun Picture(
    postViewModel: FollowPackMetadataViewModel,
    accountViewModel: AccountViewModel,
) {
    LabeledField(Res.string.backup_profile_field_picture) {
        FormTextField(
            value = postViewModel.picture.value.text,
            onValueChange = { postViewModel.picture.value = TextFieldValue(it) },
            placeholder = "https://\u2026",
            keyboardOptions =
                KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                    autoCorrectEnabled = false,
                    imeAction = ImeAction.Next,
                ),
            leadingContent = {
                SelectSingleFromGallery(
                    isUploading = postViewModel.isUploadingImageForPicture,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 2.dp),
                ) {
                    postViewModel.uploadForPicture(it, onError = accountViewModel.toastManager::toast)
                }
            },
        )
    }
}

@Composable
private fun Description(postViewModel: FollowPackMetadataViewModel) {
    LabeledField(Res.string.description) {
        FormProseField(
            value = postViewModel.description.value,
            onValueChange = { postViewModel.description.value = it },
            textStyle = MaterialTheme.typography.bodyLarge.merge(contentDirection),
            minLines = 3,
        )
    }
}
