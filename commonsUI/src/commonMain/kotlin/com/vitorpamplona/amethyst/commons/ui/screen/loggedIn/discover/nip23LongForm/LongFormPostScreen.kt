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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.discover.nip23LongForm

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Alignment.Companion.CenterVertically
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.EmptyTagList
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.nip30CustomEmojis.ui.ShowEmojiSuggestionList
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.add_a_tag
import com.vitorpamplona.amethyst.commons.resources.add_header_image
import com.vitorpamplona.amethyst.commons.resources.article_description_placeholder
import com.vitorpamplona.amethyst.commons.resources.article_summary
import com.vitorpamplona.amethyst.commons.resources.edit_article
import com.vitorpamplona.amethyst.commons.resources.geohash_exclusive
import com.vitorpamplona.amethyst.commons.resources.geohash_exclusive_explainer
import com.vitorpamplona.amethyst.commons.resources.lightning_create_and_add_invoice
import com.vitorpamplona.amethyst.commons.resources.lightning_invoice
import com.vitorpamplona.amethyst.commons.resources.long_form_post_remove_header_image
import com.vitorpamplona.amethyst.commons.resources.long_form_post_remove_tag
import com.vitorpamplona.amethyst.commons.resources.markdown_edit
import com.vitorpamplona.amethyst.commons.resources.markdown_preview
import com.vitorpamplona.amethyst.commons.resources.new_long_form_post
import com.vitorpamplona.amethyst.commons.resources.publish
import com.vitorpamplona.amethyst.commons.resources.save
import com.vitorpamplona.amethyst.commons.resources.start_writing_article
import com.vitorpamplona.amethyst.commons.resources.tags_label
import com.vitorpamplona.amethyst.commons.resources.url_slug
import com.vitorpamplona.amethyst.commons.resources.url_slug_placeholder
import com.vitorpamplona.amethyst.commons.resources.your_article_title
import com.vitorpamplona.amethyst.commons.resources.zapraiser
import com.vitorpamplona.amethyst.commons.service.upload.ui.StrippingFailureDialog
import com.vitorpamplona.amethyst.commons.service.uploads.SelectedMedia
import com.vitorpamplona.amethyst.commons.ui.actions.uploads.GallerySelectSingle
import com.vitorpamplona.amethyst.commons.ui.components.ChipsInputField
import com.vitorpamplona.amethyst.commons.ui.components.FormFieldShape
import com.vitorpamplona.amethyst.commons.ui.components.FormFieldSpacing
import com.vitorpamplona.amethyst.commons.ui.components.FormProseField
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.LabeledField
import com.vitorpamplona.amethyst.commons.ui.components.MyAsyncImage
import com.vitorpamplona.amethyst.commons.ui.components.PlatformBackHandler
import com.vitorpamplona.amethyst.commons.ui.components.SpellCheckedOutlinedTextField
import com.vitorpamplona.amethyst.commons.ui.components.ThinPaddingTextField
import com.vitorpamplona.amethyst.commons.ui.components.keyboardVerticalScroll
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.insets.imePaddingSafe
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.ActionTopBar
import com.vitorpamplona.amethyst.commons.ui.note.creators.contentWarning.ContentSensitivityExplainer
import com.vitorpamplona.amethyst.commons.ui.note.creators.emojiSuggestions.WatchAndLoadMyEmojiList
import com.vitorpamplona.amethyst.commons.ui.note.creators.expiration.ExpirationDatePicker
import com.vitorpamplona.amethyst.commons.ui.note.creators.invoice.InvoiceRequest
import com.vitorpamplona.amethyst.commons.ui.note.creators.location.GeoHashPostSection
import com.vitorpamplona.amethyst.commons.ui.note.creators.messagefield.RefocusOn
import com.vitorpamplona.amethyst.commons.ui.note.creators.messagefield.rememberMediaMarkerField
import com.vitorpamplona.amethyst.commons.ui.note.creators.secretEmoji.SecretEmojiRequest
import com.vitorpamplona.amethyst.commons.ui.note.creators.toolbar.ComposerMediaTools
import com.vitorpamplona.amethyst.commons.ui.note.creators.toolbar.ComposerPostOptionTools
import com.vitorpamplona.amethyst.commons.ui.note.creators.toolbar.ComposerToolbar
import com.vitorpamplona.amethyst.commons.ui.note.creators.toolbar.ComposerToolsFormStartPadding
import com.vitorpamplona.amethyst.commons.ui.note.creators.toolbar.composerBody
import com.vitorpamplona.amethyst.commons.ui.note.creators.uploads.studio.AttachedMediaFailureBanner
import com.vitorpamplona.amethyst.commons.ui.note.creators.uploads.studio.AttachedMediaState
import com.vitorpamplona.amethyst.commons.ui.note.creators.uploads.studio.AttachedMediaStudioDialogs
import com.vitorpamplona.amethyst.commons.ui.note.creators.uploads.studio.rememberAttachedMediaBlocks
import com.vitorpamplona.amethyst.commons.ui.note.creators.userSuggestions.ShowUserSuggestionList
import com.vitorpamplona.amethyst.commons.ui.note.creators.zapraiser.ZapRaiserRequest
import com.vitorpamplona.amethyst.commons.ui.note.creators.zapsplits.ForwardZapTo
import com.vitorpamplona.amethyst.commons.ui.richtext.LocalRichTextPlatform
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.home.ObserveInboxRelayListAndDisplayIfNotFound
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.SettingsRow
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.text.MentionPreservingInputTransformation
import com.vitorpamplona.amethyst.commons.ui.text.onUiThread
import com.vitorpamplona.amethyst.commons.ui.theme.Size10dp
import com.vitorpamplona.amethyst.commons.ui.theme.Size5dp
import com.vitorpamplona.amethyst.commons.ui.theme.SuggestionListDefaultHeightPage
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.ui.theme.placeholderText
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import kotlinx.collections.immutable.persistentListOf

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LongFormPostScreen(
    draftId: HexKey? = null,
    versionId: HexKey? = null,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val postViewModel: LongFormPostViewModel = rememberViewModel { LongFormPostViewModel() }
    postViewModel.init(accountViewModel)

    LaunchedEffect(postViewModel, accountViewModel) {
        val draft = draftId?.let { LocalCache.getNoteIfExists(it) }
        val version = versionId?.let { LocalCache.getNoteIfExists(it) }
        postViewModel.load(draft, version)
        if (draftId == null && versionId == null) {
            postViewModel.applySignature()
        }
    }

    WatchAndLoadMyEmojiList(accountViewModel)

    StrippingFailureDialog(postViewModel.strippingFailureConfirmation)

    PlatformBackHandler {
        accountViewModel.launchSigner {
            postViewModel.sendDraftSync()
            onUiThread { postViewModel.cancel() }
        }
        nav.popBack()
    }

    Scaffold(
        topBar = {
            // A new version of an article already out is an edit: Save, as every other editor says.
            ActionTopBar(
                postRes = if (versionId != null) Res.string.save else Res.string.publish,
                titleRes = if (versionId != null) Res.string.edit_article else Res.string.new_long_form_post,
                isActive = postViewModel::canPost,
                onPost = {
                    accountViewModel.launchSigner {
                        // False when an attached file failed to upload: nothing was posted, so stay.
                        if (postViewModel.sendPostSync()) nav.popBack()
                    }
                },
                onCancel = {
                    accountViewModel.launchSigner {
                        postViewModel.sendDraftSync()
                        onUiThread { postViewModel.cancel() }
                    }
                    nav.popBack()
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
            MarkdownPostScreenBody(postViewModel, accountViewModel, nav)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun MarkdownPostScreenBody(
    postViewModel: LongFormPostViewModel,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val scrollState = rememberScrollState()
    Column(
        modifier = Modifier.fillMaxSize(),
    ) {
        ObserveInboxRelayListAndDisplayIfNotFound(accountViewModel, nav)

        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(
                        start = Size10dp,
                        end = Size10dp,
                    ).then(composerBody()),
        ) {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .keyboardVerticalScroll(scrollState, reverseScrolling = true),
            ) {
                // Banner image area
                BannerImageArea(
                    coverImageUrl = postViewModel.coverImageUrl,
                    isUploading = postViewModel.isUploadingCoverImage,
                    accountViewModel = accountViewModel,
                    onImageSelected = {
                        postViewModel.uploadCoverImage(it, accountViewModel.mediaUploader, onError = accountViewModel.toastManager::toast)
                    },
                    onClear = {
                        postViewModel.coverImageUrl = ""
                        postViewModel.draftTag.newVersion()
                    },
                )

                Spacer(modifier = Modifier.height(12.dp))

                // Title field — large, borderless
                SpellCheckedOutlinedTextField(
                    value = postViewModel.title,
                    onValueChange = {
                        postViewModel.title = it
                        postViewModel.draftTag.newVersion()
                    },
                    placeholder = {
                        Text(
                            text = stringRes(Res.string.your_article_title),
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.placeholderText,
                        )
                    },
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = Size10dp),
                    textStyle =
                        MaterialTheme.typography.headlineSmall.copy(
                            textDirection = TextDirection.Content,
                        ),
                    singleLine = true,
                    keyboardOptions =
                        KeyboardOptions.Default.copy(
                            capitalization = KeyboardCapitalization.Words,
                        ),
                    colors =
                        OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color.Transparent,
                            unfocusedBorderColor = Color.Transparent,
                        ),
                )

                // The article's details: summary, address and tags, in the form look.
                ArticleDetails(postViewModel)

                HorizontalDivider(modifier = Modifier.padding(vertical = Size5dp))

                // Edit / Preview tabs
                SecondaryTabRow(
                    selectedTabIndex = if (postViewModel.showPreview) 1 else 0,
                ) {
                    Tab(
                        selected = !postViewModel.showPreview,
                        onClick = { postViewModel.showPreview = false },
                        text = { Text(stringRes(Res.string.markdown_edit)) },
                    )
                    Tab(
                        selected = postViewModel.showPreview,
                        onClick = { postViewModel.showPreview = true },
                        text = { Text(stringRes(Res.string.markdown_preview)) },
                    )
                }

                if (postViewModel.showPreview) {
                    // The article as readers will see it: its title and summary, then the body with
                    // its emoji and attached files.
                    val backgroundColor = remember { mutableStateOf(Color.Transparent) }
                    val body = AttachedMediaState.stripMarkers(postViewModel.message.text.toString())
                    val previewTags by produceState(EmptyTagList, body) { value = postViewModel.previewTags() }
                    Column(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(Size10dp),
                    ) {
                        postViewModel.title.text.ifBlank { null }?.let {
                            Text(it, fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 4.dp))
                        }
                        postViewModel.summary.text.ifBlank { null }?.let {
                            Text(it, color = MaterialTheme.colorScheme.grayText, modifier = Modifier.padding(bottom = 8.dp))
                        }
                        LocalRichTextPlatform.current.Markdown(
                            content = body,
                            tags = previewTags,
                            canPreview = true,
                            quotesLeft = 1,
                            backgroundColor = backgroundColor,
                            callbackUri = null,
                            accountViewModel = accountViewModel,
                            nav = nav,
                        )
                    }
                } else {
                    // Markdown editor: the attached media drawn where it goes in the article.
                    val bodyFocus = remember { FocusRequester() }
                    RefocusOn(postViewModel.media.attachCount.takeIf { it > 0 }, bodyFocus)
                    val markers =
                        rememberMediaMarkerField(
                            postViewModel.message,
                            mediaBlocks = rememberAttachedMediaBlocks(postViewModel.media, accountViewModel.mediaUploader) { postViewModel.mediaUploadTracker.isUploading },
                        )
                    ThinPaddingTextField(
                        state = postViewModel.message,
                        onTextChanged = postViewModel::onMessageChanged,
                        onContentReceived = { uri, mimeType ->
                            postViewModel.selectImage(persistentListOf(SelectedMedia(uri, mimeType)))
                        },
                        inputTransformation = MentionPreservingInputTransformation,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = Size10dp, vertical = Size5dp)
                                .focusRequester(bodyFocus),
                        placeholder = {
                            Text(
                                text = stringRes(Res.string.start_writing_article),
                                color = MaterialTheme.colorScheme.placeholderText,
                            )
                        },
                        textStyle =
                            LocalTextStyle.current.copy(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 14.sp,
                                textDirection = TextDirection.Content,
                            ),
                        colors =
                            OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = Color.Transparent,
                                unfocusedBorderColor = Color.Transparent,
                            ),
                        spellCheck = true,
                        outputTransformation = markers.outputTransformation,
                        cursorBrush = markers.cursorBrush,
                        textOverlay = markers.textOverlay,
                        keyboardOptions =
                            KeyboardOptions.Default.copy(
                                capitalization = KeyboardCapitalization.Sentences,
                            ),
                    )
                }

                // Content warning section
                if (postViewModel.wantsToMarkAsSensitive) {
                    Row(
                        verticalAlignment = CenterVertically,
                        modifier = Modifier.padding(vertical = Size10dp, horizontal = Size10dp),
                    ) {
                        ContentSensitivityExplainer(
                            description = postViewModel.contentWarningDescription,
                            onDescriptionChange = { postViewModel.contentWarningDescription = it },
                        )
                    }
                }

                if (postViewModel.wantsExpirationDate) {
                    Row(
                        verticalAlignment = CenterVertically,
                        modifier = Modifier.padding(vertical = Size10dp, horizontal = Size10dp),
                    ) {
                        ExpirationDatePicker(postViewModel)
                    }
                }

                if (postViewModel.wantsToAddGeoHash) {
                    Row(
                        verticalAlignment = CenterVertically,
                        modifier = Modifier.padding(vertical = Size10dp, horizontal = Size10dp),
                    ) {
                        GeoHashPostSection(postViewModel) {
                            SettingsRow(
                                Res.string.geohash_exclusive,
                                Res.string.geohash_exclusive_explainer,
                            ) {
                                Switch(postViewModel.wantsExclusiveGeoPost, onCheckedChange = { postViewModel.wantsExclusiveGeoPost = it })
                            }
                        }
                    }
                }

                // Forward zap section
                if (postViewModel.wantsForwardZapTo) {
                    Row(
                        verticalAlignment = CenterVertically,
                        modifier = Modifier.padding(vertical = Size10dp, horizontal = Size10dp),
                    ) {
                        ForwardZapTo(postViewModel, accountViewModel)
                    }
                }

                // Image upload section
                AttachedMediaFailureBanner(
                    items = postViewModel.media.inOrder(),
                    modifier = Modifier.padding(horizontal = Size10dp),
                )

                AttachedMediaStudioDialogs(postViewModel.media, postViewModel.mediaUploadTracker.isUploading, accountViewModel)

                if (postViewModel.wantsInvoice) {
                    postViewModel.lnAddress()?.let { lud16 ->
                        Row(
                            verticalAlignment = CenterVertically,
                            modifier = Modifier.padding(vertical = Size10dp, horizontal = Size10dp),
                        ) {
                            InvoiceRequest(
                                lud16,
                                accountViewModel.account.userProfile(),
                                accountViewModel,
                                stringRes(id = Res.string.lightning_invoice),
                                stringRes(id = Res.string.lightning_create_and_add_invoice),
                                onNewInvoice = {
                                    postViewModel.insertAtCursor(it)
                                    postViewModel.wantsInvoice = false
                                },
                                onError = { title, message -> accountViewModel.toastManager.toast(title, message) },
                            )
                        }
                    }
                }

                if (postViewModel.wantsSecretEmoji) {
                    Row(
                        verticalAlignment = CenterVertically,
                        modifier = Modifier.padding(vertical = Size10dp, horizontal = Size10dp),
                    ) {
                        Column(Modifier.fillMaxWidth()) {
                            SecretEmojiRequest {
                                postViewModel.insertAtCursor(it)
                                postViewModel.wantsSecretEmoji = false
                            }
                        }
                    }
                }

                // Zap raiser section
                if (postViewModel.wantsZapRaiser && postViewModel.hasLnAddress()) {
                    Row(
                        verticalAlignment = CenterVertically,
                        modifier = Modifier.padding(vertical = Size10dp, horizontal = Size10dp),
                    ) {
                        ZapRaiserRequest(
                            stringRes(id = Res.string.zapraiser),
                            postViewModel,
                        )
                    }
                }
            }
        }

        // User suggestions
        postViewModel.userSuggestions?.let {
            ShowUserSuggestionList(
                it,
                postViewModel::autocompleteWithUser,
                accountViewModel,
                modifier = SuggestionListDefaultHeightPage,
            )
        }

        // Emoji suggestions
        postViewModel.emojiSuggestions?.let {
            ShowEmojiSuggestionList(
                it,
                postViewModel::autocompleteWithEmoji,
                postViewModel::autocompleteWithEmojiUrl,
                modifier = SuggestionListDefaultHeightPage,
            )
        }

        // Bottom action bar
        MarkdownBottomRowActions(postViewModel)
    }
}

