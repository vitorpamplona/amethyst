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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.publicChannels.nip28PublicChat.metadata

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.navigation.routeFor
import com.vitorpamplona.amethyst.commons.model.navigation.routes.routeFor
import com.vitorpamplona.amethyst.commons.model.nip28PublicChats.PublicChatChannel
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.about_us
import com.vitorpamplona.amethyst.commons.resources.channel_name
import com.vitorpamplona.amethyst.commons.resources.description
import com.vitorpamplona.amethyst.commons.resources.login_with_a_private_key_to_be_able_to_sign_events
import com.vitorpamplona.amethyst.commons.resources.my_awesome_group
import com.vitorpamplona.amethyst.commons.resources.picture_url
import com.vitorpamplona.amethyst.commons.resources.public_chat
import com.vitorpamplona.amethyst.commons.resources.public_chat_explainer
import com.vitorpamplona.amethyst.commons.resources.public_chat_relays_explainer
import com.vitorpamplona.amethyst.commons.resources.public_chat_relays_title
import com.vitorpamplona.amethyst.commons.resources.read_only_user
import com.vitorpamplona.amethyst.commons.ui.actions.uploads.SelectSingleFromGallery
import com.vitorpamplona.amethyst.commons.ui.components.FormFieldShape
import com.vitorpamplona.amethyst.commons.ui.components.FormProseField
import com.vitorpamplona.amethyst.commons.ui.components.FormScreenColumn
import com.vitorpamplona.amethyst.commons.ui.components.FormSection
import com.vitorpamplona.amethyst.commons.ui.components.LabeledField
import com.vitorpamplona.amethyst.commons.ui.components.formFieldColors
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.insets.imePaddingSafe
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.EmptyNav
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.CreatingTopBar
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.SavingTopBar
import com.vitorpamplona.amethyst.commons.ui.note.LoadPublicChatChannel
import com.vitorpamplona.amethyst.commons.ui.note.creators.uploads.studio.ImageCropShape
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.common.BasicRelaySetupInfoDialog
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.common.RelayUrlEditField
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.common.relaySetupInfoBuilder
import com.vitorpamplona.amethyst.commons.ui.state.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.ThemeComparisonColumn
import com.vitorpamplona.amethyst.commons.ui.theme.placeholderText
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.amethyst.commons.viewmodels.mockAccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions

@Composable
fun ChannelMetadataScreen(
    channelId: HexKey? = null,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    if (channelId == null) {
        ChannelMetadataScreen(null as PublicChatChannel?, accountViewModel, nav)
    } else {
        LoadPublicChatChannel(channelId) {
            ChannelMetadataScreen(it, accountViewModel, nav)
        }
    }
}

@Composable
fun ChannelMetadataScreen(
    channel: PublicChatChannel? = null,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val postViewModel: ChannelMetadataViewModel = rememberViewModel { ChannelMetadataViewModel() }
    postViewModel.init(accountViewModel)

    if (channel != null) {
        LaunchedEffect(postViewModel) {
            postViewModel.load(channel)
        }
    } else {
        LaunchedEffect(postViewModel) {
            postViewModel.new()
        }
    }

    ChannelMetadataScaffold(
        postViewModel = postViewModel,
        accountViewModel = accountViewModel,
        nav = nav,
    )
}

