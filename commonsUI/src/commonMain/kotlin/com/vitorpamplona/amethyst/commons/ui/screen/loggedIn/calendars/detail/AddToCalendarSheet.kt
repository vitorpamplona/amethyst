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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.calendars.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.calendars.actions.CalendarTemplates
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.calendar_add_to_calendar_none
import com.vitorpamplona.amethyst.commons.resources.calendar_add_to_calendar_title
import com.vitorpamplona.amethyst.commons.resources.calendar_untitled
import com.vitorpamplona.amethyst.commons.ui.components.FormCard
import com.vitorpamplona.amethyst.commons.ui.components.FormCheckboxRow
import com.vitorpamplona.amethyst.commons.ui.components.FormDivider
import com.vitorpamplona.amethyst.commons.ui.components.FormDividerIconIndent
import com.vitorpamplona.amethyst.commons.ui.components.FormFieldSpacing
import com.vitorpamplona.amethyst.commons.ui.components.rememberModalSheetState
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.grayText
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip52Calendar.calendar.CalendarCollectionEvent
import kotlinx.coroutines.flow.onSubscription

/**
 * Bottom sheet that lists the current user's own kind-31924 calendars as a card of checkbox
 * rows. Tapping a row toggles membership of [targetAddress] in that calendar and re-signs
 * the calendar with the updated `a` tag list. The sheet stays open while edits flow so users
 * can toggle multiple calendars without dismissing.
 *
 * Reactive: collects [LocalCache.live.newEventBundles] so newly-broadcast calendars (or our own
 * just-published edits) appear / disappear without dismissing and reopening.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddToCalendarSheet(
    targetAddress: Address,
    accountViewModel: AccountViewModel,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalSheetState(skipPartiallyExpanded = true)
    val myPubKey = accountViewModel.userProfile().pubkeyHex

    val ownCalendars by produceState<List<CalendarCollectionEvent>>(initialValue = ownCalendars(myPubKey), myPubKey) {
        LocalCache.live.newEventBundles.onSubscription { value = ownCalendars(myPubKey) }.collect {
            value = ownCalendars(myPubKey)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(FormFieldSpacing),
        ) {
            Text(
                text = stringRes(Res.string.calendar_add_to_calendar_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            if (ownCalendars.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        symbol = MaterialSymbols.CalendarMonth,
                        contentDescription = null,
                        modifier = Modifier.size(32.dp),
                        tint = MaterialTheme.colorScheme.grayText,
                    )
                    Text(
                        text = stringRes(Res.string.calendar_add_to_calendar_none),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
                return@Column
            }
            FormCard {
                LazyColumn(modifier = Modifier.fillMaxWidth()) {
                    itemsIndexed(ownCalendars, key = { _, calendar -> calendar.dTag() }) { index, calendar ->
                        if (index > 0) FormDivider(FormDividerIconIndent)
                        val isMember = calendar.calendarEventAddresses().contains(targetAddress)
                        // The whole row toggles membership and re-signs the calendar.
                        FormCheckboxRow(
                            title = calendar.title() ?: stringRes(Res.string.calendar_untitled),
                            icon = MaterialSymbols.CalendarMonth,
                            checked = isMember,
                            onCheckedChange = {
                                toggleMembership(
                                    accountViewModel = accountViewModel,
                                    calendar = calendar,
                                    targetAddress = targetAddress,
                                    isCurrentlyMember = isMember,
                                )
                            },
                        )
                    }
                }
            }
        }
    }
}

private fun ownCalendars(myPubKey: String): List<CalendarCollectionEvent> =
    LocalCache.addressables
        .filterIntoSet { _, note ->
            val e = note.event
            e is CalendarCollectionEvent && e.pubKey == myPubKey
        }.mapNotNull { it.event as? CalendarCollectionEvent }
        .sortedBy { it.title()?.lowercase() ?: "" }

private fun toggleMembership(
    accountViewModel: AccountViewModel,
    calendar: CalendarCollectionEvent,
    targetAddress: Address,
    isCurrentlyMember: Boolean,
) {
    val template = CalendarTemplates.toggle(calendar, targetAddress, add = !isCurrentlyMember) ?: return
    accountViewModel.launchSigner { accountViewModel.account.signAndComputeBroadcast(template) }
}
