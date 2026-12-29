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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.gitRepo

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.drawing.ui.DrawingButton
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.EmptyTagList
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.nip34Git.title.GitItemTitles
import com.vitorpamplona.amethyst.commons.nip34Git.ui.GitShape
import com.vitorpamplona.amethyst.commons.nip34Git.ui.gitMetaStyle
import com.vitorpamplona.amethyst.commons.nip34Git.ui.gitPalette
import com.vitorpamplona.amethyst.commons.nip34Git.ui.observeGitRepositoryActivity
import com.vitorpamplona.amethyst.commons.relayClient.event.observeNoteEvent
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.git_new_issue_add_label
import com.vitorpamplona.amethyst.commons.resources.git_new_issue_body_hint
import com.vitorpamplona.amethyst.commons.resources.git_new_issue_create
import com.vitorpamplona.amethyst.commons.resources.git_new_issue_labels
import com.vitorpamplona.amethyst.commons.resources.git_new_issue_labels_hint
import com.vitorpamplona.amethyst.commons.resources.git_new_issue_nothing_to_preview
import com.vitorpamplona.amethyst.commons.resources.git_new_issue_preview
import com.vitorpamplona.amethyst.commons.resources.git_new_issue_subject
import com.vitorpamplona.amethyst.commons.resources.git_new_issue_title
import com.vitorpamplona.amethyst.commons.resources.git_new_issue_write
import com.vitorpamplona.amethyst.commons.service.upload.ui.StrippingFailureDialog
import com.vitorpamplona.amethyst.commons.ui.actions.uploads.SelectFromGallery
import com.vitorpamplona.amethyst.commons.ui.components.FormFieldShape
import com.vitorpamplona.amethyst.commons.ui.components.FormProseField
import com.vitorpamplona.amethyst.commons.ui.components.FormScreenPadding
import com.vitorpamplona.amethyst.commons.ui.components.FormSection
import com.vitorpamplona.amethyst.commons.ui.components.FormSectionSpacing
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.OutlinedThinPaddingTextField
import com.vitorpamplona.amethyst.commons.ui.components.PlatformBackHandler
import com.vitorpamplona.amethyst.commons.ui.components.RichTextViewer
import com.vitorpamplona.amethyst.commons.ui.components.blockInteractions
import com.vitorpamplona.amethyst.commons.ui.components.keyboardVerticalScroll
import com.vitorpamplona.amethyst.commons.ui.components.refuseFocus
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.layouts.DisappearingScaffold
import com.vitorpamplona.amethyst.commons.ui.layouts.LocalDisappearingScaffoldPadding
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.HoldOpenWhile
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.ShorterTopAppBar
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.TitleIconModifier
import com.vitorpamplona.amethyst.commons.ui.note.ArrowBackIcon
import com.vitorpamplona.amethyst.commons.ui.note.LoadAddressableNote
import com.vitorpamplona.amethyst.commons.ui.note.creators.messagefield.RefocusOn
import com.vitorpamplona.amethyst.commons.ui.note.creators.messagefield.rememberMediaMarkerField
import com.vitorpamplona.amethyst.commons.ui.note.creators.uploads.studio.AttachedMediaFailureBanner
import com.vitorpamplona.amethyst.commons.ui.note.creators.uploads.studio.AttachedMediaState
import com.vitorpamplona.amethyst.commons.ui.note.creators.uploads.studio.AttachedMediaStudioDialogs
import com.vitorpamplona.amethyst.commons.ui.note.creators.uploads.studio.rememberAttachedMediaBlocks
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.text.MentionPreservingInputTransformation
import com.vitorpamplona.amethyst.commons.ui.theme.DividerThickness
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip34Git.issue.GitIssueEvent
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent
import kotlinx.coroutines.flow.drop

@Composable
fun GitNewIssueScreen(
    address: Address,
    draftId: HexKey?,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    LoadAddressableNote(address) { note ->
        note?.let { GitNewIssueForm(it, draftId, accountViewModel, nav) }
    }
}

