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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.music

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.cancel
import com.vitorpamplona.amethyst.commons.resources.edit_music_track
import com.vitorpamplona.amethyst.commons.resources.media_seconds_suffix
import com.vitorpamplona.amethyst.commons.resources.music_track_album_label
import com.vitorpamplona.amethyst.commons.resources.music_track_artist_label
import com.vitorpamplona.amethyst.commons.resources.music_track_artist_placeholder
import com.vitorpamplona.amethyst.commons.resources.music_track_audio_picked
import com.vitorpamplona.amethyst.commons.resources.music_track_audio_upload_cta
import com.vitorpamplona.amethyst.commons.resources.music_track_audio_upload_hint
import com.vitorpamplona.amethyst.commons.resources.music_track_cover_upload_cta
import com.vitorpamplona.amethyst.commons.resources.music_track_cover_upload_hint
import com.vitorpamplona.amethyst.commons.resources.music_track_delete
import com.vitorpamplona.amethyst.commons.resources.music_track_delete_confirm
import com.vitorpamplona.amethyst.commons.resources.music_track_description_label
import com.vitorpamplona.amethyst.commons.resources.music_track_title_label
import com.vitorpamplona.amethyst.commons.resources.music_track_title_placeholder
import com.vitorpamplona.amethyst.commons.resources.music_track_uploading_banner
import com.vitorpamplona.amethyst.commons.resources.new_music_track
import com.vitorpamplona.amethyst.commons.resources.publish
import com.vitorpamplona.amethyst.commons.resources.save
import com.vitorpamplona.amethyst.commons.resources.workout_duration
import com.vitorpamplona.amethyst.commons.service.upload.ui.StrippingFailureDialog
import com.vitorpamplona.amethyst.commons.service.uploads.SelectedMedia
import com.vitorpamplona.amethyst.commons.ui.actions.uploads.DocumentSelectSingle
import com.vitorpamplona.amethyst.commons.ui.actions.uploads.GallerySelectSingle
import com.vitorpamplona.amethyst.commons.ui.components.FormCard
import com.vitorpamplona.amethyst.commons.ui.components.FormControlRow
import com.vitorpamplona.amethyst.commons.ui.components.FormProseField
import com.vitorpamplona.amethyst.commons.ui.components.FormScreenColumn
import com.vitorpamplona.amethyst.commons.ui.components.FormSection
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.components.LabeledField
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.insets.imePaddingSafe
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.EmptyNav
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.ActionTopBar
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.ThemeComparisonColumn
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.amethyst.commons.viewmodels.mockAccountViewModel
import kotlinx.collections.immutable.persistentListOf

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewMusicTrackScreen(
    editDTag: String? = null,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val vm: NewMusicTrackViewModel = rememberViewModel { NewMusicTrackViewModel() }

    LaunchedEffect(accountViewModel) {
        vm.init(accountViewModel, editDTag)
    }

    StrippingFailureDialog(vm.strippingFailureConfirmation)

    var wantsToPickCover by remember { mutableStateOf(false) }
    if (wantsToPickCover) {
        GallerySelectSingle(
            onImageUri = { picked ->
                wantsToPickCover = false
                vm.setPickedCover(
                    if (picked != null) persistentListOf(picked) else persistentListOf(),
                )
            },
        )
    }

    var wantsToPickAudio by remember { mutableStateOf(false) }
    if (wantsToPickAudio) {
        AudioFileSelect(
            onAudioPicked = { picked ->
                wantsToPickAudio = false
                vm.setPickedAudio(picked) { accountViewModel.host.probeAudioFile(it) }
            },
        )
    }

    val isBusy = vm.isSending.value

    // The send coroutine lives on accountViewModel.viewModelScope so it survives the
    // screen, but the screen still owns the pop-back. Subscribe to the one-shot
    // completion flow: if the user is still here when the upload finishes, we pop back;
    // if they've already left, no one is listening and nothing happens here (the
    // launchSigner coroutine already wrote the cleared state + fired the toast).
    LaunchedEffect(vm) {
        vm.completionEvents.collect { nav.popBack() }
    }

    Scaffold(
        topBar = {
            ActionTopBar(
                postRes = if (vm.isEditing) Res.string.save else Res.string.publish,
                titleRes = if (vm.isEditing) Res.string.edit_music_track else Res.string.new_music_track,
                onCancel = { nav.popBack() },
                isActive = { vm.isValid() && !isBusy },
                onPost = {
                    if (!vm.isValid() || isBusy) return@ActionTopBar
                    vm.saveAndPublish(
                        accountViewModel = accountViewModel,
                    )
                },
            )
        },
    ) { pad ->
        // Order matters: apply Scaffold's PaddingValues (system-bar insets + topBar height),
        // then consumeWindowInsets so a later imePadding() only adds what's NOT already
        // covered by `pad`. Without consumeWindowInsets, imePadding double-counts the nav
        // bar inset (the IME inset includes it on Android 11+) and the bottom field is
        // pushed too far up when the keyboard opens.
        Surface(
            modifier =
                Modifier
                    .padding(pad)
                    .consumeWindowInsets(pad)
                    .imePaddingSafe(),
        ) {
            FormScreenColumn {
                // Inline send banner — only shown while the upload+publish is in flight. Both
                // the cover and the audio remain visible in their tiles for the whole operation
                // (so the user doesn't think one phase is done while the other is still running),
                // and the banner gives clear top-of-screen feedback that something IS happening.
                if (isBusy) UploadInProgressBanner(Res.string.music_track_uploading_banner)

                CoverImagePicker(
                    cover = vm.coverMedia.value,
                    existingUrl = vm.coverUrl.value,
                    onPick = { wantsToPickCover = true },
                    onDelete = { vm.clearPickedCover() },
                    accountViewModel = accountViewModel,
                    enabled = !isBusy,
                    ctaRes = Res.string.music_track_cover_upload_cta,
                    hintRes = Res.string.music_track_cover_upload_hint,
                )

                AudioFilePicker(
                    vm = vm,
                    onPick = { wantsToPickAudio = true },
                    enabled = !isBusy,
                )

                // No audio-URL or cover-URL text fields: the upload tiles above are the single
                // source of truth for both. When editing an existing track the ViewModel still
                // threads the previous `image` / `url` through to MusicTrackEvent.edit, so we
                // don't drop them on save when the user keeps the existing files.
                FormSection {
                    LabeledField(Res.string.music_track_title_label) {
                        FormProseField(
                            value = vm.title.value,
                            onValueChange = { vm.title.value = it },
                            placeholder = stringRes(Res.string.music_track_title_placeholder),
                            minLines = 1,
                            maxLines = 1,
                            isError = vm.title.value.isBlank(),
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
                        )
                    }

                    LabeledField(Res.string.music_track_artist_label) {
                        FormTextField(
                            value = vm.artist.value,
                            onValueChange = { vm.artist.value = it },
                            placeholder = stringRes(Res.string.music_track_artist_placeholder),
                            leadingIcon = MaterialSymbols.Person,
                            isError = vm.artist.value.isBlank(),
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
                        )
                    }

                    LabeledField(Res.string.music_track_album_label) {
                        FormTextField(
                            value = vm.album.value,
                            onValueChange = { vm.album.value = it },
                            leadingIcon = MaterialSymbols.Collections,
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
                        )
                    }

                    LabeledField(Res.string.workout_duration) {
                        FormTextField(
                            value = vm.durationSeconds.value,
                            onValueChange = { input -> vm.durationSeconds.value = input.filter { it.isDigit() } },
                            placeholder = "215",
                            leadingIcon = MaterialSymbols.Timer,
                            suffix = stringRes(Res.string.media_seconds_suffix),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                        )
                    }

                    LabeledField(Res.string.music_track_description_label) {
                        FormProseField(
                            value = vm.description.value,
                            onValueChange = { vm.description.value = it },
                            minLines = 4,
                        )
                    }
                }

                if (vm.isEditing) {
                    DeleteMusicTrackRow(
                        vm = vm,
                        onDeleted = { nav.popBack() },
                        accountViewModel = accountViewModel,
                    )
                }
            }
        }
    }
}

