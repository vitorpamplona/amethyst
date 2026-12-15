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
package com.vitorpamplona.amethyst.commons.ui.navigation.dock

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.notifications.NotificationTypeFilter
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.cancel
import com.vitorpamplona.amethyst.commons.resources.dock_add_column
import com.vitorpamplona.amethyst.commons.resources.dock_column_articles
import com.vitorpamplona.amethyst.commons.resources.dock_column_bookmarks
import com.vitorpamplona.amethyst.commons.resources.dock_column_chess
import com.vitorpamplona.amethyst.commons.resources.dock_column_custom_feeds
import com.vitorpamplona.amethyst.commons.resources.dock_column_discover
import com.vitorpamplona.amethyst.commons.resources.dock_column_drafts
import com.vitorpamplona.amethyst.commons.resources.dock_column_follow_packs
import com.vitorpamplona.amethyst.commons.resources.dock_column_hashtag
import com.vitorpamplona.amethyst.commons.resources.dock_column_home
import com.vitorpamplona.amethyst.commons.resources.dock_column_messages
import com.vitorpamplona.amethyst.commons.resources.dock_column_my_profile
import com.vitorpamplona.amethyst.commons.resources.dock_column_notifications
import com.vitorpamplona.amethyst.commons.resources.dock_column_relays
import com.vitorpamplona.amethyst.commons.resources.dock_column_search
import com.vitorpamplona.amethyst.commons.resources.dock_column_settings
import com.vitorpamplona.amethyst.commons.resources.dock_column_wallet
import com.vitorpamplona.amethyst.commons.resources.dock_pin_screen
import com.vitorpamplona.amethyst.commons.ui.components.keyboardVerticalScroll
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.notifications.notificationTypeFilterLabel
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import org.jetbrains.compose.resources.StringResource

/** What a new column can show, besides the screen on now. */
private fun columnChoices(myPubKey: String): List<Pair<StringResource, Route>> =
    listOf(
        Res.string.dock_column_home to Route.Home,
        Res.string.dock_column_notifications to Route.Notification(),
        Res.string.dock_column_messages to Route.Message,
        Res.string.dock_column_discover to Route.Discover(),
        Res.string.dock_column_search to Route.Search(),
        Res.string.dock_column_articles to Route.Articles,
        Res.string.dock_column_bookmarks to Route.Bookmarks,
        Res.string.dock_column_my_profile to Route.Profile(myPubKey),
        Res.string.dock_column_custom_feeds to Route.CustomFeeds,
        Res.string.dock_column_drafts to Route.Drafts,
        Res.string.dock_column_wallet to Route.Wallet,
        Res.string.dock_column_chess to Route.Chess,
        Res.string.dock_column_follow_packs to Route.FollowPacks,
        Res.string.dock_column_relays to Route.EditRelays,
        Res.string.dock_column_settings to Route.AllSettings,
    )

/**
 * The hashtag a typed [input] names, lowercased like every other way into a hashtag feed, or null
 * when it is not one word: "a b" or "#a #b" would make a column that matches nothing.
 */
internal fun columnHashtag(input: String): String? {
    val tag = input.trim().removePrefix("#").lowercase()
    return tag.takeIf { it.isNotEmpty() && it.none { c -> c.isWhitespace() || c == '#' } }
}

/**
 * What a new column of the dock shows, while [DockController.pickingColumn] is set: the screen on
 * now ([onPinScreen]), a section, or a hashtag. Each opens as a pinned screen in a column of its own.
 */
@Composable
internal fun DockAddColumnDialog(
    controller: DockController,
    accountViewModel: AccountViewModel,
    onPinScreen: () -> Unit,
) {
    if (!controller.pickingColumn) return
    val dismiss = { controller.pickingColumn = false }
    val pick = { route: Route ->
        controller.pickingColumn = false
        controller.addColumn(route)
        Unit
    }
    var hashtag by remember { mutableStateOf("") }
    val tag = columnHashtag(hashtag)
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringRes(Res.string.dock_add_column)) },
        text = {
            Column(Modifier.keyboardVerticalScroll(rememberScrollState())) {
                PickRow(stringRes(Res.string.dock_pin_screen)) {
                    controller.pickingColumn = false
                    onPinScreen()
                }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                columnChoices(accountViewModel.account.signer.pubKey).forEach { (label, route) ->
                    PickRow(stringRes(label)) { pick(route) }
                    if (route is Route.Notification) NotificationTypeChoices(pick)
                }
                OutlinedTextField(
                    value = hashtag,
                    onValueChange = { hashtag = it },
                    label = { Text(stringRes(Res.string.dock_column_hashtag)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (tag != null) pick(Route.Hashtag(tag)) }),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { if (tag != null) pick(Route.Hashtag(tag)) }, enabled = tag != null) { Text(stringRes(Res.string.dock_add_column)) }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text(stringRes(Res.string.cancel)) } },
    )
}

/** A notifications column that starts on one kind: replies, reposts, reactions or zaps. */
@Composable
private fun NotificationTypeChoices(pick: (Route) -> Unit) {
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        NotificationTypeFilter.entries
            .filter { it != NotificationTypeFilter.ALL }
            .forEach { filter ->
                AssistChip(
                    onClick = { pick(Route.Notification(typeFilter = filter)) },
                    label = {
                        Text(
                            text = stringRes(notificationTypeFilterLabel(filter)),
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    },
                )
            }
    }
}

@Composable
private fun PickRow(
    label: String,
    onClick: () -> Unit,
) {
    Text(
        label,
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(vertical = 10.dp),
    )
}
