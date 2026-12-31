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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.discover.nip99Classifieds

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.nip30CustomEmojis.ui.ShowEmojiSuggestionList
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.sell.ListingFormFields
import com.vitorpamplona.amethyst.commons.nip99Classifieds.ui.sell.toastPublishProblem
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.description
import com.vitorpamplona.amethyst.commons.resources.market_description_hint
import com.vitorpamplona.amethyst.commons.resources.market_draft_outdated
import com.vitorpamplona.amethyst.commons.resources.market_edit_offline
import com.vitorpamplona.amethyst.commons.resources.market_edit_product
import com.vitorpamplona.amethyst.commons.resources.market_product_not_found
import com.vitorpamplona.amethyst.commons.resources.market_uneven_fact
import com.vitorpamplona.amethyst.commons.resources.new_product
import com.vitorpamplona.amethyst.commons.resources.try_again
import com.vitorpamplona.amethyst.commons.service.upload.ui.StrippingFailureDialog
import com.vitorpamplona.amethyst.commons.ui.actions.uploads.rememberSharedMediaResolver
import com.vitorpamplona.amethyst.commons.ui.components.LabeledField
import com.vitorpamplona.amethyst.commons.ui.components.PlatformBackHandler
import com.vitorpamplona.amethyst.commons.ui.components.keyboardVerticalScroll
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.insets.imePaddingSafe
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.PublishingTopBar
import com.vitorpamplona.amethyst.commons.ui.note.creators.emojiSuggestions.WatchAndLoadMyEmojiList
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerOptions
import com.vitorpamplona.amethyst.commons.ui.note.creators.messagefield.MessageField
import com.vitorpamplona.amethyst.commons.ui.note.creators.previews.DisplayPreviews
import com.vitorpamplona.amethyst.commons.ui.note.creators.toolbar.ComposerMediaTools
import com.vitorpamplona.amethyst.commons.ui.note.creators.toolbar.ComposerPostOptionCards
import com.vitorpamplona.amethyst.commons.ui.note.creators.toolbar.ComposerPostOptionSheetSections
import com.vitorpamplona.amethyst.commons.ui.note.creators.toolbar.ComposerToolbar
import com.vitorpamplona.amethyst.commons.ui.note.creators.toolbar.ComposerToolsFormStartPadding
import com.vitorpamplona.amethyst.commons.ui.note.creators.toolbar.activePostOptionCount
import com.vitorpamplona.amethyst.commons.ui.note.creators.toolbar.composerBody
import com.vitorpamplona.amethyst.commons.ui.note.creators.uploads.studio.MediaStudioDialog
import com.vitorpamplona.amethyst.commons.ui.note.creators.userSuggestions.ShowUserSuggestionList
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.text.onUiThread
import com.vitorpamplona.amethyst.commons.ui.theme.Size10dp
import com.vitorpamplona.amethyst.commons.ui.theme.SuggestionListDefaultHeightPage
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.FlowPreview

@OptIn(ExperimentalMaterial3Api::class, FlowPreview::class)
@Composable
fun NewProductScreen(
    message: String? = null,
    attachment: String? = null,
    quoteId: HexKey? = null,
    draftId: HexKey? = null,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val postViewModel: NewProductViewModel = rememberViewModel { NewProductViewModel() }
    postViewModel.init(accountViewModel)
    val mediaResolver = rememberSharedMediaResolver()

    LaunchedEffect(postViewModel, accountViewModel) {
        postViewModel.reloadRelaySet()
        draftId?.let { LocalCache.getNoteIfExists(it) }?.let {
            postViewModel.editFromDraft(it)
        }
        quoteId?.let { LocalCache.getNoteIfExists(it) }?.let {
            postViewModel.quote(it)
        }
        message?.ifBlank { null }?.let {
            postViewModel.message.setTextAndPlaceCursorAtEnd(it)
            postViewModel.onMessageChanged()
        }
        mediaResolver.resolve(attachment)?.let {
            postViewModel.selectImage(persistentListOf(it))
        }
    }

    NewProductScreen(
        postViewModel,
        accountViewModel,
        nav,
    )
}

/** The listing form on the user's own listing at [address], or on a copy of it. */
@Composable
fun EditProductScreen(
    address: Address,
    duplicate: Boolean,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val postViewModel: NewProductViewModel = rememberViewModel { NewProductViewModel() }
    postViewModel.init(accountViewModel)

    LaunchedEffect(postViewModel, address) {
        postViewModel.reloadRelaySet()
        postViewModel.open(address, duplicate)
    }

    NewProductScreen(postViewModel, accountViewModel, nav)
}