/**
 * Full-screen "New issue" composer, laid out as a forge's: the title on its own, the description in
 * a tonal box with Write / Preview tabs and the attach buttons in its header, and labels picked
 * from the ones the repository already uses (or typed). On submit it builds a NIP-34 issue
 * addressed to [repoNote], signs it with the account signer and broadcasts it, then returns to
 * the issues list. What is typed is kept as a NIP-37 draft until then, as in the other composers;
 * [draftId] opens one.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun GitNewIssueForm(
    repoNote: AddressableNote,
    draftId: HexKey?,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val viewModel: GitNewIssueViewModel = rememberViewModel { GitNewIssueViewModel() }
    viewModel.init(accountViewModel, repoNote)
    val repoEvent by observeNoteEvent<GitRepositoryEvent>(repoNote, accountViewModel)
    val focusManager = LocalFocusManager.current

    LaunchedEffect(viewModel, draftId) {
        draftId?.let { LocalCache.getNoteIfExists(it) }?.let(viewModel::load)
    }

    LaunchedEffect(viewModel) {
        snapshotFlow { viewModel.typed() }.drop(1).collect { viewModel.draftTag.newVersion() }
    }

    val onClose: () -> Unit = {
        // Does nothing while sending: the text has nowhere else to go if the signer refuses it.
        if (!viewModel.isSending) {
            // On the account's scope, so it is not cancelled when this screen goes.
            if (!viewModel.isSent) accountViewModel.launchSigner { viewModel.sendDraftSync() }
            nav.popBack()
        }
    }

    PlatformBackHandler(onBack = onClose)
    HoldOpenWhile(viewModel) { viewModel.isSending }

    DisappearingScaffold(
        isInvertedLayout = false,
        topBar = {
            ShorterTopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = repoEvent?.name() ?: repoNote.dTag(),
                            color = MaterialTheme.colorScheme.grayText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Text(text = " / ", color = MaterialTheme.colorScheme.grayText, maxLines = 1)
                        Text(text = stringRes(Res.string.git_new_issue_title), fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                },
                navigationIcon = {
                    Row(TitleIconModifier, verticalAlignment = Alignment.CenterVertically) {
                        if (nav.canPop()) {
                            IconButton(onClick = onClose, enabled = !viewModel.isSending) { ArrowBackIcon() }
                        }
                    }
                },
                actions = {
                    Button(
                        // The issue names the repository's announcement, which a cold open still has to load.
                        enabled = viewModel.canSend() && repoEvent != null,
                        onClick = {
                            focusManager.clearFocus()
                            viewModel.create(onSent = { nav.popBack() })
                        },
                        shape = GitShape,
                        colors = ButtonDefaults.buttonColors(containerColor = gitPalette().open, contentColor = Color.White),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                        modifier = Modifier.padding(end = 10.dp).height(34.dp),
                    ) {
                        if (viewModel.isSending) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Text(stringRes(Res.string.git_new_issue_create), style = MaterialTheme.typography.labelLarge)
                        }
                    }
                },
            )
        },
        accountViewModel = accountViewModel,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .keyboardVerticalScroll(rememberScrollState())
                    .padding(LocalDisappearingScaffoldPadding.current)
                    .padding(FormScreenPadding)
                    .then(if (viewModel.isSending || viewModel.isLoading) Modifier.blockInteractions().refuseFocus() else Modifier),
            verticalArrangement = Arrangement.spacedBy(FormSectionSpacing),
        ) {
            // What the issue is: its title, then the description with its attachments.
            FormSection {
                FormProseField(
                    value = viewModel.subject,
                    onValueChange = { viewModel.subject = it },
                    placeholder = stringRes(Res.string.git_new_issue_subject),
                    minLines = 1,
                    maxLines = 1,
                    textStyle = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                )

                DescriptionBox(viewModel, accountViewModel, nav)

                AttachedMediaFailureBanner(viewModel.media.inOrder())

                AttachedMediaStudioDialogs(viewModel.media, viewModel.mediaUploadTracker.isUploading, accountViewModel)
            }

            LabelPicker(repoNote, viewModel)
        }
    }

    StrippingFailureDialog(viewModel.strippingFailureConfirmation)
}

/**
 * The description in a tonal box in the form fields' fill: Write / Preview tabs and the attach
 * buttons in its header, then the text or its rendering.
 */
