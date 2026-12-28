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

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.draw.clip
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
import com.vitorpamplona.amethyst.commons.resources.calendar_event_when_section
import com.vitorpamplona.amethyst.commons.resources.calendar_time_zone
import com.vitorpamplona.amethyst.commons.resources.composer_option_expiration
import com.vitorpamplona.amethyst.commons.resources.composer_options_section_reach
import com.vitorpamplona.amethyst.commons.resources.composer_section_details
import com.vitorpamplona.amethyst.commons.resources.content_warning
import com.vitorpamplona.amethyst.commons.resources.edit_calendar_event
import com.vitorpamplona.amethyst.commons.resources.feed_group_hashtags
import com.vitorpamplona.amethyst.commons.resources.new_calendar_event
import com.vitorpamplona.amethyst.commons.resources.publish
import com.vitorpamplona.amethyst.commons.resources.save
import com.vitorpamplona.amethyst.commons.search.calendar.WallClock
import com.vitorpamplona.amethyst.commons.ui.actions.uploads.GallerySelectSingle
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.keyboardVerticalScroll
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.insets.imePaddingSafe
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.ActionTopBar
import com.vitorpamplona.amethyst.commons.ui.note.ClickableUserPicture
import com.vitorpamplona.amethyst.commons.ui.note.LoadUser
import com.vitorpamplona.amethyst.commons.ui.note.UsernameDisplay
import com.vitorpamplona.amethyst.commons.ui.note.creators.contentWarning.ContentWarningOptionCard
import com.vitorpamplona.amethyst.commons.ui.note.creators.expiration.ExpirationOptionCard
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerActionTile
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerHelpText
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerOptionCard
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerOptionTile
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerOptions
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerOptionsSection
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerSwitchTile
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerTextTile
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerTileShape
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.composerTileColor
import com.vitorpamplona.amethyst.commons.ui.note.creators.toolbar.ComposerToolbar
import com.vitorpamplona.amethyst.commons.ui.note.creators.toolbar.ComposerToolsFormStartPadding
import com.vitorpamplona.amethyst.commons.ui.note.creators.toolbar.composerBody
import com.vitorpamplona.amethyst.commons.ui.note.creators.userSuggestions.ShowUserSuggestionList
import com.vitorpamplona.amethyst.commons.ui.note.creators.userSuggestions.UserSuggestionState
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.Size30dp
import com.vitorpamplona.amethyst.commons.ui.theme.SuggestionListDefaultHeightChat
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import kotlinx.coroutines.launch

/**
 * Creates or edits a NIP-52 appointment: the title, then three cards: when (all-day switch, start,
 * end); the details (location, summary, cover image, hashtags); and the participants. The options
 * that are on (content warning, expiration) sit as their cards under the details, toggled from the
 * options in the bottom toolbar. The expiration is when relays drop the appointment, not its end.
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
        Column(
            modifier =
                Modifier
                    .padding(pad)
                    .consumeWindowInsets(pad)
                    .imePaddingSafe()
                    .fillMaxSize(),
        ) {
            Column(
                modifier =
                    Modifier
                        .then(composerBody())
                        .fillMaxWidth()
                        .keyboardVerticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ComposerTextTile(
                        value = vm.title.value,
                        onValueChange = { vm.title.value = it },
                        placeholder = stringRes(Res.string.calendar_event_title),
                    )
                    // "Title and start are required.": a quiet hint until both are in.
                    if (!vm.isValid()) ComposerHelpText(stringRes(Res.string.calendar_event_invalid))
                }

                WhenCard(vm)

                DetailsCard(vm, accountViewModel)

                // Every option that is on, as a card under the details: set it up there, × turns it off.
                if (vm.wantsToMarkAsSensitive) {
                    ContentWarningOptionCard(
                        description = vm.contentWarningDescription,
                        onDescriptionChange = { vm.contentWarningDescription = it },
                        onRemove = { vm.toggleMarkAsSensitive() },
                    )
                }

                if (vm.wantsExpirationDate) {
                    ExpirationOptionCard(vm, onRemove = { vm.toggleExpirationDate() })
                }

                ParticipantsCard(vm = vm, accountViewModel = accountViewModel)
            }

            ComposerToolbar(startPadding = ComposerToolsFormStartPadding) { _ ->
                AppointmentOptionsButton(vm)
            }
        }
    }
}

/** The appointment's options (content warning, expiration), one tap away in the options sheet. */
@Composable
private fun AppointmentOptionsButton(vm: NewCalendarEventViewModel) {
    ComposerOptions(activeCount = vm.activeOptionCount()) {
        ComposerOptionsSection(stringRes(Res.string.composer_options_section_reach)) {
            ComposerOptionTile(
                label = stringRes(Res.string.content_warning),
                icon = MaterialSymbols.VisibilityOff,
                active = vm.wantsToMarkAsSensitive,
                onToggle = { vm.toggleMarkAsSensitive() },
            )
            ComposerOptionTile(
                label = stringRes(Res.string.composer_option_expiration),
                icon = MaterialSymbols.Timer,
                active = vm.wantsExpirationDate,
                onToggle = { vm.toggleExpirationDate() },
            )
        }
    }
}