@Composable
private fun AudioFilePicker(
    vm: NewMusicTrackViewModel,
    onPick: () -> Unit,
    enabled: Boolean,
) {
    val pickedName = vm.pickedAudioName.value
    if (pickedName != null) {
        PickedMediaFileCard(
            name = pickedName,
            status = stringRes(Res.string.music_track_audio_picked),
            onPick = onPick,
            onClear = { vm.clearPickedAudio() },
            enabled = enabled,
        )
    } else {
        UploadPlaceholder(
            iconSymbol = MaterialSymbols.MusicNote,
            ctaRes = Res.string.music_track_audio_upload_cta,
            hintRes = Res.string.music_track_audio_upload_hint,
            onClick = onPick,
            aspectRatio = null,
            enabled = enabled,
        )
    }
}

/**
 * A picked audio (or video) file waiting to upload, in the form look: a tonal card with a music
 * tile, the file [name] over its [status], and a cancel button. Tapping the card picks another file.
 * Shared by the music track and podcast episode / trailer composers.
 */
@Composable
internal fun PickedMediaFileCard(
    name: String,
    status: String,
    onPick: () -> Unit,
    onClear: () -> Unit,
    enabled: Boolean,
) {
    FormCard {
        FormControlRow(
            title = name,
            subtitle = status,
            icon = MaterialSymbols.MusicNote,
            modifier = if (enabled) Modifier.clickable(onClick = onPick) else Modifier,
        ) {
            if (enabled) {
                TextButton(onClick = onClear) { Text(stringRes(Res.string.cancel)) }
            }
        }
    }
}

/** A full-width outlined button in the error color, for a composer's delete action. */
@Composable
internal fun DeleteOutlinedButton(
    text: String,
    onClick: () -> Unit,
) {
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f)),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
    ) {
        Icon(symbol = MaterialSymbols.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
        Text(text = text, modifier = Modifier.padding(start = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// Single-file audio picker using OpenDocument restricted to audio MIME types. We don't
// reuse the shared FileSelect because that one also accepts application/pdf, which would
// let the user pick a PDF and try to publish it as a track — not what this screen is for.
@Composable
private fun AudioFileSelect(onAudioPicked: (SelectedMedia?) -> Unit) = DocumentSelectSingle(listOf("audio/*"), onAudioPicked)

@Composable
private fun DeleteMusicTrackRow(
    vm: NewMusicTrackViewModel,
    onDeleted: () -> Unit,
    accountViewModel: AccountViewModel,
) {
    var confirming by rememberSaveable { mutableStateOf(false) }

    DeleteOutlinedButton(text = stringRes(Res.string.music_track_delete), onClick = { confirming = true })

    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text(stringRes(Res.string.music_track_delete)) },
            text = { Text(stringRes(Res.string.music_track_delete_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    confirming = false
                    accountViewModel.launchSigner {
                        if (vm.deleteLoaded()) onDeleted()
                    }
                }) {
                    Text(
                        text = stringRes(Res.string.music_track_delete),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { confirming = false }) {
                    Text(stringRes(Res.string.cancel))
                }
            },
        )
    }
}

@Preview
@Composable
private fun NewMusicTrackScreenPreview() {
    ThemeComparisonColumn {
        NewMusicTrackScreen(
            editDTag = null,
            accountViewModel = mockAccountViewModel(),
            nav = EmptyNav(),
        )
    }
}
