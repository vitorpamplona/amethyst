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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.calendars.create

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.calendars.create.NewCalendarEventViewModel
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.calendar_event_all_day
import com.vitorpamplona.amethyst.commons.resources.calendar_event_all_day_locked
import com.vitorpamplona.amethyst.commons.resources.calendar_event_end
import com.vitorpamplona.amethyst.commons.resources.calendar_event_end_before_start
import com.vitorpamplona.amethyst.commons.resources.calendar_event_image
import com.vitorpamplona.amethyst.commons.resources.calendar_event_image_upload_failed
import com.vitorpamplona.amethyst.commons.resources.calendar_event_image_upload_failed_body
import com.vitorpamplona.amethyst.commons.resources.calendar_event_invalid
import com.vitorpamplona.amethyst.commons.resources.calendar_event_location
import com.vitorpamplona.amethyst.commons.resources.calendar_event_participant_input
import com.vitorpamplona.amethyst.commons.resources.calendar_event_participant_remove
import com.vitorpamplona.amethyst.commons.resources.calendar_event_participants_section
import com.vitorpamplona.amethyst.commons.resources.calendar_event_pick_date
import com.vitorpamplona.amethyst.commons.resources.calendar_event_pick_image
import com.vitorpamplona.amethyst.commons.resources.calendar_event_start
import com.vitorpamplona.amethyst.commons.resources.calendar_event_summary
import com.vitorpamplona.amethyst.commons.resources.calendar_event_title
import com.vitorpamplona.amethyst.commons.resources.calendar_time_zone
import com.vitorpamplona.amethyst.commons.resources.edit_calendar_event
import com.vitorpamplona.amethyst.commons.resources.feed_group_hashtags
import com.vitorpamplona.amethyst.commons.resources.new_calendar_event
import com.vitorpamplona.amethyst.commons.resources.publish
import com.vitorpamplona.amethyst.commons.resources.save
import com.vitorpamplona.amethyst.commons.ui.actions.uploads.GallerySelectSingle
import com.vitorpamplona.amethyst.commons.ui.components.FormCard
import com.vitorpamplona.amethyst.commons.ui.components.FormDivider
import com.vitorpamplona.amethyst.commons.ui.components.FormProseField
import com.vitorpamplona.amethyst.commons.ui.components.FormScreenColumn
import com.vitorpamplona.amethyst.commons.ui.components.FormSection
import com.vitorpamplona.amethyst.commons.ui.components.FormSwitchRow
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.LabeledField
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.insets.imePaddingSafe
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.ActionTopBar
import com.vitorpamplona.amethyst.commons.ui.note.ClickableUserPicture
import com.vitorpamplona.amethyst.commons.ui.note.LoadUser
import com.vitorpamplona.amethyst.commons.ui.note.UsernameDisplay
import com.vitorpamplona.amethyst.commons.ui.note.creators.userSuggestions.ShowUserSuggestionList
import com.vitorpamplona.amethyst.commons.ui.note.creators.userSuggestions.UserSuggestionState
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.Size30dp
import com.vitorpamplona.amethyst.commons.ui.theme.SuggestionListDefaultHeightChat
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import kotlinx.coroutines.launch