@Preview
@Composable
private fun DialogContentPreview() {
    val accountViewModel = mockAccountViewModel()
    val postViewModel: ChannelMetadataViewModel = rememberViewModel { ChannelMetadataViewModel() }
    postViewModel.init(accountViewModel)

    ThemeComparisonColumn {
        ChannelMetadataScaffold(
            postViewModel = postViewModel,
            accountViewModel = accountViewModel,
            nav = EmptyNav(),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChannelMetadataScaffold(
    postViewModel: ChannelMetadataViewModel,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val channelRelays by postViewModel.channelRelays.collectAsStateWithLifecycle()
    val canPost = postViewModel.canPost && channelRelays.isNotEmpty()

    Scaffold(
        topBar = {
            if (postViewModel.isNewChannel()) {
                CreatingTopBar(
                    titleRes = Res.string.public_chat,
                    isActive = { canPost },
                    onCancel = {
                        postViewModel.clear()
                        nav.popBack()
                    },
                    onPost = {
                        try {
                            postViewModel.createOrUpdate {
                                nav.nav(routeFor(it))
                            }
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
                    titleRes = Res.string.public_chat,
                    isActive = { canPost },
                    onCancel = {
                        postViewModel.clear()
                        nav.popBack()
                    },
                    onPost = {
                        try {
                            postViewModel.createOrUpdate { }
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
        },
    ) { pad ->
        Surface(
            modifier =
                Modifier
                    .padding(pad)
                    .consumeWindowInsets(pad)
                    .imePaddingSafe(),
        ) {
            // A plain scrolling column, not a LazyColumn: the relay list is a handful of rows
            // (1-3 by the section's own advice), and a lazy list would dispose the text fields
            // above as they scroll off, taking focus and IME state with them.
            FormScreenColumn {
                FormSection {
                    ChannelName(postViewModel)
                    Picture(postViewModel, accountViewModel)
                    Description(postViewModel)
                }

                FormSection(
                    title = Res.string.public_chat_relays_title,
                    subtitle = Res.string.public_chat_relays_explainer,
                ) {
                    if (channelRelays.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            channelRelays.forEach { item ->
                                key("ChatRelays" + item.relay) {
                                    BasicRelaySetupInfoDialog(
                                        item,
                                        onDelete = { postViewModel.deleteHomeRelay(item) },
                                        nip11CachedRetriever = LocalCache.appHost.nip11Cache,
                                        modifier = Modifier.padding(vertical = 4.dp),
                                        accountViewModel = accountViewModel,
                                        nav = nav,
                                    )
                                }
                            }
                        }
                    }

                    RelayUrlEditField(
                        onNewRelay = { postViewModel.addHomeRelay(relaySetupInfoBuilder(it)) },
                        modifier = Modifier,
                        accountViewModel = accountViewModel,
                        nav = nav,
                    )
                }
            }
        }
    }
}

@Composable
private fun Description(postViewModel: ChannelMetadataViewModel) {
    LabeledField(Res.string.description) {
        FormProseField(
            value = postViewModel.channelDescription.value,
            onValueChange = { postViewModel.channelDescription.value = it },
            placeholder = stringRes(Res.string.about_us),
            textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
            minLines = 3,
        )
    }
}

// Name and picture hold a TextFieldValue (the view model's), which FormTextField does not take,
// so they are OutlinedTextFields dressed in the form kit's shape and colors.

@Composable
private fun Picture(
    postViewModel: ChannelMetadataViewModel,
    accountViewModel: AccountViewModel,
) {
    val textStyle = MaterialTheme.typography.bodyLarge
    LabeledField(Res.string.picture_url) {
        OutlinedTextField(
            value = postViewModel.channelPicture.value,
            onValueChange = { postViewModel.channelPicture.value = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("https://mygroup.com/logo.jpg", style = textStyle) },
            leadingIcon = {
                SelectSingleFromGallery(
                    isUploading = postViewModel.isUploadingImageForPicture,
                    tint = MaterialTheme.colorScheme.placeholderText,
                    modifier = Modifier.padding(start = 2.dp),
                    crop = ImageCropShape.Icon,
                    uploader = accountViewModel.mediaUploader,
                ) {
                    postViewModel.uploadForPicture(it, onError = accountViewModel.toastManager::toast)
                }
            },
            singleLine = true,
            shape = FormFieldShape,
            colors = formFieldColors(),
            keyboardOptions =
                KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Next,
                ),
            textStyle = textStyle,
        )
    }
}

@Composable
private fun ChannelName(postViewModel: ChannelMetadataViewModel) {
    val textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content)
    // "What is a public chat" lives behind the label's info icon rather than as a paragraph
    // above the form; the name is the first thing the creator fills in.
    LabeledField(
        label = Res.string.channel_name,
        info = stringRes(Res.string.public_chat_explainer),
    ) {
        OutlinedTextField(
            value = postViewModel.channelName.value,
            onValueChange = { postViewModel.channelName.value = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text(stringRes(Res.string.my_awesome_group), style = textStyle) },
            singleLine = true,
            shape = FormFieldShape,
            colors = formFieldColors(),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
            textStyle = textStyle,
        )
    }
}