@OptIn(ExperimentalMaterial3Api::class, FlowPreview::class)
@Composable
fun NewProductScreen(
    postViewModel: NewProductViewModel,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    WatchAndLoadMyEmojiList(accountViewModel)

    StrippingFailureDialog(postViewModel.strippingFailureConfirmation)

    PlatformBackHandler {
        accountViewModel.launchSigner { postViewModel.leave() }
        nav.popBack()
    }

    Scaffold(
        topBar = {
            PublishingTopBar(
                titleRes = if (postViewModel.isEditing) Res.string.market_edit_product else Res.string.new_product,
                isActive = postViewModel::canPost,
                onCancel = {
                    // uses the accountViewModel scope to avoid cancelling this
                    // function when the postViewModel is released
                    accountViewModel.launchSigner { postViewModel.leave() }
                    nav.popBack()
                },
                onPost = {
                    accountViewModel.launchSigner {
                        val result = postViewModel.publish() ?: return@launchSigner
                        if (result.isComplete) onUiThread { if (!postViewModel.hasLeft) nav.popBack() } else accountViewModel.toastPublishProblem(result)
                    }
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
            NewProductBody(
                postViewModel,
                accountViewModel,
                nav,
            )
        }
    }
}

@Composable
private fun NewProductBody(
    postViewModel: NewProductViewModel,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val scrollState = rememberScrollState()

    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = Size10dp)
                .then(composerBody())
                .keyboardVerticalScroll(scrollState),
        ) {
            if (postViewModel.isLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (postViewModel.isMissing) {
                Text(
                    stringRes(Res.string.market_product_not_found),
                    modifier = Modifier.padding(Size10dp),
                    color = MaterialTheme.colorScheme.error,
                )
            }

            if (postViewModel.isOffline) {
                Column(Modifier.padding(Size10dp)) {
                    Text(stringRes(Res.string.market_edit_offline), color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = postViewModel::tryAgain, enabled = !postViewModel.isLoading) { Text(stringRes(Res.string.try_again)) }
                }
            }
            if (postViewModel.hasChangedSince) {
                Text(
                    stringRes(Res.string.market_draft_outdated),
                    modifier = Modifier.padding(Size10dp),
                    color = MaterialTheme.colorScheme.error,
                )
            }

            postViewModel.form.unevenSpecs().forEach { fact ->
                Text(
                    stringRes(Res.string.market_uneven_fact, fact.name, fact.values.joinToString(", ")),
                    modifier = Modifier.padding(Size10dp),
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Box(Modifier.padding(Size10dp)) {
                ListingFormFields(postViewModel, accountViewModel, nav) {
                    LabeledField(Res.string.description) {
                        MessageField(
                            Res.string.market_description_hint,
                            postViewModel,
                            // The picture, title and price come first: a focused description scrolls past them.
                            requestFocus = false,
                            onContentReceived = { postViewModel.selectImage(it) },
                        )
                    }
                }
            }

            DisplayPreviews(postViewModel.urlPreviews, postViewModel.iMetaDescription, accountViewModel, nav)

            postViewModel.multiOrchestrator?.let {
                MediaStudioDialog(
                    media = it,
                    defaultServer = accountViewModel.account.settings.defaultFileServer,
                    isUploading = postViewModel.mediaUploadTracker.isUploading,
                    onAdd = { server ->
                        postViewModel.uploadFromStudio(server)
                        accountViewModel.account.settings.changeDefaultFileServer(server)
                    },
                    onRemove = postViewModel::deleteMediaToUpload,
                    onCancel = { postViewModel.multiOrchestrator = null },
                    accountViewModel = accountViewModel,
                )
            }

            // Every option that is on, as a card under the listing: set it up there, × turns it off.
            ComposerPostOptionCards(
                vm = postViewModel,
                accountViewModel = accountViewModel,
                modifier = Modifier.padding(bottom = Size10dp),
                startPadding = ComposerToolsFormStartPadding,
            )
        }

        postViewModel.userSuggestions?.let {
            ShowUserSuggestionList(
                it,
                postViewModel::autocompleteWithUser,
                accountViewModel,
                modifier = SuggestionListDefaultHeightPage,
            )
        }

        postViewModel.emojiSuggestions?.let {
            ShowEmojiSuggestionList(
                it,
                postViewModel::autocompleteWithEmoji,
                postViewModel::autocompleteWithEmojiUrl,
                modifier = SuggestionListDefaultHeightPage,
            )
        }

        BottomRowActions(postViewModel)
    }
}

@Composable
private fun BottomRowActions(postViewModel: NewProductViewModel) {
    ComposerToolbar(startPadding = ComposerToolsFormStartPadding) { _ ->
        ComposerMediaTools(postViewModel)

        // Zaps, reach and extras are one tap away, in the options sheet.
        ComposerOptions(activeCount = postViewModel.activePostOptionCount()) {
            ComposerPostOptionSheetSections(vm = postViewModel)
        }
    }
}