/**
 * Creates or edits a NIP-52 appointment, in four groups: the title; when (all-day switch, start,
 * end); the details (location, summary, cover image, hashtags); and the participants.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewCalendarEventScreen(
    nav: INav,
    accountViewModel: AccountViewModel,
    editKind: Int? = null,
    editPubKeyHex: String? = null,
    editDTag: String? = null,
) {
    val vm: NewCalendarEventViewModel = rememberViewModel { NewCalendarEventViewModel() }
    vm.init(accountViewModel.account)
    if (editKind != null && editPubKeyHex != null && editDTag != null) {
        // loadForEdit is idempotent across recompositions; safe to call from the composable body.
        vm.loadForEdit(accountViewModel.account, editKind, editPubKeyHex, editDTag)
    }

    Scaffold(
        topBar = {
            ActionTopBar(
                postRes = if (vm.isEditing) Res.string.save else Res.string.publish,
                titleRes = if (vm.isEditing) Res.string.edit_calendar_event else Res.string.new_calendar_event,
                // Not while the cover is still uploading (the event would go out without it) or a publish is running.
                isActive = { vm.isValid() && vm.isEndAfterStart() && !vm.isUploadingImage.value && !vm.isPublishing.value },
                onCancel = { nav.popBack() },
                onPost = {
                    accountViewModel.launchSigner {
                        if (vm.publish()) {
                            nav.popBack()
                        }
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
            FormScreenColumn {
                FormSection {
                    LabeledField(
                        label = Res.string.calendar_event_title,
                        // "Title and start are required.": a quiet hint until both are in.
                        helper = if (!vm.isValid()) stringRes(Res.string.calendar_event_invalid) else null,
                    ) {
                        FormProseField(
                            value = vm.title.value,
                            onValueChange = { vm.title.value = it },
                            minLines = 1,
                            maxLines = 1,
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                        )
                    }
                }

                WhenSection(vm)

                FormSection {
                    LabeledField(Res.string.calendar_event_location) {
                        FormTextField(
                            value = vm.location.value,
                            onValueChange = { vm.location.value = it },
                            leadingIcon = MaterialSymbols.LocationOn,
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                        )
                    }

                    LabeledField(Res.string.calendar_event_summary) {
                        FormProseField(
                            value = vm.summary.value,
                            onValueChange = { vm.summary.value = it },
                            minLines = 3,
                        )
                    }

                    ImageField(vm = vm, accountViewModel = accountViewModel)

                    LabeledField(Res.string.feed_group_hashtags) {
                        FormTextField(
                            value = vm.hashtags.value,
                            onValueChange = { vm.hashtags.value = it },
                            // Stored comma-separated; the example shows the shape.
                            placeholder = "nostr, meetup",
                            leadingIcon = MaterialSymbols.Tag,
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
                        )
                    }
                }

                ParticipantsSection(vm = vm, accountViewModel = accountViewModel)
            }
        }
    }
}

@Composable
private fun WhenSection(vm: NewCalendarEventViewModel) {
    val isAllDay by vm.isAllDay

    FormSection {
        FormCard {
            FormSwitchRow(
                title = stringRes(Res.string.calendar_event_all_day),
                // Toggling all-day mid-edit would mean a different event kind (31922 vs 31923)
                // and a different addressable, leaving the original event live as a stale copy.
                // The user can delete the appointment and re-create if they want to change kind.
                subtitle = if (vm.isEditing) stringRes(Res.string.calendar_event_all_day_locked) else null,
                icon = MaterialSymbols.Schedule,
                checked = isAllDay,
                onCheckedChange = { vm.isAllDay.value = it },
                enabled = !vm.isEditing,
            )
        }

        val zones by vm.zones
        val startZone = zones.startClock.zoneId?.takeIf { !isAllDay }
        val endZone = zones.endClock.zoneId?.takeIf { !isAllDay }

        LabeledField(
            label = Res.string.calendar_event_start,
            helper = startZone?.let { stringRes(Res.string.calendar_time_zone, it) },
        ) {
            CalendarDateTimePickerButton(
                unixSeconds = vm.startSeconds.value,
                placeholder = stringRes(Res.string.calendar_event_pick_date),
                includeTime = !isAllDay,
                onChange = { vm.startSeconds.value = it },
                clock = zones.startClock,
            )
        }

        val endBeforeStart = !vm.isEndAfterStart()
        LabeledField(
            label = Res.string.calendar_event_end,
            helper =
                if (endBeforeStart) {
                    stringRes(Res.string.calendar_event_end_before_start)
                } else {
                    endZone?.let { stringRes(Res.string.calendar_time_zone, it) }
                },
            isError = endBeforeStart,
        ) {
            CalendarDateTimePickerButton(
                unixSeconds = vm.endSeconds.value,
                placeholder = stringRes(Res.string.calendar_event_pick_date),
                includeTime = !isAllDay,
                onChange = { vm.endSeconds.value = it },
                clock = zones.endClock,
            )
        }
    }
}

/**
 * URL field with a gallery button at its end. Picking an image hands it to
 * [NewCalendarEventViewModel.uploadAndSetImage], which sends it to the user's configured file
 * server (Blossom / NIP-96) and writes the resulting URL into [vm.imageUrl]. A small progress
 * indicator replaces the button during the upload.
 */