@Composable
private fun DescriptionBox(
    viewModel: GitNewIssueViewModel,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    var preview by rememberSaveable { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(FormFieldShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(start = 6.dp, end = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EditorTab(stringRes(Res.string.git_new_issue_write), selected = !preview) { preview = false }
            EditorTab(stringRes(Res.string.git_new_issue_preview), selected = preview) { preview = true }
            Spacer(Modifier.weight(1f))
            // Pictures and videos of the problem: uploaded, linked in the body, and described by
            // an imeta tag on the issue, as in a comment.
            SelectFromGallery(
                // The files show their upload on their cards: this spins only for a drawing.
                isUploading = viewModel.mediaUploadTracker.isUploadingDrawing,
                enabled = !viewModel.mediaUploadTracker.isUploading,
                tint = MaterialTheme.colorScheme.grayText,
                modifier = Modifier,
            ) {
                viewModel.selectMedia(it)
            }
            DrawingButton(accountViewModel, enabled = !viewModel.mediaUploadTracker.isUploading) { drawing, alt ->
                viewModel.uploadDrawing(drawing, alt, accountViewModel.toastManager::toast, accountViewModel.mediaUploader)
            }
        }
        HorizontalDivider(thickness = DividerThickness, color = MaterialTheme.colorScheme.outlineVariant)

        if (preview) {
            Box(Modifier.fillMaxWidth().heightIn(min = 168.dp).padding(14.dp)) {
                if (viewModel.body.text.isBlank()) {
                    Text(stringRes(Res.string.git_new_issue_nothing_to_preview), style = gitMetaStyle())
                } else {
                    val background = MaterialTheme.colorScheme.surfaceContainerHigh
                    val backgroundColor = remember { mutableStateOf(background) }
                    RichTextViewer(
                        content = AttachedMediaState.stripMarkers(viewModel.body.text.toString()),
                        canPreview = true,
                        quotesLeft = 1,
                        modifier = Modifier.fillMaxWidth(),
                        tags = EmptyTagList,
                        backgroundColor = backgroundColor,
                        accountViewModel = accountViewModel,
                        nav = nav,
                    )
                }
            }
        } else {
            val bodyFocus = remember { FocusRequester() }
            RefocusOn(viewModel.media.attachCount.takeIf { it > 0 }, bodyFocus)
            val markers =
                rememberMediaMarkerField(
                    viewModel.body,
                    mediaBlocks = rememberAttachedMediaBlocks(viewModel.media, accountViewModel.mediaUploader) { viewModel.mediaUploadTracker.isUploading },
                )
            OutlinedThinPaddingTextField(
                state = viewModel.body,
                inputTransformation = MentionPreservingInputTransformation,
                outputTransformation = markers.outputTransformation,
                cursorBrush = markers.cursorBrush,
                textOverlay = markers.textOverlay,
                spellCheck = true,
                placeholder = { Text(stringRes(Res.string.git_new_issue_body_hint)) },
                minLines = 8,
                colors = borderlessFieldColors(),
                modifier = Modifier.fillMaxWidth().focusRequester(bodyFocus),
            )
        }
    }
}

@Composable
private fun EditorTab(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier.clip(GitShape).clickable(onClick = onClick).padding(horizontal = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.grayText,
            modifier = Modifier.padding(vertical = 10.dp),
        )
        Box(
            Modifier
                .height(2.dp)
                .width(28.dp)
                .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent),
        )
    }
}

/**
 * Labels as tags to tick: the ones the repository's issues already carry, most used first, then
 * any typed in the field below. Picking from the repository's own set keeps "bug" from arriving
 * as "Bug", "bugs" and "type:bug".
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LabelPicker(
    repoNote: AddressableNote,
    viewModel: GitNewIssueViewModel,
) {
    // Recomputed as the repository's items arrive, so a cold open still fills in.
    val activity = observeGitRepositoryActivity(repoNote.dTag())
    val known =
        remember(repoNote, activity) {
            val counts = HashMap<String, Int>()
            LocalCache.getGitRepositoryIfExists(repoNote.dTag())?.items?.filterIntoSet { _, note -> note.event is GitIssueEvent }?.forEach { note ->
                GitItemTitles.labelsOf(note).forEach { counts[it] = (counts[it] ?: 0) + 1 }
            }
            counts.entries
                .sortedByDescending { it.value }
                .take(16)
                .map { it.key }
        }
    val selected = parseLabels(viewModel.labels)

    fun setLabels(labels: List<String>) {
        viewModel.labels = labels.joinToString(", ")
    }

    fun addTyped() {
        val more = parseLabels(viewModel.typedLabel)
        if (more.isNotEmpty()) setLabels((selected + more).distinct())
        viewModel.typedLabel = ""
    }

    FormSection(Res.string.git_new_issue_labels) {
        val shown = (known + selected).distinct()
        if (shown.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                shown.forEach { label ->
                    val on = label in selected
                    LabelToggle(label, on) { setLabels(if (on) selected - label else selected + label) }
                }
            }
        }
        FormTextField(
            value = viewModel.typedLabel,
            onValueChange = { viewModel.typedLabel = it },
            placeholder = stringRes(Res.string.git_new_issue_labels_hint),
            leadingIcon = MaterialSymbols.AutoMirrored.Label,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { addTyped() }),
            trailingIcon =
                if (viewModel.typedLabel.isNotBlank()) {
                    {
                        IconButton(onClick = { addTyped() }) {
                            Icon(MaterialSymbols.Add, contentDescription = stringRes(Res.string.git_new_issue_add_label), tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                } else {
                    null
                },
        )
    }
}

@Composable
private fun LabelToggle(
    label: String,
    on: Boolean,
    onClick: () -> Unit,
) {
    FilterChip(
        selected = on,
        onClick = onClick,
        label = { Text(label, maxLines = 1) },
        leadingIcon = if (on) ({ Icon(MaterialSymbols.Check, contentDescription = null, modifier = Modifier.size(18.dp)) }) else null,
        shape = RoundedCornerShape(50),
    )
}

/** For a field inside the tonal description box: no fill or border of its own. */
@Composable
private fun borderlessFieldColors() =
    OutlinedTextFieldDefaults.colors(
        unfocusedBorderColor = Color.Transparent,
        focusedBorderColor = Color.Transparent,
        unfocusedContainerColor = Color.Transparent,
        focusedContainerColor = Color.Transparent,
    )
