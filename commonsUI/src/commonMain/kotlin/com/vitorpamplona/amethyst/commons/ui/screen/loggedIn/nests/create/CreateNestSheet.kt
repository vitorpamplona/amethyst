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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.nests.create

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDialog
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.nests.room.activity.NestBridge
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.composer_section_details
import com.vitorpamplona.amethyst.commons.resources.confirm
import com.vitorpamplona.amethyst.commons.resources.nest_create_cancel
import com.vitorpamplona.amethyst.commons.resources.nest_create_field_cover
import com.vitorpamplona.amethyst.commons.resources.nest_create_field_endpoint
import com.vitorpamplona.amethyst.commons.resources.nest_create_field_endpoint_hint
import com.vitorpamplona.amethyst.commons.resources.nest_create_field_room
import com.vitorpamplona.amethyst.commons.resources.nest_create_field_service
import com.vitorpamplona.amethyst.commons.resources.nest_create_field_service_hint
import com.vitorpamplona.amethyst.commons.resources.nest_create_field_summary
import com.vitorpamplona.amethyst.commons.resources.nest_create_schedule_toggle
import com.vitorpamplona.amethyst.commons.resources.nest_create_section_server
import com.vitorpamplona.amethyst.commons.resources.nest_create_submit
import com.vitorpamplona.amethyst.commons.resources.nest_create_title
import com.vitorpamplona.amethyst.commons.resources.nest_create_when
import com.vitorpamplona.amethyst.commons.resources.next
import com.vitorpamplona.amethyst.commons.resources.schedule_post
import com.vitorpamplona.amethyst.commons.search.calendar.LocalClock
import com.vitorpamplona.amethyst.commons.search.calendar.SearchDate
import com.vitorpamplona.amethyst.commons.search.calendar.atTime
import com.vitorpamplona.amethyst.commons.search.calendar.fromPickerMillis
import com.vitorpamplona.amethyst.commons.search.calendar.secondOfDay
import com.vitorpamplona.amethyst.commons.ui.actions.uploads.SelectSingleFromGallery
import com.vitorpamplona.amethyst.commons.ui.components.keyboardVerticalScroll
import com.vitorpamplona.amethyst.commons.ui.components.rememberModalSheetState
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.insets.imePaddingSafe
import com.vitorpamplona.amethyst.commons.ui.note.DateTimeStyle
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerActionTile
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerHelpText
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerLabeledTile
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerOptionCard
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerSwitchTile
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerTextTile
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerTileShape
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerTileSpacing
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.composerTileColor
import com.vitorpamplona.amethyst.commons.ui.note.formatDateTime
import com.vitorpamplona.amethyst.commons.ui.note.rememberIs24HourClock
import com.vitorpamplona.amethyst.commons.ui.platform.LocalAppPlatform
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.nests.NestsScreen
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.launch

/** Placeholders of the two server fields: the shape of a MoQ deployment's URLs, not a real host. */
internal const val NEST_AUTH_URL_EXAMPLE = "https://moq-auth.example.com"
internal const val NEST_RELAY_URL_EXAMPLE = "https://moq.example.com:4443"
internal const val NEST_IMAGE_URL_EXAMPLE = "https://"

/** URL fields: a URL keyboard, no autocorrect. */
internal val NestUrlKeyboard = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false)