/** Whose clock the time above is on, when an edited event brings a time zone other than the device's. */
@Composable
private fun TimeZoneNote(clock: WallClock) {
    val zoneId = clock.zoneId ?: return
    Text(
        text = stringRes(Res.string.calendar_time_zone, zoneId),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 4.dp),
    )
}

@Composable
private fun WhenCard(vm: NewCalendarEventViewModel) {
    val isAllDay by vm.isAllDay
    val zones by vm.zones

    ComposerOptionCard(
        icon = MaterialSymbols.Schedule,
        title = stringRes(Res.string.calendar_event_when_section),
    ) {
        ComposerSwitchTile(
            title = stringRes(Res.string.calendar_event_all_day),
            // Toggling all-day mid-edit would mean a different event kind (31922 vs 31923)
            // and a different addressable, leaving the original event live as a stale copy.
            // The user can delete the appointment and re-create if they want to change kind.
            subtitle = if (vm.isEditing) stringRes(Res.string.calendar_event_all_day_locked) else null,
            icon = MaterialSymbols.CalendarMonth,
            checked = isAllDay,
            onChange = { vm.isAllDay.value = it },
            enabled = !vm.isEditing,
        )

        CalendarDateTimePickerButton(
            label = stringRes(Res.string.calendar_event_start),
            unixSeconds = vm.startSeconds.value,
            placeholder = stringRes(Res.string.calendar_event_pick_date),
            includeTime = !isAllDay,
            onChange = { vm.startSeconds.value = it },
            clock = zones.startClock,
        )
        if (!isAllDay) TimeZoneNote(zones.startClock)

        CalendarDateTimePickerButton(
            label = stringRes(Res.string.calendar_event_end),
            unixSeconds = vm.endSeconds.value,
            placeholder = stringRes(Res.string.calendar_event_pick_date),
            includeTime = !isAllDay,
            onChange = { vm.endSeconds.value = it },
            clock = zones.endClock,
        )
        if (!isAllDay) TimeZoneNote(zones.endClock)

        if (!vm.isEndAfterStart()) {
            Text(
                text = stringRes(Res.string.calendar_event_end_before_start),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }
}

@Composable
private fun DetailsCard(
    vm: NewCalendarEventViewModel,
    accountViewModel: AccountViewModel,
) {
    ComposerOptionCard(
        icon = MaterialSymbols.Description,
        title = stringRes(Res.string.composer_section_details),
    ) {
        ComposerTextTile(
            value = vm.location.value,
            onValueChange = { vm.location.value = it },
            placeholder = stringRes(Res.string.calendar_event_location),
            leadingIcon = MaterialSymbols.LocationOn,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
        )

        ComposerTextTile(
            value = vm.summary.value,
            onValueChange = { vm.summary.value = it },
            placeholder = stringRes(Res.string.calendar_event_summary),
            minLines = 3,
            maxLines = Int.MAX_VALUE,
        )

        ImageField(vm = vm, accountViewModel = accountViewModel)

        ComposerTextTile(
            value = vm.hashtags.value,
            onValueChange = { vm.hashtags.value = it },
            // Stored comma-separated.
            placeholder = stringRes(Res.string.feed_group_hashtags),
            prose = false,
            leadingIcon = MaterialSymbols.Tag,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
        )
    }
}

/**
 * The cover: a URL tile and a gallery tile under it. Picking an image hands it to
 * [NewCalendarEventViewModel.uploadAndSetImage], which sends it to the user's configured file
 * server (Blossom / NIP-96) and writes the resulting URL into [vm.imageUrl]. A small progress
 * indicator sits on the gallery tile during the upload.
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

    ComposerTextTile(
        value = vm.imageUrl.value,
        onValueChange = { vm.imageUrl.value = it },
        placeholder = stringRes(Res.string.calendar_event_image),
        prose = false,
        leadingIcon = MaterialSymbols.Image,
        enabled = !vm.isUploadingImage.value,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
    )

    ComposerActionTile(
        label = stringRes(Res.string.calendar_event_pick_image),
        icon = MaterialSymbols.AddPhotoAlternate,
        enabled = !vm.isUploadingImage.value,
        onClick = { pickImage = true },
        trailing =
            if (vm.isUploadingImage.value) {
                { CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp) }
            } else {
                null
            },
    )
}

/**
 * Participant picker: type a name, npub, hex or NIP-05 and pick from the live matches below the
 * field (the same suggestion machinery the badge-award, DM and new-post screens use). The picked
 * participants follow as tiles, each with a remove button.
 */
@Composable
private fun ParticipantsCard(
    vm: NewCalendarEventViewModel,
    accountViewModel: AccountViewModel,
) {
    val userSuggestions =
        remember { UserSuggestionState(accountViewModel.account, accountViewModel.nip05ClientBuilder()) }
    DisposableEffect(Unit) { onDispose { userSuggestions.reset() } }

    var searchInput by rememberSaveable { mutableStateOf("") }

    ComposerOptionCard(
        icon = MaterialSymbols.Group,
        title = stringRes(Res.string.calendar_event_participants_section, vm.participants.size),
    ) {
        ComposerTextTile(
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
            prose = false,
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

        vm.participants.forEach { pubKey ->
            ParticipantRow(
                pubKey = pubKey,
                accountViewModel = accountViewModel,
                onRemove = { vm.removeParticipant(pubKey) },
            )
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
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(ComposerTileShape)
                .background(composerTileColor())
                .padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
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
