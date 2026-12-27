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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.podcasts.authoring

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbol
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.cancel
import com.vitorpamplona.amethyst.commons.resources.composer_section_details
import com.vitorpamplona.amethyst.commons.resources.media_seconds_suffix
import com.vitorpamplona.amethyst.commons.resources.podcast_cover_upload_cta
import com.vitorpamplona.amethyst.commons.resources.podcast_cover_upload_hint
import com.vitorpamplona.amethyst.commons.resources.podcast_edit_episode
import com.vitorpamplona.amethyst.commons.resources.podcast_episode_audio_picked
import com.vitorpamplona.amethyst.commons.resources.podcast_episode_audio_upload_cta
import com.vitorpamplona.amethyst.commons.resources.podcast_episode_audio_upload_hint
import com.vitorpamplona.amethyst.commons.resources.podcast_episode_audio_url_label
import com.vitorpamplona.amethyst.commons.resources.podcast_episode_audio_url_placeholder
import com.vitorpamplona.amethyst.commons.resources.podcast_episode_chapters_label
import com.vitorpamplona.amethyst.commons.resources.podcast_episode_delete
import com.vitorpamplona.amethyst.commons.resources.podcast_episode_delete_confirm
import com.vitorpamplona.amethyst.commons.resources.podcast_episode_more_details
import com.vitorpamplona.amethyst.commons.resources.podcast_episode_number_label
import com.vitorpamplona.amethyst.commons.resources.podcast_episode_season_label
import com.vitorpamplona.amethyst.commons.resources.podcast_episode_summary_label
import com.vitorpamplona.amethyst.commons.resources.podcast_episode_title_label
import com.vitorpamplona.amethyst.commons.resources.podcast_episode_title_placeholder
import com.vitorpamplona.amethyst.commons.resources.podcast_episode_topics_label
import com.vitorpamplona.amethyst.commons.resources.podcast_episode_topics_placeholder
import com.vitorpamplona.amethyst.commons.resources.podcast_episode_transcript_label
import com.vitorpamplona.amethyst.commons.resources.podcast_episode_video_label
import com.vitorpamplona.amethyst.commons.resources.podcast_new_episode
import com.vitorpamplona.amethyst.commons.resources.podcast_publishing_banner
import com.vitorpamplona.amethyst.commons.resources.publish
import com.vitorpamplona.amethyst.commons.resources.save
import com.vitorpamplona.amethyst.commons.resources.workout_duration
import com.vitorpamplona.amethyst.commons.service.upload.ui.StrippingFailureDialog
import com.vitorpamplona.amethyst.commons.service.uploads.SelectedMedia
import com.vitorpamplona.amethyst.commons.ui.actions.uploads.DocumentSelectSingle
import com.vitorpamplona.amethyst.commons.ui.actions.uploads.GallerySelectSingle
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.insets.imePaddingSafe
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.ActionTopBar
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerCardShape
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerFormColumn
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerLabeledTile
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerOptionBadge
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerOptionCard
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerOptionIcon
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerTextTile
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerTileSpacing
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.composerCardColor
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.music.CoverImagePicker
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.music.DeleteOutlinedButton
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.music.PickedMediaFileCard
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.music.UploadInProgressBanner
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.music.UploadPlaceholder
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import kotlinx.collections.immutable.persistentListOf
import org.jetbrains.compose.resources.StringResource