/**
 * Bottom sheet that lets the logged-in user start a new NIP-53 kind 30312
 * audio room. On submit, [CreateNestViewModel] builds and signs the
 * MeetingSpaceEvent (with the user as `host`), broadcasts it to the
 * account's relays, and then launches the room screen against the
 * fresh address — the user lands inside the room as host with the
 * Talk button enabled.
 *
 * Hidden by default; surfaced by the "Start space" FAB on
 * [NestsScreen].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateNestSheet(
    accountViewModel: AccountViewModel,
    onDismiss: () -> Unit,
) {
    val viewModelKey = remember(accountViewModel) { accountViewModel.account.userProfile().pubkeyHex }
    val viewModel: CreateNestViewModel =
        rememberViewModel(key = "CreateNest-$viewModelKey") { CreateNestViewModel() }
    LaunchedEffect(viewModel) { viewModel.bindAccountIfMissing(accountViewModel) }

    val state by viewModel.state.collectAsState()
    val sheetState = rememberModalSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val appPlatform = LocalAppPlatform.current

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        // The fields scroll; Cancel and Start space stay pinned under them, so a sheet taller than
        // the window (a desktop one with the schedule open) never pushes them out of reach.
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .imePaddingSafe()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f, fill = false).keyboardVerticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = stringRes(Res.string.nest_create_title),
                    style = MaterialTheme.typography.titleLarge,
                )

                ComposerOptionCard(icon = MaterialSymbols.Mic, title = stringRes(Res.string.composer_section_details)) {
                    val roomError = state.error != null && state.roomName.isBlank()
                    ComposerLabeledTile(stringRes(Res.string.nest_create_field_room), isError = roomError) {
                        ComposerTextTile(
                            value = state.roomName,
                            onValueChange = viewModel::onRoomNameChange,
                            placeholder = "",
                            isError = roomError,
                        )
                    }

                    ComposerLabeledTile(stringRes(Res.string.nest_create_field_summary)) {
                        ComposerTextTile(
                            value = state.summary,
                            onValueChange = viewModel::onSummaryChange,
                            placeholder = "",
                            minLines = 2,
                            maxLines = 6,
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                        )
                    }

                    ComposerLabeledTile(stringRes(Res.string.nest_create_field_cover)) {
                        // The gallery button uploads a picture and fills the URL in; the field takes a pasted one.
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ComposerTileSpacing)) {
                            Box(
                                modifier = Modifier.size(48.dp).clip(ComposerTileShape).background(composerTileColor()),
                                contentAlignment = Alignment.Center,
                            ) {
                                SelectSingleFromGallery(
                                    isUploading = state.isUploadingImage,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier,
                                ) { media ->
                                    viewModel.uploadForImage(
                                        uri = media,
                                        uploader = accountViewModel.mediaUploader,
                                        onError = accountViewModel.toastManager::toast,
                                    )
                                }
                            }
                            ComposerTextTile(
                                value = state.imageUrl,
                                onValueChange = viewModel::onImageUrlChange,
                                placeholder = NEST_IMAGE_URL_EXAMPLE,
                                prose = false,
                                keyboardOptions = NestUrlKeyboard,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                // Schedule toggle + start-time picker, one card. The picker tile only shows when the
                // toggle is on, so a "Start now" room doesn't spend space on a date it doesn't use.
                ComposerOptionCard(icon = MaterialSymbols.Schedule, title = stringRes(Res.string.schedule_post)) {
                    ComposerSwitchTile(
                        title = stringRes(Res.string.nest_create_schedule_toggle),
                        subtitle = null,
                        checked = state.scheduled,
                        onChange = viewModel::onScheduledToggle,
                    )
                    if (state.scheduled) {
                        ScheduleStartPicker(
                            unixSeconds = state.scheduledStartUnix,
                            onChange = viewModel::onScheduledStartChange,
                        )
                    }
                }

                NestServerFields(
                    serviceUrl = state.serviceUrl,
                    onServiceUrlChange = viewModel::onServiceUrlChange,
                    serviceError = state.error != null && state.serviceUrl.isBlank(),
                    endpointUrl = state.endpointUrl,
                    onEndpointUrlChange = viewModel::onEndpointUrlChange,
                    endpointError = state.error != null && state.endpointUrl.isBlank(),
                )

                state.error?.let { error ->
                    Text(
                        text = error,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onDismiss, enabled = !state.isPublishing) {
                    Text(stringRes(Res.string.nest_create_cancel))
                }
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = {
                        scope.launch {
                            val launchInfo = viewModel.publishAndBuildLaunchInfo() ?: return@launch
                            // Hand the active AccountViewModel to the
                            // separately-tasked NestActivity (mirrors
                            // the join-card flow).
                            NestBridge.set(accountViewModel)
                            appPlatform.openNestRoom(launchInfo.addressValue)
                            onDismiss()
                        }
                    },
                    enabled = !state.isPublishing && state.canSubmit,
                ) {
                    if (state.isPublishing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Text(stringRes(Res.string.nest_create_submit))
                    }
                }
            }
        }
    }
}

/**
 * The room's MoQ server: the auth sidecar (JWT mint) and the WebTransport relay. Shared by the
 * create and edit sheets so both read the same. Both URLs are pre-filled from the user's nest
 * servers, so they sit in their own section below the room's own details.
 */
@Composable
internal fun NestServerFields(
    serviceUrl: String,
    onServiceUrlChange: (String) -> Unit,
    endpointUrl: String,
    onEndpointUrlChange: (String) -> Unit,
    serviceError: Boolean = false,
    endpointError: Boolean = false,
) {
    ComposerOptionCard(icon = MaterialSymbols.Dns, title = stringRes(Res.string.nest_create_section_server)) {
        ComposerLabeledTile(stringRes(Res.string.nest_create_field_service), isError = serviceError) {
            ComposerTextTile(
                value = serviceUrl,
                onValueChange = onServiceUrlChange,
                placeholder = NEST_AUTH_URL_EXAMPLE,
                prose = false,
                leadingIcon = MaterialSymbols.Lock,
                isError = serviceError,
                keyboardOptions = NestUrlKeyboard,
            )
            ComposerHelpText(stringRes(Res.string.nest_create_field_service_hint))
        }
        ComposerLabeledTile(stringRes(Res.string.nest_create_field_endpoint), isError = endpointError) {
            ComposerTextTile(
                value = endpointUrl,
                onValueChange = onEndpointUrlChange,
                placeholder = NEST_RELAY_URL_EXAMPLE,
                prose = false,
                leadingIcon = MaterialSymbols.Dns,
                isError = endpointError,
                keyboardOptions = NestUrlKeyboard,
            )
            ComposerHelpText(stringRes(Res.string.nest_create_field_endpoint_hint))
        }
    }
}

