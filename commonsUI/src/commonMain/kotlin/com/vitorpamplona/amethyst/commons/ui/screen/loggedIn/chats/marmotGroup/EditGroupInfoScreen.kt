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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.marmotGroup

import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.description
import com.vitorpamplona.amethyst.commons.resources.form_optional
import com.vitorpamplona.amethyst.commons.resources.marmot_avatar_url
import com.vitorpamplona.amethyst.commons.resources.marmot_avatar_url_footer
import com.vitorpamplona.amethyst.commons.resources.marmot_avatar_url_placeholder
import com.vitorpamplona.amethyst.commons.resources.marmot_edit_group_info
import com.vitorpamplona.amethyst.commons.resources.marmot_edit_info_footer
import com.vitorpamplona.amethyst.commons.resources.marmot_failed_to_update
import com.vitorpamplona.amethyst.commons.resources.marmot_group_info_updated
import com.vitorpamplona.amethyst.commons.resources.marmot_group_name
import com.vitorpamplona.amethyst.commons.resources.marmot_legacy_group_no_avatar_url
import com.vitorpamplona.amethyst.commons.resources.save
import com.vitorpamplona.amethyst.commons.service.uploads.SelectedMedia
import com.vitorpamplona.amethyst.commons.ui.components.FormProseField
import com.vitorpamplona.amethyst.commons.ui.components.FormScreenColumn
import com.vitorpamplona.amethyst.commons.ui.components.FormSection
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.components.LabeledField
import com.vitorpamplona.amethyst.commons.ui.components.rememberLongNotice
import com.vitorpamplona.amethyst.commons.ui.components.rememberShortNotice
import com.vitorpamplona.amethyst.commons.ui.insets.imePaddingSafe
import com.vitorpamplona.amethyst.commons.ui.loadStringRes
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.ActionTopBar
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.marmotGroup.send.uploadMarmotGroupIcon
import com.vitorpamplona.amethyst.commons.ui.state.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.marmot.client.MarmotGroupIconChange
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

