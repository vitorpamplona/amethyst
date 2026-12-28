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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.calendars.create.NewCalendarCollectionViewModel
import com.vitorpamplona.amethyst.commons.calendars.create.OwnedAppointmentSummary
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.calendar_all_day
import com.vitorpamplona.amethyst.commons.resources.calendar_collection_delete
import com.vitorpamplona.amethyst.commons.resources.calendar_collection_delete_confirm_message
import com.vitorpamplona.amethyst.commons.resources.calendar_collection_delete_confirm_title
import com.vitorpamplona.amethyst.commons.resources.calendar_collection_description
import com.vitorpamplona.amethyst.commons.resources.calendar_collection_events_section
import com.vitorpamplona.amethyst.commons.resources.calendar_collection_invalid
import com.vitorpamplona.amethyst.commons.resources.calendar_collection_no_events_yet
import com.vitorpamplona.amethyst.commons.resources.calendar_collection_title
import com.vitorpamplona.amethyst.commons.resources.calendar_untitled
import com.vitorpamplona.amethyst.commons.resources.cancel
import com.vitorpamplona.amethyst.commons.resources.create
import com.vitorpamplona.amethyst.commons.resources.danger_zone
import com.vitorpamplona.amethyst.commons.resources.edit_calendar_collection
import com.vitorpamplona.amethyst.commons.resources.new_calendar_collection
import com.vitorpamplona.amethyst.commons.resources.save
import com.vitorpamplona.amethyst.commons.ui.components.FormScreenPadding
import com.vitorpamplona.amethyst.commons.ui.components.formDangerButtonColors
import com.vitorpamplona.amethyst.commons.ui.components.keyboardVerticalScroll
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.insets.imePaddingSafe
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.ActionTopBar
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerHelpText
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerOptionCard
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerSwitchTile
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerTextTile
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerTileShape
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.calendars.formatLongDate
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel

/**
 * Creates or edits a kind-31924 calendar: a card for its name and one for its description, then
 * a card of the user's own events as switch tiles (tap a tile to include one), and, when editing,
 * a danger card with the delete button.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewCalendarCollectionScreen(
    nav: INav,
    accountViewModel: AccountViewModel,
    editDTag: String? = null,
) {
    val vm: NewCalendarCollectionViewModel = rememberViewModel { NewCalendarCollectionViewModel() }
    vm.init(accountViewModel.account, editDTag)

    Scaffold(
        topBar = {
            ActionTopBar(
                postRes = if (editDTag == null) Res.string.create else Res.string.save,
                titleRes = if (editDTag == null) Res.string.new_calendar_collection else Res.string.edit_calendar_collection,
                isActive = { vm.isValid() && !vm.isPublishing.value },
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
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .keyboardVerticalScroll(rememberScrollState())
                        .padding(FormScreenPadding),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // The title is required; say so in red only once the user has been in the field,
                // not on a form they have just opened.
                var titleTouched by rememberSaveable { mutableStateOf(false) }
                val invalid = !vm.isValid()
                val titleLabel = stringRes(Res.string.calendar_collection_title)
                ComposerOptionCard(icon = MaterialSymbols.Edit, title = titleLabel) {
                    ComposerTextTile(
                        value = vm.title.value,
                        onValueChange = {
                            titleTouched = true
                            vm.title.value = it
                        },
                        placeholder = titleLabel,
                        isError = invalid && titleTouched,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    )
                    if (invalid) {
                        val message = stringRes(Res.string.calendar_collection_invalid)
                        if (titleTouched) {
                            Text(
                                text = message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(horizontal = 4.dp),
                            )
                        } else {
                            ComposerHelpText(message)
                        }
                    }
                }

                val descriptionLabel = stringRes(Res.string.calendar_collection_description)
                ComposerOptionCard(icon = MaterialSymbols.Description, title = descriptionLabel) {
                    ComposerTextTile(
                        value = vm.description.value,
                        onValueChange = { vm.description.value = it },
                        placeholder = descriptionLabel,
                        minLines = 4,
                        maxLines = 8,
                    )
                }

                AppointmentPickerSection(vm)

                if (vm.isEditing) {
                    ComposerOptionCard(icon = MaterialSymbols.Warning, title = stringRes(Res.string.danger_zone)) {
                        DeleteCalendarButton(vm = vm, onDeleted = { nav.popBack() }, accountViewModel = accountViewModel)
                    }
                }
            }
        }
    }
}

@Composable
private fun DeleteCalendarButton(
    vm: NewCalendarCollectionViewModel,
    onDeleted: () -> Unit,
    accountViewModel: AccountViewModel,
) {
    var confirming by rememberSaveable { mutableStateOf(false) }

    Button(
        onClick = { confirming = true },
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        shape = ComposerTileShape,
        colors = formDangerButtonColors(),
    ) {
        Icon(MaterialSymbols.Delete, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
        Text(text = stringRes(Res.string.calendar_collection_delete), modifier = Modifier.padding(start = ButtonDefaults.IconSpacing))
    }

    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            title = { Text(stringRes(Res.string.calendar_collection_delete_confirm_title)) },
            text = { Text(stringRes(Res.string.calendar_collection_delete_confirm_message)) },
            confirmButton = {
                TextButton(onClick = {
                    confirming = false
                    accountViewModel.launchSigner {
                        if (vm.deleteLoaded()) onDeleted()
                    }
                }) {
                    Text(
                        text = stringRes(Res.string.calendar_collection_delete),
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

@Composable
private fun AppointmentPickerSection(vm: NewCalendarCollectionViewModel) {
    val available by vm.availableAppointments
    val selectedCount = vm.selectedAddresses.size

    ComposerOptionCard(
        icon = MaterialSymbols.EventAvailable,
        title = stringRes(Res.string.calendar_collection_events_section, selectedCount),
    ) {
        if (available.isEmpty()) {
            ComposerHelpText(stringRes(Res.string.calendar_collection_no_events_yet))
        } else {
            available.forEach { summary ->
                AppointmentPickerRow(
                    summary = summary,
                    isSelected = vm.selectedAddresses.contains(summary.address),
                    onToggle = { vm.toggle(summary.address) },
                )
            }
        }
    }
}

@Composable
private fun AppointmentPickerRow(
    summary: OwnedAppointmentSummary,
    isSelected: Boolean,
    onToggle: () -> Unit,
) {
    // `stringRes` must be called outside `remember` (it's @Composable). The date format is the
    // only piece worth memoising — the localised "All-day" label is a single lookup per row.
    val allDayLabel = stringRes(Res.string.calendar_all_day)
    val whenLabel =
        remember(summary.address, summary.startSeconds, summary.isAllDay, allDayLabel) {
            val startSeconds = summary.startSeconds
            when {
                summary.isAllDay -> allDayLabel
                startSeconds != null -> formatLongDate(startSeconds)
                else -> "—"
            }
        }

    ComposerSwitchTile(
        title = summary.title.ifBlank { stringRes(Res.string.calendar_untitled) },
        subtitle = whenLabel,
        icon = MaterialSymbols.CalendarMonth,
        checked = isSelected,
        onChange = { onToggle() },
    )
}