/**
 * Schedule-start picker. Shows the currently-selected start time
 * as an action tile; tapping it opens a Material3 DatePicker → TimePicker
 * chain (same shape as [com.vitorpamplona.amethyst.commons.ui.note.creators.expiration.ExpirationDatePicker]
 * — hour + minute resolved in the local zone, then converted to
 * UTC unix seconds via the system zone offset).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScheduleStartPicker(
    unixSeconds: Long,
    onChange: (Long) -> Unit,
) {
    var showDate by remember { mutableStateOf(false) }
    var showTime by remember { mutableStateOf(false) }

    val pretty =
        if (unixSeconds <= 0L) {
            stringRes(Res.string.nest_create_when)
        } else {
            formatDateTime(unixSeconds * 1000L, DateTimeStyle.MEDIUM, DateTimeStyle.SHORT)
        }

    val initialSeconds = if (unixSeconds > 0L) unixSeconds else TimeUtils.now()
    val initialMillis = initialSeconds * 1000L
    val initialSecondOfDay = LocalClock.secondOfDay(initialSeconds)
    val initialHour = initialSecondOfDay / TimeUtils.ONE_HOUR
    val initialMinute = (initialSecondOfDay % TimeUtils.ONE_HOUR) / TimeUtils.ONE_MINUTE

    // Re-key the picker state on `unixSeconds` so the dialog opens
    // pre-populated with the COMMITTED value. Without this key, a
    // mid-edit Cancel would leave the in-dialog state reflecting
    // the half-typed cancelled choice on the next reopen.
    val datePickerState =
        rememberDatePickerState(
            initialSelectedDateMillis = initialMillis,
        )
    val timePickerState =
        rememberTimePickerState(
            initialHour = initialHour,
            initialMinute = initialMinute,
            is24Hour = rememberIs24HourClock(),
        )

    // On dismiss (Cancel or back-press), restore the picker states
    // to the committed `unixSeconds`. rememberDatePickerState /
    // TimePickerState are reference-stable across recompositions
    // and survive `cancel`, so we have to rewind them by hand.
    fun resetPickersToCommitted() {
        datePickerState.selectedDateMillis = initialMillis
        timePickerState.hour = initialHour
        timePickerState.minute = initialMinute
    }

    ComposerActionTile(
        label = pretty,
        icon = MaterialSymbols.CalendarMonth,
        onClick = { showDate = true },
    )

    if (showDate) {
        DatePickerDialog(
            onDismissRequest = {
                resetPickersToCommitted()
                showDate = false
            },
            confirmButton = {
                TextButton(onClick = {
                    showDate = false
                    showTime = true
                }) { Text(stringRes(Res.string.next)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    resetPickersToCommitted()
                    showDate = false
                }) {
                    Text(stringRes(Res.string.nest_create_cancel))
                }
            },
        ) {
            DatePicker(state = datePickerState)
        }
    }

    if (showTime) {
        TimePickerDialog(
            title = { Text(stringRes(Res.string.nest_create_when)) },
            onDismissRequest = {
                resetPickersToCommitted()
                showTime = false
            },
            confirmButton = {
                TextButton(onClick = {
                    val dayMillisUtc = datePickerState.selectedDateMillis
                    if (dayMillisUtc != null) {
                        // DatePicker hands back UTC midnight of the
                        // selected calendar date. Reinterpret that
                        // calendar date as local + the picked
                        // hour:minute, converted with the zone offset
                        // AT THE PICKED INSTANT, so rooms scheduled
                        // across a DST transition land on the hour.
                        val localDate = SearchDate.fromPickerMillis(dayMillisUtc)
                        onChange(LocalClock.atTime(localDate, timePickerState.hour, timePickerState.minute))
                    }
                    showTime = false
                }) { Text(stringRes(Res.string.confirm)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    resetPickersToCommitted()
                    showTime = false
                }) {
                    Text(stringRes(Res.string.nest_create_cancel))
                }
            },
        ) {
            TimePicker(state = timePickerState)
        }
    }
}