/**
 * Composer for a Podcasting-2.0 episode. Cover art + audio file upload at the top (or paste URLs),
 * the core fields (title, summary, duration), and a collapsible "More details" section for the
 * Podcasting-2.0 extras (season/number, video, transcript, chapters, topics). Create + edit + delete.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewPodcastEpisodeScreen(
    editDTag: String? = null,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val vm: NewPodcastEpisodeViewModel = rememberViewModel { NewPodcastEpisodeViewModel() }

    LaunchedEffect(accountViewModel) { vm.init(accountViewModel, editDTag) }

    StrippingFailureDialog(vm.strippingFailureConfirmation)

    var wantsToPickCover by remember { mutableStateOf(false) }
    if (wantsToPickCover) {
        GallerySelectSingle(
            onImageUri = { picked ->
                wantsToPickCover = false
                vm.setPickedCover(if (picked != null) persistentListOf(picked) else persistentListOf())
            },
        )
    }

    var wantsToPickAudio by remember { mutableStateOf(false) }
    if (wantsToPickAudio) {
        AudioFileSelect { picked ->
            wantsToPickAudio = false
            vm.setPickedAudio(picked) { accountViewModel.host.probeAudioFile(it) }
        }
    }

    val isBusy = vm.isSending.value

    LaunchedEffect(vm) { vm.completionEvents.collect { nav.popBack() } }

    Scaffold(
        topBar = {
            ActionTopBar(
                postRes = if (vm.isEditing) Res.string.save else Res.string.publish,
                titleRes = if (vm.isEditing) Res.string.podcast_edit_episode else Res.string.podcast_new_episode,
                onCancel = { nav.popBack() },
                isActive = { vm.isValid() && !isBusy },
                onPost = {
                    if (!vm.isValid() || isBusy) return@ActionTopBar
                    vm.saveAndPublish(accountViewModel)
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
            ComposerFormColumn {
                if (isBusy) UploadInProgressBanner(Res.string.podcast_publishing_banner)

                CoverImagePicker(
                    cover = vm.coverMedia.value,
                    existingUrl = vm.coverUrl.value,
                    onPick = { wantsToPickCover = true },
                    onDelete = { vm.clearPickedCover() },
                    accountViewModel = accountViewModel,
                    enabled = !isBusy,
                    ctaRes = Res.string.podcast_cover_upload_cta,
                    hintRes = Res.string.podcast_cover_upload_hint,
                )

                AudioFilePickerRow(
                    pickedName = vm.pickedAudioName.value,
                    onPick = { wantsToPickAudio = true },
                    onClear = { vm.clearPickedAudio() },
                    enabled = !isBusy,
                )

                ComposerOptionCard(icon = MaterialSymbols.Podcasts, title = stringRes(Res.string.composer_section_details)) {
                    ComposerLabeledTile(stringRes(Res.string.podcast_episode_title_label), isError = vm.title.value.isBlank()) {
                        ComposerTextTile(
                            value = vm.title.value,
                            onValueChange = { vm.title.value = it },
                            placeholder = stringRes(Res.string.podcast_episode_title_placeholder),
                            isError = vm.title.value.isBlank(),
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
                        )
                    }

                    ComposerLabeledTile(stringRes(Res.string.podcast_episode_summary_label)) {
                        ComposerTextTile(
                            value = vm.description.value,
                            onValueChange = { vm.description.value = it },
                            placeholder = "",
                            minLines = 4,
                            maxLines = 8,
                        )
                    }

                    ComposerLabeledTile(stringRes(Res.string.workout_duration)) {
                        DigitsField(vm.durationSeconds, placeholder = "1800", leadingIcon = MaterialSymbols.Timer, suffix = stringRes(Res.string.media_seconds_suffix))
                    }
                }

                MoreDetailsSection(vm, accountViewModel)

                if (vm.isEditing) {
                    DeleteEpisodeRow(vm = vm, onDeleted = { nav.popBack() }, accountViewModel = accountViewModel)
                }
            }
        }
    }
}

/**
 * The Podcasting-2.0 extras most episodes leave empty, folded: season and number, the video,
 * transcript and chapters links, topics, a pasted audio URL and the episode's own V4V split.
 */
