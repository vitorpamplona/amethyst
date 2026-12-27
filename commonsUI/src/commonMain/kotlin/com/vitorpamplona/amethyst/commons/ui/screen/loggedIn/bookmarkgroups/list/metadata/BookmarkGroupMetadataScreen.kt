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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.bookmarkgroups.list.metadata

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
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.backup_profile_field_picture
import com.vitorpamplona.amethyst.commons.resources.bookmark_list_creation_screen_title
import com.vitorpamplona.amethyst.commons.resources.bookmark_list_explainer
import com.vitorpamplona.amethyst.commons.resources.description
import com.vitorpamplona.amethyst.commons.resources.follow_set_creation_name_label
import com.vitorpamplona.amethyst.commons.resources.follow_set_edit_list_metadata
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
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.CreatingTopBar
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.SavingTopBar
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions

@Composable
fun BookmarkGroupMetadataScreen(
    bookmarkGroupIdentifier: String?,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val bookmarkGroupInfoViewModel: BookmarkGroupMetadataViewModel = rememberViewModel { BookmarkGroupMetadataViewModel() }
    bookmarkGroupInfoViewModel.init(accountViewModel)

    if (bookmarkGroupIdentifier != null) {
        LaunchedEffect(bookmarkGroupInfoViewModel) {
            bookmarkGroupInfoViewModel.load(bookmarkGroupIdentifier)
        }
    } else {
        LaunchedEffect(bookmarkGroupInfoViewModel) {
            bookmarkGroupInfoViewModel.new()
        }
    }

    BookmarkGroupMetadataScaffold(bookmarkGroupInfoViewModel, accountViewModel, nav)
}

/**
 * The list's name, picture and description, under a one-line notice that this metadata is public
 * (only private members are encrypted).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BookmarkGroupMetadataScaffold(
    bookmarkGroupInfoViewModel: BookmarkGroupMetadataViewModel,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    Scaffold(
        topBar = {
            BookmarkGroupMetadataTopBar(
                bookmarkGroupInfoViewModel = bookmarkGroupInfoViewModel,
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
                    PublicMetadataNotice(stringRes(Res.string.bookmark_list_explainer))

                    ListName(bookmarkGroupInfoViewModel)

                    Picture(bookmarkGroupInfoViewModel, accountViewModel)

                    Description(bookmarkGroupInfoViewModel)
                }
            }
        }
    }
}

@Composable
fun BookmarkGroupMetadataTopBar(
    bookmarkGroupInfoViewModel: BookmarkGroupMetadataViewModel,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    if (bookmarkGroupInfoViewModel.isNewList) {
        CreatingTopBar(
            titleRes = Res.string.bookmark_list_creation_screen_title,
            isActive = bookmarkGroupInfoViewModel::canPost,
            onCancel = {
                bookmarkGroupInfoViewModel.clear()
                nav.popBack()
            },
            onPost = {
                try {
                    bookmarkGroupInfoViewModel.createOrUpdate()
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
            titleRes = Res.string.follow_set_edit_list_metadata,
            isActive = bookmarkGroupInfoViewModel::canPost,
            onCancel = {
                bookmarkGroupInfoViewModel.clear()
                nav.popBack()
            },
            onPost = {
                try {
                    bookmarkGroupInfoViewModel.createOrUpdate()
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
private fun ListName(bookmarkGroupInfoViewModel: BookmarkGroupMetadataViewModel) {
    LabeledField(Res.string.follow_set_creation_name_label) {
        FormTextField(
            value = bookmarkGroupInfoViewModel.name.value.text,
            onValueChange = { bookmarkGroupInfoViewModel.name.value = TextFieldValue(it) },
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
    bookmarkGroupInfoViewModel: BookmarkGroupMetadataViewModel,
    accountViewModel: AccountViewModel,
) {
    LabeledField(Res.string.backup_profile_field_picture) {
        FormTextField(
            value = bookmarkGroupInfoViewModel.picture.value.text,
            onValueChange = { bookmarkGroupInfoViewModel.picture.value = TextFieldValue(it) },
            placeholder = "https://\u2026",
            keyboardOptions =
                KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                    autoCorrectEnabled = false,
                    imeAction = ImeAction.Next,
                ),
            leadingContent = {
                SelectSingleFromGallery(
                    isUploading = bookmarkGroupInfoViewModel.isUploadingImageForPicture,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 2.dp),
                ) {
                    bookmarkGroupInfoViewModel.uploadForPicture(it, onError = accountViewModel.toastManager::toast)
                }
            },
        )
    }
}

@Composable
private fun Description(bookmarkGroupInfoViewModel: BookmarkGroupMetadataViewModel) {
    LabeledField(Res.string.description) {
        FormProseField(
            value = bookmarkGroupInfoViewModel.description.value,
            onValueChange = { bookmarkGroupInfoViewModel.description.value = it },
            textStyle = MaterialTheme.typography.bodyLarge.merge(contentDirection),
            minLines = 3,
        )
    }
}