@Composable
private fun ImageField(
    vm: NewCalendarEventViewModel,
    accountViewModel: AccountViewModel,
) {
    val scope = rememberCoroutineScope()
    var pickImage by remember { mutableStateOf(false) }
    if (pickImage) {
        GallerySelectSingle(imagesOnly = true) { media ->
            pickImage = false
            if (media == null) return@GallerySelectSingle
            scope.launch {
                val ok = vm.uploadAndSetImage(media.uri, media.mimeType, accountViewModel.mediaUploader)
                if (!ok) {
                    accountViewModel.toastManager.toast(
                        Res.string.calendar_event_image_upload_failed,
                        Res.string.calendar_event_image_upload_failed_body,
                    )
                }
            }
        }
    }

    LabeledField(Res.string.calendar_event_image) {
        FormTextField(
            value = vm.imageUrl.value,
            onValueChange = { vm.imageUrl.value = it },
            placeholder = "https://",
            leadingIcon = MaterialSymbols.Image,
            enabled = !vm.isUploadingImage.value,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            trailingIcon = {
                if (vm.isUploadingImage.value) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                } else {
                    IconButton(onClick = { pickImage = true }) {
                        Icon(
                            symbol = MaterialSymbols.AddPhotoAlternate,
                            contentDescription = stringRes(Res.string.calendar_event_pick_image),
                            modifier = Modifier.size(22.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            },
        )
    }
}

/**
 * Participant picker: type a name, npub, hex or NIP-05 and pick from the live matches below the
 * field (the same suggestion machinery the badge-award, DM and new-post screens use). The picked
 * participants sit in a card, each with a remove button.
 */
@Composable
private fun ParticipantsSection(
    vm: NewCalendarEventViewModel,
    accountViewModel: AccountViewModel,
) {
    val userSuggestions =
        remember { UserSuggestionState(accountViewModel.account, accountViewModel.nip05ClientBuilder()) }
    DisposableEffect(Unit) { onDispose { userSuggestions.reset() } }

    var searchInput by rememberSaveable { mutableStateOf("") }

    FormSection(title = stringRes(Res.string.calendar_event_participants_section, vm.participants.size)) {
        FormTextField(
            value = searchInput,
            onValueChange = {
                searchInput = it
                if (it.length > 2) {
                    userSuggestions.processCurrentWord(it)
                } else {
                    userSuggestions.reset()
                }
            },
            placeholder = stringRes(Res.string.calendar_event_participant_input),
            leadingIcon = MaterialSymbols.PersonAdd,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
        )

        if (searchInput.length > 2) {
            ShowUserSuggestionList(
                userSuggestions = userSuggestions,
                onSelect = { user ->
                    vm.addParticipant(user.pubkeyHex)
                    searchInput = ""
                    userSuggestions.reset()
                },
                accountViewModel = accountViewModel,
                modifier = SuggestionListDefaultHeightChat,
                itemColors = ListItemDefaults.colors(containerColor = Color.Transparent),
                showDividers = false,
            )
        }

        if (vm.participants.isNotEmpty()) {
            FormCard {
                vm.participants.forEachIndexed { index, pubKey ->
                    if (index > 0) FormDivider(startIndent = 62.dp)
                    ParticipantRow(
                        pubKey = pubKey,
                        accountViewModel = accountViewModel,
                        onRemove = { vm.removeParticipant(pubKey) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ParticipantRow(
    pubKey: String,
    accountViewModel: AccountViewModel,
    onRemove: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ClickableUserPicture(
            baseUserHex = pubKey,
            size = Size30dp,
            accountViewModel = accountViewModel,
        )
        LoadUser(baseUserHex = pubKey) { user ->
            if (user != null) {
                UsernameDisplay(
                    baseUser = user,
                    weight = Modifier.weight(1f),
                    accountViewModel = accountViewModel,
                )
            } else {
                Text(
                    text = pubKey.take(8) + "…" + pubKey.takeLast(8),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        IconButton(onClick = onRemove) {
            Icon(
                symbol = MaterialSymbols.Close,
                contentDescription = stringRes(Res.string.calendar_event_participant_remove),
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