@Composable
private fun BannerImageArea(
    coverImageUrl: String,
    isUploading: Boolean,
    accountViewModel: AccountViewModel,
    onImageSelected: (SelectedMedia) -> Unit,
    onClear: () -> Unit,
) {
    var showGallerySelect by remember { mutableStateOf(false) }
    if (showGallerySelect) {
        GallerySelectSingle(
            onImageUri = { media ->
                showGallerySelect = false
                if (media != null) {
                    onImageSelected(media)
                }
            },
        )
    }

    if (coverImageUrl.isNotBlank()) {
        // Show the uploaded banner image
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(200.dp)
                    .padding(horizontal = Size10dp, vertical = Size5dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { showGallerySelect = true },
        ) {
            MyAsyncImage(
                imageUrl = coverImageUrl,
                contentDescription = stringRes(Res.string.add_header_image),
                contentScale = ContentScale.Crop,
                mainImageModifier = Modifier.fillMaxSize(),
                loadedImageModifier = Modifier.fillMaxSize(),
                accountViewModel = accountViewModel,
                onLoadingBackground = null,
                onError = null,
            )
            // Close button to remove the image
            IconButton(
                onClick = onClear,
                modifier =
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp),
            ) {
                Icon(
                    MaterialSymbols.Close,
                    contentDescription = stringRes(Res.string.long_form_post_remove_header_image),
                    tint = Color.White,
                )
            }
        }
    } else {
        // A tonal tile in the form fields' fill: tap it to pick the banner.
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(160.dp)
                    .padding(horizontal = Size10dp, vertical = Size5dp)
                    .clip(FormFieldShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .clickable(enabled = !isUploading) { showGallerySelect = true },
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(
                    MaterialSymbols.AddPhotoAlternate,
                    contentDescription = null,
                    modifier = Modifier.size(40.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringRes(Res.string.add_header_image),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** Summary, URL slug and tags under the title: short labels above tonal fields, tags as chips. */
@Composable
private fun ArticleDetails(postViewModel: LongFormPostViewModel) {
    var tagInput by remember { mutableStateOf("") }

    fun commitTags() {
        val tags = postViewModel.tags
        val added =
            tagInput
                .split(',', ' ', '\n')
                .map { it.trim().lowercase() }
                .filter { it.isNotEmpty() && it !in tags }
                .distinct()
        if (added.isNotEmpty()) {
            postViewModel.tags = tags + added
            postViewModel.draftTag.newVersion()
        }
        tagInput = ""
    }

    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = Size10dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(FormFieldSpacing),
    ) {
        LabeledField(Res.string.article_summary) {
            FormProseField(
                value = postViewModel.summary,
                onValueChange = {
                    postViewModel.summary = it
                    postViewModel.draftTag.newVersion()
                },
                placeholder = stringRes(Res.string.article_description_placeholder),
                minLines = 2,
                maxLines = 4,
                textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
            )
        }

        LabeledField(Res.string.url_slug) {
            FormTextField(
                value = postViewModel.slug,
                onValueChange = {
                    postViewModel.slug = it
                    postViewModel.draftTag.newVersion()
                },
                placeholder = stringRes(Res.string.url_slug_placeholder),
                leadingIcon = MaterialSymbols.Link,
                // A published article keeps its address: a new slug would be a new article.
                enabled = !postViewModel.isEditing,
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, capitalization = KeyboardCapitalization.None, keyboardType = KeyboardType.Uri),
            )
        }

        LabeledField(Res.string.tags_label) {
            ChipsInputField(
                items = postViewModel.tags,
                draft = tagInput,
                onDraftChange = { tagInput = it },
                onCommit = { commitTags() },
                onRemove = {
                    postViewModel.tags = postViewModel.tags - it
                    postViewModel.draftTag.newVersion()
                },
                removeDescription = { stringRes(Res.string.long_form_post_remove_tag, it) },
                placeholder = stringRes(Res.string.add_a_tag),
                leadingIcon = MaterialSymbols.Tag,
            )
        }
    }
}

@Composable
private fun MarkdownBottomRowActions(postViewModel: LongFormPostViewModel) {
    ComposerToolbar(startPadding = ComposerToolsFormStartPadding) { _ ->
        ComposerMediaTools(postViewModel)
        ComposerPostOptionTools(postViewModel)
    }
}