@Composable
fun EditGroupInfoScreen(
    nostrGroupId: HexKey,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val chatroom =
        remember(nostrGroupId) {
            accountViewModel.account.marmotGroupList.getOrCreateGroup(nostrGroupId)
        }
    val currentName by chatroom.displayName.collectAsStateWithLifecycle()
    val currentDescription by chatroom.description.collectAsStateWithLifecycle()
    val currentImage by chatroom.image.collectAsStateWithLifecycle()
    val currentAvatarUrl by chatroom.avatarUrl.collectAsStateWithLifecycle()
    val isCurrentProfile by chatroom.isCurrentProfile.collectAsStateWithLifecycle()

    var name by remember(currentName) { mutableStateOf(currentName ?: "") }
    var description by remember(currentDescription) { mutableStateOf(currentDescription ?: "") }
    var avatarUrl by remember(currentAvatarUrl) { mutableStateOf(currentAvatarUrl?.url.orEmpty()) }
    var pickedIcon by remember { mutableStateOf<SelectedMedia?>(null) }
    var removeIcon by remember { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val shortNotice = rememberShortNotice()
    val longNotice = rememberLongNotice()

    val iconChanged = pickedIcon != null || removeIcon
    val avatarUrlChanged = avatarUrl.trim() != currentAvatarUrl?.url.orEmpty()
    val hasChanges =
        name != (currentName ?: "") ||
            description != (currentDescription ?: "") ||
            iconChanged ||
            avatarUrlChanged

    Scaffold(
        topBar = {
            ActionTopBar(
                postRes = Res.string.save,
                titleRes = Res.string.marmot_edit_group_info,
                onCancel = { nav.popBack() },
                onPost = {
                    isSaving = true
                    scope.launch(Dispatchers.IO) {
                        try {
                            val iconChange =
                                pickedIcon?.let { media ->
                                    MarmotGroupIconChange.Set(
                                        accountViewModel.uploadMarmotGroupIcon(nostrGroupId, media.uri, media.mimeType, accountViewModel.mediaUploader),
                                    )
                                } ?: if (removeIcon) MarmotGroupIconChange.Clear else MarmotGroupIconChange.Keep
                            accountViewModel.updateMarmotGroupMetadata(
                                nostrGroupId = nostrGroupId,
                                name = name.trim(),
                                description = description.trim(),
                                icon = iconChange,
                            )
                            // A separate component (`0x8007`) and therefore a
                            // separate commit — only made when it actually
                            // changed, so saving a rename does not also
                            // rewrite the avatar state.
                            // `isCurrentProfile` is belt-and-braces: the field
                            // is not shown on a legacy group, so the value
                            // cannot have changed. Guarding the call as well
                            // means a future edit to the form cannot turn a
                            // hidden field into a refused commit on save.
                            if (avatarUrlChanged && isCurrentProfile) {
                                accountViewModel.setMarmotGroupAvatarUrl(nostrGroupId, avatarUrl.trim())
                            }
                            // Saved: a crop made for the icon is ours to remove. Not before, so a
                            // failed save can be retried with it.
                            pickedIcon?.let { if (it.temporary) accountViewModel.mediaUploader.discardTempFile(it.uri) }
                            launch(Dispatchers.Main) {
                                shortNotice.show(loadStringRes(Res.string.marmot_group_info_updated))
                            }
                            nav.popBack()
                        } catch (e: Exception) {
                            isSaving = false
                            currentCoroutineContext().ensureActive()
                            launch(Dispatchers.Main) {
                                longNotice.show(loadStringRes(Res.string.marmot_failed_to_update, e.message))
                            }
                        }
                    }
                },
                isActive = { !isSaving && hasChanges && name.isNotBlank() },
            )
        },
    ) { padding ->
        Surface(
            modifier =
                Modifier
                    .padding(padding)
                    .consumeWindowInsets(padding)
                    .imePaddingSafe(),
        ) {
            // Same reason as CreateGroupScreen: name + description + avatar-url + footer is
            // taller than what is left once the IME is up, so the padding alone would clip the
            // lower fields with no way to reach them. FormScreenColumn scrolls.
            FormScreenColumn {
                MarmotGroupIconEditor(
                    groupId = nostrGroupId,
                    existingImage = currentImage,
                    pickedMedia = pickedIcon,
                    removeRequested = removeIcon,
                    enabled = !isSaving,
                    accountViewModel = accountViewModel,
                    onPick = {
                        pickedIcon = it
                        removeIcon = false
                    },
                    onRemove = {
                        pickedIcon = null
                        removeIcon = true
                    },
                )

                FormSection {
                    LabeledField(Res.string.marmot_group_name) {
                        FormTextField(
                            value = name,
                            onValueChange = { name = it },
                            enabled = !isSaving,
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
                        )
                    }

                    LabeledField(Res.string.description) {
                        FormProseField(
                            value = description,
                            onValueChange = { description = it },
                            placeholder = stringRes(Res.string.form_optional),
                            minLines = 3,
                            maxLines = 5,
                            enabled = !isSaving,
                        )
                    }

                    // The plain-https avatar carrier. It wins over the uploaded
                    // Blossom image while it is set, and clearing it falls the group
                    // back to that image — so the two fields are not alternatives to
                    // choose between, they stack.
                    //
                    // A legacy group has no carrier for `0x8007` at all, and cannot be
                    // upgraded to one, so the field is replaced by the reason rather
                    // than shown and then rejected on save. The uploaded image above
                    // still works there, which is what makes this a missing option
                    // rather than a missing feature.
                    if (isCurrentProfile) {
                        LabeledField(
                            label = Res.string.marmot_avatar_url,
                            helper = stringRes(Res.string.marmot_avatar_url_footer),
                        ) {
                            FormTextField(
                                value = avatarUrl,
                                onValueChange = { avatarUrl = it },
                                placeholder = stringRes(Res.string.marmot_avatar_url_placeholder),
                                leadingIcon = MaterialSymbols.Link,
                                enabled = !isSaving,
                                keyboardOptions =
                                    KeyboardOptions(
                                        capitalization = KeyboardCapitalization.None,
                                        autoCorrectEnabled = false,
                                        keyboardType = KeyboardType.Uri,
                                        imeAction = ImeAction.Done,
                                    ),
                            )
                        }
                    } else {
                        Text(
                            text = stringRes(Res.string.marmot_legacy_group_no_avatar_url),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.grayText,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                        )
                    }
                }

                Text(
                    text = stringRes(Res.string.marmot_edit_info_footer),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.grayText,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }
    }
}