@Composable
private fun MoreDetailsSection(
    vm: NewPodcastEpisodeViewModel,
    accountViewModel: AccountViewModel,
) {
    var showMore by rememberSaveable { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme

    // The V4V split is a section card of its own, so it opens under this one instead of inside it.
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(ComposerCardShape)
                    .background(composerCardColor()),
        ) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.Button) { showMore = !showMore }
                        .heightIn(min = 56.dp)
                        .padding(start = 12.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ComposerOptionBadge { ComposerOptionIcon(MaterialSymbols.Tune) }
                Text(
                    text = stringRes(Res.string.podcast_episode_more_details),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    symbol = if (showMore) MaterialSymbols.ExpandLess else MaterialSymbols.ExpandMore,
                    contentDescription = null,
                    tint = colors.onSurfaceVariant,
                )
            }

            AnimatedVisibility(
                visible = showMore,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                Column(
                    modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(ComposerTileSpacing),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(ComposerTileSpacing)) {
                        ComposerLabeledTile(stringRes(Res.string.podcast_episode_season_label), modifier = Modifier.weight(1f)) {
                            DigitsField(vm.season, placeholder = "1")
                        }
                        ComposerLabeledTile(stringRes(Res.string.podcast_episode_number_label), modifier = Modifier.weight(1f)) {
                            DigitsField(vm.episodeNumber, placeholder = "12")
                        }
                    }

                    UrlField(vm.videoUrl, Res.string.podcast_episode_video_label, MaterialSymbols.Videocam)
                    UrlField(vm.transcriptUrl, Res.string.podcast_episode_transcript_label, MaterialSymbols.ClosedCaption)
                    UrlField(vm.chaptersUrl, Res.string.podcast_episode_chapters_label, MaterialSymbols.FormatListNumbered)

                    ComposerLabeledTile(stringRes(Res.string.podcast_episode_topics_label)) {
                        ComposerTextTile(
                            value = vm.topics.value,
                            onValueChange = { vm.topics.value = it },
                            placeholder = stringRes(Res.string.podcast_episode_topics_placeholder),
                            prose = false,
                            leadingIcon = MaterialSymbols.Tag,
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, imeAction = ImeAction.Next),
                        )
                    }

                    ComposerLabeledTile(stringRes(Res.string.podcast_episode_audio_url_label)) {
                        ComposerTextTile(
                            value = vm.audioUrl.value,
                            onValueChange = { vm.audioUrl.value = it },
                            placeholder = stringRes(Res.string.podcast_episode_audio_url_placeholder),
                            prose = false,
                            leadingIcon = MaterialSymbols.Link,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                        )
                    }
                }
            }
        }

        // Episode-level V4V override; leave empty to inherit the show's split.
        AnimatedVisibility(
            visible = showMore,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            V4VSplitEditor(vm.splitEditor, accountViewModel)
        }
    }
}

/** A whole-number field (duration, season, episode #) that drops anything but digits. */
@Composable
private fun DigitsField(
    state: MutableState<String>,
    placeholder: String,
    leadingIcon: MaterialSymbol? = null,
    suffix: String? = null,
) {
    ComposerTextTile(
        value = state.value,
        onValueChange = { input -> state.value = input.filter { it.isDigit() } },
        placeholder = placeholder,
        prose = false,
        leadingIcon = leadingIcon,
        suffix = suffix,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
    )
}

@Composable
private fun UrlField(
    state: MutableState<String>,
    labelRes: StringResource,
    icon: MaterialSymbol,
) {
    ComposerLabeledTile(stringRes(labelRes)) {
        ComposerTextTile(
            value = state.value,
            onValueChange = { state.value = it },
            placeholder = "https://",
            prose = false,
            leadingIcon = icon,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
        )
    }
}

@Composable
private fun AudioFilePickerRow(
    pickedName: String?,
    onPick: () -> Unit,
    onClear: () -> Unit,
    enabled: Boolean,
) {
    if (pickedName != null) {
        PickedMediaFileCard(
            name = pickedName,
            status = stringRes(Res.string.podcast_episode_audio_picked),
            onPick = onPick,
            onClear = onClear,
            enabled = enabled,
        )
    } else {
        UploadPlaceholder(
            iconSymbol = MaterialSymbols.MusicNote,
            ctaRes = Res.string.podcast_episode_audio_upload_cta,
            hintRes = Res.string.podcast_episode_audio_upload_hint,
            onClick = onPick,
            aspectRatio = null,
            enabled = enabled,
        )
    }
}

// Single audio file via OpenDocument restricted to audio MIME types.
@Composable
private fun AudioFileSelect(onAudioPicked: (SelectedMedia?) -> Unit) = DocumentSelectSingle(listOf("audio/*"), onAudioPicked)

@Composable
private fun DeleteEpisodeRow(
    vm: NewPodcastEpisodeViewModel,
    onDeleted: () -> Unit,
    accountViewModel: AccountViewModel,
) {
    var confirming by rememberSaveable { mutableStateOf(false) }

    DeleteOutlinedButton(text = stringRes(Res.string.podcast_episode_delete), onClick = { confirming = true })

    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text(stringRes(Res.string.podcast_episode_delete)) },
            text = { Text(stringRes(Res.string.podcast_episode_delete_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    confirming = false
                    accountViewModel.launchSigner { if (vm.deleteLoaded()) onDeleted() }
                }) {
                    Text(text = stringRes(Res.string.podcast_episode_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirming = false }) { Text(stringRes(Res.string.cancel)) }
            },
        )
    }
}
